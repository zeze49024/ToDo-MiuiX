package cn.local.todo.focus

import cn.local.todo.i18n.tr

import android.app.*
import android.content.*
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.graphics.Typeface
import androidx.core.app.NotificationCompat
import cn.local.todo.MainActivity
import cn.local.todo.R
import cn.local.todo.reminder.LiveUpdates

object FocusNotifications {
    const val RUNNING="focus-running"
    const val ENDED="focus-ended"
    const val TAG="focus.timer"
    fun channels(context: Context) {
        val manager=context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(RUNNING,tr("专注计时"),NotificationManager.IMPORTANCE_LOW).apply {description=tr("显示专注或休息阶段与剩余时间")})
        manager.createNotificationChannel(NotificationChannel(ENDED,tr("番茄钟结束提醒"),NotificationManager.IMPORTANCE_HIGH).apply {
            description=tr("专注或休息结束时提醒");enableVibration(true)
        })
    }
    fun blockedChannels(context: Context): List<String> {
        val manager=context.getSystemService(NotificationManager::class.java)
        return listOf(RUNNING,ENDED).filter {manager.getNotificationChannel(it)?.importance==NotificationManager.IMPORTANCE_NONE}
    }
    fun open(context: Context)=PendingIntent.getActivity(context,71021,Intent(context,FocusActivity::class.java)
        .putExtra("widgetRoute","FOCUS").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun action(context: Context,state: FocusState,name: String)=PendingIntent.getBroadcast(context,0,
        Intent(context,FocusReceiver::class.java).setAction(name).setData(android.net.Uri.parse("todo-focus://${state.token}/$name")).putExtra("token",state.token),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun notification(context: Context,state: FocusState,time: FocusNow,live: Boolean): Notification {
        val running=state.status==FocusStatus.RUNNING
        val title=SpannableString(if(running) when(state.phase) {
            FocusPhase.WORK->tr("专注中");FocusPhase.SHORT->tr("短休息中");FocusPhase.LONG->tr("长休息中")
        } else tr("{0} · 已暂停",state.phase.title())).apply {
            setSpan(StyleSpan(Typeface.BOLD),0,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val remaining=state.remaining(time)
        val detail=if(state.plan==null) tr("{0}\n本阶段结束后查看结果" ,state.title())
            else "${state.title()}\n${if(state.phase==FocusPhase.WORK) tr("第 {0} / {1} 轮专注" ,state.done+1,state.total) else tr("已完成 {0} / {1} 轮专注" ,state.done,state.total)}"
        // Compact status chip shows the current phase instead of the countdown.
        // The standard notification keeps its live chronometer; no custom RemoteViews.
        val critical=if(running) title.toString() else null
        val public=NotificationCompat.Builder(context,RUNNING).setSmallIcon(R.drawable.ic_focus_timer).setContentTitle(title)
            .setShortCriticalText(critical).setContentText(if(running) tr("剩余时间") else tr("剩余 {0}" ,format(remaining))).setWhen(time.wall+remaining).setUsesChronometer(running).setChronometerCountDown(true).setShowWhen(running).build()
        val builder=NotificationCompat.Builder(context,RUNNING).setSmallIcon(R.drawable.ic_focus_timer).setContentTitle(title)
            .setShortCriticalText(critical).setContentText(if(running) tr("剩余时间") else tr("剩余 {0}" ,format(remaining)))
            .setStyle(NotificationCompat.BigTextStyle().setBigContentTitle(title).bigText(if(running) detail else tr("{0}\n剩余 {1}" ,detail,format(remaining))))
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH).setOngoing(true).setOnlyAlertOnce(true).setAutoCancel(false)
            .setContentIntent(open(context)).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setWhen(time.wall+remaining).setUsesChronometer(running).setChronometerCountDown(true).setShowWhen(running)
            .setDeleteIntent(action(context,state,"FOCUS_HIDE"))
            .addAction(0,if(running) tr("暂停") else tr("继续"),action(context,state,if(running) "FOCUS_PAUSE" else "FOCUS_RESUME"))
        if(running && live && Build.VERSION.SDK_INT>=36 && LiveUpdates.ready(context)) builder.setRequestPromotedOngoing(true)
        return builder.build()
    }
    fun refresh(context: Context,state: FocusState,time: FocusNow,live: Boolean) {
        channels(context)
        val manager=context.getSystemService(NotificationManager::class.java)
        if(state.status==FocusStatus.IDLE) {manager.cancel(TAG,1);manager.cancel(TAG,2);return}
        if(state.active()) {
            if(state.noticeToken.isBlank()) manager.cancel(TAG,2)
            if(state.hiddenNotification) manager.cancel(TAG,1)
            else runCatching {manager.notify(TAG,1,notification(context,state,time,live))}.recoverCatching {
                manager.notify(TAG,1,notification(context,state,time,false))
            }.onFailure {android.util.Log.w("Todo","Focus notification unavailable",it)}
        } else manager.cancel(TAG,1)
        val pending=state.noticeToken.isNotBlank() && state.noticeToken!=state.noticePosted
        val legacy=state.status==FocusStatus.FINISHED && state.noticeToken.isBlank() && !state.notified
        if(!pending && !legacy) return
        val title=state.noticeText.ifBlank {tr("{0}已结束" ,state.phase.title())}
        val duration=if(state.focused<60000) tr("{0} 秒" ,state.focused/1000) else tr("{0} 分钟" ,state.focused/60000)
        val content=if(state.status==FocusStatus.FINISHED) tr("{0} · 完成 {1} 轮 · {2} 专注" ,state.title(),state.done,duration)
            else tr("{0} · {1}正在计时" ,state.title(),state.phase.title())
        val notice=state.noticeToken.ifBlank {state.token}
        // A new phase should sound once. Replaying the same durable event after
        // process recovery updates the existing notification without alerting again.
        val previous=manager.activeNotifications.firstOrNull {it.tag==TAG && it.id==2}
        if(previous!=null && previous.notification.extras.getString("focus.notice")!=notice) manager.cancel(TAG,2)
        val public=NotificationCompat.Builder(context,ENDED).setSmallIcon(R.drawable.ic_focus_timer)
            .setContentTitle(title).setContentText(tr("点击查看番茄钟")).build()
        val result=NotificationCompat.Builder(context,ENDED).setSmallIcon(R.drawable.ic_focus_timer)
            .setContentTitle(title).setContentText(content).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(open(context))
            .addExtras(android.os.Bundle().apply {putString("focus.notice",notice)}).build()
        runCatching {manager.notify(TAG,2,result)}.onFailure {android.util.Log.w("Todo","Focus completion notification unavailable",it)}
    }

    fun format(millis: Long): String {
        val seconds=((millis.coerceAtLeast(0)+999)/1000)
        return "%02d:%02d".format(seconds/60,seconds%60)
    }
}
