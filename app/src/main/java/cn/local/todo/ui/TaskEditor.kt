@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextField as MiuixField
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*
import java.time.*

@Composable fun TaskEditor(vm: TodoViewModel,item: Occurrence?,initialCategory: String="",initialTags: List<String> = emptyList(),initialDate: String?=null,active: Boolean=true,editorKey: String=item?.id?:"new",initialStrong: Boolean?=null,onClose: ()->Unit) {
    val settings by vm.settings.collectAsState();val c=pickerContext();val scope=rememberCoroutineScope()
    val motion=LocalAppMotion.current
    val guide=LocalFeatureGuide.current
    val sessionKey=editorKey
    val restored=remember(sessionKey) { if(guide==null) vm.editorSnapshot(sessionKey) else null }
    var finished by remember { mutableStateOf(false) }
    fun finishEditor() { finished=true;if(guide==null) vm.clearEditor();onClose() }
    val initial=remember(item?.id) { restored?.initial?:item?.task()?:TaskContent("",category=initialCategory,tags=initialTags,date=initialDate?:LocalDate.now().toString(),time=LocalTime.now().plusHours(1).withSecond(0).withNano(0).toString(),allDayReminder=settings.allDayTime,mode=if(initialStrong?:settings.defaultStrong) ReminderMode.ALARM else ReminderMode.NOTIFICATION) }
    val draftSaver=remember { Saver<TaskContent,String>(save={ Codec.encodeToString(it) },restore={ Codec.decodeFromString<TaskContent>(it) }) }
    var draft by rememberSaveable(stateSaver=draftSaver) { mutableStateOf(guide?.draft?:restored?.draft?:initial) };var future by rememberSaveable { mutableStateOf(restored?.future?:false) }
    LaunchedEffect(guide?.draft) { if(guide!=null) draft=guide.draft }
    var error by remember { mutableStateOf("") };var saving by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) };var checkText by remember { mutableStateOf("") }
    var lead by remember { mutableStateOf("10") };var anchor by remember { mutableStateOf("DUE") }
    var absoluteDate by remember { mutableStateOf(LocalDate.now().toString()) };var absoluteTime by remember { mutableStateOf("09:00") }
    var preview by remember { mutableStateOf(Generation(emptyList())) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch { saving=true;try {
            val files=withContext(Dispatchers.IO) { uris.map { AttachmentStore(c).import(it) } }
            draft=draft.copy(attachments=draft.attachments+files)
        } catch(e:Exception) { error=e.message?:tr("附件添加失败") } finally { saving=false } }
    }
    LaunchedEffect(draft.date,draft.repeat) { preview=withContext(Dispatchers.IO) { runCatching { RecurrenceEngine.preview(draft,vm.repo.calendar()) }.getOrDefault(Generation(emptyList())) } }
    fun close() { if(draft!=initial) discard=true else finishEditor() }
    var showReminder by rememberSaveable { mutableStateOf(false) }
    var showRepeat by rememberSaveable { mutableStateOf(false) }
    var moreOptions by rememberSaveable { mutableStateOf(false) }
    var permissionGuide by rememberSaveable { mutableStateOf(restored?.permissionGuide?:false) }
    var saveAfterGuide by rememberSaveable { mutableStateOf(restored?.saveAfterGuide?:false) }
    SideEffect { if(guide==null && active && !saving && !finished) vm.rememberEditor(EditorSnapshot(sessionKey,initial,draft,future,permissionGuide,saveAfterGuide)) }
    suspend fun performSave() {
                saving=true;error=""
                try {
                    if(guide!=null) {
                        draft.validate();guide.draft=draft;guide.created=true;motion?.created?.set(FeatureGuideSession.EXAMPLE_ID,true);finishEditor();return
                    }
                    draft.validate();val savedId=withContext(Dispatchers.IO) { val id=if(item==null) vm.repo.create(draft) else { vm.repo.edit(item.id,draft,future);item.id }
                        vm.repo.settings.update { it.copy(tags=(it.tags+draft.tags).distinct()) }
                        id
                    }
                    if(item==null) motion?.created?.set(savedId,true)
                    val caps=capabilities(c)
                    val issues=if(draft.kind==TimeKind.NONE || draft.reminders.isEmpty()) emptyList() else caps.issues(draft.mode)
                    vm.messages.emit(if(issues.isEmpty()) tr("已保存") else tr("待办已保存；{0}：{1}" ,if(draft.mode==ReminderMode.ALARM) tr("强提醒未就绪") else tr("提醒未就绪"),issues.joinToString("；")));finishEditor()
                } catch(e:Exception) { error=e.message?:tr("保存失败") } finally { saving=false }
            }
    fun save() {
        if(guide==null && draft.kind!=TimeKind.NONE && draft.reminders.isNotEmpty() && draft.mode.name !in settings.permissionGuidesSeen) {
            saveAfterGuide=true;permissionGuide=true
        } else scope.launch { performSave() }
    }
    SideEffect { if(guide!=null && active) guide.save={ save() } }
    LaunchedEffect(guide?.remindersExpanded) { if(guide!=null) showReminder=guide.remindersExpanded }
    FullPage(if(item==null) tr("新建待办") else tr("编辑待办"),{ close() },navigation=PageNavigation.Cancel,
        compactHeader=true,headerBottom={
            TaskModes(draft.kind) { kind ->
                val due = draft.date ?: LocalDate.now().toString()
                val start = if(kind==TimeKind.RANGE && draft.startDate==null)
                    LocalDateTime.of(LocalDate.parse(due),LocalTime.parse(draft.time)).minusHours(1)
                else null
                draft=draft.copy(
                    kind=kind,
                    date=due.takeUnless { kind==TimeKind.NONE },
                    startDate=if(kind==TimeKind.RANGE) draft.startDate ?: start?.toLocalDate()?.toString() else null,
                    startTime=start?.toLocalTime()?.toString() ?: draft.startTime,
                    repeat=if(kind==TimeKind.NONE) RepeatRule() else draft.repeat
                )
            }
        },action={ GlassButton(AppIcons.Ok,tr("保存"),{ save() },modifier=Modifier.featureGuideAnchor("save"),enabled=!saving && draft.title.isNotBlank()) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=12.dp).navigationBarsPadding()
            .then(if(guide!=null) Modifier.padding(bottom=with(androidx.compose.ui.platform.LocalDensity.current) { guide.panelHeight.toDp()+32.dp }) else Modifier),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Spacer(Modifier.height((pageTopSpace()-12.dp).coerceAtLeast(0.dp)))
            TaskCardGroup(Modifier.featureGuideAnchor("title")) {
                TaskInput(draft.title,{ draft=draft.copy(title=it) },tr("输入待办标题"),heading=true)
            }
            if(draft.kind!=TimeKind.NONE) {
                TaskCardGroup(Modifier.featureGuideAnchor("time")) {
                    if(draft.kind==TimeKind.RANGE) DateTimeField(tr("开始时间"),draft.startDate?:draft.date!!,draft.startTime) { date,time -> draft=draft.copy(startDate=date,startTime=time?:draft.startTime) }
                    DateTimeField(if(draft.kind==TimeKind.ALL_DAY) tr("待办日期") else "截止时间",draft.date!!,if(draft.kind==TimeKind.ALL_DAY) null else draft.time) { date,time -> draft=draft.copy(date=date,time=time?:draft.time) }
                    if(draft.kind==TimeKind.ALL_DAY) TimeField(tr("全天提醒时间"),draft.allDayReminder) { draft=draft.copy(allDayReminder=it) }
                }
                TaskCardGroup {
                    TaskDisclosure(tr("重复规则"),tr(repeatLabel(draft.repeat.kind))) { showRepeat=!showRepeat }
                    TaskExpansion(showRepeat) {
                    TaskChoice(tr("重复"),listOf(tr("不重复"),"每天","每周","每月","每年","法定工作日"),repeatLabel(draft.repeat.kind)) { draft=draft.copy(repeat=draft.repeat.copy(kind=when(it) { "每天"->RepeatKind.DAILY;"每周"->RepeatKind.WEEKLY;"每月"->RepeatKind.MONTHLY;"每年"->RepeatKind.YEARLY;"法定工作日"->RepeatKind.WORKDAY;else->RepeatKind.NONE })) }
                    if(draft.repeat.kind!=RepeatKind.NONE) {
                        if(draft.repeat.kind!=RepeatKind.WORKDAY) NumberField(tr("间隔（{0}）" ,when(draft.repeat.kind) { RepeatKind.WEEKLY->tr("周");RepeatKind.MONTHLY->tr("月");RepeatKind.YEARLY->tr("年");else->tr("天") }),draft.repeat.interval) { draft=draft.copy(repeat=draft.repeat.copy(interval=it)) }
                        if(draft.repeat.kind==RepeatKind.WEEKLY) Column {
                            (1..7).forEach { day -> CheckboxPreference(cn.local.todo.i18n.weekdayLabel(java.time.DayOfWeek.of(day)),day in draft.repeat.weekdays,{ val days=if(day in draft.repeat.weekdays) draft.repeat.weekdays-day else draft.repeat.weekdays+day;draft=draft.copy(repeat=draft.repeat.copy(weekdays=days)) }) }
                        }
                        if(draft.repeat.kind==RepeatKind.MONTHLY) {
                            TaskChoice(tr("月份规则"),listOf(tr("对应日期（月底截断）"),"每月最后一天","第几个星期"),when { draft.repeat.monthlyLast->"每月最后一天";draft.repeat.monthlyWeek!=null->"第几个星期";else->tr("对应日期（月底截断）") }) {
                                draft=draft.copy(repeat=draft.repeat.copy(monthlyLast=it=="每月最后一天",monthlyWeek=if(it=="第几个星期") 1 else null,monthlyWeekday=if(it=="第几个星期") 1 else null))
                            }
                            if(draft.repeat.monthlyWeek!=null) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                TaskChoice(tr("顺序"),listOf("第1个","第2个","第3个","第4个","最后一个"),if(draft.repeat.monthlyWeek==-1) "最后一个" else "第${draft.repeat.monthlyWeek}个") { choice -> val index=listOf("第1个","第2个","第3个","第4个","最后一个").indexOf(choice);if(index>=0) draft=draft.copy(repeat=draft.repeat.copy(monthlyWeek=if(index==4) -1 else index+1)) }
                                TaskChoice(tr("星期"),listOf(tr("周一"),tr("周二"),tr("周三"),tr("周四"),tr("周五"),tr("周六"),tr("周日")),listOf(tr("周一"),tr("周二"),tr("周三"),tr("周四"),tr("周五"),tr("周六"),tr("周日"))[(draft.repeat.monthlyWeekday?:1)-1]) { draft=draft.copy(repeat=draft.repeat.copy(monthlyWeekday=listOf(tr("周一"),tr("周二"),tr("周三"),tr("周四"),tr("周五"),tr("周六"),tr("周日")).indexOf(it)+1)) }
                            }
                        }
                        NumberField(tr("总发生次数（0 为不限）"),draft.repeat.count?:0) { draft=draft.copy(repeat=draft.repeat.copy(count=it.takeIf { n->n>0 })) }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            AppTextButton({ pickDate(c,draft.repeat.until?:draft.date!!) { draft=draft.copy(repeat=draft.repeat.copy(until=it)) } }) { Text(tr("结束日期：{0}" ,draft.repeat.until?:tr("不限"))) }
                            if(draft.repeat.until!=null) AppTextButton({ draft=draft.copy(repeat=draft.repeat.copy(until=null)) }) { Text(tr("清除")) }
                        }
                        Text(tr("最近发生：{0}" ,preview.dates.joinToString("、") { it.date.toString() }),style=AppType.caption,color=LocalExtra.current.secondary)
                        if(preview.unknownYear!=null) Text(tr("{0} 年工作日安排未确认，将暂停生成" ,preview.unknownYear),style=AppType.caption,color=MaterialTheme.colorScheme.error)
                    }
                    }
                }
                TaskCardGroup {
                    TaskChoice(tr("提醒方式"),listOf("普通通知","强提醒"),if(draft.mode==ReminderMode.ALARM) "强提醒" else "普通通知") {
                        draft=draft.copy(mode=if(it=="强提醒") ReminderMode.ALARM else ReminderMode.NOTIFICATION)
                        if(draft.mode==ReminderMode.ALARM && draft.mode.name !in settings.permissionGuidesSeen) {
                            saveAfterGuide=false;permissionGuide=true
                        }
                    }
                    if(guide==null) Column(Modifier.padding(horizontal=16.dp)) { ReminderReadinessNote(draft) }
                    Box(Modifier.featureGuideAnchor("reminders")) { TaskDisclosure(tr("提醒时间"),draft.reminders.singleOrNull()?.let { cn.local.todo.reminder.reminderLabel(it,draft.zone) } ?: tr("{0} 个提醒点",draft.reminders.size)) { showReminder=!showReminder } }
                    TaskExpansion(showReminder) {
                    Text(tr("可设置多个提醒点；提前时间以分钟填写"),style=AppType.caption,color=LocalExtra.current.secondary)
                    draft.reminders.forEachIndexed { index,point -> Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(cn.local.todo.reminder.reminderLabel(point,draft.zone),Modifier.weight(1f),style=AppType.body)
                        AppIconButton({ draft=draft.copy(reminders=draft.reminders.filterIndexed { i,_->i!=index }) }) { GlassGlyph(AppIcons.Close1,tr("删除此提醒点")) }
                    } }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(draft.kind==TimeKind.RANGE) TaskChoice(tr("基准"),listOf(tr("到期"),"开始"),if(anchor=="START") "开始" else tr("到期")) { anchor=if(it=="开始") "START" else "DUE" }
                        MiuixField(lead,{ lead=it.filter(Char::isDigit).take(6) },label=tr("提前分钟"),modifier=Modifier.widthIn(min=120.dp,max=200.dp),singleLine=true)
                        AppTextButton({ lead.toLongOrNull()?.let { draft=draft.copy(reminders=(draft.reminders+ReminderPoint(anchor,it)).distinct()) } }) { Text(tr("添加")) }
                    }
                    DateTimeField(tr("独立提醒时间"),absoluteDate,absoluteTime) { date,time -> absoluteDate=date;absoluteTime=time?:absoluteTime }
                    AppTextButton({ val at=LocalDateTime.of(LocalDate.parse(absoluteDate),LocalTime.parse(absoluteTime)).atZone(ZoneId.of(draft.zone)).toInstant().toEpochMilli();draft=draft.copy(reminders=(draft.reminders+ReminderPoint(absoluteAt=at)).distinct()) }) { Text(tr("添加独立提醒")) }
                    }
                }
            }
            TaskCardGroup {
                TaskInput(draft.note,{ draft=draft.copy(note=it) },tr("补充说明…"))
            }
            TaskCardGroup {
                TaskChoice("优先级",listOf("未设置","低","中","高"),listOf("未设置","低","中","高")[draft.priority.coerceIn(0,3)]) { draft=draft.copy(priority=listOf("未设置","低","中","高").indexOf(it)) }
                TaskChoice("分类",listOf("无分类")+settings.categories,draft.category.ifBlank { "无分类" },displayValue={if(it=="无分类") tr(it) else it}) { draft=draft.copy(category=if(it=="无分类") "" else it) }
                var tagText by rememberSaveable { mutableStateOf(draft.tags.joinToString("，")) }
                TaskInput(tagText,{ tagText=it;draft=draft.copy(tags=it.split(',', '，').map(String::trim).filter(String::isNotBlank).distinct()) },tr("标签（逗号分隔）"))
            }
            TaskCardGroup {
                TaskDisclosure(if(moreOptions) tr("收起更多选项") else tr("更多选项"),tr("子任务、附件、逾期处理")) { moreOptions=!moreOptions }
                TaskExpansion(moreOptions) {
                TaskSectionTitle(tr("子任务"))
                draft.checklist.forEach { child -> Row(verticalAlignment=Alignment.CenterVertically) {
                    CheckboxPreference(child.text,child.done,{ value -> draft=draft.copy(checklist=draft.checklist.map { if(it.id==child.id) it.copy(done=value) else it }) },modifier=Modifier.weight(1f),insideMargin=PaddingValues(0.dp))
                    AppIconButton({ draft=draft.copy(checklist=draft.checklist.filter { it.id!=child.id }) }) { GlassGlyph(AppIcons.Close1,tr("移除子任务")) }
                } }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    MiuixField(checkText,{ checkText=it },label=tr("新子任务"),modifier=Modifier.weight(1f),singleLine=true)
                    AppTextButton({ if(checkText.isNotBlank()) { draft=draft.copy(checklist=draft.checklist+CheckItem(text=checkText.trim()));checkText="" } }) { Text(tr("添加")) }
                }
                TaskSectionTitle(tr("附件"))
                draft.attachments.forEach { a -> Row(verticalAlignment=Alignment.CenterVertically) { Text("${a.name} · ${a.size/1024} KB",Modifier.weight(1f),style=AppType.body);AppIconButton({ draft=draft.copy(attachments=draft.attachments.filter { it.id!=a.id }) }) { GlassGlyph(AppIcons.Close1,tr("移除附件")) } } }
                AppOutlinedButton({ picker.launch(arrayOf("*/*")) },enabled=!saving) { Icon(AppIcons.File,null);Text(tr("添加图片或文件")) }
                if(item?.task()?.repeat?.kind!=RepeatKind.NONE && item!=null) {
                    TaskSectionTitle(tr("修改范围"))
                    SwitchPreference(title=if(future) tr("本期及以后") else tr("仅本期"),checked=future,onCheckedChange={ future=it })
                    if(future) Text(tr("重复次数从本期重新计数，之前的历史保持原样"),style=AppType.caption,color=LocalExtra.current.secondary)
                }
                    if(draft.kind!=TimeKind.NONE) {
                    NumberField(tr("逾期催办间隔（分钟，0 为仅标记逾期）"),draft.overdueMinutes) { draft=draft.copy(overdueMinutes=it) }
                    if(draft.overdueMinutes in 1..14) Text(tr("省电状态下普通通知可能延迟，无法保证此间隔"),style=AppType.caption,color=LocalExtra.current.secondary)
                    }
                }
            }
            if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error,style=AppType.body)
            if(saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(32.dp))
        }
    }
    if(permissionGuide) ReminderSetupDialog(vm,draft.mode,saveAfterGuide,saving,{ permissionGuide=false }) {
        if(!saving) {
        saving=true
        scope.launch {
            saving=true
            try {
                vm.repo.settings.update { it.copy(permissionGuidesSeen=(it.permissionGuidesSeen+draft.mode.name).distinct()) }
                permissionGuide=false
                if(saveAfterGuide) performSave()
            } catch(e:Exception) { error=e.message?:tr("引导记录保存失败") }
            finally { saving=false }
        }
        }
    }
    if(discard) AppAlertDialog(onDismissRequest={ discard=false },title={ Text(tr("保留修改？")) },text={ Text(tr("当前内容尚未保存。")) },confirmButton={ AppTextButton({ discard=false;finishEditor() }) { Text(tr("丢弃修改")) } },dismissButton={ AppTextButton({ discard=false }) { Text(tr("继续编辑")) } })
}
@Composable fun Section(title: String) { SectionHeading(title) }
@Composable fun NumberField(label: String,value: Int,onChange: (Int)->Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    MiuixField(text,{ text=it.filter(Char::isDigit).take(6);text.toIntOrNull()?.let(onChange) },label=tr(label),singleLine=true,modifier=Modifier.fillMaxWidth(),keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
}
@Composable fun DateTimeField(label: String,date: String,time: String?,onChange: (String,String?)->Unit) {
    val c=pickerContext()
    FlowRow(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),
        horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(tr(label),Modifier.align(Alignment.CenterVertically).padding(end=8.dp),
            style=top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.main)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            TaskTimeChip(date.replace('-', '/')) { pickDate(c,date) { onChange(it,time) } }
            if(time!=null) TaskTimeChip(time) { pickTime(c,time) { onChange(date,it) } }
        }
    }
}
@Composable fun TimeField(label: String,time: String,onChange: (String)->Unit) {
    val c=pickerContext()
    TaskDisclosure(label,time) { pickTime(c,time,onChange) }
}
@Composable private fun pickerContext(): android.content.Context {
    val context=LocalContext.current;val dark=LocalExtra.current.dark
    return remember(context,dark) { android.view.ContextThemeWrapper(context,if(dark) cn.local.todo.R.style.TodoPickerDark else cn.local.todo.R.style.TodoPickerLight) }
}
fun pickDate(c: android.content.Context,date: String,onChange: (String)->Unit) { val d=LocalDate.parse(date);DatePickerDialog(c,{ _,y,m,day -> onChange(LocalDate.of(y,m+1,day).toString()) },d.year,d.monthValue-1,d.dayOfMonth).show() }
fun pickTime(c: android.content.Context,time: String,onChange: (String)->Unit) { val t=LocalTime.parse(time);TimePickerDialog(c,{ _,h,m -> onChange("%02d:%02d".format(h,m)) },t.hour,t.minute,true).show() }
fun repeatLabel(kind: RepeatKind)=when(kind) { RepeatKind.NONE->tr("不重复");RepeatKind.DAILY->"每天";RepeatKind.WEEKLY->"每周";RepeatKind.MONTHLY->"每月";RepeatKind.YEARLY->"每年";RepeatKind.WORKDAY->"法定工作日" }
