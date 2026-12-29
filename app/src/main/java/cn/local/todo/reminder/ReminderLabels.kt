package cn.local.todo.reminder

import cn.local.todo.domain.ReminderPoint
import cn.local.todo.i18n.tr
import cn.local.todo.i18n.appDateFormatter
import java.time.*

fun reminderLabel(point: ReminderPoint,zone: String): String {
    point.absoluteAt?.let {return Instant.ofEpochMilli(it).atZone(ZoneId.of(zone)).format(appDateFormatter("yyyy年M月d日 HH:mm"))}
    return if(point.beforeMinutes==0L) {
        if(point.anchor=="START") tr("开始时提醒") else tr("到期时提醒")
    } else if(point.anchor=="START") tr("开始前 {0} 分钟",point.beforeMinutes) else tr("到期前 {0} 分钟",point.beforeMinutes)
}
