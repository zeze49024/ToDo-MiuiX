package cn.local.todo.reminder

import cn.local.todo.data.Occurrence
import cn.local.todo.data.ReminderEvent
import cn.local.todo.domain.ReminderMode

object LiveUpdatePolicy {
    const val DURATION = 5 * 60_000L
    const val DEADLINE_KIND = "LIVE_DUE"

    fun eligible(item: Occurrence): Boolean = item.state == "OPEN" && !item.paused && item.due != null &&
        item.task().mode == ReminderMode.NOTIFICATION && item.task().reminders.isNotEmpty()

    fun atDeadline(item: Occurrence, delivered: List<ReminderEvent>, now: Long): Boolean = eligible(item) &&
        delivered.any { it.occurrenceId == item.id && it.version == item.version &&
            (it.kind == DEADLINE_KIND || it.kind == "SNOOZE" || it.kind == "POINT" && it.fireAt == item.due) &&
            it.mode == ReminderMode.NOTIFICATION.name && it.fireAt <= now + 1000 && now - it.fireAt <= DURATION }

    fun compactTitle(title: String): String = LiveUpdatePresentation.compactTitle(title)
}
