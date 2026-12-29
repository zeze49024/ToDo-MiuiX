package cn.local.todo.focus

import cn.local.todo.i18n.tr

import kotlinx.serialization.Serializable
import java.time.*

@Serializable data class FocusPreferences(val work: Int=25,val short: Int=5,val long: Int=15,val every: Int=4,val rounds: Int=4) {
    // Retain legacy duration/round limits for persisted timers and backups.
    // New preparation controls use FocusConfiguration's discrete ranges.
    fun validate() {require(work in 1..180 && short in 1..60 && long in 1..120 && every in 1..20 && rounds in 1..99)}
    fun minutes(phase: FocusPhase)=when(phase) {FocusPhase.WORK->work;FocusPhase.SHORT->short;FocusPhase.LONG->long}
}
@Serializable enum class FocusPhase { WORK,SHORT,LONG;
    fun title()=when(this) {WORK->tr("专注");SHORT->tr("短休息");LONG->tr("长休息")}
}
@Serializable enum class FocusStatus { IDLE,RUNNING,PAUSED,FINISHED }
data class FocusNow(val wall: Long,val elapsed: Long,val boot: Int)
@Serializable data class FocusSpan(val at: Long,val duration: Long)
@Serializable data class FocusState(val token: String="",val phase: FocusPhase=FocusPhase.WORK,val status: FocusStatus=FocusStatus.IDLE,
    val goal: Long=0,val remaining: Long=0,val anchorWall: Long=0,val anchorElapsed: Long=0,val boot: Int=0,
    val cycle: Int=0,val every: Int=4,val spans: List<FocusSpan> = emptyList(),val taskId: String?=null,val taskTitle: String="",
    val next: FocusPhase=FocusPhase.WORK,val notified: Boolean=false,val hiddenNotification: Boolean=false,
    val plan: FocusPreferences?=null,val total: Int=4,val done: Int=0,val sessionId: String="",val focusTitle: String="",
    val started: Long=0,val focused: Long=0,val earlyEnd: Boolean=false,
    val noticeToken: String="",val noticeText: String="",val noticePosted: String="",val seriesId: String?=null) {
    fun title()=focusTitle.ifBlank {taskTitle.ifBlank {tr("自由专注")}}
    fun active()=status==FocusStatus.RUNNING || status==FocusStatus.PAUSED
    fun totalFocus(now: FocusNow)=focused+if(active() && phase==FocusPhase.WORK) spent(now) else 0
    fun remaining(now: FocusNow): Long {
        if(status!=FocusStatus.RUNNING) return remaining.coerceAtLeast(0)
        val passed=if(now.boot==boot) now.elapsed-anchorElapsed else now.wall-anchorWall
        return (remaining-passed.coerceAtLeast(0)).coerceIn(0,remaining)
    }
    fun activeSpans(now: FocusNow)=spans+if(status==FocusStatus.RUNNING) listOf(FocusSpan(anchorWall,remaining-remaining(now))) else emptyList()
    fun spent(now: FocusNow)=activeSpans(now).sumOf {it.duration}
}
@Serializable data class FocusRecord(val id: String,val started: Long,val ended: Long,val duration: Long,val completed: Boolean,
    val taskId: String?,val taskTitle: String,val spans: List<FocusSpan>,
    val focusTitle: String="",val sessionId: String="",val round: Int=0,val seriesId: String?=null) {
    fun title()=focusTitle.ifBlank {taskTitle.ifBlank {tr("自由专注")}}
    fun validate() {
        require(focusTitle.length<=80 && (sessionId.isBlank() || sessionId.matches(Regex("[a-f0-9-]{36}"))) && round in 0..99)
        require(id.matches(Regex("[a-f0-9-]{36}")) && duration in 1..10800000L && started>=0 && ended>=0)
        require(spans.size<=10000 && spans.all {it.at>=0 && it.duration in 0..10800000L && it.at<=Long.MAX_VALUE-it.duration} && spans.sumOf {it.duration}==duration)
    }
}
data class FocusTransition(val state: FocusState,val record: FocusRecord?=null)

