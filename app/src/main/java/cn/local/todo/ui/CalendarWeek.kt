package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.local.todo.data.Occurrence
import cn.local.todo.domain.*
import java.time.LocalDate
import java.time.LocalTime

@Composable fun WeekTimeline(items: List<Occurrence>,monday: LocalDate,selected: LocalDate,calendar: WorkCalendar,onOpen: (Occurrence)->Unit,onComplete: (Occurrence)->Unit,onSelected: (LocalDate)->Unit) {
    val horizontal=rememberScrollState();val timeline=rememberScrollState();val density=LocalDensity.current
    val fontScale=density.fontScale.coerceAtLeast(1f)
    val axis=(48f*fontScale.coerceAtMost(1.6f)).dp;val hourHeight=(64f*fontScale).dp
    // Leave room below midnight for the full readable surface of a late point.
    // Its top remains at its actual time; no task time is changed.
    val timelineHeight=hourHeight*24+hourHeight*70/60
    var group by remember { mutableStateOf(emptyList<Occurrence>()) }
    var groupDay by remember { mutableStateOf(selected) }
    var groupTitle by remember { mutableStateOf("") }
    val days=remember(monday) { (0..6).map { monday.plusDays(it.toLong()) } }
    val blocks=remember(items,monday) { days.associateWith { placeWeekBlocks(weekBlocks(items,it)) } }
    val allDay=remember(items,monday) { days.associateWith { day -> calendarTasks(items,day).filter { it.task().kind==TimeKind.ALL_DAY } } }
    val maxAllDay=allDay.values.maxOf { it.size }
    val allDayHeight=(maxAllDay.coerceIn(1,3)*58f*fontScale+12+if(maxAllDay>3) 44*fontScale else 0f).dp
    val motion=LocalAppMotion.current;val source=LocalCardSource.current
    fun open(item: Occurrence) { motion?.cardSource="$source:card:${item.id}";onOpen(item) }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(AppShape.card).background(MaterialTheme.colorScheme.surface)
        .semantics { testTagsAsResourceId=true }.testTag("calendar-week")) {
        val dayWidth=if(LocalPaneLayout.current.wide && fontScale<=1.2f) ((maxWidth-axis)/7).coerceAtLeast(72.dp)
            else maxOf((maxWidth-axis)/3,(104f*fontScale).dp)
        val contentWidth=dayWidth*7
        LaunchedEffect(monday,dayWidth,hourHeight) {
            val first=(blocks.values.flatten().minOfOrNull { it.block.start/60 }?:LocalTime.now().hour)-1
            timeline.scrollTo(with(density) { (hourHeight*first.coerceIn(0,20)).roundToPx() })
            horizontal.scrollTo(with(density) { (dayWidth*(selected.dayOfWeek.value-2).coerceAtLeast(0)).roundToPx() })
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha=.65f))) {
                Box(Modifier.width(axis).heightIn(min=(82f*fontScale).dp),contentAlignment=Alignment.Center) { Text(tr("日期"),style=AppType.navLabel,color=LocalExtra.current.secondary) }
                Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                    days.forEachIndexed { index,day ->
                        val chosen=day==selected;val today=day==LocalDate.now();val cal=calendar.years[day.year]
                        Column(Modifier.width(dayWidth).heightIn(min=(82f*fontScale).dp)
                            .background(if(chosen) MaterialTheme.colorScheme.primaryContainer.copy(alpha=.6f) else Color.Transparent)
                            .semantics { testTagsAsResourceId=true;this.selected=chosen }.testTag("week-date-$day")
                            .clickable { onSelected(day) }.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(cn.local.todo.i18n.weekdayLabel(day.dayOfWeek),style=AppType.navLabel,color=LocalExtra.current.secondary)
                            Text("${day.monthValue}/${day.dayOfMonth}",style=AppType.cardTitle,color=if(chosen || today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            val mark=when { cal==null->tr("未确认");day.toString() in cal.working->tr("调休上班");day.toString() in cal.holidays->tr("法定休假");day.dayOfWeek.value>5->tr("周末");else->"" }
                            if(mark.isNotEmpty()) Text(mark,style=AppType.navLabel,color=LocalExtra.current.secondary)
                        }
                    }
                }
            }
            HorizontalDivider(color=LocalExtra.current.divider.copy(alpha=.65f))
            Row(Modifier.fillMaxWidth().height(allDayHeight)) {
                Box(Modifier.width(axis).fillMaxHeight(),contentAlignment=Alignment.TopCenter) { Text(tr("全天"),Modifier.padding(top=18.dp),style=AppType.navLabel,color=LocalExtra.current.secondary) }
                Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                    days.forEach { day ->
                        Column(Modifier.width(dayWidth).fillMaxHeight().padding(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            val events=allDay[day].orEmpty()
                            if(events.isEmpty()) Text("—",Modifier.fillMaxWidth().padding(top=14.dp).wrapContentWidth(),style=AppType.taskMeta,color=LocalExtra.current.tertiary)
                            events.take(3).forEach { item ->
                                Surface(onClick={ open(item) },color=MaterialTheme.colorScheme.primaryContainer,shape=RoundedCornerShape(10.dp),modifier=Modifier.fillMaxWidth().height((54f*fontScale).dp)) {
                                    Text(item.task().title,Modifier.padding(8.dp),style=AppType.calendarEvent,maxLines=2,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurface)
                                }
                            }
                            if(events.size>3) AppTextButton({ group=events;groupDay=day;groupTitle=tr("全天 · {0} 项待办" ,events.size) },Modifier.fillMaxWidth().height((44*fontScale).dp),contentPadding=PaddingValues(2.dp)) {
                                Text(tr("+{0} 项" ,events.size-3),style=AppType.navLabel)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color=LocalExtra.current.divider)
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.width(axis).height(420.dp).verticalScroll(timeline)) {
                    Column(Modifier.height(timelineHeight)) {
                        repeat(24) { hour -> Box(Modifier.height(hourHeight).fillMaxWidth()) {
                            Text("%02d:00".format(hour),Modifier.fillMaxWidth().padding(top=4.dp).wrapContentWidth(),style=AppType.navLabel,color=LocalExtra.current.secondary)
                        } }
                        Text("24:00",Modifier.fillMaxWidth().padding(top=4.dp).wrapContentWidth(),style=AppType.navLabel,color=LocalExtra.current.secondary)
                    }
                }
                Box(Modifier.weight(1f).height(420.dp).horizontalScroll(horizontal).verticalScroll(timeline)
                    .semantics { testTagsAsResourceId=true }.testTag("week-time-grid")) {
                    Box(Modifier.width(contentWidth).height(timelineHeight)) {
                        days.forEachIndexed { index,day ->
                            if(day==selected) Box(Modifier.offset(x=dayWidth*index).width(dayWidth).fillMaxHeight().background(MaterialTheme.colorScheme.primary.copy(alpha=.035f)))
                            if(index>0) VerticalDivider(Modifier.offset(x=dayWidth*index).fillMaxHeight(),color=LocalExtra.current.divider.copy(alpha=.55f))
                        }
                        repeat(25) { hour -> HorizontalDivider(Modifier.offset(y=hourHeight*hour),color=LocalExtra.current.divider.copy(alpha=.65f)) }
                        days.forEachIndexed { index,day -> blocks[day].orEmpty().forEach { placement ->
                            val block=placement.block;val width=(dayWidth-8.dp)/placement.columns
                            val height=hourHeight*(maxOf(block.end,block.start+70)-block.start)/60
                            Surface(onClick={ if(block.items.size==1) open(block.items.first()) else {
                                group=block.items;groupDay=day
                                groupTitle=(if(block.start==block.end) block.items.first().task().time else tr("重叠安排"))+tr(" · {0} 项待办" ,block.items.size)
                            } },color=MaterialTheme.colorScheme.primaryContainer,shape=RoundedCornerShape(10.dp),
                                modifier=Modifier.offset(x=dayWidth*index+4.dp+width*placement.column,y=hourHeight*block.start/60).width(width-3.dp).height(height)
                                    .semantics { testTagsAsResourceId=true }.testTag("week-event-${block.items.first().id}")) {
                                Row(Modifier.fillMaxSize()) {
                                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary.copy(alpha=.7f)))
                                    Column(Modifier.padding(7.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                        Text(if(block.items.size==1) block.items.first().task().title else tr("{0} 项待办" ,block.items.size),style=AppType.calendarEvent,maxLines=2,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurface)
                                        fun clock(minutes:Int)=if(minutes==1440) "24:00" else "%02d:%02d".format(minutes/60,minutes%60)
                                        val time=if(block.items.size>1) AgendaClock(clock(block.start),if(block.end>block.start) clock(block.end) else null) else agendaClock(block.items.first().task(),day)
                                        Text(time.start+if(time.end!=null) "–${time.end}" else "",style=AppType.navLabel,maxLines=1,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        } }
                    }
                }
            }
        }
    }
    if(group.isNotEmpty()) AppAlertDialog(onDismissRequest={ group=emptyList() },title={ Text(groupTitle) },text={
        Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            group.forEach { item -> CalendarAgendaRow(item,groupDay,onOpen={ group=emptyList();open(item) },onComplete={ group=emptyList();onComplete(item) }) }
        }
    },confirmButton={ AppTextButton({ group=emptyList() }) { Text(tr("关闭")) } })
}
