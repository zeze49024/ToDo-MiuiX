@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*

@Composable fun TaskDetails(vm: TodoViewModel,item: Occurrence,onClose: ()->Unit,onEdit: ()->Unit,onDelete: ()->Unit,onComplete: ()->Unit) {
    val task=item.task();val c=LocalContext.current
    val motion=LocalAppMotion.current
    val pending=motion?.completing?.containsKey(item.id)==true
    var snooze by remember { mutableStateOf(false) }
    val open=item.state=="OPEN"
    FullPage("待办详情",onClose,compactHeader=true,action={
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            GlassButton(HeaderIcons.Edit,tr("编辑"),onEdit,enabled=!pending)
            GlassButton(
                icon=if(open) HeaderIcons.Ok else HeaderIcons.Undo,
                label=if(open) tr("完成") else tr("重新打开"),
                onClick=if(open) onComplete else ({ vm.change(item.id,TaskState.OPEN);onClose() }),
                enabled=!pending,accentIcon=true
            )
        }
    }) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=12.dp)
                .navigationBarsPadding(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height((pageTopSpace()-8.dp).coerceAtLeast(0.dp)))
                TaskCardGroup(Modifier.featureGuideAnchor("detail-title")) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(task.title,style=AppType.sheetTitle.copy(fontWeight=FontWeight.Bold))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(when(item.state) {
                                "COMPLETED" -> tr("已完成")
                                "SKIPPED" -> tr("已跳过")
                                else -> if(item.paused) tr("待完成 · 后续提醒已暂停") else tr("待完成")
                            },Modifier.weight(1f),style=AppType.taskMeta,color=MaterialTheme.colorScheme.primary)
                            Text(tr(when(task.kind) {
                                TimeKind.TIMED -> "日期时间"
                                TimeKind.ALL_DAY -> "全天"
                                TimeKind.RANGE -> "起止时间"
                                TimeKind.NONE -> "无截止时间"
                            }),style=AppType.taskMeta,color=LocalExtra.current.secondary)
                        }
                        if(item.ended!=null) ContentHint(tr("{0}于 {1}" ,if(item.state=="SKIPPED") tr("跳过") else tr("完成"),java.time.Instant.ofEpochMilli(item.ended).atZone(java.time.ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 HH:mm"))))
                }
                }
                if(task.kind!=TimeKind.NONE) {
                    TaskCardGroup(Modifier.featureGuideAnchor("detail-time")) {
                        if(task.kind==TimeKind.RANGE) TaskDateRow(tr("开始时间"),task.startDate,task.startTime)
                        if(task.kind==TimeKind.ALL_DAY) {
                            TaskDateRow(tr("待办日期"),task.date,null)
                            TaskDateRow(tr("全天提醒时间"),null,task.allDayReminder)
                        } else TaskDateRow(tr("截止时间"),task.date,task.time)
                    }
                    TaskCardGroup {
                        Box(Modifier.padding(horizontal=16.dp)) {
                            TaskValueRow(tr("重复规则"),tr(repeatLabel(task.repeat.kind)))
                        }
                    }
                }
                if(task.kind!=TimeKind.NONE || task.reminders.any { it.absoluteAt!=null }) TaskCardGroup {
                    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp)) {
                        TaskValueRow(tr("提醒方式"),if(task.mode==ReminderMode.ALARM) tr("强提醒") else tr("普通通知"))
                        task.reminders.forEach { point ->
                            TaskValueRow(tr("提醒时间"),cn.local.todo.reminder.reminderLabel(point,task.zone))
                        }
                        if(LocalFeatureGuide.current==null && item.state=="OPEN" && !item.paused) ReminderReadinessNote(task)
                        if(item.paused) ContentHint(tr("本期后续提醒已停止，可在下方恢复。"))
                    }
                }
                if(task.note.isNotBlank()) TaskCardGroup {
                    Box(Modifier.padding(16.dp)) { SelectionContainerCompat(task.note) }
                }
                if(task.priority>0 || task.category.isNotBlank() || task.tags.isNotEmpty()) TaskCardGroup {
                    Column(Modifier.padding(horizontal=16.dp)) {
                        if(task.priority>0) TaskValueRow(tr("优先级"),tr(listOf("未设置","低","中","高")[task.priority.coerceIn(0,3)]))
                        if(task.category.isNotBlank()) TaskValueRow(tr("分类"),task.category)
                        if(task.tags.isNotEmpty()) TaskValueRow(tr("标签"),task.tags.joinToString("  ") { "#$it" })
                    }
                }
                TaskFocusSection(vm,item)
                if(task.checklist.isNotEmpty()) TaskDetailSection(tr("子任务"),tr("{0} / {1} 已完成" ,task.checklist.count { it.done },task.checklist.size),modifier=Modifier) {
                    task.checklist.forEachIndexed { index,child ->
                        if(index>0) FormDivider()
                        CheckboxPreference(child.text,child.done,{ vm.run { vm.repo.checklist(item.id,child.id) } },
                            insideMargin=PaddingValues(vertical=8.dp))
                    }
                }
                if(task.attachments.isNotEmpty()) TaskDetailSection(tr("附件"),tr("{0} 个文件" ,task.attachments.size),modifier=Modifier) {
                    task.attachments.forEach { a -> AttachmentCard(a) { vm.run { withContext(Dispatchers.Main) { AttachmentStore(c).open(a) } } } }
                }
                if(item.state=="OPEN") {
                    TaskDetailSection(tr("提醒操作"),modifier=Modifier) {
                        Column {
                            TaskAction(tr("稍后提醒"),tr("延后本次提醒"),AppIcons.AlarmMuted,onClick={ snooze=true })
                            FormDivider()
                            TaskAction(tr("停止响铃"),tr("保留待办和后续提醒"),AppIcons.VolumeOff,onClick={ vm.run { vm.repo.stopRing(item.id) };onClose() })
                            FormDivider()
                            TaskAction(if(item.paused) tr("恢复本期后续提醒") else tr("停止本期后续提醒"),icon=if(item.paused) AppIcons.Play else AppIcons.Pause,onClick={ vm.run { if(item.paused) vm.repo.resume(item.id) else vm.repo.pause(item.id) };onClose() })
                            if(task.repeat.kind!=RepeatKind.NONE) { FormDivider();TaskAction(tr("跳过本期"),tr("后续重复仍继续"),AppIcons.JumpNext,onClick={ vm.change(item.id,TaskState.SKIPPED);onClose() }) }
                        }
                    }
                }
                MiuixButton(
                    onClick=onDelete,modifier=Modifier.fillMaxWidth(),enabled=!pending,
                    colors=MiuixButtonDefaults.buttonColors(color=MiuixTheme.colorScheme.error,contentColor=Color.White)
                ) {
                    Text(tr("删除待办"),color=Color.White,style=AppType.buttonLabel.copy(fontWeight=FontWeight.Bold))
                }
                Spacer(Modifier.height(8.dp))
            }
    }
    if(snooze) SnoozeDialog({ snooze=false }) { minutes,at -> vm.run { vm.repo.snooze(item.id,minutes,at) };snooze=false;onClose() }
}
@Composable private fun TaskDateRow(label:String,date:String?,time:String?) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),
        horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,Modifier.align(Alignment.CenterVertically).padding(end=8.dp),
            style=taskFieldLabel())
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            date?.let { TaskTimeChip(it.replace('-', '/')) }
            time?.let { TaskTimeChip(it) }
        }
    }
}
@Composable private fun SelectionContainerCompat(text: String) { androidx.compose.foundation.text.selection.SelectionContainer { Text(text,style=AppType.body) } }
@Composable fun AttachmentCard(a: Attachment,onOpen: ()->Unit) {
    val c=LocalContext.current;var image by remember(a.path) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(a.path) { if(a.mime.startsWith("image/")) image=withContext(Dispatchers.IO) {
        runCatching { val file=AttachmentStore(c).file(a);val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true };android.graphics.BitmapFactory.decodeFile(file.path,bounds)
            val sample=(maxOf(bounds.outWidth,bounds.outHeight)/600).coerceAtLeast(1)
            android.graphics.BitmapFactory.decodeFile(file.path,android.graphics.BitmapFactory.Options().apply { inSampleSize=sample })?.asImageBitmap()
        }.getOrNull()
    } }
    image?.let { Image(it,a.name,Modifier.fillMaxWidth().heightIn(max=160.dp).clickable(onClick=onOpen)) }
    TaskAction(a.name,tr("{0} KB · 点击打开",a.size/1024),AppIcons.File,onOpen)
}
@Composable fun SnoozeDialog(onClose: ()->Unit,onChoose: (Int,Long?)->Unit) {
    var value by remember { mutableIntStateOf(10) }
    var date by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    var time by remember { mutableStateOf(java.time.LocalTime.now().plusMinutes(10).format(cn.local.todo.i18n.appDateFormatter("HH:mm"))) }
    var error by remember { mutableStateOf("") }
    AppAlertDialog(onDismissRequest=onClose,title={ Text(tr("选择延后时间")) },text={ Column(Modifier.verticalScroll(rememberScrollState())) {
        FlowRow {
            listOf(5,10,30,60).forEach { n ->
                AppTextButton(onClick = { onChoose(n,null) }) { Text(tr("{0} 分" ,n)) }
            }
        }
        NumberField(tr("自定义分钟（最多 10080）"),value) { value=it }
        DateTimeField(tr("或指定日期与时间"),date,time) { day,t -> date=day;time=t?:time }
        AppTextButton({ val at=java.time.LocalDateTime.of(java.time.LocalDate.parse(date),java.time.LocalTime.parse(time)).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val diff=at-System.currentTimeMillis();if(diff>0 && diff<=10080*60000L) onChoose(((diff+59999)/60000).toInt(),at) else error=tr("请选择未来 7 天内的时间")
        }) { Text(tr("延后到指定时间")) }
        if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error,style=AppType.caption)
    } },confirmButton={ AppTextButton({ onChoose(value.coerceIn(1,10080),null) }) { Text(tr("按分钟延后")) } },dismissButton={ AppTextButton(onClose) { Text(tr("取消")) } })
}