object FocusEngine {
    fun begin(previous: FocusState,preferences: FocusPreferences,now: FocusNow,token: String,taskId: String?=null,title: String="",focusTitle: String=""): FocusState {
        preferences.validate();require(!previous.active());require(focusTitle.trim().length<=80)
        val goal=preferences.work*60000L
        return FocusState(token=token,phase=FocusPhase.WORK,status=FocusStatus.RUNNING,goal=goal,remaining=goal,
            anchorWall=now.wall,anchorElapsed=now.elapsed,boot=now.boot,every=preferences.every,
            taskId=taskId,taskTitle=title,plan=preferences,total=preferences.rounds,sessionId=token,
            focusTitle=focusTitle.trim(),started=now.wall)
    }
    /** Advance at most one phase. A delayed callback never manufactures missed rounds. */
    fun advance(state: FocusState,now: FocusNow,interrupt: Boolean=false): FocusTransition {
        if(!state.active()) return FocusTransition(state)
        val left=state.remaining(now)
        if(!interrupt && (state.status!=FocusStatus.RUNNING || left>0)) return FocusTransition(state)
        val completed=left==0L && state.status==FocusStatus.RUNNING
        val spans=state.activeSpans(now).filter {it.duration>0}
        val duration=spans.sumOf {it.duration}
        val record=if(state.phase==FocusPhase.WORK && duration>0) FocusRecord(state.token,spans.first().at,
            spans.last().at+spans.last().duration,duration,completed,state.taskId,state.taskTitle,spans,
            state.focusTitle,state.sessionId,if(state.plan!=null) state.done+1 else 0,state.seriesId) else null
        val done=state.done+if(completed && state.phase==FocusPhase.WORK) 1 else 0
        val focused=state.focused+(record?.duration?:0)
        val cycle=if(state.phase==FocusPhase.WORK && completed) state.cycle+1 else if(state.phase==FocusPhase.LONG && completed) 0 else state.cycle
        val next=if(state.phase==FocusPhase.WORK) {if(cycle>=state.every) FocusPhase.LONG else FocusPhase.SHORT} else FocusPhase.WORK
        val finished=state.copy(status=FocusStatus.FINISHED,remaining=0,spans=spans,cycle=cycle,next=next,done=done,focused=focused,
            earlyEnd=interrupt && (done<state.total || !completed),notified=false,noticeToken=state.token)
        if(interrupt || state.plan==null || done>=state.total) {
            val text=when {interrupt && finished.earlyEnd->tr("本组专注已提前结束");state.plan==null->tr("上一版计时已结束");else->tr("本组专注已完成")}
            return FocusTransition(finished.copy(noticeText=text),record)
        }
        val goal=state.plan.minutes(next)*60000L
        return FocusTransition(finished.copy(token=java.util.UUID.randomUUID().toString(),phase=next,status=FocusStatus.RUNNING,
            goal=goal,remaining=goal,anchorWall=now.wall,anchorElapsed=now.elapsed,boot=now.boot,spans=emptyList(),
            noticeText=tr("{0}已结束，开始{1}" ,state.phase.title(),next.title())),record)
    }
    fun changeRounds(state: FocusState,total: Int,now: FocusNow,confirmed: Boolean=false): FocusTransition {
        require(state.active() && state.plan!=null) {tr("当前没有可调整的专注计划")}
        require(total in 1..99) {tr("总轮数应为 1–99")}
        val changed=state.copy(total=total,plan=state.plan.copy(rounds=total))
        if(total<=state.done) {
            require(confirmed) {tr("新轮数不大于已完成轮数，需要确认后提前结束")}
            return advance(changed,now,interrupt=true)
        }
        return FocusTransition(changed)
    }
    fun pause(state: FocusState,now: FocusNow): FocusState {
        require(state.status==FocusStatus.RUNNING && state.remaining(now)>0)
        return state.copy(status=FocusStatus.PAUSED,remaining=state.remaining(now),spans=state.activeSpans(now).filter {it.duration>0})
    }
    fun resume(state: FocusState,now: FocusNow): FocusState {
        require(state.status==FocusStatus.PAUSED)
        return state.copy(status=FocusStatus.RUNNING,anchorWall=now.wall,anchorElapsed=now.elapsed,boot=now.boot,hiddenNotification=false)
    }
    fun durationOn(spans: List<FocusSpan>,date: LocalDate,zone: ZoneId): Long {
        val from=date.atStartOfDay(zone).toInstant().toEpochMilli();val until=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return spans.sumOf {(minOf(it.at+it.duration,until)-maxOf(it.at,from)).coerceAtLeast(0)}
    }
}
