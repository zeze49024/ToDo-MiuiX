@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr
import top.yukonga.miuix.kmp.preference.ArrowPreference as HomeArrowPreference
import androidx.compose.ui.semantics.clearAndSetSemantics

import android.content.Intent
import android.media.RingtoneManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import cn.local.todo.BuildConfig
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*

@Composable fun SettingsSheet(vm: TodoViewModel,section: String?=null,initialSection: String?=null,onClose: ()->Unit) {
    val c=LocalContext.current;val settings by vm.settings.collectAsState();val scope=rememberCoroutineScope()
    val busy by vm.busy.collectAsState()
    val replayGuide=LocalReplayFeatureGuide.current
    var caps by remember { mutableStateOf(capabilities(c)) };var prepared by remember { mutableStateOf<PreparedBackup?>(null) }
    var livePermission by remember { mutableStateOf(LiveUpdates.permitted(c)) }
    var importing by remember { mutableStateOf<CalendarYear?>(null) };var calendarRemoved by remember { mutableStateOf(emptyList<Occurrence>()) };var categories by remember { mutableStateOf(settings.categories.joinToString("，")) }
    var tags by remember { mutableStateOf(settings.tags.joinToString("，")) };var calendars by remember { mutableStateOf(emptyList<CalendarEntity>()) }
    var scheduleError by remember { mutableStateOf<String?>(null) };var showLicenses by remember { mutableStateOf(false) }
    val manager=remember { BackupManager(c,vm.repo) }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if(uri!=null) vm.run { manager.export(uri);vm.messages.emit(tr("备份已导出")) } }
    val restore=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri!=null) vm.run { val data=manager.prepare(uri);withContext(Dispatchers.Main) { prepared=data } } }
    val calendarPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if(uri!=null) vm.run {
        val text=c.contentResolver.openInputStream(uri)!!.use { input -> val out=java.io.ByteArrayOutputStream();copyLimited(input,out,1024*1024);out.toString("UTF-8") }
        val year=Codec.decodeFromString<CalendarYear>(text);year.validate();val removed=vm.repo.calendarRemovals(year)
        withContext(Dispatchers.Main) { calendarRemoved=removed;importing=year }
    } }
    val ringtone=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode==android.app.Activity.RESULT_OK) result.data?.let { androidx.core.content.IntentCompat.getParcelableExtra(it,RingtoneManager.EXTRA_RINGTONE_PICKED_URI,android.net.Uri::class.java) }?.let { uri -> vm.setting { it.copy(ringtone=uri.toString()) } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { caps=capabilities(c);livePermission=LiveUpdates.permitted(c);vm.run { vm.repo.reconcile();scheduleError=vm.repo.dao.operation()?.error } }
    LaunchedEffect(Unit) { calendars=vm.repo.dao.calendars() }
    var chosen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialSection) }
    // Restored navigation state or an old direct route must not reopen the hidden page.
    val selected=(section?:chosen)
    if(selected=="附件中心") {
        AttachmentCenterPage(vm) { if(section==null) chosen=null else onClose() }
        return
    }
    if(selected=="关于") {
        AboutPage(vm,replayGuide) {if(section==null) chosen=null else onClose()}
        return
    }
    FullPage(selected?:tr("设置"),{ if(section==null && chosen!=null) chosen=null else onClose() },closeLabel=tr("返回上一页")) {
        MotionContent(selected,Modifier.fillMaxSize(),direction={ from,to -> when { to==null->-1;from==null->1;else->0 } }) { activeSection ->
        if(activeSection==null) SettingsMenu({ chosen=it },pageTopSpace())
        else Column(Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max=if(activeSection=="局域网同步") 760.dp else androidx.compose.ui.unit.Dp.Infinity).semantics { testTagsAsResourceId=true }.testTag("settings-content-$activeSection").verticalScroll(rememberScrollState()).padding(horizontal=20.dp).navigationBarsPadding(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Spacer(Modifier.height(pageTopSpace()))
            when(activeSection) {
                "应用语言" -> LanguagePage()
                "材质主题" -> MaterialThemePage(settings,!busy) { change -> vm.setting { change(it) } }
                "外观" -> {
                    LogoPicker(settings.logo,!busy) { logo -> vm.run {
                        vm.repo.settings.update { it.copy(logo=logo) }
                        vm.messages.emit(tr("已切换为 {0} · {1}" ,logo.name,logo.title))
                    } }
                    ContentSection(tr("主题"),Icons.Outlined.Palette) {
                        val modes=listOf("SYSTEM","LIGHT","DARK")
                        top.yukonga.miuix.kmp.preference.OverlayDropdownPreference(
                            items=listOf(tr("跟随系统"),tr("浅色"),tr("深色")),
                            selectedIndex=modes.indexOf(settings.theme).coerceAtLeast(0),
                            title=tr("显示模式"),enabled=!busy,insideMargin=PaddingValues(vertical=12.dp),
                            onSelectedIndexChange={ index->vm.setting { it.copy(theme=modes[index]) } })
                    }
                    ContentSection(tr("文字与颜色"),Icons.Outlined.TextFields) {
                        DetailValue(tr("字号"),tr("跟随设备系统设置"))
                        FormDivider()
                        DetailValue(tr("主题色"),tr("冰蓝色"))
                    }
                }
                "提醒默认值" -> {
                    FormCard {
                        SettingToggle(tr("到期提醒上岛"),settings.liveUpdates) { value -> vm.run { vm.repo.setLiveUpdates(value) } }
                    }
                    ContentSection(tr("提醒方式"),Icons.Outlined.NotificationsNone) {
                        Column {
                            SettingToggle(tr("默认使用强提醒"),settings.defaultStrong) { value -> vm.setting { it.copy(defaultStrong=value) } }
                            FormDivider()
                            SettingToggle(tr("强提醒振动"),settings.vibration) { value -> vm.setting { it.copy(vibration=value) } }
                        }
                    }
                    ContentSection(tr("时间与延后"),Icons.Outlined.Schedule) {
                        NumberField(tr("上次延后间隔（分钟）"),settings.snooze) { n -> if(n in 1..10080) vm.setting { it.copy(snooze=n) } }
                        FormDivider()
                        val picker=android.view.ContextThemeWrapper(c,if(LocalExtra.current.dark) cn.local.todo.R.style.TodoPickerDark else cn.local.todo.R.style.TodoPickerLight)
                        ActionRow(tr("全天提醒时间"),icon=Icons.Outlined.Schedule,value=settings.allDayTime,onClick={ pickTime(picker,settings.allDayTime) { value -> vm.setting { it.copy(allDayTime=value) } } })
                    }
                    ContentSection(tr("声音"),Icons.AutoMirrored.Outlined.VolumeUp) {
                        ActionRow(tr("选择闹钟铃声"),icon=Icons.Outlined.MusicNote,onClick={ ringtone.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,false).putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,settings.ringtone.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse))) })
                    }
                }
                "提醒能力检查" -> {
                    ContentSection(tr("实时更新权限"),Icons.Outlined.NotificationsActive) {
                        ActionRow(tr("系统实时更新"),icon=Icons.Outlined.NotificationsActive,
                            value=if(android.os.Build.VERSION.SDK_INT<36) tr("使用普通通知") else if(livePermission) tr("已获准") else tr("未获准"),
                            onClick={ openSettings(c,"live") },valueColor=permissionStatusColor(livePermission && android.os.Build.VERSION.SDK_INT>=36))
                    }
                    ContentSection(tr("提醒权限"),Icons.Outlined.VerifiedUser) {
                        ReminderPermissionChecklist(ReminderMode.ALARM,compact=true)
                        FormDivider()
                        CapabilityRow(tr("普通提醒通知分类"),caps.normalChannel) { openSettings(c,"normal-channel") }
                    }
                    ContentSection(tr("勿扰规则"),Icons.AutoMirrored.Outlined.VolumeUp) {
                        CapabilityRow(tr("勿扰设置访问"),caps.dndPolicy) { openSettings(c,"dnd") }
                    }
                    ContentSection(tr("测试普通提醒"),Icons.Outlined.NotificationsNone) {
                        
                        AppButton({ vm.run {
                            val at=java.time.ZonedDateTime.now().plusSeconds(15).withNano(0)
                            vm.repo.create(TaskContent(tr("普通提醒测试"),date=at.toLocalDate().toString(),time=at.toLocalTime().toString(),zone=at.zone.id,mode=ReminderMode.NOTIFICATION))
                            val current=capabilities(c)
                            vm.messages.emit(if(current.notification && current.normalChannel) tr("已创建 15 秒后的普通提醒测试，可切换应用或锁屏验证")
                                else tr("已保存普通提醒测试；请先开启通知及普通提醒通知分类，再重新测试"))
                        } },Modifier.fillMaxWidth().heightIn(min=48.dp).testTag("test-normal-reminder"),enabled=!busy) { Text(tr("创建普通提醒测试")) }
                        if(!caps.notification || !caps.normalChannel) Text(tr("通知尚未就绪，请先检查上方通知权限。"),style=AppType.caption,color=permissionStatusColor(false))
                        scheduleError?.let { Text(tr("调度检查：{0}" ,it),style=AppType.caption,color=MaterialTheme.colorScheme.error) }
                    }
                    ContentSection(tr("测试强提醒"),Icons.Outlined.Alarm) {
                        
                        AppButton({ vm.run {
                            val at=java.time.ZonedDateTime.now().plusSeconds(15).withNano(0)
                            vm.repo.create(TaskContent(tr("全屏强提醒测试"),date=at.toLocalDate().toString(),time=at.toLocalTime().toString(),zone=at.zone.id,mode=ReminderMode.ALARM))
                            vm.messages.emit(tr("已创建 15 秒后的强提醒测试，可切换到其他应用或锁屏验证"))
                        } },Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text(tr("创建强提醒测试")) }
                        scheduleError?.let { Text(tr("调度检查：{0}" ,it),style=AppType.caption,color=MaterialTheme.colorScheme.error) }
                    }
                }
                "设备后台设置","Xiaomi 后台设置" -> VendorBackgroundGuidance(vm,compact=true)
                "分类与标签" -> GroupManager(vm)
                "法定工作日日历" -> {
                    ContentSection(tr("已导入年度"),Icons.Outlined.CalendarMonth) {
                        if(calendars.isEmpty()) ContentHint(tr("暂无年度日历，请导入后使用法定工作日重复。"))
                        calendars.sortedBy { it.year }.forEachIndexed { index,entity ->
                            if(index>0) FormDivider()
                            val year=Codec.decodeFromString<CalendarYear>(entity.data)
                            DetailValue(tr("{0} 年" ,year.year),year.version)
                            androidx.compose.foundation.text.selection.SelectionContainer { Text(year.source,style=AppType.caption,color=LocalExtra.current.secondary) }
                        }
                    }
                    ContentSection(tr("导入年度日历"),Icons.Outlined.FileDownload) {
                        AppOutlinedButton({ calendarPicker.launch(arrayOf("application/json","text/plain","*/*")) },Modifier.fillMaxWidth()) { Text(tr("导入年度 JSON 日历")) }
                    }
                }
                "局域网同步" -> LanSyncPage(vm)
                "备份与恢复" -> {
                    ContentSection(tr("导出备份"),Icons.Outlined.FileUpload) {
                        AppButton({ export.launch(tr("待办-{0}.todopack" ,java.time.LocalDate.now())) },Modifier.fillMaxWidth()) { Text(tr("导出完整备份")) }
                    }
                    ContentSection(tr("恢复备份"),Icons.Outlined.Restore) {
                        AppOutlinedButton({ restore.launch(arrayOf("application/zip","application/octet-stream","*/*")) },Modifier.fillMaxWidth()) { Text(tr("选择备份并检查")) }
                    }
                }
                "关于" -> {
                    UpdateSettings()
                    ContentSection(tr("待办"),Icons.Outlined.TaskAlt,tr("完全本地存储")) {
                        DetailValue(tr("版本"),BuildConfig.VERSION_NAME)
                    }
                    FormCard {
                        ActionRow(tr("重新观看功能引导"),icon=Icons.Outlined.TouchApp,onClick=replayGuide)
                        FormDivider()
                        ActionRow(tr("开源组件与许可"),icon=Icons.Outlined.Code,onClick={ showLicenses=true })
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
        }
    }
    prepared?.let { p -> AppAlertDialog(onDismissRequest={ p.folder.deleteRecursively();prepared=null },title={ Text(tr("确认恢复备份")) },text={ Text(tr("检查通过：{0} 条任务规则，{1} 期待办，{2} 个附件。\n恢复将替换当前数据；过去的提醒不会补响。" ,p.data.definitions.size,p.data.occurrences.size,p.files.size)) },confirmButton={ AppTextButton({ vm.run { manager.restore(p);vm.messages.emit(tr("备份已恢复"));withContext(Dispatchers.Main) { prepared=null;onClose() } } }) { Text(tr("替换并恢复")) } },dismissButton={ AppTextButton({ p.folder.deleteRecursively();prepared=null }) { Text(tr("取消")) } }) }
    importing?.let { year -> AppAlertDialog(onDismissRequest={ importing=null },title={ Text(tr("导入 {0} 年日历" ,year.year)) },text={ Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(tr("{0}\n休假 {1} 天，调休上班 {2} 天。\n来源：{3}\n请确认文件内容符合该年度官方安排。" ,year.version,year.holidays.size,year.working.size,year.source))
        Text(tr("将取消 {0} 个尚未到期的自动工作日期次；已完成、逾期、正在响铃及单独修改的事项保留。" ,calendarRemoved.size),style=AppType.body)
        calendarRemoved.take(10).forEach { Text("${it.date} · ${it.task().title}",style=AppType.caption) }
        if(calendarRemoved.size>10) Text(tr("另有 {0} 个期次" ,calendarRemoved.size-10),style=AppType.caption)
    } },confirmButton={ AppTextButton({ vm.run { vm.repo.importCalendar(year);calendars=vm.repo.dao.calendars();importing=null;vm.messages.emit(tr("年度日历已导入")) } }) { Text(tr("确认导入")) } },dismissButton={ AppTextButton({ importing=null }) { Text(tr("取消")) } }) }
    if(showLicenses) {
        val notice=remember { c.assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() } }
        AppAlertDialog(onDismissRequest={ showLicenses=false },title={ Text(tr("开源组件与许可")) },text={ Text(notice,Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState()),style=AppType.caption) },confirmButton={ AppTextButton({ showLicenses=false }) { Text(tr("关闭")) } })
    }
}
@Composable internal fun SettingToggle(label: String,value: Boolean,onChange: (Boolean)->Unit) {
    top.yukonga.miuix.kmp.preference.SwitchPreference(value,onChange,label,
        modifier=Modifier.testTag("setting-toggle-$label"),insideMargin=PaddingValues(vertical=12.dp))
}
@Composable private fun CapabilityRow(label: String,granted: Boolean,onOpen: ()->Unit) {
    ActionRow(label,icon=if(granted) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
        value=if(granted) tr("已开启") else tr("需检查"),onClick=onOpen,valueColor=permissionStatusColor(granted))
}

