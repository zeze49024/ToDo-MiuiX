package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import java.time.*
import java.time.format.DateTimeFormatter

data class LiveUpdateInfo(val due: Long, val allDay: Boolean, val zone: String, val snoozed: Boolean = false)

/** Content for standard system templates; no custom RemoteViews or fake progress. */
object LiveUpdatePresentation {
    fun title(value: String) = value.trim().replace(Regex("[\\s\\p{Z}]+"), " ").ifBlank { tr("待办") }

    fun summary(info: LiveUpdateInfo, now: Long = System.currentTimeMillis()): String {
        val zone = runCatching { ZoneId.of(info.zone) }.getOrDefault(ZoneId.systemDefault())
        val due = Instant.ofEpochMilli(info.due).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val date = due.toLocalDate()
        val day = when(date) {
            today -> tr("今天")
            today.minusDays(1) -> tr("昨天")
            today.plusDays(1) -> tr("明天")
            else -> due.format(cn.local.todo.i18n.appDateFormatter(if(date.year == today.year) "M月d日" else "yyyy年M月d日"))
        }
        val time = if(info.allDay) tr("（全天）") else " ${due.format(cn.local.todo.i18n.appDateFormatter("HH:mm"))}"
        return tr("截止{0}{1} · {2}" ,day,time,if(info.snoozed) tr("延后提醒") else tr("已到期"))
    }

    /** Compact chip budget: Chinese/emoji are wider; never cut a surrogate or joined emoji. */
    fun compactTitle(value: String): String {
        val clean = title(value)
        val clusters = clusters(clean)
        fun width(s: String) = if(s.codePoints().anyMatch { it > 0xFF }) 2 else 1
        if(clean.length <= 6 && clusters.sumOf(::width) <= 8) return clean
        val result = StringBuilder(); var units = 0
        for(cluster in clusters) {
            val next = width(cluster)
            if(units + next > 6 || result.length + cluster.length > 5) break
            result.append(cluster); units += next
        }
        return if(result.isEmpty()) tr("待办") else "$result…"
    }

    private fun clusters(text: String): List<String> {
        val points = text.codePoints().toArray(); val result = mutableListOf<String>(); var i = 0
        fun modifier(cp: Int) = Character.getType(cp) in listOf(Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt()) || cp in 0x1F3FB..0x1F3FF || cp in 0xFE00..0xFE0F
        while(i < points.size) {
            val token = StringBuilder().appendCodePoint(points[i++])
            if(points[i-1] in 0x1F1E6..0x1F1FF && i < points.size && points[i] in 0x1F1E6..0x1F1FF) token.appendCodePoint(points[i++])
            while(i < points.size) {
                if(modifier(points[i])) token.appendCodePoint(points[i++])
                else if(points[i] == 0x200D && i + 1 < points.size) {
                    token.appendCodePoint(points[i++]); token.appendCodePoint(points[i++])
                } else break
            }
            result += token.toString()
        }
        return result
    }
}
