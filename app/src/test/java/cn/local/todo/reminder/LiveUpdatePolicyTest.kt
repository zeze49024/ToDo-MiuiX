package cn.local.todo.reminder

import cn.local.todo.data.*
import cn.local.todo.domain.*
import org.junit.Assert.*
import org.junit.Test

class LiveUpdatePolicyTest {
    private fun item(mode: ReminderMode = ReminderMode.NOTIFICATION) = Occurrence.create(
        Definition("d", ""), TaskContent("待办标题", date="2026-10-12",time="10:00",zone="Asia/Shanghai",mode=mode), "2026-10-12")
    private fun event(item: Occurrence, kind: String = "POINT", at: Long = item.due!!) =
        ReminderEvent("e",item.id,item.version,at,item.task().mode.name,kind)

    @Test fun onlyDeadlineAndSnoozeQualify() {
        val i=item(); val now=i.due!!
        assertTrue(LiveUpdatePolicy.atDeadline(i,listOf(event(i)),now))
        assertTrue(LiveUpdatePolicy.atDeadline(i,listOf(event(i,"LIVE_DUE")),now))
        assertTrue(LiveUpdatePolicy.atDeadline(i,listOf(event(i,"SNOOZE",now+60_000)),now+60_000))
        assertFalse(LiveUpdatePolicy.atDeadline(i,listOf(event(i,at=now-600_000)),now-600_000))
        assertFalse(LiveUpdatePolicy.atDeadline(i,listOf(event(i,"OVERDUE",now+60_000)),now+60_000))
    }
    @Test fun strongPausedCompletedUndatedAndUnconfiguredDoNotQualify() {
        val i=item()
        assertFalse(LiveUpdatePolicy.eligible(item(ReminderMode.ALARM)))
        assertFalse(LiveUpdatePolicy.eligible(i.copy(paused=true)))
        assertFalse(LiveUpdatePolicy.eligible(i.copy(state="COMPLETED")))
        assertFalse(LiveUpdatePolicy.eligible(i.copy(due=null)))
        assertFalse(LiveUpdatePolicy.eligible(i.copy(content=Codec.encodeToString(i.task().copy(reminders=emptyList())))))
    }
    @Test fun staleVersionsAndMissedEventsAreExcluded() {
        val i=item();val due=i.due!!
        assertFalse(LiveUpdatePolicy.atDeadline(i,listOf(event(i).copy(version=i.version-1)),due))
        assertFalse(LiveUpdatePolicy.atDeadline(i,listOf(event(i)),due+LiveUpdatePolicy.DURATION+1))
        assertFalse(LiveUpdatePolicy.atDeadline(i,listOf(event(i)),due-2000))
    }
    @Test fun compactTitleUsesNarrowChipBudgetAndRetainsWholeEmoji() {
        assertEquals("买牛奶",LiveUpdatePolicy.compactTitle(" 买牛奶 "))
        assertEquals("一二三四",LiveUpdatePolicy.compactTitle("一二三四"))
        assertEquals("一二三…",LiveUpdatePolicy.compactTitle("一二三四五六七八"))
        assertEquals("😀😀…",LiveUpdatePolicy.compactTitle("😀😀😀😀😀😀😀😀"))
    }
    @Test fun existingSettingsDefaultToEnabledAndPersistFalse() {
        assertTrue(Codec.decodeFromString<AppSettings>("{}").liveUpdates)
        val off=AppSettings(liveUpdates=false)
        assertFalse(Codec.decodeFromString<AppSettings>(Codec.encodeToString(off)).liveUpdates)
        assertFalse(off.forBackupRestore().liveUpdates)
    }
}
