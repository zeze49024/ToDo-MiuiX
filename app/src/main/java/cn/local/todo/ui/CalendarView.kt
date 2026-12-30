package cn.local.todo.ui

import cn.local.todo.i18n.tr
import top.yukonga.miuix.kmp.blur.layerBackdrop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import cn.local.todo.app
import cn.local.todo.data.Occurrence
import cn.local.todo.domain.WorkCalendar
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

@Composable fun CalendarPage(items: List<Occurrence>,month: Boolean,onMode: (Boolean)->Unit,onOpen: (Occurrence)->Unit,onComplete: (Occurrence)->Unit,selected: LocalDate,onSelected: (LocalDate)->Unit,showDaily: Boolean,top: Dp,bottom: Dp,margin: Dp,onAdd: ()->Unit,searchRow: (@Composable ()->Unit)?=null,results: HomeMatches?=null) {
    val c=LocalContext.current;var calendar by remember { mutableStateOf(WorkCalendar(emptyMap())) }
    LaunchedEffect(Unit) { calendar=c.app.repository.calendar() }
    val monday=selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weeks=remember(selected.year,selected.month) { monthWeeks(selected) }
    val counts=remember(items,weeks) { calendarCounts(items,weeks.flatten()) }
    val daily=remember(items,selected) { calendarTasks(items,selected) }
    val scroll=rememberLazyListState()
    // Month and agenda share one scroll surface; period changes return to its controls.
    LaunchedEffect(month,selected.year,selected.month,monday.takeIf { !month }) { scroll.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.testTag("calendar-page"),state=scroll,
        contentPadding=PaddingValues(start=margin,end=margin,top=top,bottom=bottom),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(searchRow!=null) item(key="calendar-search") { searchRow() }
        if(results!=null) {
            item { results.Heading() }
            items(results.rows,key={it.id}) { results.Row(it) }
            return@LazyColumn
        }
        item(key="calendar-controls") { CalendarControls(month,onMode,{ onSelected(LocalDate.now()) }) }
        if(month) {
            item(key="calendar-month") { MonthCard(selected,weeks,counts,calendar,onSelected) }
            if(showDaily) {
                item(key="agenda-date") { CalendarDayHeading(selected,daily.size) }
                calendarAgenda(daily,selected,onOpen,onComplete,onAdd)
            }
        } else {
            item(key="calendar-week-heading") {
                Surface(shape=AppShape.card,color=MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        CalendarPeriodHeading(selected,false,onSelected)
                        Text(tr("{0}月{1}日 — {2}月{3}日" ,monday.monthValue,monday.dayOfMonth,monday.plusDays(6).monthValue,monday.plusDays(6).dayOfMonth),style=AppType.taskMeta,color=LocalExtra.current.secondary)
                    }
                }
            }
            item(key="calendar-week") { WeekTimeline(items,monday,selected,calendar,onOpen,onComplete,onSelected) }
            item(key="calendar-week-hint") { Text(tr("左右滑动查看整周 · 点击事项查看详情"),style=AppType.caption,color=LocalExtra.current.secondary) }
        }
    }
}

@Composable internal fun CalendarControls(month: Boolean,onMode: (Boolean)->Unit,onToday: ()->Unit) {
    FlowRow(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        // The calendar sits inside the page recording layer. Never sample that layer from itself.
        val track=if(glassRendering()!=GlassRendering.SOLID) top.yukonga.miuix.kmp.blur.rememberLayerBackdrop(
            backgroundColor=MaterialTheme.colorScheme.background) else null
        val labels=listOf(tr("月"),tr("周"))
        val selected=if(month) 0 else 1
        val modeModifier=Modifier.width(136.dp).semantics {testTagsAsResourceId=true}.testTag("calendar-mode-switch")
        val choose:(Int)->Unit={onMode(it==0)}
        if(track!=null) Box(modeModifier) {
            Box(Modifier.matchParentSize().layerBackdrop(track).background(MaterialTheme.colorScheme.background))
            top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow(labels,selected,choose,track,Modifier.fillMaxWidth())
        }
        else top.yukonga.miuix.kmp.basic.TabRow(labels,selected,choose,modeModifier)
        @Composable fun todayAction() {
            AppTextButton(onToday,Modifier.heightIn(min=48.dp).semantics { testTagsAsResourceId=true }.testTag("calendar-today"),contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp)) {
                Icon(AppIcons.Date,null,Modifier.size(17.dp));Spacer(Modifier.width(6.dp));Text(tr("今天"),style=AppType.groupLabel)
            }
        }
        if(liquidGlassEnabled()) todayAction() else Glass(LocalGlassState.current,AppShape.control) {todayAction()}
    }
}

