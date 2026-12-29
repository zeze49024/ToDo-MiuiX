package cn.local.todo.widget

import cn.local.todo.data.*
import cn.local.todo.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class WidgetDataTest {
    private val now=LocalDateTime.of(2026,10,13,12,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun item(title: String,date: String="2026-10-13",state: String="OPEN",category: String="工作",time: String="14:30",ended: Long?=null): Occurrence {
        val task=TaskContent(title,date=date,time=time,category=category)
        return Occurrence.create(Definition(title,Codec.encodeToString(task)),task,date).copy(id=title,state=state,ended=ended)
    }
    @Test fun allTwentySizesAndIdentitiesAreUnique() { assertEquals(20,WidgetCatalog.all.size);assertEquals(20,WidgetCatalog.all.map { it.code }.toSet().size);listOf(2 to 1,2 to 2,4 to 2,4 to 4).forEach { (w,h)->assertEquals(5,WidgetCatalog.all.count { it.columns==w && it.rows==h }) } }
    @Test fun statisticsRespectCategoryAndExcludeDeleted() {
        val data=WidgetSnapshot(listOf(item("open"),item("done",state="COMPLETED"),item("deleted",state="DELETED"),item("other",category="生活")),emptyList(),emptyList(),now)
        assertEquals(2,data.today(WidgetConfig(category="工作")).size);assertEquals(listOf("open"),data.open(WidgetConfig(category="工作")).map { it.id })
    }
    @Test fun countdownUsesFutureDeadlineAndFixedCompletionIsRetained() {
        val done=item("done",state="COMPLETED");val future=item("future");val past=item("past",time="09:00")
        val data=WidgetSnapshot(listOf(past,done,future),emptyList(),emptyList(),now)
        assertEquals("future",data.next(WidgetConfig())!!.id);assertEquals("done",data.next(WidgetConfig(taskId="done"))!!.id)
    }
    @Test fun removedPinnedTaskIsNotSilentlyReplaced() { val data=WidgetSnapshot(listOf(item("deleted",state="DELETED"),item("other")),emptyList(),emptyList(),now);assertNull(data.fixed(WidgetConfig(taskId="deleted"))) }
    @Test fun actualNextReminderValidatesVersionPausedAndEventState() {
        val items=listOf(item("open"),item("paused").copy(paused=true),item("done",state="COMPLETED"))
        val events=listOf(ReminderEvent("stale","open",9,now+1,"NOTIFICATION"),ReminderEvent("paused","paused",1,now+2,"NOTIFICATION"),ReminderEvent("done","done",1,now+3,"NOTIFICATION"),ReminderEvent("actual","open",1,now+4,"NOTIFICATION"))
        assertEquals("actual",WidgetSnapshot(items,events,emptyList(),now).nextReminder(WidgetConfig())!!.second.id)
    }
    @Test fun historyIsPastSevenDaysAndNeverFuture() {
        val data=WidgetSnapshot(listOf(item("a",state="COMPLETED",ended=now),item("future",state="COMPLETED",ended=now+86400000)),emptyList(),emptyList(),now)
        val days=data.week(WidgetConfig(),true);assertEquals(LocalDate.of(2026,10,7),days.first().first);assertEquals(LocalDate.of(2026,10,13),days.last().first);assertEquals(1,days.sumOf { it.second })
    }
    @Test fun oldBackupsDefaultToUnpinnedAndNewOnesPreservePin() {
        val serialized=Codec.encodeToString(item("old")).replace(",\"pinned\":false","")
        assertFalse(Codec.decodeFromString<Occurrence>(serialized).pinned)
        assertTrue(Codec.decodeFromString<Occurrence>(Codec.encodeToString(item("new").copy(pinned=true))).pinned)
    }
    @Test fun newlyGeneratedOccurrencesDoNotInheritPins() { val first=item("first").copy(pinned=true);val definition=Definition(first.definitionId,first.content);assertFalse(Occurrence.create(definition,first.task(),"2026-10-14").pinned) }
}
