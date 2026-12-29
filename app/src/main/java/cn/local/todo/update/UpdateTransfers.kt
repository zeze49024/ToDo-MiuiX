package cn.local.todo.update

import cn.local.todo.i18n.tr

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.InputStream

data class TransferProgress(val status: Int, val bytes: Long = 0, val reason: Int = 0)

/** Thin system adapter lets failover/cancel/restart be verified without external network traffic. */
interface UpdateTransfers {
    val requiresBackgroundVerification: Boolean get() = true
    fun enqueue(url: String, release: UpdateRelease): Long
    fun remove(id: Long)
    fun progress(id: Long): TransferProgress?
    fun open(id: Long): InputStream
}

class AndroidUpdateTransfers(private val context: Context): UpdateTransfers {
    private val manager = context.getSystemService(DownloadManager::class.java)
    override fun enqueue(url: String, release: UpdateRelease): Long = manager.enqueue(DownloadManager.Request(Uri.parse(url))
        .setTitle(tr("待办 {0}" ,release.versionName)).setDescription(tr("正在下载更新，完成后将校验安装包"))
        .setMimeType("application/vnd.android.package-archive")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        .setAllowedOverMetered(true).setAllowedOverRoaming(true)
        .setDestinationInExternalFilesDir(context, "updates", "${release.versionCode}.apk"))
    override fun remove(id: Long) { manager.remove(id) }
    override fun progress(id: Long): TransferProgress? = manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
        if(!cursor.moveToFirst()) null else TransferProgress(
            cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
            cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
            cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
    }
    override fun open(id: Long): InputStream = ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id))
}
