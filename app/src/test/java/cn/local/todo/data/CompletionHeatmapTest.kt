package cn.local.todo.data

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class CompletionHeatmapTest {
    private val zone=ZoneId.of("Asia/Shanghai")
    private fun at(date: String)=LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun rollingTwelveMonthsIncludesLeapDayAndOnlyInRangeCompletions() {
        val today=LocalDate.of(2024,3,1)
        val data=CompletionHeatmap.from(listOf(at("2023-03-01"),at("2023-03-02"),at("2024-02-29"),at("2024-02-29"),at("2024-03-01"),at("2024-03-02")),today,zone)
        assertEquals(LocalDate.of(2023,3,2),data.start)
        assertEquals(366,data.days.size)
        assertEquals(4,data.total);assertEquals(3,data.activeDays)
        assertEquals(2,data.count(LocalDate.of(2024,2,29)))
        assertEquals(0,data.count(data.start.minusDays(1)))
        assertEquals(0,data.count(data.end.plusDays(1)))
    }
    @Test fun localMidnightAndDstDaysAreNotFixedTwentyFourHourBuckets() {
        val ny=ZoneId.of("America/New_York")
        val instants=listOf("2026-03-08T04:59:59Z","2026-03-08T05:00:00Z","2026-03-09T03:59:59Z","2026-03-09T04:00:00Z").map {Instant.parse(it).toEpochMilli()}
        val data=CompletionHeatmap.from(instants,LocalDate.of(2026,3,9),ny)
        assertEquals(1,data.count(LocalDate.of(2026,3,7)))
        assertEquals(2,data.count(LocalDate.of(2026,3,8)))
        assertEquals(1,data.count(LocalDate.of(2026,3,9)))
    }
    @Test fun emptyYearStillHasEveryDayAndMondayAlignedPartialWeeks() {
        val data=CompletionHeatmap.from(emptyList(),LocalDate.of(2026,10,17),zone)
        assertEquals(365,data.days.size);assertEquals(0,data.total)
        assertEquals(DayOfWeek.MONDAY,data.gridStart.dayOfWeek)
        assertEquals(data.start,data.days.first().date)
        assertEquals(data.end,data.days.last().date)
        assertTrue(data.weeks in 53..54)
        assertTrue(data.gridStart.plusDays(data.weeks*7L)>data.end)
    }
    @Test fun colorLevelsHaveStableMeaningRegardlessOfYearlyPeak() {
        assertEquals(listOf(0,1,2,2,3,3,4,4),listOf(0,1,2,3,4,7,8,1000).map {CompletionHeatmap.level(it)})
    }
}
