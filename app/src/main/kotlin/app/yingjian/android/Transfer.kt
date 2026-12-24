package app.yingjian.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import app.yingjian.core.*
import java.io.IOException
import org.json.JSONObject

enum class ExportKind(val prefix: String, val suffix: String) {
    Backup("影见完整备份", "json"), Json("观影数据库", "json"), Csv("观影数据库", "csv");
    fun filename() = "${prefix}_${localDay().replace(".", "")}.$suffix"
}

class ImportPreview(
    val parsed: String, val type: String, val count: Int, val dropped: Int, val posters: Int,
    val corrections: Int, val tombstones: Int, val hasSettings: Boolean, val incomingKeys: List<String>
) {
    fun summary(syncKeys: Boolean) = buildString {
        append("有效 $count 场，跳过无效记录 $dropped 条。")
        if (posters + corrections + tombstones > 0) {
            append("\n海报匹配 $posters 条，影院校正 $corrections 条，删除标记 $tombstones 条。")
        }
        if (hasSettings) append("\n两种方式都会恢复备份中的设置。")
        if (incomingKeys.isNotEmpty()) {
            append("本机的 ${incomingKeys.joinToString(" / ")} Key 将被替换")
            append(if (syncKeys) "，并参与下次同步。" else "。")
        }
    }
}

fun parseDocument(text: String, suffix: String): ImportPreview {
    val parsed = parseImport(text, suffix)
    val root = JSONObject(parsed)
    val settings = root.optJSONObject("settings")
    val count = root.getJSONArray("records").length()
    val posters = root.getJSONObject("posters").length()
    val corrections = root.getJSONObject("cinemaCorrections").length()
    val tombstones = root.getJSONArray("tombstones").length()
    if (count + posters + corrections + tombstones == 0 && settings == null)
        throw StorageProblem("文件里没有可导入的有效数据。")
    val keys = buildList {
        if (!settings?.optString("tmdbKey").isNullOrBlank()) add("TMDB")
        if (!settings?.optString("omdbKey").isNullOrBlank()) add("OMDb")
    }
    val name = when {
        root.getBoolean("isFullBackup") -> "影见完整备份"
        suffix.equals("csv", true) || text.trimStart('\uFEFF',' ','\r','\n','\t').firstOrNull() !in listOf('[','{') -> "CSV 表格"
        else -> "JSON 记录"
    }
    return ImportPreview(parsed, name, count, root.getInt("dropped"), posters, corrections, tombstones, settings != null, keys)
}

fun ContentResolver.readDocument(uri: Uri): ImportPreview {
    val suffix = query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0)?.substringAfterLast('.', "") else null
    }.orEmpty()
    val text = openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: throw IOException()
    return parseDocument(text, suffix)
}

fun ContentResolver.writeDocument(uri: Uri, content: String) {
    val file = openOutputStream(uri, "wt") ?: throw IOException()
    file.bufferedWriter().use { it.write(content) }
}

data class ImportResult(
    val shelf: Shelf, val added: Int, val skipped: Int, val keptGateway: Boolean, val changed: Boolean
)

data class SyncResult(val shelf: Shelf, val pending: Boolean)
data class ConfigResult(val invalidate: Boolean, val accountChanged: Boolean, val keysChanged: Boolean)

