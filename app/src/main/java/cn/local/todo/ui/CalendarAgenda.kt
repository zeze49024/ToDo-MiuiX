package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.local.todo.data.Occurrence
import cn.local.todo.domain.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable fun CalendarDayHeading(day: LocalDate,count: Int) {
    Column(Modifier.fillMaxWidth().padding(top=8.dp,bottom=4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(cn.local.todo.i18n.localizedDate(day),style=AppType.calendarDayTitle)
            if(day==LocalDate.now()) Surface(shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer) {
                Text(tr("今天"),Modifier.padding(horizontal=9.dp,vertical=3.dp),style=AppType.navLabel,color=MaterialTheme.colorScheme.primary)
            }
        }
        Text(day.format(cn.local.todo.i18n.appDateFormatter("EEEE"))+tr(" · {0} 项安排" ,count),style=AppType.taskMeta,color=LocalExtra.current.secondary)
    }
}

/** The phone month and tablet right pane share the exact same agenda rows. */
fun LazyListScope.calendarAgenda(items: List<Occurrence>,day: LocalDate,onOpen: (Occurrence)->Unit,onComplete: (Occurrence)->Unit,onAdd: ()->Unit) {
    val allDay=items.filter { it.task().kind==TimeKind.ALL_DAY }
    val timed=agendaOrder(items.filter { it.task().kind!=TimeKind.ALL_DAY },day)
    if(items.isEmpty()) item(key="agenda-empty") {
        Surface(shape=AppShape.card,color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                IconTile(Icons.Outlined.EventAvailable)
                Text(tr("这一天还没有安排"),style=AppType.cardTitle)
                Text(tr("留一点时间给自己，也可以安排新的待办"),style=AppType.caption,color=LocalExtra.current.secondary)
                AppTextButton(onAdd) { Text(tr("为这天添加待办"),style=AppType.groupLabel) }
            }
        }
    }
    for((label,rows) in listOf("全天事项" to allDay,tr("定时事项") to timed)) {
        if(rows.isNotEmpty()) {
            item(key="agenda-section-$label") { CalendarAgendaSection(label,rows.size) }
            items(rows,key={ "agenda:${it.id}" }) { item ->
                CalendarAgendaRow(item,day,onOpen={ onOpen(item) },onComplete={ onComplete(item) },modifier=Modifier.animateItem())
            }
        }
    }
}

@Composable private fun CalendarAgendaSection(label: String,count: Int) {
    Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Icon(if(label=="全天事项") Icons.Outlined.WbSunny else Icons.Outlined.Schedule,null,Modifier.size(17.dp),tint=LocalExtra.current.secondary)
        Text(tr(label),style=AppType.calendarSection,color=MaterialTheme.colorScheme.onSurface)
        Text(count.toString(),style=AppType.taskMeta,color=LocalExtra.current.secondary)
    }
}

@Composable fun CalendarAgenda(items: List<Occurrence>,day: LocalDate,onOpen: (Occurrence)->Unit,onComplete: (Occurrence)->Unit,onAdd: ()->Unit,top: Dp,bottom: Dp,margin: Dp) {
    val rows=remember(items,day) { calendarTasks(items,day) }
    val scroll=rememberLazyListState()
    LaunchedEffect(day) { scroll.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.testTag("calendar-agenda"),state=scroll,
        contentPadding=PaddingValues(start=margin,end=margin,top=top,bottom=bottom),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item(key="agenda-date") { CalendarDayHeading(day,rows.size) }
        calendarAgenda(rows,day,onOpen,onComplete,onAdd)
    }
}

@Composable fun CalendarAgendaRow(item: Occurrence,day: LocalDate,onOpen: ()->Unit,onComplete: ()->Unit,modifier: Modifier=Modifier) {
    val task=remember(item.content) { item.task() };val clock=agendaClock(task,day)
    val motion=LocalAppMotion.current;val source="${LocalCardSource.current}:card:${item.id}"
    val pending=motion?.completing?.containsKey(item.id)==true
    val done=item.state=="COMPLETED" || (motion?.completing?.get(item.id)?:0f)>.15f
    val overdue=item.state=="OPEN" && item.due?.let { it<System.currentTimeMillis() }==true
    val timeColor=if(overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .985f else 1f,tween(AppMotion.Press),label="Agenda press")
    val timeWidth=(56f*LocalDensity.current.fontScale.coerceIn(1f,2f)).dp
    Row(modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top) {
        Column(Modifier.width(timeWidth).padding(top=17.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(clock.start,style=if(task.kind==TimeKind.ALL_DAY) AppType.groupLabel else AppType.calendarAgendaTime,color=if(task.kind==TimeKind.ALL_DAY) LocalExtra.current.secondary else timeColor)
            if(clock.end!=null) Text(clock.end,style=AppType.navLabel,color=LocalExtra.current.secondary)
        }
        Surface(onClick={ motion?.cardSource=source;onOpen() },enabled=!pending,interactionSource=interaction,shape=AppShape.card,color=MaterialTheme.colorScheme.surface,
            modifier=Modifier.weight(1f).motionAnchor("card:${item.id}",motion).graphicsLayer { scaleX=scale;scaleY=scale }
                .semantics { testTagsAsResourceId=true }.testTag("calendar-agenda-card-${item.id}")) {
            Column(Modifier.padding(start=16.dp,end=10.dp,top=8.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(task.title,Modifier.weight(1f).padding(top=10.dp),style=AppType.cardTitle,maxLines=2,overflow=TextOverflow.Ellipsis,
                        textDecoration=if(done) TextDecoration.LineThrough else null,color=if(done) LocalExtra.current.secondary else MaterialTheme.colorScheme.onSurface)
                    AppIconButton(onComplete,Modifier.size(48.dp),enabled=!pending) {
                        Icon(if(done) Icons.Outlined.CheckCircle else if(item.state=="SKIPPED") Icons.Outlined.SkipNext else Icons.Outlined.RadioButtonUnchecked,
                            if(item.state=="OPEN") tr("完成 {0}" ,task.title) else tr("重新打开 {0}" ,task.title),Modifier.size(22.dp),tint=if(done) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary)
                    }
                }
                if(task.note.isNotBlank()) Text(task.note,Modifier.padding(end=6.dp),style=AppType.taskMeta,color=LocalExtra.current.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(task.priority>0) PriorityBadge(task.priority)
                    if(task.category.isNotBlank()) MetaPill(task.category)
                    if(clock.crossDay) MetaPill(tr("跨日"))
                    if(task.mode==ReminderMode.ALARM) MetaPill(tr("强提醒"),Icons.Outlined.Alarm)
                    if(item.paused) MetaPill(tr("已暂停"))
                    if(overdue) Text(tr("已逾期"),Modifier.padding(vertical=3.dp),style=AppType.navLabel,color=MaterialTheme.colorScheme.error)
                    if(task.checklist.isNotEmpty()) Text(tr("{0}/{1} 子任务" ,task.checklist.count { it.done },task.checklist.size),Modifier.padding(vertical=3.dp),style=AppType.navLabel,color=LocalExtra.current.secondary)
                    if(task.repeat.kind!=RepeatKind.NONE) Icon(Icons.Outlined.Repeat,tr("重复待办"),Modifier.padding(top=4.dp).size(16.dp),tint=LocalExtra.current.secondary)
                }
            }
        }
    }
}
