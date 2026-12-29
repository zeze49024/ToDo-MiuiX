package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import android.app.*
import android.content.*
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import android.widget.Toast
import cn.local.todo.domain.ReminderMode

data class Capabilities(val notification: Boolean,val exact: Boolean,val fullScreen: Boolean,val alarmVolume: Int,val dndPolicy: Boolean,val ignoringBattery: Boolean,val overlay: Boolean,
    val normalChannel: Boolean=true,val alarmChannel: Boolean=true) {
    val ready get()=notification && exact
    val ordinaryReady get()=ready && normalChannel
    val strongReady get()=ready && alarmChannel && fullScreen && overlay && alarmVolume>0
    fun repairTarget(mode: ReminderMode): String = when {
        !notification -> "notification"; !exact -> "exact"
        mode==ReminderMode.ALARM && !alarmChannel -> "alarm-channel"
        mode!=ReminderMode.ALARM && !normalChannel -> "normal-channel"
        mode==ReminderMode.ALARM && !fullScreen -> "full"
        mode==ReminderMode.ALARM && !overlay -> "overlay"
        else -> "volume"
    }
    fun issues(mode: ReminderMode): List<String> = buildList {
        if(!notification) add(tr("通知未开启"))
        if(!exact) add(tr("准确提醒未开启，提醒可能延迟"))
        if(mode==ReminderMode.ALARM) {
            if(!alarmChannel) add(tr("强提醒通知渠道未允许弹出"))
            if(!fullScreen) add(tr("全屏提醒权限未开启"))
            if(!overlay) add(tr("上层显示权限未开启"))
            if(alarmVolume<=0) add(tr("闹钟音量为零"))
        } else if(!normalChannel) add(tr("普通提醒通知渠道已关闭"))
    }
}
fun capabilities(c: Context): Capabilities {
    val n=c.getSystemService(NotificationManager::class.java)
    return Capabilities(NotificationManagerCompat.from(c).areNotificationsEnabled(),Build.VERSION.SDK_INT<31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
        Build.VERSION.SDK_INT<34 || n.canUseFullScreenIntent(),c.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM),
        n.isNotificationPolicyAccessGranted,c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName),Settings.canDrawOverlays(c),
        n.getNotificationChannel(Notifications.NORMAL)?.importance?.let { it!=NotificationManager.IMPORTANCE_NONE }?:true,
        n.getNotificationChannel(Notifications.ALARM)?.importance?.let { it>=NotificationManager.IMPORTANCE_HIGH }?:true)
}
fun currentVendor()=DeviceVendor.detect(Build.MANUFACTURER,Build.BRAND)
fun vendorDeviceKey()="${currentVendor().name}/${Build.MODEL}/${Build.VERSION.SDK_INT}/${Build.DISPLAY}"
fun openSettings(c: Context,kind: String): Boolean {
    val detail=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${c.packageName}"))
    val intent=when(kind) {
        "exact" -> if(Build.VERSION.SDK_INT>=31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:${c.packageName}")) else detail
        "full" -> if(Build.VERSION.SDK_INT>=34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,Uri.parse("package:${c.packageName}")) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${c.packageName}"))
        "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${c.packageName}"))
        "notification" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
        "live" -> if(Build.VERSION.SDK_INT>=36) Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
            else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
        "normal-channel","alarm-channel" -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID,if(kind=="alarm-channel") Notifications.ALARM else Notifications.NORMAL)
        "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        "volume" -> Intent(Settings.ACTION_SOUND_SETTINGS)
        "battery" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        "battery-menu" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        "system" -> Intent(Settings.ACTION_SETTINGS)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${c.packageName}"))
    }
    for(target in listOf(intent,detail,Intent(Settings.ACTION_SETTINGS))) {
        try { c.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return true }
        catch(_:ActivityNotFoundException) { } catch(_:SecurityException) { }
    }
    Toast.makeText(c,tr("未能打开系统设置，请手动进入设置搜索“待办”。"),Toast.LENGTH_LONG).show()
    return false
}
