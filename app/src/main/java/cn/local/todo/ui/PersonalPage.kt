package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.*
import cn.local.todo.data.BackupStatusStore
import cn.local.todo.data.Occurrence
import cn.local.todo.reminder.capabilities
import java.time.*
import java.time.format.DateTimeFormatter

@Composable fun PersonalPage(vm: TodoViewModel,onClose: ()->Unit,onTrash: ()->Unit,onSettings: (String?)->Unit,onOpen: (Occurrence)->Unit={}) {
    val data by vm.personal.collectAsStateWithLifecycle()
    val context=LocalContext.current
    var caps by remember { mutableStateOf(capabilities(context)) }
    var backupAt by remember { mutableLongStateOf(BackupStatusStore(context).lastSuccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { caps=capabilities(context);backupAt=BackupStatusStore(context).lastSuccess() }
    val green=if(LocalExtra.current.dark) Color(0xFF90DFC0) else Color(0xFF237A5A)
    FullPage(tr("我的"),onClose) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal=20.dp).semantics { testTagsAsResourceId=true }.testTag("personal-page"),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(pageTopSpace()))
            Text(tr("本地数据概览"),style=AppType.sectionTitle)
            if(largeText()) Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Statistic("未完成",data.counts.unfinished,MaterialTheme.colorScheme.primary,"unfinished",Modifier.fillMaxWidth())
                Statistic(tr("累计完成"),data.counts.completed,green,"completed",Modifier.fillMaxWidth())
                Statistic("逾期",data.counts.overdue,MaterialTheme.colorScheme.error,"overdue",Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Statistic("未完成",data.counts.unfinished,MaterialTheme.colorScheme.primary,"unfinished",Modifier.weight(1f))
                Statistic(tr("累计完成"),data.counts.completed,green,"completed",Modifier.weight(1f))
                Statistic("逾期",data.counts.overdue,MaterialTheme.colorScheme.error,"overdue",Modifier.weight(1f))
            }
            ContentHint(tr("统计覆盖全部待办，不包含回收站；累计完成为当前保留的已完成事项。"))
            ContentSection(tr("完成热力图"),Icons.Outlined.CalendarMonth,tr("最近 12 个月 · 按实际完成日期统计"),Modifier.testTag("completion-heatmap-section")) {
                val heatmap=data.heatmap
                if(heatmap==null) Text(tr("正在加载完成记录…"),style=AppType.caption)
                else {
                    var dateKey by rememberSaveable {mutableStateOf(heatmap.end.toString())}
                    val date=LocalDate.parse(dateKey).coerceIn(heatmap.start,heatmap.end)
                    var limit by remember(date) {mutableIntStateOf(30)}
                    val flow=remember(date,limit) {vm.completedOn(date,limit)}
                    val rows by key(date) {flow.collectAsStateWithLifecycle(initialValue=emptyList())}
                    CompletionHeatmapChart(heatmap,date,{dateKey=it.toString()})
                    FormDivider()
                    Text(tr("当天完成 {0} 项" ,heatmap.count(date)),style=AppType.sectionLabel,color=green,modifier=Modifier.testTag("heatmap-day-count"))
                    when {
                        heatmap.count(date)==0->ContentHint(tr("这一天还没有完成记录。"))
                        rows.isEmpty()->ContentHint(tr("正在加载当天待办…"))
                        else->rows.forEach { item ->
                            val task=remember(item.content) {item.task()}
                            Row(Modifier.fillMaxWidth().testTag("heatmap-task-${item.id}").clickable {onOpen(item)}.heightIn(min=56.dp).padding(vertical=8.dp),
                                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle,null,Modifier.size(20.dp),tint=green)
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Text(task.title,style=AppType.body)
                                    Text(listOfNotNull(item.ended?.let {Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("HH:mm"))},
                                        item.category.takeIf(String::isNotBlank)).joinToString(" · "),style=AppType.caption,color=LocalExtra.current.secondary)
                                }
                                Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=LocalExtra.current.tertiary)
                            }
                        }
                    }
                    if(rows.size<heatmap.count(date) && rows.isNotEmpty()) AppTextButton({limit+=30},Modifier.fillMaxWidth().testTag("heatmap-load-more")) {Text(tr("查看更多（已显示 {0} 项）" ,rows.size))}
                }
            }
            ContentSection(tr("常用功能"),Icons.Outlined.Dashboard) {
                Box(Modifier.testTag("my-backup")) { ActionRow(tr("备份／恢复"),tr("保存或恢复完整本地数据"),Icons.Outlined.Backup,onClick={ onSettings("备份与恢复") }) }
                FormDivider()
                Box(Modifier.testTag("my-trash")) { ActionRow(tr("回收站"),tr("恢复删除的事项 · 保留 7 天"),Icons.Outlined.DeleteOutline,onClick=onTrash) }
                FormDivider()
                Box(Modifier.testTag("my-reminders")) { ActionRow(tr("提醒能力检查"),tr("检查权限并测试提醒"),Icons.Outlined.NotificationsActive,onClick={ onSettings("提醒能力检查") }) }
                FormDivider()
                Box(Modifier.testTag("my-settings")) { ActionRow(tr("设置"),tr("外观、提醒与数据管理"),Icons.Outlined.Settings,onClick={ onSettings(null) }) }
            }
            ContentSection(tr("提醒与备份状态"),Icons.Outlined.VerifiedUser) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(tr("普通提醒"),style=AppType.settingsLabel)
                    Text(if(caps.ordinaryReady) tr("已就绪") else tr("需检查"),style=AppType.sectionLabel,color=permissionStatusColor(caps.ordinaryReady))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(tr("强提醒"),style=AppType.settingsLabel)
                    Text(if(caps.strongReady) tr("已就绪") else tr("需检查"),style=AppType.sectionLabel,color=permissionStatusColor(caps.strongReady))
                }
                FormDivider()
                Text(tr("最近成功备份"),style=AppType.settingsLabel)
                Text(if(backupAt==0L) tr("暂无备份记录") else Instant.ofEpochMilli(backupAt).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 HH:mm")),
                    style=AppType.body,color=if(backupAt==0L) LocalExtra.current.secondary else green,modifier=Modifier.testTag("my-backup-status"))
                ContentHint(tr("从本版本起记录成功导出的备份；取消或失败不会更新记录。"))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Reusable statistic: semantic label, fitted prominent value and informational color. */
