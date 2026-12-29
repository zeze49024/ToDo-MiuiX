package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import androidx.room.withTransaction
import cn.local.todo.app
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable data class BootEvent(val id: String,val occurrence: String,val version: Int,val at: Long,val mode: String)
@Serializable data class BootAction(val id: String = newId(),val occurrence: String,val action: String,val at: Long,val minutes: Int = 10)
// Synchronous writes are intentional: receivers can be killed immediately after finish().
@android.annotation.SuppressLint("ApplySharedPref")
object BootMirror {
    private fun prefs(c: Context)=c.createDeviceProtectedStorageContext().getSharedPreferences("boot_mirror",Context.MODE_PRIVATE)
    fun events(c: Context): List<BootEvent> = runCatching { Codec.decodeFromString<List<BootEvent>>(prefs(c).getString("events","[]")!!) }.getOrDefault(emptyList())
    fun save(c: Context,events: List<BootEvent>) { prefs(c).edit().putString("events",Codec.encodeToString(events)).commit() }
    fun actions(c: Context): List<BootAction> = runCatching { Codec.decodeFromString<List<BootAction>>(prefs(c).getString("actions","[]")!!) }.getOrDefault(emptyList())
    @Synchronized fun action(c: Context,action: BootAction) { prefs(c).edit().putString("actions",Codec.encodeToString(actions(c)+action)).commit() }
    fun clearActions(c: Context) { prefs(c).edit().remove("actions").commit() }
    fun ringing(c: Context): Set<String> = prefs(c).getStringSet("ringing",emptySet())!!.toSet()
    @Synchronized fun ringing(c: Context,ids: Set<String>) { prefs(c).edit().putStringSet("ringing",ids).commit() }
    fun snooze(c: Context)=prefs(c).getInt("snooze",10)
    fun snooze(c: Context,minutes: Int) { prefs(c).edit().putInt("snooze",minutes).commit() }
    fun unlocked(c: Context) = c.getSystemService(UserManager::class.java).isUserUnlocked
}
class ReminderScheduler(private val c: Context,private val repo: TodoRepository) {
    private val mutex=Mutex()
    suspend fun reschedule() = mutex.withLock {
        val now=System.currentTimeMillis()
        val pending=repo.dao.pendingAlive()
        val originals=pending.associateBy { it.id }
        val effective=pending.map { e ->
            if(e.elapsedAt!=null && e.boot==repo.bootCount()) e.copy(fireAt=now+(e.elapsedAt-SystemClock.elapsedRealtime()).coerceAtLeast(0)) else e
        }
        for(e in effective) if(e.fireAt!=originals[e.id]?.fireAt) repo.dao.put(e)
        BootMirror.save(c,effective.sortedBy { it.fireAt }.take(256).map { BootEvent(it.id,it.occurrenceId,it.version,it.fireAt,it.mode) })
        BootMirror.snooze(c,repo.settings.get().snooze)
        val errors=mutableListOf<String>()
        for(mode in ReminderMode.entries) {
            try {
                val next=effective.filter { it.mode==mode.name }.minByOrNull { it.fireAt }
                register(c,mode,next?.fireAt)
                if(next!=null) repo.dao.eventState(next.id,"REGISTERED")
            } catch(e:Exception) { errors+=e.message?:e.javaClass.simpleName }
        }
        if(errors.isEmpty()) repo.dao.clean() else repo.dao.dirty(ScheduleOperation(error=errors.distinct().joinToString("；")))
    }
    companion object {
        private fun alarmIntent(c: Context,mode: ReminderMode) = PendingIntent.getBroadcast(c,mode.ordinal,
            Intent(c,AlarmReceiver::class.java).setData(Uri.parse("todo://schedule/${mode.name}")).putExtra("mode",mode.name),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun register(c: Context,mode: ReminderMode,at: Long?) {
            val manager=c.getSystemService(AlarmManager::class.java);val pending=alarmIntent(c,mode);manager.cancel(pending)
            if(at==null) return
            val whenAt=maxOf(at,System.currentTimeMillis()+300)
            if(android.os.Build.VERSION.SDK_INT>=31 && !manager.canScheduleExactAlarms()) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenAt,pending)
                throw SecurityException(tr("准确提醒未开启，提醒可能延迟"))
            }
            if(mode==ReminderMode.ALARM) {
                val show=PendingIntent.getActivity(c,99,Intent(c,cn.local.todo.MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(whenAt,show),pending)
            } else manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,whenAt,pending)
        }
        fun scheduleMirror(c: Context) {
            for(mode in ReminderMode.entries) runCatching { register(c,mode,BootMirror.events(c).filter { it.mode==mode.name && it.at>System.currentTimeMillis() }.minOfOrNull { it.at }) }
        }
    }
}
class AlarmReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        val mode=intent.getStringExtra("mode")?:return
        val result=goAsync()
        context.app.scope.launch {
            try {
                if(!BootMirror.unlocked(context)) {
                    val due=BootMirror.events(context).filter { it.mode==mode && it.at<=System.currentTimeMillis()+1000 }
                    BootMirror.save(context,BootMirror.events(context)-due.toSet())
                    if(mode=="ALARM" && due.isNotEmpty()) {
                        BootMirror.ringing(context,BootMirror.ringing(context)+due.map { it.occurrence })
                        RingingService.start(context)
                    } else due.forEach { Notifications.show(context,it.occurrence,tr("待办提醒"),tr("请解锁查看待办"),false) }
                    ReminderScheduler.scheduleMirror(context)
                } else Dispatcher.dispatch(context,mode)
            } catch(e:Exception) { android.util.Log.e("Todo","Reminder dispatch failed",e) }
            finally { result.finish() }
        }
    }
}
object Dispatcher {
    private val mutex=Mutex()
    suspend fun dispatch(c: Context,mode: String) = mutex.withLock {
        val repo=c.app.repository;val dao=repo.dao;val now=System.currentTimeMillis()
        val due=dao.pending().filter { it.mode==mode && it.fireAt<=now+1000 }
        val strong=mutableSetOf<String>()
        val ordinary=mutableSetOf<String>()
        val delivered=mutableListOf<ReminderEvent>()
        repo.db.withTransaction {
            for(e in due) {
                val item=dao.occurrence(e.occurrenceId)
                if(item==null || item.state!="OPEN" || item.paused || item.version!=e.version) { dao.eventState(e.id,"CANCELLED");continue }
                // Recovery coalesces missed triggers; hours-old events never produce a surprise alarm.
                if(now-e.fireAt>5*60000L) { dao.eventState(e.id,"MISSED");continue }
                dao.eventState(e.id,if(mode=="ALARM") "RINGING" else "NOTIFIED")
                delivered+=e
                if(mode=="ALARM") strong+=item.id else ordinary+=item.id
            };dao.dirty()
        }
        val liveEnabled=repo.settings.get().liveUpdates
        ordinary.forEach { id -> dao.occurrence(id)?.let {
            val live=liveEnabled && LiveUpdatePolicy.atDeadline(it,delivered,now)
            val task=it.task()
            val info=if(live) LiveUpdateInfo(it.due!!,task.kind==cn.local.todo.domain.TimeKind.ALL_DAY,task.zone,
                delivered.any { event->event.occurrenceId==id && event.kind=="SNOOZE" }) else null
            if(!Notifications.show(c,id,task.title,taskTime(task),false,live=live,version=it.version,liveInfo=info))
                delivered.filter { e->e.occurrenceId==id }.forEach { e->dao.eventState(e.id,"FAILED",tr("通知未获准或发送失败")) }
            else if(live) LiveUpdates.verifyPosted(c,id)
        } }
        if(strong.isNotEmpty()) {
            BootMirror.ringing(c,BootMirror.ringing(c)+strong)
            runCatching { RingingService.start(c) }.onFailure { error ->
                due.filter { it.occurrenceId in strong }.forEach { dao.eventState(it.id,"FAILED",error.message) }
                BootMirror.ringing(c,BootMirror.ringing(c)-strong)
                strong.forEach { id -> dao.occurrence(id)?.let { Notifications.show(c,id,it.task().title,tr("强提醒服务未启动，请打开应用检查权限"),true) } }
                dao.dirty(ScheduleOperation(error=error.message))
            }
        }
        repo.reconcile()
    }
}
fun taskTime(task: TaskContent) = when(task.kind) {
    TimeKind.NONE -> tr("未安排截止时间")
    TimeKind.ALL_DAY -> tr("{0} · 全天" ,task.date)
    TimeKind.RANGE -> "${task.startDate} ${task.startTime} – ${task.date} ${task.time}"
    else -> "${task.date} ${task.time}"
}
class ActionReceiver: BroadcastReceiver() {
    override fun onReceive(c: Context,intent: Intent) {
        val id=intent.getStringExtra("id")?:return;val action=intent.getStringExtra("action")?:return;val result=goAsync()
        c.app.scope.launch { try {
            // AuthenticationRequired is not enforced by older Android releases; keep a receiver-side guard.
            if(action in listOf("COMPLETE","SNOOZE") && id !in BootMirror.ringing(c) && Notifications.locked(c)) return@launch
            if(!BootMirror.unlocked(c)) {
                if(action !in listOf("STOP","SNOOZE")) return@launch
                val minutes=BootMirror.snooze(c)
                val mode=if(id in BootMirror.ringing(c)) "ALARM" else "NOTIFICATION"
                BootMirror.action(c,BootAction(occurrence=id,action=action,at=System.currentTimeMillis(),minutes=minutes))
                BootMirror.ringing(c,BootMirror.ringing(c)-id)
                if(action=="SNOOZE") {
                    val e=BootEvent(newId(),id,0,System.currentTimeMillis()+minutes*60000L,mode);BootMirror.save(c,BootMirror.events(c)+e);ReminderScheduler.scheduleMirror(c)
                }
                Notifications.dismiss(c,id);RingingService.refresh(c)
            } else applyAction(c,id,action)
        } finally { result.finish() } }
    }
}
suspend fun applyAction(c: Context,id: String,action: String,minutes: Int?=null,untilOverride: Long?=null) {
    val repo=c.app.repository
    when(action) {
        "COMPLETE" -> repo.state(id,TaskState.COMPLETED)
        "SKIP" -> repo.state(id,TaskState.SKIPPED)
        "STOP" -> repo.stopRing(id)
        "PAUSE" -> repo.pause(id)
        "SNOOZE" -> repo.snooze(id,minutes?:repo.settings.get().snooze,untilOverride)
    }
}
class RecoveryReceiver: BroadcastReceiver() {
    override fun onReceive(c: Context,intent: Intent) {
        if(intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_LOCKED_BOOT_COMPLETED,Intent.ACTION_USER_UNLOCKED,
                Intent.ACTION_MY_PACKAGE_REPLACED,Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED,"android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")) return
        val result=goAsync()
        c.app.scope.launch { try {
            if(!BootMirror.unlocked(c)) ReminderScheduler.scheduleMirror(c)
            else {
                runCatching { c.app.settings.reconcileLogo() }.onFailure { android.util.Log.e("Todo","Launcher icon synchronization failed",it) }
                val repo=c.app.repository
                for(a in BootMirror.actions(c)) {
                    if(repo.dao.logs().none { it.id==a.id }) {
                        if(a.action=="STOP") repo.stopRing(a.occurrence)
                        if(a.action=="SNOOZE" && a.at+a.minutes*60000L>System.currentTimeMillis()) repo.snooze(a.occurrence,((a.at+a.minutes*60000L-System.currentTimeMillis())/60000L).toInt().coerceAtLeast(1))
                        repo.dao.log(ActionLog(a.id,a.occurrence,"DIRECT_BOOT:${a.action}",a.at))
                    }
                };BootMirror.clearActions(c)
                for(e in repo.dao.pending().filter { it.fireAt<=System.currentTimeMillis() }) repo.dao.eventState(e.id,"MISSED")
                // Never start media playback from BOOT_COMPLETED. Future AlarmManager deliveries start it.
                repo.reconcile()
            }
        } catch(e:Exception) { android.util.Log.e("Todo","Recovery failed",e) } finally { result.finish() } }
    }
}
