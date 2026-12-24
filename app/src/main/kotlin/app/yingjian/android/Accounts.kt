package app.yingjian.android

import android.content.Context
import android.util.AtomicFile
import app.yingjian.core.CoreException
import app.yingjian.core.serviceRequest
import app.yingjian.demo.OkHttpTransport
import com.google.crypto.tink.integration.android.AndroidKeystoreKmsClient
import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

@Serializable
data class DavConfig(
    val url: String = "", val username: String = "", val password: String = "",
    val passphrase: String = "", val autoSync: Boolean = false, val syncAPIKeys: Boolean = false
) {
    val filled get() = url.isNotBlank() && username.isNotBlank() && password.isNotEmpty() && passphrase.isNotEmpty()
    fun trimmed() = copy(url = url.trim(), username = username.trim())
}

fun allowedEndpoint(raw: String): Boolean {
    val url = raw.trim().toHttpUrlOrNull() ?: return false
    return (url.isHttps || url.host == "127.0.0.1" || url.host == "localhost") &&
        url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null
}

@Serializable
data class Credentials(
    val sync: DavConfig? = null,
    val tmdb: String = "", val omdb: String = "",
    val vision: Map<String, String> = emptyMap()
) {
    val syncKeys get() = sync?.syncAPIKeys == true
}

@Serializable
data class Provider(
    val id: String, val name: String, val shortName: String, val defaultModel: String,
    val models: List<String>, val isCustom: Boolean
)

@Serializable
data class Preferences(
    val appearance: String = "system", val homeLayout: String = "wall",
    val visionMode: String = "local", val visionProvider: String = "deepseek",
    val visionCustomBaseURL: String = "", val visionModels: Map<String, String> = emptyMap(),
    val ignoredCinemaMerges: List<String>? = null, val ignoredTitleFixes: List<String>? = null,
    val ignoredMatchReviews: List<String>? = null, val ticketAliases: JsonObject? = null
) {
    val theme get() = Appearance.entries.firstOrNull { it.name.lowercase() == appearance } ?: Appearance.System
    val tickets get() = homeLayout == "tickets"
    fun backup(keys: Credentials) = JSONObject(dataJson.encodeToString(this)).apply {
        if (keys.tmdb.isNotEmpty()) put("tmdbKey", keys.tmdb)
        if (keys.omdb.isNotEmpty()) put("omdbKey", keys.omdb)
    }
}

internal val dataJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

class StorageProblem(message: String) : IOException(message)

// 只有密文进入私有文件。文件存在时读取原密钥，禁止丢失后重新生成并覆盖。
class CredentialStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "journal.accounts"))
    private val uri = AndroidKeystoreKmsClient.PREFIX + "yingjian.accounts"
    private val contextBytes = context.packageName.toByteArray()

    fun read(): Credentials {
        val bytes = try {
            file.readFully()
        } catch (missing: java.io.FileNotFoundException) {
            if (!file.baseFile.exists()) return Credentials()
            throw StorageProblem("暂时无法读取安全存储，请解锁设备后重试。")
        } catch (_: Exception) {
            throw StorageProblem("安全存储读取失败，原数据已保留。")
        }
        return try {
            val decrypted = AndroidKeystoreKmsClient().getAead(uri).decrypt(bytes, contextBytes)
            dataJson.decodeFromString<Credentials>(decrypted.decodeToString())
        } catch (_: Exception) {
            throw StorageProblem("无法打开安全存储，请确认设备已解锁后重试。")
        }
    }

    fun write(keys: Credentials) {
        try {
            val aead = AndroidKeystoreKmsClient.getOrGenerateNewAeadKey(uri)
            val encrypted = aead.encrypt(dataJson.encodeToString(keys).toByteArray(), contextBytes)
            val output = file.startWrite()
            try {
                output.write(encrypted)
                file.finishWrite(output)
            } catch (ex: Exception) {
                file.failWrite(output)
                throw ex
            }
        } catch (_: Exception) {
            throw StorageProblem("无法写入安全存储，请解锁设备并检查可用空间。")
        }
    }
}

fun reason(error: Exception) = (error as? CoreException.Failure)?.reason ?: error.message.orEmpty()

fun syncProblem(error: Exception): String {
    if (error is StorageProblem) return error.message.orEmpty()
    return when (reason(error).substringBefore('(')) {
        "BadURL" -> "请检查 WebDAV 地址。"
        "HTTP 401", "HTTP 403" -> "网盘拒绝访问，请检查用户名、应用密码和目录权限。"
        "HTTP 404" -> "未找到 WebDAV 目录，请核对地址。"
        "DecryptFailed", "InvalidFormat" -> "无法读取网盘数据，请核对同步口令或检查文件是否损坏。"
        "SchemaTooNew" -> "网盘数据来自更高版本，请先更新影见。"
        "MissingVersion" -> "网盘只读。服务器没有提供可用的 ETag，已停止上传，本机修改仍保留。"
        "Conflict" -> "网盘连续三次发生冲突，本机修改已保留，请重新同步。"
        "Cancelled" -> "同步已取消。"
        else -> if (reason(error).startsWith("HTTP ")) "网盘请求失败（${reason(error)}）。请稍后重试。"
            else "未能连接网盘，请检查网络和服务器地址后重试。"
    }
}

data class CheckResult(val message: String, val failed: Boolean, val models: List<String> = emptyList())

internal val transport = OkHttpTransport(journalClient)

fun checkService(kind: String, key: String, provider: Provider? = null,
                 base: String = "", model: String = ""): CheckResult {
    val request = JSONObject().put("action", kind)
    if (provider != null) {
        val config = JSONObject().put("provider", provider.id).put("apiKey", key.trim()).put("model", model.trim())
        if (provider.isCustom) config.put("baseURL", base.trim())
        request.put("config", config)
    } else request.put("key", key.trim())
    val response = JSONObject(serviceRequest(request.toString(), transport))
    val check = response.optJSONObject("check") ?: response
    val models = response.optJSONArray("models")
    val message = check.getString("message")
    val failed = check.getString("status") == "failed"
    val hint = when {
        !failed || message.startsWith("TMDB") || message.startsWith("OMDb") || message.startsWith("这是 v4") -> message
        message == "MissingBaseURL" -> "请检查网关地址。"
        message == "HTTP 401" || message == "HTTP 403" -> "服务商拒绝了这个 Key。"
        else -> "未通过验证，请检查网络、地址与 Key。"
    }
    return CheckResult(hint, failed, if (models == null) emptyList() else List(models.length()) { models.getString(it) })
}
