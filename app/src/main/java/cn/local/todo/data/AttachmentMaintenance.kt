package cn.local.todo.data

import android.content.Context
import android.os.UserManager
import androidx.work.*
import cn.local.todo.app
import java.util.concurrent.TimeUnit

object AttachmentMaintenance {
    fun schedule(context: Context,next: Long?) {
        val work=WorkManager.getInstance(context)
        work.enqueueUniquePeriodicWork("attachment-maintenance",ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<AttachmentWorker>(1,TimeUnit.HOURS).build())
        if(next==null) work.cancelUniqueWork("attachment-expiry") else work.enqueueUniqueWork("attachment-expiry",ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AttachmentWorker>().setInitialDelay((next-System.currentTimeMillis()).coerceAtLeast(0),TimeUnit.MILLISECONDS).build())
    }
}
class AttachmentWorker(context: Context,params: WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result {
        if(!applicationContext.getSystemService(UserManager::class.java).isUserUnlocked) return Result.retry()
        return try { AttachmentCenter(applicationContext.app.repository).erase(expiredOnly=true);Result.success() } catch(e: Exception) { Result.retry() }
    }
}
