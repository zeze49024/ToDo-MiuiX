package cn.local.todo.ui

import cn.local.todo.i18n.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.app
import cn.local.todo.focus.*
import java.time.*

@Composable internal fun FocusHistoryPage(vm: TodoViewModel,onClose: ()->Unit) {
    val manager=LocalContext.current.app.focus
    val state=focusState(manager);val now=focusClock(manager,state)
    val day=focusDayNumbers(vm,state,now)
    var limit by rememberSaveable {mutableIntStateOf(20)}
    var selectedId by rememberSaveable {mutableStateOf<String?>(null)}
    val flow=remember(limit) {vm.repo.dao.observeFocusRecords(limit)}
    val rows by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    val records=remember(rows) {rows.map {it.record()}}
    val zone=ZoneId.systemDefault()
    val today=Instant.ofEpochMilli(now.wall).atZone(zone).toLocalDate()
    FullPage(tr("专注记录"),onClose) {
        val top=pageTopSpace()
        Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}.testTag("focus-history-page"),contentAlignment=Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max=760.dp).fillMaxWidth(),contentPadding=PaddingValues(start=20.dp,end=20.dp,top=top+8.dp,bottom=32.dp+WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item(key="summary") {FormCard {
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(32.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Column {Text(durationLabel(day.duration),style=AppType.dashboardCount);Text(tr("今日专注"),style=AppType.caption,color=LocalExtra.current.secondary)}
                        Column {Text("${day.completed}",style=AppType.dashboardCount,color=focusGreen());Text(tr("完整番茄数"),style=AppType.caption,color=LocalExtra.current.secondary)}
                    }
                }}
                if(records.isEmpty()) item(key="empty") {Column(Modifier.fillMaxWidth().padding(vertical=44.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.SelfImprovement,null,Modifier.size(32.dp),tint=MaterialTheme.colorScheme.primary)
                    Text(tr("从第一段专注开始"),style=AppType.cardTitle)
                    Text(tr("每一次投入，都值得被记录"),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
                }}
                val groups=records.groupBy {Instant.ofEpochMilli(it.ended).atZone(zone).toLocalDate()}
                groups.forEach {(date,list)->
                    item(key="day-$date") {Text(when(date) {today->tr("今天");today.minusDays(1)->tr("昨天");else->date.format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日"))},Modifier.padding(top=16.dp,bottom=4.dp),style=AppType.taskMeta,color=LocalExtra.current.secondary)}
                    list.forEach {record->item(key=record.id) {
                        Column {
                            Row(Modifier.fillMaxWidth().clickable(role=Role.Button) {selectedId=record.id}.testTag("focus-record-${record.id}").padding(vertical=14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top) {
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                    Text(record.title(),style=AppType.taskTitle)
                                    Text(Instant.ofEpochMilli(record.started).atZone(zone).format(cn.local.todo.i18n.appDateFormatter("HH:mm"))+"–"+Instant.ofEpochMilli(record.ended).atZone(zone).format(cn.local.todo.i18n.appDateFormatter("HH:mm")),style=AppType.caption,color=LocalExtra.current.secondary)
                                }
                                Column(Modifier.weight(.6f,fill=false),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                    Text(durationLabel(record.duration),style=AppType.taskMeta,textAlign=TextAlign.End)
                                    Surface(shape=RoundedCornerShape(6.dp),color=if(record.completed) focusGreen().copy(alpha=.12f) else MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Text(if(record.completed) tr("已完成") else tr("中断"),Modifier.padding(horizontal=7.dp,vertical=3.dp),style=AppType.caption,color=if(record.completed) focusGreen() else LocalExtra.current.secondary)
                                    }
                                }
                            }
                            FormDivider()
                        }
                    }}
                }
                if(rows.size==limit) item(key="more") {AppTextButton({limit+=20},Modifier.fillMaxWidth().testTag("focus-history-more")) {Text(tr("查看更多记录"))}}
            }
        }
    }
    records.firstOrNull {it.id==selectedId}?.let {record->FocusSheet(tr("专注记录"),{selectedId=null}) {
        Text(record.title(),style=AppType.sectionTitle)
        Text(Instant.ofEpochMilli(record.started).atZone(zone).format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 HH:mm")),style=AppType.taskMeta,color=LocalExtra.current.secondary)
        Text(tr("实际专注时长")+" · "+durationLabel(record.duration),style=AppType.body)
        Text(if(record.completed) tr("已完成") else tr("中断"),style=AppType.body,color=if(record.completed) focusGreen() else LocalExtra.current.secondary)
        if(record.round>0) Text(tr("第 {0} 轮",record.round),style=AppType.taskMeta)
        if(record.taskId!=null) {FormDivider();Text(tr("关联待办"),style=AppType.caption,color=LocalExtra.current.secondary);Text(record.taskTitle,style=AppType.body)}
        Text(tr("只记录投入的时间，不含暂停与休息"),style=AppType.caption,color=LocalExtra.current.secondary)
    }}
}
