package cn.local.todo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import cn.local.todo.i18n.tr
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

@Composable
internal fun TaskDatePicker(value: String, dismiss: () -> Unit, commit: (String) -> Unit) {
    val initial = remember(value) { LocalDate.parse(value) }
    var year by rememberSaveable(value) { mutableIntStateOf(initial.year) }
    var month by rememberSaveable(value) { mutableIntStateOf(initial.monthValue) }
    var day by rememberSaveable(value) { mutableIntStateOf(initial.dayOfMonth) }
    val last = YearMonth.of(year, month).lengthOfMonth()
    val selected = day.coerceAtMost(last)
    TaskPickerDialog(tr("选择日期"), dismiss, { commit(LocalDate.of(year, month, selected).toString()) }) {
        Wheel(tr("年"), year, minOf(1900, initial.year)..maxOf(2100, initial.year), 1.3f) { year = it }
        Wheel(tr("月"), month, 1..12) { month = it }
        key(last) { Wheel(tr("日"), selected, 1..last) { day = it } }
    }
}

@Composable
internal fun TaskClockPicker(value: String, dismiss: () -> Unit, commit: (String) -> Unit) {
    val initial = remember(value) { LocalTime.parse(value) }
    var hour by rememberSaveable(value) { mutableIntStateOf(initial.hour) }
    var minute by rememberSaveable(value) { mutableIntStateOf(initial.minute) }
    TaskPickerDialog(tr("选择时间"), dismiss, { commit(LocalTime.of(hour, minute).toString()) }) {
        Wheel(tr("小时"), hour, 0..23) { hour = it }
        Wheel(tr("分钟"), minute, 0..59) { minute = it }
    }
}

@Composable
private fun RowScope.Wheel(name: String, value: Int, range: IntRange, width: Float = 1f, change: (Int) -> Unit) {
    val compact = LocalConfiguration.current.screenHeightDp < 500
    Column(Modifier.weight(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, style = AppType.caption, color = MiuixTheme.colorScheme.onBackgroundVariant)
        NumberPicker(value = value, onValueChange = change, range = range,
            modifier = Modifier.fillMaxWidth(), wrapAround = range.last < 100,
            visibleItemCount = if (compact) 3 else 5, itemHeight = if (compact) 36.dp else 44.dp,
            textStyle = AppType.sheetTitle, label = { it.toString().padStart(2, '0') })
    }
}

@Composable
private fun TaskPickerDialog(title: String, dismiss: () -> Unit, confirm: () -> Unit,
    wheels: @Composable RowScope.() -> Unit) {
    val glass = liquidGlassEnabled()
    val accept = { confirm(); dismiss() }
    val body: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), content = wheels)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (glass) {
                    GlassDialogButton(dismiss, Modifier.weight(1f)) { Text(tr("取消")) }
                    GlassDialogButton(accept, Modifier.weight(1f), role = GlassDialogButtonRole.Primary) { Text(tr("确认")) }
                } else {
                    Button(dismiss, Modifier.weight(1f)) { Text(tr("取消")) }
                    Button(accept, Modifier.weight(1f), colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr("确认")) }
                }
            }
        }
    }
    if (glass) {
        GlassDialog(onDismissRequest = dismiss, show = true, title = title,
            backdrop = LocalGlassState.current?.layer, content = body)
    } else {
        OverlayDialog(show = true, onDismissRequest = dismiss, title = title, content = body)
    }
}
