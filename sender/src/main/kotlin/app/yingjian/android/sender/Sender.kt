package app.yingjian.android.sender

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.core.content.FileProvider
import java.io.File

/** 用合成票走一次系统 ACTION_SEND，不读取设备相册。 */
class Sender : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val directory = File(cacheDir, "ticket").apply { mkdirs() }
        val file = File(directory, "example.png")
        assets.open("ticket.png").use { source ->
            file.outputStream().use { source.copyTo(it) }
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.ticket", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            clipData = ClipData.newUri(contentResolver, "样例", uri)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "分享测试样票"))
        finish()
    }
}
