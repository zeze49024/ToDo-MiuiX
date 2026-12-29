package cn.local.todo.data

import java.time.*
import java.time.temporal.ChronoUnit

data class CompletionDay(val date: LocalDate,val count: Int)

/** Calendar days, not 24-hour durations: leap years and DST retain their own cells. */
data class CompletionHeatmap(val start: LocalDate,val end: LocalDate,val days: List<CompletionDay>) {
    val total: Int get()=days.sumOf { it.count }
    val activeDays: Int get()=days.count { it.count>0 }
    val gridStart: LocalDate get()=start.minusDays((start.dayOfWeek.value-1).toLong())
    val weeks: Int get()=(ChronoUnit.DAYS.between(gridStart,end)/7+1).toInt()
    fun count(date: LocalDate)=days.getOrNull(ChronoUnit.DAYS.between(start,date).toInt())?.count?:0
    companion object {
        fun start(today: LocalDate)=today.minusMonths(12).plusDays(1)
        fun from(times: List<Long>,today: LocalDate,zone: ZoneId): CompletionHeatmap {
            val start=start(today)
            val counts=times.asSequence().map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                .filter { !it.isBefore(start) && !it.isAfter(today) }.groupingBy { it }.eachCount()
            val days=(0L..ChronoUnit.DAYS.between(start,today)).map { offset ->
                val date=start.plusDays(offset);CompletionDay(date,counts[date]?:0)
            }
            return CompletionHeatmap(start,today,days)
        }
        fun level(count: Int)=when { count<=0->0;count==1->1;count<=3->2;count<=7->3;else->4 }
    }
}
