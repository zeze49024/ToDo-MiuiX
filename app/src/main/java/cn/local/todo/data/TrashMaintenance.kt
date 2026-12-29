package cn.local.todo.data

import android.content.Context
import android.os.UserManager
import androidx.work.*
import cn.local.todo.app
import java.util.concurrent.TimeUnit

object TrashMaintenance {
    @Synchronized
    fun schedule(context: Context,next: Long?) {
        val work=WorkManager.getInstance(context)
        work.enqueueUniquePeriodicWork("trash-maintenance",ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<TrashWorker>(1,TimeUnit.HOURS).build())
        val prefs=context.getSharedPreferences("trash-maintenance",Context.MODE_PRIVATE)
        val previous=prefs.getLong("next",-1)
        if(previous==(next?:-1L)) return
        check(prefs.edit().putLong("next",next?:-1L).commit())
        if(next!=null) work.enqueueUniqueWork("trash-expiry",ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<TrashWorker>().setInitialDelay((next-System.currentTimeMillis()).coerceAtLeast(0),TimeUnit.MILLISECONDS).build())
        else work.cancelUniqueWork("trash-expiry")
    }
}
class TrashWorker(context: Context,parameters: WorkerParameters): CoroutineWorker(context,parameters) {
    override suspend fun doWork(): Result {
        if(!applicationContext.getSystemService(UserManager::class.java).isUserUnlocked) return Result.retry()
        return try {
            val repo=applicationContext.app.repository
            repo.purgeExpiredTrash()
            val next=repo.dao.trash().minOfOrNull { it.expiresAt }
            TrashMaintenance.schedule(applicationContext,next)
            Result.success()
        } catch(e: Exception) { android.util.Log.e("TodoTrash","Cleanup will retry",e);Result.retry() }
    }
}