@Composable fun Statistic(label: String,value: Int,color: Color,key: String,modifier: Modifier=Modifier) {
    Surface(modifier.semantics(mergeDescendants=true) { contentDescription=tr("{0} {1} 项" ,tr(label),value) }.testTag("stat-$key"),shape=AppShape.card,color=MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal=12.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            Text(tr(label),style=AppType.sectionLabel,color=LocalExtra.current.secondary)
            val valueText=value.toString();val measure=rememberTextMeasurer();val density=LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width=measure.measure(valueText,AppType.dashboardCount,softWrap=false).size.width
                val scale=(with(density) { maxWidth.toPx() }/width.coerceAtLeast(1)).coerceAtMost(1f)
                Text(valueText,style=AppType.dashboardCount.copy(fontSize=(30*scale).coerceAtLeast(12f).sp,fontWeight=FontWeight.Bold),
                    color=color,maxLines=1,softWrap=false,modifier=Modifier.testTag("stat-value-$key"))
            }
            Text(tr("项"),style=AppType.caption,color=LocalExtra.current.secondary)
        }
    }
}
@Composable internal fun CompletionTrend(days: List<Pair<LocalDate,Int>>,color: Color) {
    val peak=(days.maxOfOrNull { it.second }?:0).coerceAtLeast(1)
    if(largeText()) {
        Column(Modifier.fillMaxWidth().testTag("completion-trend"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            days.forEach { (date,count) ->
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants=true) { contentDescription=tr("{0}月{1}日完成 {2} 项" ,date.monthValue,date.dayOfMonth,count) }) {
                    Text(tr("{0}月{1}日 · {2} 项" ,date.monthValue,date.dayOfMonth,count),style=AppType.body)
                    LinearProgressIndicator(progress={ count.toFloat()/peak },modifier=Modifier.fillMaxWidth().padding(top=6.dp).clearAndSetSemantics {},color=color)
                }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min=160.dp).testTag("completion-trend"),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.Bottom) {
        days.forEach { (date,count) ->
            Column(Modifier.weight(1f).semantics { contentDescription=tr("{0}月{1}日完成 {2} 项" ,date.monthValue,date.dayOfMonth,count) },horizontalAlignment=Alignment.CenterHorizontally) {
                Text(count.toString(),style=AppType.caption.copy(fontSize=11.sp,fontWeight=FontWeight.Bold),color=if(count>0) color else LocalExtra.current.tertiary,maxLines=1)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(108.dp),contentAlignment=Alignment.BottomCenter) {
                    Surface(Modifier.widthIn(max=28.dp).fillMaxWidth().height(if(count==0) 3.dp else (108f*count/peak).coerceAtLeast(6f).dp),
                        shape=RoundedCornerShape(topStart=6.dp,topEnd=6.dp),color=if(count==0) LocalExtra.current.divider else color.copy(alpha=.85f)) {}
                }
                Spacer(Modifier.height(8.dp))
                Text("${date.monthValue}/${date.dayOfMonth}",style=AppType.caption.copy(fontSize=11.sp),color=LocalExtra.current.secondary)
            }
        }
    }
}
