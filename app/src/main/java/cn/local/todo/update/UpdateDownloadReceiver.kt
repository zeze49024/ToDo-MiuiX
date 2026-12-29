package cn.local.todo.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.local.todo.app

class UpdateDownloadReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
            // An exported receiver never trusts a caller-supplied URI: only the persisted ID is used.
            context.app.updates.scheduleVerification(intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1), completed = true)
        }
    }
}
