package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import cn.local.todo.MainActivity
import cn.local.todo.R

object Notifications {
    private const val PRIVATE_TITLE="todo.private.title"
    private const val PRIVATE_TEXT="todo.private.text"
    private const val PRIVATE_LIVE="todo.private.live"
    private const val PRIVATE_KEY="todo.private.key"
    private const val INFO_DUE="todo.live.info.due"
    private const val INFO_DAY="todo.live.info.day"
    private const val INFO_ZONE="todo.live.info.zone"
    private const val INFO_SNOOZED="todo.live.info.snoozed"
    // Keep the standard template eligible for promotion; let System UI draw the icon container.
    private fun styledTitle(title: String,live: Boolean): CharSequence = if(live) SpannableString(title).apply {
        setSpan(StyleSpan(Typeface.BOLD),0,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    } else title
    private fun info(n: Notification): LiveUpdateInfo? = n.extras.getString(INFO_ZONE)?.let {
        LiveUpdateInfo(n.extras.getLong(INFO_DUE),n.extras.getBoolean(INFO_DAY),it,n.extras.getBoolean(INFO_SNOOZED))
    }
    fun locked(c: Context)=!BootMirror.unlocked(c) || c.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    const val NORMAL="todo_reminders_v1"
    const val ALARM="todo_alarms_v1"
    const val SERVICE_ID=42
    fun id(key: String)=1000+(key.hashCode() and 0x3fffffff)
    fun channels(c: Context) {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(NORMAL,tr("待办提醒"),NotificationManager.IMPORTANCE_HIGH).apply { description=tr("普通待办提醒") })
        manager.createNotificationChannel(NotificationChannel(ALARM,tr("闹钟式提醒"),NotificationManager.IMPORTANCE_HIGH).apply {
            description=tr("由应用播放闹钟铃声；权限允许时自动显示全屏提醒");setSound(null,null);enableVibration(false)
        })
    }
    fun action(c: Context,key: String,action: String): PendingIntent = PendingIntent.getBroadcast(c,0,
        Intent(c,ActionReceiver::class.java).setData(Uri.parse("todo://action/$key/$action")).putExtra("id",key).putExtra("action",action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun open(c: Context,key: String): PendingIntent = PendingIntent.getActivity(c,0,
        Intent(c,MainActivity::class.java).setData(Uri.parse("todo://task/$key")).putExtra("id",key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun alarm(c: Context): PendingIntent {
        val options=ActivityOptions.makeBasic()
        // API 35+ requires an explicit creator opt-in. This intent is private,
        // immutable, and only targets our alarm screen through the system UI.
        if(Build.VERSION.SDK_INT>=35) options.setPendingIntentCreatorBackgroundActivityStartMode(
            if(Build.VERSION.SDK_INT>=36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        return PendingIntent.getActivity(c,0,AlarmPresentation.intent(c),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,options.toBundle())
    }
    fun build(c: Context,key: String,title: String,text: String,strong: Boolean,ongoing: Boolean=false,present: Boolean=true,
        live: Boolean=false,version: Int=0,liveInfo: LiveUpdateInfo?=null): Notification {
        val unlocked=BootMirror.unlocked(c)
        val promote=live && !strong && unlocked && LiveUpdates.ready(c)
        val liveContent=live && !strong
        val icon=if(liveContent) R.drawable.ic_live_notebook else R.drawable.ic_notification
        val fullTitle=if(liveContent) LiveUpdatePresentation.title(title) else title
        val fullText=if(liveContent && liveInfo!=null) LiveUpdatePresentation.summary(liveInfo) else text
        val publicVersion=NotificationCompat.Builder(c,if(strong) ALARM else NORMAL).setSmallIcon(icon)
            .setContentTitle(styledTitle(tr("有待办到期"),liveContent)).setContentText(tr("解锁后查看待办内容")).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShortCriticalText(tr("待办到期")).build()
        val hidden=!strong && locked(c)
        val displayTitle=styledTitle(if(hidden) tr("有待办到期") else fullTitle,liveContent)
        val displayText=if(hidden) tr("解锁后查看待办内容") else fullText
        val builder=NotificationCompat.Builder(c,if(strong) ALARM else NORMAL).setSmallIcon(icon)
            .setContentTitle(displayTitle).setContentText(displayText).setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(displayTitle).bigText(displayText))
            .setCategory(if(strong) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_MAX).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(ongoing || promote).setAutoCancel(!strong && !promote).setOnlyAlertOnce(strong && !present).setContentIntent(if(strong) alarm(c) else open(c,key))
            .setPublicVersion(publicVersion)
        if(liveContent) builder.setColor(0xFF3478F6.toInt()).setColorized(false).setShowWhen(false)
        if(!strong) builder.addExtras(android.os.Bundle().apply {
            putString(PRIVATE_TITLE,fullTitle);putString(PRIVATE_TEXT,fullText);putString(PRIVATE_KEY,key)
            putBoolean(PRIVATE_LIVE,liveContent)
            if(liveContent && liveInfo!=null) {
                putLong(INFO_DUE,liveInfo.due);putBoolean(INFO_DAY,liveInfo.allDay);putString(INFO_ZONE,liveInfo.zone);putBoolean(INFO_SNOOZED,liveInfo.snoozed)
            }
        })
        if(promote) builder.setRequestPromotedOngoing(true).setShortCriticalText(if(hidden) tr("待办到期") else LiveUpdatePolicy.compactTitle(fullTitle))
            .setTimeoutAfter(LiveUpdatePolicy.DURATION).addExtras(LiveUpdates.extras(c,key,version,System.currentTimeMillis()))
        if(unlocked) builder.addAction(NotificationCompat.Action.Builder(0,tr("完成"),action(c,key,"COMPLETE")).setAuthenticationRequired(true).build())
        builder.addAction(NotificationCompat.Action.Builder(0,if(liveContent) tr("延后") else tr("稍后提醒"),action(c,key,"SNOOZE"))
            .setAuthenticationRequired(!strong).build())
        builder.addAction(0,if(strong) tr("停止响铃") else tr("关闭提醒"),action(c,key,"STOP"))
        val manager=c.getSystemService(NotificationManager::class.java)
        if(strong && present && (Build.VERSION.SDK_INT<34 || manager.canUseFullScreenIntent())) builder.setFullScreenIntent(alarm(c),true)
        return builder.build()
    }
    fun show(c: Context,key: String,title: String,text: String,strong: Boolean,live: Boolean=false,version: Int=0,liveInfo: LiveUpdateInfo?=null): Boolean = synchronized(LiveUpdates) {
        val manager=c.getSystemService(NotificationManager::class.java)
        if(!manager.areNotificationsEnabled() || manager.getNotificationChannel(if(strong) ALARM else NORMAL)?.importance==NotificationManager.IMPORTANCE_NONE) return@synchronized false
        runCatching {
            manager.activeNotifications.firstOrNull { it.id==id(key) }?.notification?.let { LiveUpdates.cancelEnd(c,it) }
            var notification=build(c,key,title,text,strong,live=live,version=version,liveInfo=liveInfo)
            if(notification.extras.containsKey(LiveUpdates.TOKEN)) {
                try { LiveUpdates.scheduleEnd(c,notification) }
                catch(e:Exception) {
                    LiveUpdates.cancelEnd(c,notification)
                    notification=NotificationCompat.Builder(c,notification).setRequestPromotedOngoing(false).setShortCriticalText(null)
                        .setOngoing(false).setAutoCancel(true).setTimeoutAfter(0).build().also {
                            listOf(LiveUpdates.KEY,LiveUpdates.TOKEN,LiveUpdates.VERSION,LiveUpdates.EXPIRES,LiveUpdates.ELAPSED,LiveUpdates.BOOT).forEach(it.extras::remove)
                        }
                    if(Build.VERSION.SDK_INT>=36) notification.flags=notification.flags and Notification.FLAG_PROMOTED_ONGOING.inv()
                    android.util.Log.w("Todo","Live update unavailable; using ordinary notification",e)
                }
            }
            manager.notify(id(key),notification)
        }.isSuccess
    }
    fun dismiss(c: Context,key: String) = synchronized(LiveUpdates) {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.firstOrNull { it.id==id(key) }?.notification?.let { LiveUpdates.cancelEnd(c,it) }
        manager.cancel(id(key));BootMirror.ringing(c,BootMirror.ringing(c)-key)
    }
    fun refreshPrivacy(c: Context) = synchronized(LiveUpdates) {
        val manager=c.getSystemService(NotificationManager::class.java)
        val hidden=locked(c)
        for(active in manager.activeNotifications) {
            val n=active.notification
            val title=n.extras.getString(PRIVATE_TITLE)?:continue
            val storedText=n.extras.getString(PRIVATE_TEXT)?:continue
            val text=info(n)?.let { LiveUpdatePresentation.summary(it) } ?: storedText
            val liveContent=n.extras.getBoolean(PRIVATE_LIVE) || info(n)!=null
            val displayTitle=styledTitle(if(hidden) tr("有待办到期") else title,liveContent)
            val builder=NotificationCompat.Builder(c,n).setOnlyAlertOnce(true)
                .setContentTitle(displayTitle)
                .setContentText(if(hidden) tr("解锁后查看待办内容") else text)
                .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(displayTitle).bigText(if(hidden) tr("解锁后查看待办内容") else text))
            builder.setPublicVersion(NotificationCompat.Builder(c,n.channelId).setSmallIcon(if(liveContent) R.drawable.ic_live_notebook else R.drawable.ic_notification)
                .setContentTitle(tr("有待办到期")).setContentText(tr("解锁后查看待办内容")).setShortCriticalText(tr("待办到期")).build())
            // Reuse the exact PendingIntents and authentication requirements. Only
            // authored action labels change; reminder deadlines and alerts do not.
            val count=NotificationCompat.getActionCount(n)
            builder.clearActions()
            repeat(count) {index ->
                val old=NotificationCompat.getAction(n,index)?:return@repeat
                val label=when(index) {count-1->tr("关闭提醒");count-2->if(liveContent) tr("延后") else tr("稍后提醒");else->tr("完成")}
                builder.addAction(NotificationCompat.Action.Builder(old.icon,label,old.actionIntent).addExtras(old.extras)
                    .setAuthenticationRequired(old.isAuthenticationRequired).build())
            }
            // Migrate retained notifications from earlier versions as well as new ones.
            if(liveContent) builder.setSmallIcon(R.drawable.ic_live_notebook).setLargeIcon(null as android.graphics.Bitmap?)
            if(n.extras.containsKey(LiveUpdates.TOKEN)) {
                val remaining=LiveUpdates.remaining(c,n)
                if(remaining<=0) { LiveUpdates.end(c,n.extras.getString(LiveUpdates.KEY)!!);continue }
                builder.setTimeoutAfter(remaining).setShortCriticalText(if(hidden) tr("待办到期") else LiveUpdatePolicy.compactTitle(title))
            }
            manager.notify(active.id,builder.build())
        }
    }
    suspend fun refreshLanguage(c: Context) {
        val manager=c.getSystemService(NotificationManager::class.java)
        if(BootMirror.unlocked(c)) for(active in manager.activeNotifications) {
            val n=active.notification
            val key=n.extras.getString(PRIVATE_KEY)?:continue
            if(info(n)!=null) continue
            val row=c.applicationContext.let {it as cn.local.todo.TodoApplication}.database.dao().occurrence(key)?:continue
            synchronized(LiveUpdates) {
                // Reading Room suspends. Completion or dismissal may have removed
                // the notification meanwhile; changing language must not revive it.
                val current=manager.activeNotifications.firstOrNull {it.id==active.id && it.tag==active.tag}
                    ?.notification?.takeIf {it.extras.getString(PRIVATE_KEY)==key && info(it)==null}
                    ?:return@synchronized
                val builder=NotificationCompat.Builder(c,current).setOnlyAlertOnce(true)
                builder.addExtras(android.os.Bundle().apply {putString(PRIVATE_TEXT,taskTime(row.task()))})
                manager.notify(active.id,builder.build())
            }
        }
        refreshPrivacy(c)
    }
    fun installPrivacy(c: Context) {
        val receiver=object: BroadcastReceiver() {
            override fun onReceive(context: Context,intent: Intent) {
                runCatching { refreshPrivacy(context) }.onFailure { android.util.Log.e("Todo","Notification privacy refresh failed",it) }
            }
        }
        val filter=IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_USER_PRESENT) }
        androidx.core.content.ContextCompat.registerReceiver(c,receiver,filter,androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshPrivacy(c)
    }
}
