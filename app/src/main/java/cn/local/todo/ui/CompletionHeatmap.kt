package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.app.DatePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import cn.local.todo.data.CompletionHeatmap
import kotlinx.coroutines.flow.first
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.floor

/** A single canvas keeps a year of cells inexpensive. Date controls are the
 * large-touch-target, keyboard and screen-reader alternative to the dense grid. */
@Composable fun CompletionHeatmapChart(data: CompletionHeatmap,selected: LocalDate,onSelect: (LocalDate)->Unit) {
    val dark=LocalExtra.current.dark
    val green=if(dark) Color(0xFF90DFC0) else Color(0xFF237A5A)
    val colors=if(dark) listOf(Color(0xFF253748),Color(0xFF315C4E),Color(0xFF438A6C),Color(0xFF65B793),Color(0xFF90DFC0))
        else listOf(Color(0xFFEDF2F3),Color(0xFFC6E8D8),Color(0xFF89CAAA),Color(0xFF4E9F7B),Color(0xFF237A5A))
    val secondary=LocalExtra.current.secondary
    val context=LocalContext.current
    val density=LocalDensity.current
    val textMeasurer=rememberTextMeasurer()
    val labelStyle=AppType.caption.copy(fontSize=11.sp,color=secondary)
    val scroll=rememberScrollState()
    val format=remember {cn.local.todo.i18n.appDateFormatter("yyyy.M.d")}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
        Text(tr("{0} 项完成" ,data.total),style=AppType.sectionTitle,color=green)
        Text(tr("活跃 {0} 天" ,data.activeDays),style=AppType.caption,color=secondary)
    }
    Text("${data.start.format(format)} — ${data.end.format(format)}",style=AppType.caption,color=secondary)
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("completion-heatmap")) {
        val gap=3.dp
        val weekdayWidth=(24*density.fontScale.coerceAtMost(2f)).dp
        val viewport=(maxWidth-weekdayWidth-6.dp).coerceAtLeast(1.dp)
        val cell=if(maxWidth>=600.dp && density.fontScale<1.5f)
            ((viewport-gap*(data.weeks-1))/data.weeks).coerceIn(9.dp,18.dp)
            else if(density.fontScale>=1.5f) 20.dp else 16.dp
        val cellHeight=maxOf(cell,(12*density.fontScale+3).dp)
        val headerHeight=(16*density.fontScale).dp
        val chartWidth=cell*data.weeks+gap*(data.weeks-1)
        val chartHeight=cellHeight*7+gap*6
        LaunchedEffect(data.end,viewport) {
            // Show the most recent weeks initially. Keep a user's position while
            // counts refresh; only a changed date range or window resets it.
            withFrameNanos { }
            snapshotFlow {scroll.maxValue}.first {it!=Int.MAX_VALUE}
            scroll.scrollTo(scroll.maxValue)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Column(Modifier.width(weekdayWidth).clearAndSetSemantics {}) {
                Spacer(Modifier.height(headerHeight+8.dp))
                listOf("一","","三","","五","","日").forEachIndexed { index,label ->
                    Box(Modifier.height(cellHeight).fillMaxWidth(),contentAlignment=Alignment.CenterStart) {
                        Text(if(label.isBlank()) "" else cn.local.todo.i18n.weekdayLabel(java.time.DayOfWeek.of(index+1)),style=labelStyle)
                    }
                    if(index<6) Spacer(Modifier.height(gap))
                }
            }
            Column(Modifier.weight(1f).horizontalScroll(scroll).testTag("completion-heatmap-scroll")) {
                Canvas(Modifier.width(chartWidth).height(headerHeight).clearAndSetSemantics {}) {
                    val pitch=(cell+gap).toPx()
                    var previous: YearMonth?=null
                    repeat(data.weeks) { week ->
                        val date=maxOf(data.start,data.gridStart.plusDays(week*7L))
                        val month=YearMonth.from(date)
                        if(month!=previous) {
                            val label=textMeasurer.measure(date.month.getDisplayName(java.time.format.TextStyle.SHORT,cn.local.todo.i18n.Localizer.locale),labelStyle,softWrap=false)
                            drawText(label,topLeft=Offset((week*pitch).coerceAtMost((size.width-label.size.width).coerceAtLeast(0f)),0f))
                        }
                        previous=month
                    }
                }
                Spacer(Modifier.height(8.dp))
                Canvas(Modifier.width(chartWidth).height(chartHeight).testTag("completion-heatmap-grid")
                    .semantics {
                        contentDescription=tr("完成热力图，最近12个月共完成 {0} 项。可使用下方日期按钮选择日期。" ,data.total)
                        stateDescription=tr("已选择 {0}，完成 {1} 项" ,selected,data.count(selected))
                    }.pointerInput(data.start,data.end,cell,cellHeight) {
                        val pitchX=(cell+gap).toPx();val pitchY=(cellHeight+gap).toPx()
                        detectTapGestures { point ->
                            val week=floor(point.x/pitchX).toInt();val day=floor(point.y/pitchY).toInt()
                            if(week in 0 until data.weeks && day in 0..6 && point.x%pitchX<cell.toPx() && point.y%pitchY<cellHeight.toPx()) {
                                val date=data.gridStart.plusDays(week*7L+day)
                                if(date in data.start..data.end) onSelect(date)
                            }
                        }
                    }) {
                    val pitchX=(cell+gap).toPx();val pitchY=(cellHeight+gap).toPx()
                    repeat(data.weeks) { week -> repeat(7) { day ->
                        val date=data.gridStart.plusDays(week*7L+day)
                        if(date in data.start..data.end) {
                            val origin=Offset(week*pitchX,day*pitchY)
                            val bounds=Size(cell.toPx(),cellHeight.toPx())
                            val radius=CornerRadius(minOf(3.dp.toPx(),cell.toPx()/4))
                            drawRoundRect(colors[CompletionHeatmap.level(data.count(date))],origin,bounds,radius)
                            if(date==selected) drawRoundRect(green,origin+Offset(1.dp.toPx(),1.dp.toPx()),
                                Size((bounds.width-2.dp.toPx()).coerceAtLeast(0f),(bounds.height-2.dp.toPx()).coerceAtLeast(0f)),radius,style=Stroke(2.dp.toPx()))
                        }
                    } }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {contentDescription=tr("颜色从浅到深表示：0项、1项、2至3项、4至7项、8项及以上")},
        horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.End),verticalAlignment=Alignment.CenterVertically) {
        Text(tr("少"),style=AppType.caption,color=secondary)
        colors.forEach {Box(Modifier.size(12.dp).background(it,androidx.compose.foundation.shape.RoundedCornerShape(3.dp)))}
        Text(tr("多"),style=AppType.caption,color=secondary)
    }
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        AppTextButton({
            DatePickerDialog(context,{_,y,m,d -> onSelect(LocalDate.of(y,m+1,d))},selected.year,selected.monthValue-1,selected.dayOfMonth).apply {
                datePicker.minDate=data.start.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                datePicker.maxDate=data.end.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.show()
        },Modifier.heightIn(min=48.dp).testTag("heatmap-date-picker")) {
            Icon(Icons.Outlined.CalendarMonth,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp))
            Text(selected.format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日")),style=AppType.sectionLabel)
        }
        AppIconButton({onSelect(selected.minusDays(1))},Modifier.testTag("heatmap-previous-day"),enabled=selected>data.start) {Icon(Icons.AutoMirrored.Outlined.ArrowBack,tr("前一天"))}
        AppIconButton({onSelect(selected.plusDays(1))},Modifier.testTag("heatmap-next-day"),enabled=selected<data.end) {Icon(Icons.AutoMirrored.Outlined.ArrowForward,tr("后一天"))}
    }
}
