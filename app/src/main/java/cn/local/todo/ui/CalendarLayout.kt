package cn.local.todo.ui

import cn.local.todo.i18n.tr

import cn.local.todo.data.Occurrence
import cn.local.todo.domain.TaskContent
import cn.local.todo.domain.TimeKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Calendar geometry uses the local dates/times saved with each occurrence. */
fun monthWeeks(selected: LocalDate): List<List<LocalDate>> {
    val first=selected.withDayOfMonth(1)
    val offset=first.dayOfWeek.value-1
    val start=first.minusDays(offset.toLong())
    val rows=(offset+selected.lengthOfMonth()+6)/7
    return (0 until rows*7).map { start.plusDays(it.toLong()) }.chunked(7)
}

fun TaskContent.appearsOn(day: LocalDate): Boolean {
    if(kind==TimeKind.NONE || date==null) return false
    val end=LocalDate.parse(date)
    if(kind!=TimeKind.RANGE || startDate==null) return day==end
    return day>=LocalDate.parse(startDate) && day<=end && !(day==end && LocalTime.parse(time)==LocalTime.MIDNIGHT)
}

fun calendarTasks(items: List<Occurrence>,selected: LocalDate)=items.filter { it.task().appearsOn(selected) }

fun calendarCounts(items: List<Occurrence>,days: List<LocalDate>): Map<LocalDate,Int> {
    val content=items.map { it.task() }
    return days.associateWith { day -> content.count { it.appearsOn(day) } }
}

data class AgendaClock(val start: String,val end: String?=null,val crossDay: Boolean=false)
fun agendaClock(task: TaskContent,day: LocalDate): AgendaClock {
    if(task.kind==TimeKind.ALL_DAY) return AgendaClock(tr("全天"))
    if(task.kind!=TimeKind.RANGE || task.startDate==null) return AgendaClock(task.time)
    val start=if(day.toString()==task.startDate) task.startTime else "00:00"
    val end=if(day.toString()==task.date) task.time else "24:00"
    return AgendaClock(start,end,task.startDate!=task.date)
}

fun agendaOrder(items: List<Occurrence>,day: LocalDate)=items.sortedWith(
    compareBy<Occurrence> { agendaClock(it.task(),day).start }.thenBy { it.created }.thenBy { it.id })

data class WeekBlock(val items: List<Occurrence>,val start: Int,val end: Int)
data class WeekPlacement(val block: WeekBlock,val column: Int,val columns: Int)

fun weekBlocks(items: List<Occurrence>,day: LocalDate): List<WeekBlock> {
    val beginDay=day.atStartOfDay();val endDay=day.plusDays(1).atStartOfDay()
    fun minute(time: LocalDateTime)=if(time==endDay) 1440 else time.hour*60+time.minute
    return items.mapNotNull { item ->
        val task=item.task()
        if(task.kind !in listOf(TimeKind.TIMED,TimeKind.RANGE) || !task.appearsOn(day)) return@mapNotNull null
        val end=LocalDateTime.of(LocalDate.parse(task.date),LocalTime.parse(task.time))
        val begin=if(task.kind==TimeKind.RANGE) LocalDateTime.of(LocalDate.parse(task.startDate),LocalTime.parse(task.startTime)) else end
        Triple(item,minute(maxOf(begin,beginDay)),minute(minOf(end,endDay)))
    }.groupBy { if(it.first.task().kind==TimeKind.TIMED) "point:${it.second}" else it.first.id }
        .values.map { batch -> WeekBlock(batch.map { it.first },batch.first().second,batch.first().third) }
        .sortedWith(compareBy<WeekBlock> { it.start }.thenBy { it.end })
}

/** Allocate columns within each collision cluster, so an isolated afternoon
 * appointment regains full width even if the morning has overlapping events. */
fun placeWeekBlocks(blocks: List<WeekBlock>,minimumMinutes: Int=70): List<WeekPlacement> {
    val output=mutableListOf<WeekPlacement>();val cluster=mutableListOf<WeekBlock>()
    var clusterEnd=-1
    fun flush() {
        val ends=mutableListOf<Int>()
        val slots=cluster.map { block ->
            val col=ends.indexOfFirst { it<=block.start }.let { if(it<0) ends.size else it }
            val end=maxOf(block.end,block.start+minimumMinutes)
            if(col==ends.size) ends+=end else ends[col]=end
            block to col
        }
        if(ends.size>2) {
            // A phone column cannot display three or more readable parallel
            // cards. Keep every item available through one collision group.
            output+=WeekPlacement(WeekBlock(cluster.flatMap { it.items }.distinctBy { it.id },cluster.minOf { it.start },cluster.maxOf { it.end }),0,1)
        } else slots.forEach { (block,col) -> output+=WeekPlacement(block,col,ends.size) }
        cluster.clear()
    }
    blocks.sortedBy { it.start }.forEach { block ->
        if(block.start>=clusterEnd && cluster.isNotEmpty()) flush()
        if(cluster.isEmpty()) clusterEnd=-1
        cluster+=block;clusterEnd=maxOf(clusterEnd,maxOf(block.end,block.start+minimumMinutes))
    }
    if(cluster.isNotEmpty()) flush()
    return output
}
