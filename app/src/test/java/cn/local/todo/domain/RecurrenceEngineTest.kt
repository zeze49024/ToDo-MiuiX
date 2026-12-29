package cn.local.todo.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class RecurrenceEngineTest {
    private val cal=WorkCalendar(mapOf(2026 to WorkCalendar.default2026()))
    private fun dates(anchor: String,rule: RepeatRule,end: String)=RecurrenceEngine.generate(LocalDate.parse(anchor),rule,LocalDate.parse(anchor),LocalDate.parse(end),cal).dates.map { it.date.toString() }
    @Test fun monthlyKeepsOriginalAnchorAfterFebruary() {
        assertEquals(listOf("2026-01-31","2026-02-28","2026-03-31","2026-04-30"),dates("2026-01-31",RepeatRule(RepeatKind.MONTHLY),"2026-04-30"))
    }
    @Test fun leapDayClampsAndReturnsToLeapDay() {
        assertEquals(listOf("2024-02-29","2025-02-28","2026-02-28","2027-02-28","2028-02-29"),dates("2024-02-29",RepeatRule(RepeatKind.YEARLY),"2028-02-29"))
    }
    @Test fun biweeklyUsesMondayAnchorAndSelectedDays() {
        assertEquals(listOf("2026-10-07","2026-10-09","2026-10-21","2026-10-23"),dates("2026-10-07",RepeatRule(RepeatKind.WEEKLY,2,setOf(3,5)),"2026-10-25"))
    }
    @Test fun chineseWorkdaysIncludeMakeupSaturdayAndExcludeNationalHoliday() {
        assertEquals(listOf("2026-09-28","2026-09-29","2026-09-30","2026-10-08","2026-10-09","2026-10-10"),dates("2026-09-25",RepeatRule(RepeatKind.WORKDAY),"2026-10-11"))
    }
    @Test fun unknownYearPausesRatherThanAssumingWeekdays() {
        val r=RecurrenceEngine.generate(LocalDate.parse("2026-12-31"),RepeatRule(RepeatKind.WORKDAY),LocalDate.parse("2026-12-31"),LocalDate.parse("2027-01-10"),cal)
        assertEquals(listOf(LocalDate.parse("2026-12-31")),r.dates.map { it.date });assertEquals(2027,r.unknownYear)
    }
    @Test fun countIncludesOccurrencesBeforeQueryWindow() {
        val r=RecurrenceEngine.generate(LocalDate.parse("2026-10-01"),RepeatRule(RepeatKind.DAILY,count=3),LocalDate.parse("2026-10-03"),LocalDate.parse("2026-10-30"),cal)
        assertEquals(1,r.dates.size);assertEquals(3,r.dates.single().ordinal)
    }
    @Test fun intervalIsCalendarDaysAcrossDaylightSaving() {
        val task=TaskContent("DST",date="2026-03-07",time="09:00",zone="America/New_York",repeat=RepeatRule(RepeatKind.DAILY))
        val first=task.dueMillis()!!;val second=task.onDate(LocalDate.parse("2026-03-08")).dueMillis()!!
        assertEquals(23*3600000L,second-first)
    }
    @Test fun allDayDeadlineAndReminderAreSeparate() {
        val task=TaskContent("全天",kind=TimeKind.ALL_DAY,date="2026-10-07",allDayReminder="09:00")
        assertTrue(task.dueMillis()!!>task.reminderAnchor("DUE")!!+14*3600000)
    }
    @Test fun monthlyLastWeekdayAndEndDate() {
        assertEquals(listOf("2026-01-30","2026-02-27","2026-03-27"),dates("2026-01-01",RepeatRule(RepeatKind.MONTHLY,monthlyWeek=-1,monthlyWeekday=5,until="2026-03-27"),"2026-12-31"))
    }
    @Test fun checklistCompletionDoesNotCarryIntoNextInstance() {
        val content=TaskContent("重复",date="2026-10-07",checklist=listOf(CheckItem(text="子任务",done=true)))
        assertFalse(content.onDate(LocalDate.parse("2026-10-08")).checklist.single().done)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsCrossYearCalendarEntries() { WorkCalendar.default2026().copy(working=setOf("2027-01-04")).validate() }
    @Test(expected=IllegalArgumentException::class) fun rejectsOverlappingHolidayOverride() { WorkCalendar.default2026().copy(working=setOf("2026-10-01")).validate() }
    @Test(expected=IllegalArgumentException::class) fun rejectsRangeWithEndBeforeStart() { TaskContent("错误",kind=TimeKind.RANGE,date="2026-10-07",time="08:00",startDate="2026-10-07",startTime="09:00").validate() }
    @Test fun crossMidnightRangeKeepsDurationAcrossOccurrences() {
        val content=TaskContent("跨日",kind=TimeKind.RANGE,date="2026-10-08",time="01:00",startDate="2026-10-07",startTime="23:00")
        val next=content.onDate(LocalDate.parse("2026-10-09"));next.validate()
        assertEquals("2026-10-08",next.startDate);assertEquals(2*3600000L,next.dueMillis()!!-next.reminderAnchor("START")!!)
    }
    @Test fun independentReminderShiftsWithOccurrenceInLocalCalendarTime() {
        val task=TaskContent("独立时间",date="2026-03-07",time="10:00",zone="America/New_York",reminders=listOf(ReminderPoint(absoluteAt=java.time.ZonedDateTime.of(2026,3,7,8,0,0,0,ZoneId.of("America/New_York")).toInstant().toEpochMilli())))
        val next=task.onDate(LocalDate.parse("2026-03-08"));assertEquals(23*3600000L,next.reminders.single().absoluteAt!!-task.reminders.single().absoluteAt!!)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsRepeatEndingBeforeAnchor() { TaskContent("规则",date="2026-10-07",repeat=RepeatRule(RepeatKind.DAILY,until="2026-10-06")).validate() }
}
