package cn.local.todo.focus

import org.junit.Test
import org.junit.Assert.*

class FocusPlanEstimateTest {
    @Test fun excludesRestAfterTheLastWorkRound() {
        assertEquals(25,FocusConfiguration.plannedMinutes(FocusPreferences(rounds=1)))
        assertEquals(115,FocusConfiguration.plannedMinutes(FocusPreferences()))
        assertEquals(125,FocusConfiguration.plannedMinutes(FocusPreferences(every=2)))
        assertEquals(145,FocusConfiguration.plannedMinutes(FocusPreferences(every=1)))
    }
    @Test fun matchesTheActualPhaseScheduleAcrossEverySupportedRoundAndInterval() {
        for(rounds in 1..20) for(every in 1..20) {
            val p=FocusPreferences(work=120,short=30,long=60,every=every,rounds=rounds)
            val expected=p.work*rounds+(1 until rounds).sumOf {if(it%every==0)p.long else p.short}
            assertEquals("rounds=$rounds every=$every",expected,FocusConfiguration.plannedMinutes(p))
        }
    }
    @Test fun estimationDoesNotNormalizeLegacyOrActivePlans() {
        val legacy=FocusPreferences(work=23,short=2,long=17,every=3,rounds=30)
        val expected=23*30+(1 until 30).sumOf {if(it%3==0)17 else 2}
        assertEquals(expected,FocusConfiguration.plannedMinutes(legacy))
        assertEquals(23,legacy.work)
        assertEquals(30,legacy.rounds)
    }
}