@Composable private fun CalendarPeriodHeading(selected: LocalDate,month: Boolean,onSelected: (LocalDate)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(tr("{0} 年" ,selected.year),style=AppType.taskMeta,color=LocalExtra.current.secondary)
            Text(cn.local.todo.i18n.monthLabel(selected.month),style=AppType.calendarMonthTitle)
        }
        GlassButton(AppIcons.ChevronBackward,tr("上一{0}" ,if(month) tr("月") else tr("周")),{ onSelected(if(month) selected.minusMonths(1) else selected.minusWeeks(1)) })
        GlassButton(AppIcons.ChevronForward,tr("下一{0}" ,if(month) tr("月") else tr("周")),{ onSelected(if(month) selected.plusMonths(1) else selected.plusWeeks(1)) })
    }
}

@Composable private fun MonthCard(selected: LocalDate,weeks: List<List<LocalDate>>,counts: Map<LocalDate,Int>,calendar: WorkCalendar,onSelected: (LocalDate)->Unit) {
    val fontScale=LocalDensity.current.fontScale
    Surface(shape=AppShape.card,color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth().semantics { testTagsAsResourceId=true }.testTag("calendar-month")) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gridWidth=maxOf(maxWidth-24.dp,(7*40f*fontScale.coerceAtLeast(1f)).dp)
        Column(Modifier.padding(horizontal=12.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Box(Modifier.padding(horizontal=4.dp)) { CalendarPeriodHeading(selected,true,onSelected) }
            HorizontalDivider(color=LocalExtra.current.divider.copy(alpha=.65f))
            Column(Modifier.horizontalScroll(rememberScrollState())) {
            Column(Modifier.width(gridWidth),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                java.time.DayOfWeek.entries.map {cn.local.todo.i18n.weekdayLabel(it)}.forEachIndexed { index,label ->
                    Text(label,Modifier.weight(1f).wrapContentWidth().padding(vertical=3.dp),style=AppType.navLabel,color=if(index>=5) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary)
                }
            }
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                weeks.forEach { week -> Row(Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        val chosen=day==selected;val today=day==LocalDate.now();val count=counts[day]?:0
                        val year=calendar.years[day.year]
                        val holiday=when { year==null->"";day.toString() in year.working->"班";day.toString() in year.holidays->"休";else->"" }
                        val label=day.format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 EEEE"))+tr("，{0} 项待办" ,count)+if(holiday.isBlank()) "" else "，${if(holiday=="班") tr("调休上班") else tr("法定休假")}"
                        Column(Modifier.weight(1f).heightIn(min=(56f*fontScale.coerceAtLeast(1f)).dp).clip(RoundedCornerShape(16.dp))
                            .background(if(chosen) MaterialTheme.colorScheme.primaryContainer.copy(alpha=.65f) else Color.Transparent)
                            .semantics(mergeDescendants=true) { testTagsAsResourceId=true;contentDescription=label;this.selected=chosen;stateDescription=if(today) tr("今天") else "" }
                            .testTag("calendar-date-$day").clickable { onSelected(day) }.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                            Box(Modifier.clearAndSetSemantics {}.size((30f*fontScale.coerceAtLeast(1f)).dp).clip(CircleShape).background(if(chosen) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .then(if(today && !chosen) Modifier.border(1.dp,MaterialTheme.colorScheme.primary,CircleShape) else Modifier),contentAlignment=Alignment.Center) {
                                Text(day.dayOfMonth.toString(),style=AppType.calendarDate,color=if(chosen) MaterialTheme.colorScheme.onPrimary else if(day.month!=selected.month) LocalExtra.current.tertiary else if(today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            }
                            Row(Modifier.clearAndSetSemantics {}.heightIn(min=(18f*fontScale).dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                                if(count>0) Surface(shape=RoundedCornerShape(6.dp),color=MaterialTheme.colorScheme.primaryContainer.copy(alpha=.7f)) {
                                    Text(if(count>99) "99+" else count.toString(),Modifier.padding(horizontal=4.dp),style=AppType.navLabel,color=MaterialTheme.colorScheme.primary,maxLines=1)
                                }
                                if(holiday.isNotEmpty()) Text(tr(holiday),style=AppType.navLabel,color=if(holiday=="班") LocalExtra.current.secondary else MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                } }
            }
            }
            }
        }
        }
    }
}