private val allSettingsSections=listOf("外观","材质主题","应用语言","提醒默认值","提醒能力检查","设备后台设置","分类与标签","法定工作日日历","局域网同步","备份与恢复","附件中心","关于")
val settingsSections: List<String> get()=allSettingsSections
private fun settingsIcon(title: String)=when(title) {
    "应用语言"->Icons.Outlined.Language;"材质主题"->Icons.Outlined.BlurOn;"外观"->Icons.Outlined.Palette;"提醒默认值"->Icons.Outlined.NotificationsNone
    "提醒能力检查"->Icons.Outlined.VerifiedUser;"设备后台设置"->Icons.Outlined.PhoneAndroid
    "分类与标签"->Icons.Outlined.FolderOpen;"法定工作日日历"->Icons.Outlined.CalendarMonth
    "局域网同步"->Icons.Outlined.Sync;"备份与恢复"->Icons.Outlined.Backup;"附件中心"->Icons.Outlined.AttachFile;else->Icons.Outlined.Info
}
@Composable fun SettingsMenu(onSelect: (String)->Unit,top: androidx.compose.ui.unit.Dp=0.dp,selected: String?=null) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=top,bottom=112.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        listOf(tr("使用体验") to allSettingsSections.take(3),tr("提醒与后台") to allSettingsSections.subList(3,6),tr("整理与数据") to allSettingsSections.subList(6,11),tr("应用信息") to allSettingsSections.takeLast(1)).forEach { (label,titles) ->
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(label,Modifier.padding(start=8.dp),style=AppType.sectionLabel,color=LocalExtra.current.secondary)
                FormCard { Column { titles.filter {it in settingsSections}.forEachIndexed { index,title ->
                    if(index>0) FormDivider()
                    HomeArrowPreference(
                        title=tr(title),insideMargin=PaddingValues(vertical=12.dp),
                        startAction={ Box(Modifier.padding(end=12.dp)) { IconTile(settingsIcon(title)) } },
                        endActions={ if(selected==title) Text(tr("当前"),color=MaterialTheme.colorScheme.primary) },
                        onClick={onSelect(title)})
                } } }
            }
        }
    }
}
