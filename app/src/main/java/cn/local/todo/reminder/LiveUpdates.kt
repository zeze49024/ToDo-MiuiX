package cn.local.todo.reminder

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.*
import cn.local.todo.app
import cn.local.todo.domain.newId
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/** Only standard Android notification promotion; no vendor SDK, media session or overlay. */
object LiveUpdates {
    const val TOKEN = "todo.live.token"
    const val KEY = "todo.live.key"
    const val EXPIRES = "todo.live.expires"
    const val ELAPSED = "todo.live.elapsed"
    const val BOOT = "todo.live.boot"
    const val VERSION = "todo.live.version"
    const val END = "cn.local.todo.LIVE_UPDATE_END"

    fun permitted(c: Context): Boolean = Build.VERSION.SDK_INT >= 36 && runCatching {
        c.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()
    }.getOrDefault(false)

    fun ready(c: Context): Boolean = permitted(c) && runCatching {
        c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }.getOrDefault(false)

    private fun boot(c: Context)=android.provider.Settings.Global.getInt(c.contentResolver,android.provider.Settings.Global.BOOT_COUNT,0)
    fun extras(c: Context,key: String, version: Int, now: Long) = Bundle().apply {
        putString(KEY, key); putString(TOKEN, newId()); putInt(VERSION, version)
        putLong(EXPIRES, now + LiveUpdatePolicy.DURATION)
        putLong(ELAPSED,SystemClock.elapsedRealtime()+LiveUpdatePolicy.DURATION);putInt(BOOT,boot(c))
    }
    fun remaining(c: Context,n: Notification): Long = if(n.extras.getInt(BOOT,-1)==boot(c))
        n.extras.getLong(ELAPSED)-SystemClock.elapsedRealtime() else 0

    private fun expiryIntent(c: Context, key: String, token: String): PendingIntent = PendingIntent.getBroadcast(c, 0,
        Intent(c, LiveUpdateReceiver::class.java).setAction(END).setData(Uri.parse("todo://live/$key/$token"))
            .putExtra(KEY, key).putExtra(TOKEN, token), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun scheduleEnd(c: Context, n: Notification) {
        val key = n.extras.getString(KEY) ?: return
        val token = n.extras.getString(TOKEN) ?: return
        // End just before the system timeout, then keep the SAME notification as an ordinary reminder.
        val remaining = (remaining(c,n) - 250).coerceAtLeast(1)
        c.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + remaining, expiryIntent(c, key, token))
        WorkManager.getInstance(c).enqueueUniqueWork("live-end-$key", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<LiveUpdateEndWorker>().setInitialDelay(remaining, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY to key, TOKEN to token)).build())
    }

    fun cancelEnd(c: Context, n: Notification) {
        val key = n.extras.getString(KEY) ?: return
        val token = n.extras.getString(TOKEN) ?: return
        c.getSystemService(AlarmManager::class.java).cancel(expiryIntent(c, key, token))
        if (BootMirror.unlocked(c)) WorkManager.getInstance(c).cancelUniqueWork("live-end-$key")
    }

    @Synchronized fun end(c: Context, key: String, token: String? = null) {
        val manager = c.getSystemService(NotificationManager::class.java)
        val active = manager.activeNotifications.firstOrNull { it.id == Notifications.id(key) } ?: return
        val n = active.notification
        if (n.extras.getString(KEY) != key || token != null && n.extras.getString(TOKEN) != token) return
        val ordinary = NotificationCompat.Builder(c, n).setRequestPromotedOngoing(false).setShortCriticalText(null)
            .setOngoing(false).setAutoCancel(true).setTimeoutAfter(0).setOnlyAlertOnce(true).build()
        ordinary.extras.remove(TOKEN); ordinary.extras.remove(KEY); ordinary.extras.remove(EXPIRES); ordinary.extras.remove(VERSION)
        ordinary.extras.remove(ELAPSED);ordinary.extras.remove(BOOT)
        // Copy constructors may retain the framework's already-promoted flag.
        if (Build.VERSION.SDK_INT >= 36) ordinary.flags = ordinary.flags and Notification.FLAG_PROMOTED_ONGOING.inv()
        manager.notify(active.id, ordinary)
        cancelEnd(c, n)
    }

    suspend fun verifyPosted(c: Context, key: String) {
        if (Build.VERSION.SDK_INT < 36) return
        delay(250) // notify() enqueues work in system_server; inspect the accepted notification after processing.
        synchronized(this) {
            val n = c.getSystemService(NotificationManager::class.java).activeNotifications
                .firstOrNull { it.id == Notifications.id(key) }?.notification ?: return
            if (n.extras.containsKey(TOKEN) && n.flags and Notification.FLAG_PROMOTED_ONGOING == 0)
                end(c, key, n.extras.getString(TOKEN))
        }
    }

    suspend fun reconcile(c: Context) {
        if (!BootMirror.unlocked(c)) return
        val repo = c.app.repository
        val enabled = repo.settings.get().liveUpdates
        for (active in c.getSystemService(NotificationManager::class.java).activeNotifications) {
            val n = active.notification
            val key = n.extras.getString(KEY) ?: continue
            val item = repo.dao.occurrence(key)
            if (item == null || !LiveUpdatePolicy.eligible(item) || item.version != n.extras.getInt(VERSION)) {
                Notifications.dismiss(c, key)
            } else if (!enabled || !ready(c) || remaining(c,n)<=0) {
                end(c, key)
            }
        }
    }
}

class LiveUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != LiveUpdates.END) return
        val key = intent.getStringExtra(LiveUpdates.KEY) ?: return
        val token = intent.getStringExtra(LiveUpdates.TOKEN) ?: return
        runCatching { LiveUpdates.end(c, key, token) }.onFailure { android.util.Log.e("Todo", "Live update expiry failed", it) }
    }
}

class LiveUpdateEndWorker(c: Context, params: WorkerParameters) : CoroutineWorker(c, params) {
    override suspend fun doWork(): Result { return try {
        val key = inputData.getString(LiveUpdates.KEY) ?: return Result.success()
        val token = inputData.getString(LiveUpdates.TOKEN) ?: return Result.success()
        LiveUpdates.end(applicationContext, key, token); Result.success()
    } catch (_: Exception) { Result.retry() } }
}
