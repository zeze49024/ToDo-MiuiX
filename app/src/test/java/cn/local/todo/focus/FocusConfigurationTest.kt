package cn.local.todo.focus

import cn.local.todo.ui.snappedSliderValue
import org.junit.Assert.*
import org.junit.Test

class FocusConfigurationTest {
    @Test fun legacyDefaultsRoundToNearestStepAndClampWithoutResettingOtherFields() {
        assertEquals(FocusPreferences(25,30,60,20,20),FocusConfiguration.normalize(FocusPreferences(23,60,120,30,99)))
        assertEquals(FocusPreferences(5,5,5,1,1),FocusConfiguration.normalize(FocusPreferences(1,1,1,0,0)))
        assertEquals(25,FocusConfiguration.work.normalize(27))
        assertEquals(30,FocusConfiguration.work.normalize(28))
        assertEquals(FocusPreferences(),FocusConfiguration.normalize(FocusPreferences()))
        for(value in -5..200) {
            val p=FocusConfiguration.normalize(FocusPreferences(value,value,value,value,value))
            assertTrue(p.work in 5..120 && p.work%5==0)
            assertTrue(p.short in 5..30 && p.short%5==0)
            assertTrue(p.long in 5..60 && p.long%5==0)
            assertTrue(p.every in 1..20 && p.rounds in 1..20)
            p.validate()
        }
    }
    @Test fun preparingNewDefaultsDoesNotRewriteALegacyRunningTimer() {
        val now=FocusNow(1800000000000,1000,1)
        val legacy=FocusPreferences(23,2,90,12,30)
        val running=FocusEngine.begin(FocusState(),legacy,now,"token")
        val nextDefaults=FocusConfiguration.normalize(legacy)
        assertEquals(25,nextDefaults.work);assertEquals(20,nextDefaults.rounds)
        assertEquals(23*60000L,running.goal);assertEquals(30,running.total);assertEquals(legacy,running.plan)
        assertEquals(23*60000L-10000,running.remaining(now.copy(elapsed=11000)))
        val changed=FocusEngine.changeRounds(running,20,now).state
        assertEquals(running.goal,changed.goal);assertEquals(running.remaining,changed.remaining)
        assertEquals(20,changed.total)
    }
    @Test fun longRestSupportsTwentyRoundsAndEarlyFinishStillRequiresConfirmation() {
        val now=FocusNow(1800000000000,1000,1)
        val p=FocusPreferences(every=20,rounds=20)
        p.validate()
        val running=FocusEngine.begin(FocusState(),p,now,"token").copy(done=5)
        assertTrue(runCatching {FocusEngine.changeRounds(running,3,now)}.isFailure)
        val ended=FocusEngine.changeRounds(running,3,now,true).state
        assertEquals(FocusStatus.FINISHED,ended.status);assertTrue(ended.earlyEnd)
    }
    @Test fun discreteSliderSnapsPointerAndAccessibilityTargetsToTheSameLegalValues() {
        val work=5f..120f
        assertEquals(85f,snappedSliderValue(87f,work,22),0f)
        assertEquals(90f,snappedSliderValue(88f,work,22),0f)
        assertEquals(5f,snappedSliderValue(-100f,work,22),0f)
        assertEquals(120f,snappedSliderValue(500f,work,22),0f)
        assertEquals(13f,snappedSliderValue(12.6f,1f..20f,18),0f)
        assertEquals(.8f,snappedSliderValue(.8f,0f..1f,0),0f)
        for(i in 0..1000) assertEquals(0f,snappedSliderValue(i/7f,work,22)%5f,0f)
    }
}
