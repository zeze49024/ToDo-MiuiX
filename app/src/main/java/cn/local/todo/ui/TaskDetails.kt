@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextDecoration
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*

@Composable fun TaskDetails(vm: TodoViewModel,item: Occurrence,onClose: ()->Unit,onEdit: ()->Unit,onDelete: ()->Unit,onComplete: ()->Unit) {
    val task=item.task();val c=LocalContext.current
    val motion=LocalAppMotion.current
    val pending=motion?.completing?.containsKey(item.id)==true
    var snooze by remember { mutableStateOf(false) }
    FullPage("待办详情",onClose,action={ GlassButton(Icons.Outlined.Edit,tr("编辑"),onEdit,enabled=!pending) }) {
        Column(Modifier.fillMaxSize().padding(horizontal=20.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                Spacer(Modifier.height(pageTopSpace()))
                FormCard(Modifier.featureGuideAnchor("detail-title")) {
                    Text(when(item.state) { "COMPLETED"->tr("已完成");"SKIPPED"->tr("已跳过");else->if(item.paused) tr("待完成 · 后续提醒已暂停") else tr("待完成") },modifier=Modifier,style=AppType.sectionLabel,color=MaterialTheme.colorScheme.primary)
                    Text(task.title,Modifier,style=AppType.detailTitle)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(task.priority>0) Box(Modifier) { PriorityBadge(task.priority) }
                        if(task.category.isNotBlank()) Box(Modifier) { MetaPill(task.category,Icons.Outlined.FolderOpen) }
                        if(task.repeat.kind!=RepeatKind.NONE) MetaPill(tr(repeatLabel(task.repeat.kind)),Icons.Outlined.Repeat)
                    }
                    if(task.tags.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        task.tags.forEach { Text("#$it",modifier=Modifier,style=AppType.caption,color=LocalExtra.current.secondary) }
                    }
                    if(item.ended!=null) ContentHint(tr("{0}于 {1}" ,if(item.state=="SKIPPED") tr("跳过") else tr("完成"),java.time.Instant.ofEpochMilli(item.ended).atZone(java.time.ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("yyyy年M月d日 HH:mm"))))
                }
                ContentSection(tr("时间与提醒"),Icons.Outlined.Schedule,modifier=Modifier.featureGuideAnchor("detail-time")) {
                    DetailValue(if(task.kind==TimeKind.RANGE) tr("开始至到期") else tr("到期时间"),taskTime(task),accent=true,valueModifier=Modifier)
                    FormDivider()
                    DetailValue(tr("提醒方式"),if(task.mode==ReminderMode.ALARM) tr("强提醒") else tr("普通通知"))
                    if(LocalFeatureGuide.current==null && item.state=="OPEN" && !item.paused) ReminderReadinessNote(task)
                    if(item.paused) ContentHint(tr("本期后续提醒已停止，可在下方恢复。"))
                    if(task.reminders.isNotEmpty()) {
                        Text(tr("提醒时间"),style=AppType.caption,color=LocalExtra.current.secondary)
                        task.reminders.forEach { point -> Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top) {
                            Icon(Icons.Outlined.NotificationsNone,null,Modifier.padding(top=3.dp).size(16.dp),tint=LocalExtra.current.secondary)
                            Text(cn.local.todo.reminder.reminderLabel(point,task.zone),style=AppType.taskMeta)
                        } }
                    }
                }
                TaskFocusSection(vm,item)
                if(task.note.isNotBlank()) ContentSection(tr("备注"),Icons.AutoMirrored.Outlined.Notes,modifier=Modifier) { SelectionContainerCompat(task.note) }
                if(task.checklist.isNotEmpty()) ContentSection(tr("子任务"),Icons.Outlined.Checklist,tr("{0} / {1} 已完成" ,task.checklist.count { it.done },task.checklist.size),modifier=Modifier) {
                    task.checklist.forEachIndexed { index,child ->
                        if(index>0) FormDivider()
                        Row(Modifier.fillMaxWidth().toggleable(value=child.done,role=Role.Checkbox,onValueChange={ vm.run { vm.repo.checklist(item.id,child.id) } }).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            Checkbox(child.done,null)
                            Text(child.text,Modifier.weight(1f),style=AppType.body,textDecoration=if(child.done) TextDecoration.LineThrough else null,color=if(child.done) LocalExtra.current.secondary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                if(task.attachments.isNotEmpty()) ContentSection(tr("附件"),Icons.Outlined.AttachFile,tr("{0} 个文件" ,task.attachments.size),modifier=Modifier) {
                    task.attachments.forEach { a -> AttachmentCard(a) { vm.run { withContext(Dispatchers.Main) { AttachmentStore(c).open(a) } } } }
                }
                if(item.state=="OPEN") {
                    ContentSection(tr("提醒操作"),Icons.Outlined.NotificationsNone,modifier=Modifier) {
                        Column {
                            ActionRow(tr("稍后提醒"),tr("延后本次提醒"),Icons.Outlined.Snooze,onClick={ snooze=true })
                            FormDivider()
                            ActionRow(tr("停止响铃"),tr("保留待办和后续提醒"),Icons.AutoMirrored.Outlined.VolumeOff,onClick={ vm.run { vm.repo.stopRing(item.id) };onClose() })
                            FormDivider()
                            ActionRow(if(item.paused) tr("恢复本期后续提醒") else tr("停止本期后续提醒"),icon=if(item.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,onClick={ vm.run { if(item.paused) vm.repo.resume(item.id) else vm.repo.pause(item.id) };onClose() })
                            if(task.repeat.kind!=RepeatKind.NONE) { FormDivider();ActionRow(tr("跳过本期"),tr("后续重复仍继续"),Icons.Outlined.SkipNext,onClick={ vm.change(item.id,TaskState.SKIPPED);onClose() }) }
                        }
                    }
                }
                FormCard(Modifier) { ActionRow(tr("删除待办"),icon=Icons.Outlined.DeleteOutline,onClick=onDelete,danger=true) }
                Spacer(Modifier.height(8.dp))
            }
            AppButton(if(item.state=="OPEN") onComplete else ({ vm.change(item.id,TaskState.OPEN);onClose() }),Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical=12.dp).heightIn(min=52.dp),enabled=!pending) {
                if(motion?.cardResult!=null) {
                    Icon(if(motion.cardResult=="已完成") Icons.Outlined.CheckCircle else Icons.Outlined.DeleteOutline,null,Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(motion?.cardResult?:if(pending) tr("正在处理…") else if(item.state=="OPEN") tr("完成") else tr("重新打开"))
            }
        }
    }
    if(snooze) SnoozeDialog({ snooze=false }) { minutes,at -> vm.run { vm.repo.snooze(item.id,minutes,at) };snooze=false;onClose() }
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
    Surface(onClick=onOpen,shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) { image?.let { Image(it,a.name,Modifier.fillMaxWidth().heightIn(max=160.dp)) }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.AttachFile,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) { Text(a.name,style=AppType.settingsLabel);Text(tr("{0} KB · 点击打开" ,a.size/1024),style=AppType.caption,color=LocalExtra.current.secondary) }
                Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=LocalExtra.current.secondary)
            }
        }
    }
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
