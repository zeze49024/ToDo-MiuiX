package cn.local.todo.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import cn.local.todo.i18n.tr
import cn.local.todo.domain.TimeKind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val rowMargin = PaddingValues(horizontal = 16.dp, vertical = 16.dp)

@Composable
internal fun TaskCardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), cornerRadius = 21.dp, insideMargin = PaddingValues(0.dp), content = content)
}

@Composable
internal fun TaskSectionTitle(title: String) {
    SmallTitle(title, insideMargin = PaddingValues(start = 12.dp, top = 8.dp))
}

@Composable
internal fun TaskInput(value: String, onChange: (String) -> Unit, hint: String, heading: Boolean = false) {
    TextField(value, onChange, Modifier.fillMaxWidth(),
        insideMargin = DpSize(16.dp, 16.dp),
        colors = TextFieldDefaults.textFieldColors(backgroundColor = Color.Transparent, borderColor = Color.Transparent),
        label = hint, useLabelAsPlaceholder = true,
        textStyle = (if (heading) AppType.sheetTitle.copy(fontWeight=androidx.compose.ui.text.font.FontWeight.Bold) else AppType.inputText).copy(color = MiuixTheme.colorScheme.onSurface))
}

@Composable
internal fun TaskChoice(label: String, values: List<String>, selected: String,
    displayValue: (String) -> String = { tr(it) }, onChoose: (String) -> Unit) {
    val index = values.indexOf(selected).coerceAtLeast(0)
    val items = values.map(displayValue)
    val select: (Int) -> Unit = { onChoose(values[it]) }
    if (liquidGlassEnabled()) {
        GlassDropdownPreference(select, items, index, tr(label), backdrop = LocalGlassState.current?.layer,
            insideMargin = rowMargin)
    } else {
        OverlayDropdownPreference(title = tr(label), items = items, selectedIndex = index,
            onSelectedIndexChange = select, insideMargin = rowMargin)
    }
}

@Composable
internal fun TaskDisclosure(title: String, value: String, onClick: () -> Unit) {
    ArrowPreference(title = title, insideMargin = rowMargin, onClick = onClick,
        endActions = { Text(value, Modifier.widthIn(max = 200.dp).padding(end = 8.dp), color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.55f), style = MiuixTheme.textStyles.body2, textAlign = androidx.compose.ui.text.style.TextAlign.End) })
}

@Composable
internal fun TaskExpansion(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    MotionDisclosure(visible) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun TaskDetailSection(title: String, summary: String? = null,
    modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    TaskCardGroup(modifier) {
        Row(Modifier.padding(start=16.dp,end=16.dp,top=16.dp,bottom=4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style=AppType.cardTitle)
            if (summary != null) Text(summary, style = AppType.caption, color = LocalExtra.current.secondary)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp).padding(top=6.dp,bottom=14.dp),
            verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
    }
}

@Composable
internal fun TaskAction(title: String, summary: String? = null, icon: ImageVector, onClick: () -> Unit) {
    ArrowPreference(title = title, summary = summary, onClick = onClick,
        insideMargin = PaddingValues(vertical = 9.dp),
        startAction = { Icon(icon, null, Modifier.padding(end = 12.dp).size(22.dp), tint = MiuixTheme.colorScheme.primary) })
}

@Composable
internal fun TaskModes(kind: TimeKind, onChange: (TimeKind) -> Unit) {
    val items = listOf(TimeKind.TIMED to tr("日期时间"), TimeKind.ALL_DAY to tr("全天"),
        TimeKind.RANGE to tr("起止时间"), TimeKind.NONE to tr("无截止时间"))
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
        val scroll = maxWidth < 315.dp * LocalDensity.current.fontScale || items.any { it.second.length > 5 }
        Row(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { (type, label) ->
                val active = type == kind
                Button(onClick = { if (!active) onChange(type) },
                    modifier = (if (scroll) Modifier else Modifier.weight(1f)).semantics { selected = active },
                    minHeight = 40.dp, minWidth = 0.dp, cornerRadius = 24.dp,
                    insideMargin = PaddingValues(horizontal = if (scroll) 14.dp else 2.dp),
                    colors = if (active) ButtonDefaults.buttonColorsPrimary()
                        else ButtonDefaults.buttonColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    Text(label, style = (if (active) AppType.cardTitle else AppType.body).copy(fontSize = 14.sp),
                        color = if (active) Color.White else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.60f))
                }
            }
        }
    }
}

@Composable
internal fun TaskTimeChip(value: String, onClick: (() -> Unit)? = null) {
    if (onClick == null) {
        Card(cornerRadius=18.dp, colors=CardDefaults.defaultColors(color=MiuixTheme.colorScheme.secondaryVariant),
            insideMargin=PaddingValues(horizontal=10.dp, vertical=4.dp)) {
            Text(value, style=AppType.body.copy(fontSize=15.sp))
        }
        return
    }
    Button(onClick = onClick, minWidth = 0.dp, minHeight = 32.dp, cornerRadius = 18.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
        Text(value, style = AppType.body.copy(fontSize = 15.sp))
    }
}

@Composable
internal fun TaskValueRow(label: String, value: String) {
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, Modifier.padding(end = 12.dp), style = taskFieldLabel())
        Text(value, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.60f))
    }
}

@Composable
internal fun taskFieldLabel() = MiuixTheme.textStyles.main.copy(fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
