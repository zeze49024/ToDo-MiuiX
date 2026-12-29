package cn.local.todo.focus

import cn.local.todo.domain.Codec
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class FocusEngineTest {
    private val t=FocusNow(1800000000000,1000,1)
    private val prefs=FocusPreferences(work=1,short=1,long=2,every=4,rounds=5)
    private fun at(ms: Long)=t.copy(wall=t.wall+ms,elapsed=t.elapsed+ms)
    private fun start(p: FocusPreferences=prefs)=FocusEngine.begin(FocusState(),p,t,"11111111-1111-1111-1111-111111111111","task","重要事项")
    @Test fun defaultsAndDurationLimits() {
        assertEquals(FocusPreferences(25,5,15,4,4),FocusPreferences())
        listOf(FocusPreferences(0),FocusPreferences(short=61),FocusPreferences(long=121),FocusPreferences(every=0),FocusPreferences(rounds=0),FocusPreferences(rounds=100)).forEach {assertTrue(runCatching {it.validate()}.isFailure)}
    }
    @Test fun timeMovesWithoutPerSecondMutationAndSurvivesSerialization() {
        val state=Codec.decodeFromString<FocusState>(Codec.encodeToString(start()))
        assertEquals(30000L,state.remaining(at(30000)));assertEquals(60000L,state.remaining)
        assertEquals("重要事项",state.title());assertEquals(5,state.total)
    }
    @Test fun titleIsOptionalAndDoesNotReplaceTaskAssociation() {
        val titled=FocusEngine.begin(FocusState(),prefs,t,"token","task","待办标题","  自定义标题  ")
        assertEquals("自定义标题",titled.title());assertEquals("待办标题",titled.taskTitle)
        val free=FocusEngine.begin(FocusState(),prefs,t,"token")
        assertEquals("自由专注",free.title())
    }
    @Test fun monotonicClockIgnoresWallClockJump() {
        assertEquals(50000L,start().remaining(t.copy(wall=t.wall-600000,elapsed=t.elapsed+10000)))
        assertEquals(50000L,start().remaining(t.copy(wall=t.wall+600000,elapsed=t.elapsed+10000)))
    }
    @Test fun rebootRecoversFromPersistedWallAnchor() {
        assertEquals(40000L,start().remaining(t.copy(wall=t.wall+20000,elapsed=2000,boot=2)))
        assertEquals(0L,start().remaining(t.copy(wall=t.wall+90000,elapsed=2000,boot=2)))
    }
    @Test fun pauseExcludesWaitingAndResumeUsesOnlyRemainingTime() {
        val paused=FocusEngine.pause(start(),at(10000))
        assertEquals(50000L,paused.remaining(at(3600000)))
        val end=FocusEngine.advance(FocusEngine.resume(paused,at(3600000)),at(3650000))
        assertEquals(60000L,end.record!!.duration);assertTrue(end.record!!.completed)
        assertEquals(2,end.record!!.spans.size);assertEquals(1,end.state.done)
    }
    @Test fun incompleteWorkShowsResultWithoutCompletedRound() {
        val result=FocusEngine.advance(start(),at(12000),interrupt=true)
        assertEquals(12000L,result.record!!.duration);assertFalse(result.record!!.completed)
        assertEquals(FocusStatus.FINISHED,result.state.status);assertEquals(0,result.state.done)
        assertEquals(12000L,result.state.focused);assertTrue(result.state.earlyEnd)
    }
    @Test fun interruptingPausedWorkDoesNotCountPause() {
        val state=FocusEngine.pause(start(),at(10000))
        assertEquals(10000L,FocusEngine.advance(state,at(200000),true).record!!.duration)
    }
    @Test fun zeroDurationInterruptionDoesNotCreateHistory() {assertNull(FocusEngine.advance(start(),t,true).record)}
    @Test fun workAutomaticallyStartsRestAtActualCallbackTime() {
        val result=FocusEngine.advance(start(),at(65000));result.record!!.validate()
        assertEquals(FocusStatus.RUNNING,result.state.status);assertEquals(FocusPhase.SHORT,result.state.phase)
        assertEquals(60000L,result.record!!.duration);assertEquals(at(65000).elapsed,result.state.anchorElapsed)
        assertEquals(start().sessionId,result.state.sessionId);assertNotEquals(start().token,result.state.token)
        assertEquals(result.state,FocusEngine.advance(result.state,at(65000)).state)
    }
    @Test fun finalWorkFinishesWithoutFinalRestAndRemainsUntilAcknowledged() {
        val result=FocusEngine.advance(start(prefs.copy(rounds=1)),at(60000))
        assertEquals(FocusStatus.FINISHED,result.state.status);assertEquals(1,result.state.done);assertFalse(result.state.earlyEnd)
        assertEquals(result.state,FocusEngine.advance(result.state,at(999999)).state)
        assertNull(FocusEngine.advance(result.state,at(999999)).record)
    }
    @Test fun fourWorkRoundsThenLongBreakAndFifthRoundCompletesGroup() {
        var state=start();var clock=t
        repeat(5) {index ->
            assertEquals(FocusPhase.WORK,state.phase)
            clock=clock.copy(wall=clock.wall+state.goal,elapsed=clock.elapsed+state.goal)
            val work=FocusEngine.advance(state,clock);state=work.state
            assertEquals(index+1,state.done);assertEquals(index+1,work.record!!.round)
            if(index<4) {
                assertEquals(if(index==3) FocusPhase.LONG else FocusPhase.SHORT,state.phase)
                clock=clock.copy(wall=clock.wall+state.goal,elapsed=clock.elapsed+state.goal)
                val rest=FocusEngine.advance(state,clock);assertNull(rest.record);state=rest.state
            }
        }
        assertEquals(FocusStatus.FINISHED,state.status);assertEquals(300000L,state.focused)
    }
    @Test fun delayedRecoveryDoesNotInventMissedRounds() {
        val recovered=FocusEngine.advance(start(),at(86400000))
        assertEquals(1,recovered.state.done);assertEquals(60000L,recovered.record!!.duration)
        assertEquals(FocusPhase.SHORT,recovered.state.phase);assertEquals(60000L,recovered.state.remaining(at(86400000)))
        assertEquals(1,FocusEngine.advance(recovered.state,at(86400000)).state.done)
    }
    @Test fun activePlanKeepsDurationsCapturedAtStart() {
        val state=start(prefs.copy(short=7))
        assertEquals(420000L,FocusEngine.advance(state,at(60000)).state.goal)
    }
    @Test fun increasingOrReducingRemainingRoundsKeepsCurrentClockAndHistory() {
        val paused=FocusEngine.pause(start(),at(10000))
        val changed=FocusEngine.changeRounds(paused,8,at(20000)).state
        assertEquals(8,changed.total);assertEquals(paused.remaining,changed.remaining);assertEquals(paused.spans,changed.spans)
        assertEquals(FocusStatus.PAUSED,changed.status)
        assertEquals(2,FocusEngine.changeRounds(changed,2,at(20000)).state.total)
    }
    @Test fun loweringToCompletedRoundsRequiresConfirmationAndPreservesActualWork() {
        val rest=FocusEngine.advance(start(),at(60000)).state
        assertTrue(runCatching {FocusEngine.changeRounds(rest,1,at(61000))}.isFailure)
        val work=FocusEngine.advance(rest,at(120000)).state
        val ended=FocusEngine.changeRounds(work,1,at(130000),true)
        assertEquals(FocusStatus.FINISHED,ended.state.status);assertTrue(ended.state.earlyEnd)
        assertEquals(1,ended.state.done);assertEquals(70000L,ended.state.focused)
        assertEquals(10000L,ended.record!!.duration);assertFalse(ended.record!!.completed)
    }
    @Test fun endingDuringRestDoesNotAddWorkOrIncompleteRecord() {
        val rest=FocusEngine.advance(start(),at(60000)).state
        val end=FocusEngine.advance(rest,at(61000),true)
        assertNull(end.record);assertEquals(60000L,end.state.focused);assertEquals(1,end.state.done)
    }
    @Test fun legacyRunningStateFinishesOnceWithoutCreatingAutomaticPlan() {
        val legacy=start().copy(plan=null,sessionId="",started=0)
        val result=FocusEngine.advance(legacy,at(60000))
        assertEquals(FocusStatus.FINISHED,result.state.status);assertEquals(1,result.state.done)
        assertEquals(60000L,result.state.focused);assertNull(result.state.plan)
    }
    @Test fun oldSerializedPreferencesAndRecordsStillDecode() {
        assertEquals(4,Codec.decodeFromString<FocusPreferences>("{\"work\":30,\"short\":6,\"long\":15,\"every\":4}").rounds)
        val record=FocusRecord("11111111-1111-1111-1111-111111111111",1,2,1,true,null,"旧待办",listOf(FocusSpan(1,1)))
        record.validate();assertEquals("旧待办",record.title())
    }
    @Test fun crossMidnightCountsActualSpansPerDay() {
        val zone=ZoneId.of("Asia/Shanghai");val date=LocalDate.of(2026,10,18)
        val span=FocusSpan(date.atStartOfDay(zone).toInstant().toEpochMilli()-10000,30000)
        assertEquals(10000L,FocusEngine.durationOn(listOf(span),date.minusDays(1),zone))
        assertEquals(20000L,FocusEngine.durationOn(listOf(span),date,zone))
        assertEquals(0L,FocusEngine.durationOn(listOf(span),date.plusDays(1),zone))
    }
    @Test fun daylightSavingDayUsesCalendarBoundaries() {
        val date=LocalDate.of(2026,3,8);val zone=ZoneId.of("America/New_York")
        val span=FocusSpan(date.atStartOfDay(zone).toInstant().toEpochMilli(),24*3600000L)
        assertEquals(23*3600000L,FocusEngine.durationOn(listOf(span),date,zone))
        assertEquals(3600000L,FocusEngine.durationOn(listOf(span),date.plusDays(1),zone))
    }
}
