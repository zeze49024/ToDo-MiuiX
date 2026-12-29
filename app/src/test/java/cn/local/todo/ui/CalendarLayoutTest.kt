package cn.local.todo.ui

import cn.local.todo.data.Definition
import cn.local.todo.data.Occurrence
import cn.local.todo.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CalendarLayoutTest {
    private val day=LocalDate.of(2026,10,9)
    private fun occurrence(task: TaskContent)=Occurrence.create(Definition(newId(),Codec.encodeToString(task)),task,task.date?:"none")
    @Test fun monthGridHasNoUnnecessarySixthRowAndHandlesYearBoundary() {
        assertEquals(5,monthWeeks(day).size)
        val weeks=monthWeeks(LocalDate.of(2026,8,1))
        assertEquals(6,weeks.size);assertEquals(LocalDate.of(2026,7,27),weeks.first().first())
        assertEquals(LocalDate.of(2026,9,6),weeks.last().last())
        assertEquals(LocalDate.of(2025,12,29),monthWeeks(LocalDate.of(2026,1,1)).first().first())
    }
    @Test fun rangesAppearOnEachOccupiedDayButNotAnEmptyMidnightEndpoint() {
        val task=TaskContent("跨日",kind=TimeKind.RANGE,startDate="2026-10-08",startTime="22:00",date="2026-10-10",time="00:00")
        assertTrue(task.appearsOn(day.minusDays(1)));assertTrue(task.appearsOn(day));assertFalse(task.appearsOn(day.plusDays(1)))
        assertFalse(TaskContent("无日期",kind=TimeKind.NONE,date=day.toString()).appearsOn(day))
    }
    @Test fun dayCountsAndAgendaAgreeForAllDayTimedAndRanges() {
        val rows=listOf(occurrence(TaskContent("全天",kind=TimeKind.ALL_DAY,date=day.toString())),
            occurrence(TaskContent("定时",date=day.toString(),time="09:00")),
            occurrence(TaskContent("跨日",kind=TimeKind.RANGE,startDate=day.minusDays(1).toString(),date=day.toString(),time="12:00")))
        assertEquals(3,calendarTasks(rows,day).size)
        assertEquals(mapOf(day to 3,day.plusDays(1) to 0),calendarCounts(rows,listOf(day,day.plusDays(1))))
    }
    @Test fun dailyOrderingUsesRangeStartRatherThanDeadline() {
        val range=occurrence(TaskContent("早会",kind=TimeKind.RANGE,date=day.toString(),time="14:00",startDate=day.toString(),startTime="08:00"))
        val point=occurrence(TaskContent("提交",date=day.toString(),time="09:00"))
        assertEquals(listOf(range.id,point.id),agendaOrder(listOf(point,range),day).map { it.id })
    }
    @Test fun rangeLabelsAndWeekGeometryClipToTheDisplayedDay() {
        val task=TaskContent("跨日",kind=TimeKind.RANGE,startDate="2026-10-08",startTime="22:00",date="2026-10-10",time="08:00")
        assertEquals(AgendaClock("00:00","24:00",true),agendaClock(task,day))
        val block=weekBlocks(listOf(occurrence(task)),day).single()
        assertEquals(0,block.start);assertEquals(1440,block.end)
    }
    @Test fun simultaneousPointsBecomeOneSelectableGroup() {
        val rows=listOf("A","B").map { occurrence(TaskContent(it,date=day.toString(),time="10:00")) }
        val block=weekBlocks(rows,day).single()
        assertEquals(2,block.items.size);assertEquals(600,block.start)
    }
    @Test fun isolatedAppointmentsRegainWidthAfterAnOverlapCluster() {
        val placements=placeWeekBlocks(listOf(WeekBlock(emptyList(),540,660),WeekBlock(emptyList(),600,720),WeekBlock(emptyList(),900,960)))
        assertEquals(listOf(2,2,1),placements.map { it.columns })
        assertEquals(listOf(0,1,0),placements.map { it.column })
    }
    @Test fun shortEventsReserveTheirVisibleHeightWithoutChangingStoredTimes() {
        val placements=placeWeekBlocks(listOf(WeekBlock(emptyList(),600,600),WeekBlock(emptyList(),620,630)))
        assertEquals(listOf(2,2),placements.map { it.columns })
        assertEquals(600,placements.first().block.end)
    }
    @Test fun crowdedRangesRemainSelectableWithoutTinyOrNegativeWidths() {
        val rows=(0..3).map { occurrence(TaskContent("重叠 $it",kind=TimeKind.RANGE,date=day.toString(),time="11:00",startDate=day.toString(),startTime="09:0$it")) }
        val placement=placeWeekBlocks(weekBlocks(rows,day)).single()
        assertEquals(1,placement.columns);assertEquals(4,placement.block.items.size)
        assertEquals(rows.map { it.id }.toSet(),placement.block.items.map { it.id }.toSet())
    }
}
