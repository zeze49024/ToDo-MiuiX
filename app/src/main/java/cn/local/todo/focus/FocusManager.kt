package cn.local.todo.focus

import cn.local.todo.i18n.tr

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import android.os.*
import android.provider.Settings
import androidx.room.withTransaction
import cn.local.todo.app
import cn.local.todo.domain.Codec
import cn.local.todo.domain.newId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class FocusManager(private val context: Context) {
    private val mutex=Mutex()
    private val app get()=context.app
    private val dao get()=app.database.dao()
    val state get()=dao.observeFocus().map {it?.let {Codec.decodeFromString<FocusState>(it.payload)}?:FocusState()}.distinctUntilChanged()
    fun now()=FocusNow(System.currentTimeMillis(),SystemClock.elapsedRealtime(),Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,0))
    suspend fun current()=dao.focus()?.let {Codec.decodeFromString<FocusState>(it.payload)}?:FocusState()
    suspend fun start(taskId: String?=null,preferences: FocusPreferences?=null,title: String="") = update {old,time ->
        require(old.status==FocusStatus.IDLE) {if(old.active()) tr("已有一组正在计时，请先返回当前计时") else tr("请先查看并完成上一组的结果")}
        val task=taskId?.let {dao.occurrence(it)?.takeIf {row->row.state=="OPEN"} ?: error(tr("关联待办已完成或删除，请重新选择"))}
        val prefs=preferences?:app.settings.get().focus
        val series=task?.let {dao.definition(it.definitionId)?.focusSeriesId?:it.definitionId}
        val state=FocusEngine.begin(old,prefs,time,newId(),task?.id,task?.task()?.title.orEmpty(),title).copy(seriesId=series)
        app.settings.update {it.copy(focus=prefs)}
        FocusTransition(state)
    }
    suspend fun pause(token: String?=null)=update {old,time ->
        if(old.status==FocusStatus.RUNNING && (token==null || old.token==token)) FocusTransition(FocusEngine.pause(old,time)) else FocusTransition(old)
    }
    suspend fun resume(token: String?=null)=update {old,time ->
        if(old.status==FocusStatus.PAUSED && (token==null || old.token==token)) FocusTransition(FocusEngine.resume(old,time)) else FocusTransition(old)
    }
    suspend fun stop()=update(advanceFirst=false) {old,time ->FocusEngine.advance(old,time,interrupt=true)}
    suspend fun acknowledge()=update {old,_ ->FocusTransition(if(old.status==FocusStatus.FINISHED) FocusState() else old)}
    suspend fun changeRounds(total: Int,confirmed: Boolean=false)=update {old,time ->
        val result=FocusEngine.changeRounds(old,total,time,confirmed)
        app.settings.update {it.copy(focus=it.focus.copy(rounds=total))}
        result
    }
    suspend fun hide(token: String)=update {old,_ ->FocusTransition(if(old.token==token) old.copy(hiddenNotification=true) else old)}
    suspend fun reconcile()=update {old,time ->
        // Re-anchor after reboot or a wall-clock change without moving an active
        // timer's monotonic deadline. Advance only one missed phase.
        if(old.status==FocusStatus.RUNNING) {
            val left=old.remaining(time)
            FocusTransition(old.copy(remaining=left,anchorWall=time.wall,anchorElapsed=time.elapsed,boot=time.boot,
                spans=old.activeSpans(time).filter {it.duration>0}))
        } else FocusTransition(old)
    }
    // Locale refresh shares the timer's transition lock: a concurrent phase
    // change must not be overwritten by an older notification snapshot.
    suspend fun refreshNotification()=mutex.withLock {
        FocusNotifications.refresh(context,current(),now(),app.settings.get().liveUpdates)
    }
    private suspend fun update(advanceFirst: Boolean=true,transform: suspend (FocusState,FocusNow)->FocusTransition)=mutex.withLock {
      // A page may disappear immediately after a tap. Once accepted, persist the
      // transition and register its alarm together even if that UI scope exits.
      withContext(NonCancellable+Dispatchers.IO) {
        val time=now()
        val result=app.database.withTransaction {
            val old=current()
            val advanced=if(advanceFirst) FocusEngine.advance(old,time) else FocusTransition(old)
            advanced.record?.let {persistRecord(it)}
            val result=transform(advanced.state,time)
            result.record?.let {persistRecord(it)}
            dao.put(FocusTimerRow(payload=Codec.encodeToString(result.state)))
            result.state
        }
        schedule(result,time)
        FocusNotifications.refresh(context,result,time,app.settings.get().liveUpdates)
        if((result.noticeToken.isNotBlank() && result.noticeToken!=result.noticePosted) || (result.status==FocusStatus.FINISHED && !result.notified)) app.database.withTransaction {
            val latest=current()
            if(latest.token==result.token) dao.put(FocusTimerRow(payload=Codec.encodeToString(latest.copy(
                notified=latest.status==FocusStatus.FINISHED,noticePosted=result.noticeToken))))
        }
      }
    }
    private suspend fun persistRecord(record: FocusRecord) {
        val series=record.seriesId?:record.taskId?.let {dao.occurrence(it)}?.let {dao.definition(it.definitionId)?.focusSeriesId?:it.definitionId}
        dao.put(FocusRecordRow.from(record.copy(seriesId=series)))
    }
    private fun alarmIntent()=PendingIntent.getBroadcast(context,71020,Intent(context,FocusReceiver::class.java).setAction(ALARM),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun schedule(state: FocusState,time: FocusNow) {
        val manager=context.getSystemService(AlarmManager::class.java)
        val intent=alarmIntent();manager.cancel(intent)
        if(state.status!=FocusStatus.RUNNING) return
        val deadline=time.elapsed+state.remaining(time)
        try {
            if(Build.VERSION.SDK_INT<31 || manager.canScheduleExactAlarms()) manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,deadline,intent)
            else manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,deadline,intent)
        } catch(_: SecurityException) {manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,deadline,intent)}
    }
    companion object {const val ALARM="cn.local.todo.FOCUS_ALARM"}
}

class FocusReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        if(!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        val pending=goAsync()
        context.app.scope.launch {
            try {
                val manager=context.app.focus;val token=intent.getStringExtra("token")?:""
                when(intent.action) {"FOCUS_PAUSE"->manager.pause(token);"FOCUS_RESUME"->manager.resume(token);"FOCUS_HIDE"->manager.hide(token);else->manager.reconcile()}
            } catch(e: Exception) {android.util.Log.e("Todo","Focus action failed",e)}
            finally {pending.finish()}
        }
    }
}
