package cn.local.todo.domain

import cn.local.todo.i18n.tr

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.*
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID

val Codec = Json { ignoreUnknownKeys = false; encodeDefaults = true }
fun newId() = UUID.randomUUID().toString()
@Serializable enum class TimeKind { TIMED, ALL_DAY, RANGE, NONE }
@Serializable enum class RepeatKind { NONE, DAILY, WEEKLY, MONTHLY, YEARLY, WORKDAY }
@Serializable enum class ReminderMode { NOTIFICATION, ALARM }
@Serializable enum class TaskState { OPEN, COMPLETED, SKIPPED, DELETED }
@Serializable data class CheckItem(val id: String = newId(), val text: String, val done: Boolean = false)
@Serializable data class Attachment(val id: String = newId(), val name: String, val mime: String, val size: Long, val sha256: String, val path: String)
@Serializable data class RepeatRule(
    val kind: RepeatKind = RepeatKind.NONE, val interval: Int = 1,
    val weekdays: Set<Int> = emptySet(), val until: String? = null, val count: Int? = null,
    val monthlyLast: Boolean = false, val monthlyWeek: Int? = null, val monthlyWeekday: Int? = null
)
@Serializable data class ReminderPoint(val anchor: String = "DUE", val beforeMinutes: Long = 0,val absoluteAt: Long? = null)
@Serializable data class TaskContent(
    val title: String, val note: String = "", val priority: Int = 0, val category: String = "",
    val tags: List<String> = emptyList(), val kind: TimeKind = TimeKind.TIMED,
    val date: String? = null, val time: String = "09:00", val startDate: String? = null,
    val startTime: String = "08:00", val allDayReminder: String = "09:00", val zone: String = ZoneId.systemDefault().id,
    val mode: ReminderMode = ReminderMode.NOTIFICATION,
    val reminders: List<ReminderPoint> = listOf(ReminderPoint()), val repeat: RepeatRule = RepeatRule(),
    val overdueMinutes: Int = 0, val checklist: List<CheckItem> = emptyList(), val attachments: List<Attachment> = emptyList()
) {
    fun dueMillis(): Long? = date?.takeIf { kind != TimeKind.NONE }?.let {
        val t = if (kind == TimeKind.ALL_DAY) "23:59:59" else time
        LocalDateTime.of(LocalDate.parse(it), LocalTime.parse(t)).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
    }
    fun reminderAnchor(anchor: String): Long? = when {
        kind == TimeKind.NONE -> null
        anchor == "START" && kind == TimeKind.RANGE && startDate != null ->
            LocalDateTime.of(LocalDate.parse(startDate), LocalTime.parse(startTime)).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
        kind == TimeKind.ALL_DAY && date != null ->
            LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(allDayReminder)).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
        else -> dueMillis()
    }
    fun onDate(next: LocalDate): TaskContent {
        val old = date?.let(LocalDate::parse) ?: next
        return copy(date = next.toString(), startDate = startDate?.let { LocalDate.parse(it).plusDays(ChronoUnit.DAYS.between(old,next)).toString() },
            reminders=reminders.map { p -> p.copy(absoluteAt=p.absoluteAt?.let { Instant.ofEpochMilli(it).atZone(ZoneId.of(zone)).plusDays(ChronoUnit.DAYS.between(old,next)).toInstant().toEpochMilli() }) },
            checklist = checklist.map { it.copy(done = false) })
    }
    fun validate() {
        require(title.isNotBlank() && title.length <= 500) { tr("请输入标题（最多 500 字）") }
        require(priority in 0..3 && overdueMinutes in 0..10080) { tr("优先级或催办间隔无效") }
        require(repeat.interval in 1..1000) { tr("重复间隔应为 1–1000") }
        require(repeat.kind!=RepeatKind.YEARLY || repeat.interval<=100) { tr("年度重复间隔最多 100 年") }
        require(repeat.count == null || repeat.count in 1..100000) { tr("重复次数无效") }
        require(repeat.weekdays.all { it in 1..7 }) { tr("重复星期无效") }
        require(repeat.monthlyWeek==null || repeat.monthlyWeek in listOf(-1,1,2,3,4,5)) { tr("月份星期顺序无效") }
        require(repeat.monthlyWeekday==null || repeat.monthlyWeekday in 1..7) { tr("月份星期无效") }
        require(reminders.size <= 20 && reminders.all { it.beforeMinutes in 0..525600 }) { tr("最多 20 个提醒，提前时间最多一年") }
        require(reminders.all { it.anchor in listOf("START","DUE") && (it.absoluteAt==null || it.absoluteAt>=0) }) { tr("提醒时间无效") }
        ZoneId.of(zone); LocalTime.parse(time); LocalTime.parse(startTime); LocalTime.parse(allDayReminder)
        if (kind != TimeKind.NONE) require(date != null) { tr("请选择日期") }
        require(repeat.until==null || date==null || LocalDate.parse(repeat.until)>=LocalDate.parse(date)) { tr("重复结束日期不能早于第一期") }
        date?.let(LocalDate::parse); repeat.until?.let(LocalDate::parse)
        require(reminders.all { p -> p.absoluteAt==null || ((reminderAnchor(p.anchor)?:p.absoluteAt)-p.absoluteAt)<=366L*86400000 }) { tr("独立提醒最多提前一年") }
        if (kind == TimeKind.RANGE) {
            require(startDate != null) { tr("请选择开始日期") }
            require(reminderAnchor("START")!! < dueMillis()!!) { tr("截止时间必须晚于开始时间") }
        }
        require(kind != TimeKind.NONE || repeat.kind == RepeatKind.NONE) { tr("重复待办需要日期") }
    }
}
@Serializable data class CalendarYear(val year: Int, val version: String, val source: String, val holidays: Set<String>, val working: Set<String>) {
    fun validate() {
        require(year in 2000..2200 && version.isNotBlank()) { tr("年度或版本无效") }
        require(source.startsWith("https://") && java.net.URI(source).host?.let { it == "gov.cn" || it.endsWith(".gov.cn") } == true) { tr("需提供政府网站来源") }
        require((holidays + working).all { LocalDate.parse(it).year == year }) { tr("日期与年度不一致") }
        require(holidays.intersect(working).isEmpty()) { tr("同一日期不能同时放假和上班") }
    }
}
class WorkCalendar(val years: Map<Int, CalendarYear>) {
    fun isWorkday(date: LocalDate): Boolean? = years[date.year]?.let {
        when(date.toString()) { in it.working -> true; in it.holidays -> false; else -> date.dayOfWeek.value <= 5 }
    }
    companion object {
        fun default2026(): CalendarYear {
            val days = mutableSetOf<String>()
            for ((month,first,last) in listOf(Triple(1,1,3),Triple(2,15,23),Triple(4,4,6),Triple(5,1,5),Triple(6,19,21),Triple(9,25,27),Triple(10,1,7)))
                for (d in first..last) days += LocalDate.of(2026,month,d).toString()
            return CalendarYear(2026,"国办发明电〔2025〕7号","https://www.gov.cn/zhengce/zhengceku/202511/content_7047091.htm", days,
                setOf("2026-01-04","2026-02-14","2026-02-28","2026-05-09","2026-09-20","2026-10-10"))
        }
    }
}
data class OccurrenceDate(val date: LocalDate, val ordinal: Int)
data class Generation(val dates: List<OccurrenceDate>, val unknownYear: Int? = null)
object RecurrenceEngine {
    // Calendar arithmetic retains the original anchor: Jan 31 -> Feb 28 -> Mar 31.
    fun generate(anchor: LocalDate, rule: RepeatRule, from: LocalDate, through: LocalDate,
                 calendar: WorkCalendar, limit: Int = 400): Generation {
        require(rule.interval > 0)
        val output = mutableListOf<OccurrenceDate>()
        var ordinal = 0
        var date = anchor
        val end = minOf(through, rule.until?.let(LocalDate::parse) ?: through)
        val anchorWeek = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        while (!date.isAfter(end) && output.size < limit) {
            if (rule.kind == RepeatKind.WORKDAY && calendar.isWorkday(date) == null) return Generation(output, date.year)
            val diff = ChronoUnit.DAYS.between(anchor,date)
            val matches = when(rule.kind) {
                RepeatKind.NONE -> date == anchor
                RepeatKind.DAILY -> diff % rule.interval == 0L
                RepeatKind.WEEKLY -> ChronoUnit.WEEKS.between(anchorWeek,date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) % rule.interval == 0L && date.dayOfWeek.value in rule.weekdays.ifEmpty { setOf(anchor.dayOfWeek.value) }
                RepeatKind.MONTHLY -> {
                    val months = ChronoUnit.MONTHS.between(YearMonth.from(anchor),YearMonth.from(date))
                    val target = when {
                        rule.monthlyLast -> date.lengthOfMonth()
                        rule.monthlyWeek != null && rule.monthlyWeekday != null -> {
                            val day = DayOfWeek.of(rule.monthlyWeekday)
                            val candidate = if(rule.monthlyWeek == -1) date.withDayOfMonth(1).with(TemporalAdjusters.lastInMonth(day))
                            else date.withDayOfMonth(1).with(TemporalAdjusters.dayOfWeekInMonth(rule.monthlyWeek,day))
                            if(candidate.month == date.month) candidate.dayOfMonth else -1
                        }
                        else -> minOf(anchor.dayOfMonth,date.lengthOfMonth())
                    }
                    months % rule.interval == 0L && date.dayOfMonth == target
                }
                RepeatKind.YEARLY -> (date.year - anchor.year) % rule.interval == 0 && date.month == anchor.month && date.dayOfMonth == minOf(anchor.dayOfMonth,date.lengthOfMonth())
                RepeatKind.WORKDAY -> calendar.isWorkday(date) == true
            }
            if (matches) {
                ordinal++
                if(rule.count != null && ordinal > rule.count) break
                if(!date.isBefore(from)) output += OccurrenceDate(date,ordinal)
            }
            if(rule.kind == RepeatKind.NONE) break
            date = date.plusDays(1)
        }
        return Generation(output)
    }
    fun preview(content: TaskContent, calendar: WorkCalendar): Generation {
        val anchor = content.date?.let(LocalDate::parse) ?: return Generation(emptyList())
        return generate(anchor,content.repeat,anchor,anchor.plusYears(10),calendar,6)
    }
}
