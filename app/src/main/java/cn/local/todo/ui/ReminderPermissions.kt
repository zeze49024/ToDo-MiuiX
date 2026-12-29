package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cn.local.todo.domain.*
import cn.local.todo.reminder.*

@Composable fun ReminderPermissionChecklist(mode: ReminderMode,compact: Boolean=false) {
    @Composable fun CheckEntry(title: String,granted: Boolean,description: String,open: ()->Unit) { PermissionItem(title,granted,description,compact,open) }
    val context=LocalContext.current
    var caps by remember { mutableStateOf(capabilities(context)) }
    var denied by remember { mutableStateOf(false) }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied=!it;caps=capabilities(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { caps=capabilities(context) }
    CheckEntry(tr("通知"),caps.notification,tr("允许接收待办提醒")) {
        if(Build.VERSION.SDK_INT>=33 && !denied && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        else openSettings(context,"notification")
    }
    if(denied) ContentHint(tr("待办可以保存；需要通知时可点击上方入口在系统设置中开启。"))
    CheckEntry(tr("准确提醒"),caps.exact,if(Build.VERSION.SDK_INT<31) tr("此系统无需单独申请准确提醒权限") else tr("按设置时间触发；未开启时可能延迟")) { openSettings(context,"exact") }
    CheckEntry(if(mode==ReminderMode.ALARM) tr("强提醒通知分类") else tr("普通提醒通知分类"),
        if(mode==ReminderMode.ALARM) caps.alarmChannel else caps.normalChannel,
        if(mode==ReminderMode.ALARM) tr("允许该通知分类显示和弹出") else tr("检查该通知分类是否被关闭")) { openSettings(context,if(mode==ReminderMode.ALARM) "alarm-channel" else "normal-channel") }
    if(mode==ReminderMode.ALARM) {
        CheckEntry(tr("全屏提醒"),caps.fullScreen,if(Build.VERSION.SDK_INT>=34) tr("允许系统显示全屏提醒") else tr("由通知与系统显示策略控制，无独立授权开关")) { openSettings(context,"full") }
        CheckEntry(tr("显示在其他应用上层"),caps.overlay,tr("在使用其他应用时请求显示强提醒页面")) { openSettings(context,"overlay") }
        CheckEntry(tr("闹钟音量"),caps.alarmVolume>0,tr("当前音量 {0}；应用不会自动调高音量" ,caps.alarmVolume)) { openSettings(context,"volume") }
    }
    CheckEntry(tr("电池优化"),caps.ignoringBattery,tr("可选：检查后台省电限制，厂商设置仍需单独确认")) { openSettings(context,"battery") }
}

@Composable private fun PermissionItem(title: String,granted: Boolean,description: String,compact: Boolean,open: ()->Unit) {
    ActionRow(title,if(compact) null else description,if(granted) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
        value=if(granted) tr("已就绪") else tr("需检查"),onClick=open,valueColor=permissionStatusColor(granted))
}

@Composable fun VendorBackgroundGuidance(vm: TodoViewModel,compact: Boolean=false) {
    val context=LocalContext.current
    val settings by vm.settings.collectAsState()
    val vendor=currentVendor()
    val confirmed=settings.vendorConfirmed && settings.vendorConfirmationDevice==vendorDeviceKey()
    ContentSection(tr("{0} · 后台设置" ,vendor.label),Icons.Outlined.PhoneAndroid,"${vendor.system} · Android ${Build.VERSION.RELEASE}") {
        vendor.steps.forEachIndexed { index,(title,body) ->
            if(index>0) FormDivider()
            DetailValue("0${index+1} · $title",body)
        }
        if(!compact) ContentHint(tr("不同机型、系统版本和地区的菜单可能不同，请按关键词搜索。以下入口打开系统页面，由你检查对应设置。"))
        AppOutlinedButton({ openSettings(context,"app") },Modifier.fillMaxWidth()) { Text(tr("打开应用详情")) }
        AppOutlinedButton({ openSettings(context,"battery-menu") },Modifier.fillMaxWidth()) { Text(tr("打开电池设置")) }
        AppTextButton({ openSettings(context,"system") },Modifier.fillMaxWidth()) { Text(tr("打开系统设置搜索")) }
    }
    ContentSection(tr("本机人工确认"),Icons.Outlined.CheckCircle) {
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("我已检查本机后台设置"),style=AppType.settingsLabel)
                if(compact) Text(if(confirmed) tr("已确认") else tr("待确认"),style=AppType.caption,color=permissionStatusColor(confirmed))
                else ContentHint(if(confirmed) tr("已记录人工确认，建议再运行提醒测试。") else tr("待人工确认，不代表应用能检测厂商开关。"))
            }
            AppSwitch(confirmed,{ value -> vm.setting { it.copy(vendorConfirmed=value,vendorConfirmationDevice=if(value) vendorDeviceKey() else "") } })
        }
        if(!compact) ContentHint(tr("换机恢复备份或系统版本变更后需重新确认。强制停止、关机及厂商省电限制仍会影响提醒。"))
    }
}

@Composable fun ReminderSetupDialog(vm: TodoViewModel,mode: ReminderMode,saving: Boolean,busy: Boolean,onDismiss: ()->Unit,onContinue: ()->Unit) {
    AppAlertDialog(onDismissRequest={ if(!busy) onDismiss() },title={ Text(if(mode==ReminderMode.ALARM) tr("设置强提醒") else tr("设置待办提醒")) },
        text={ Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            ContentHint(tr("按使用场景申请权限。你可以先保存待办，之后再补充设置；应用会标明未就绪的提醒能力。"))
            ReminderPermissionChecklist(mode)
            VendorBackgroundGuidance(vm)
        } },confirmButton={ AppTextButton(onContinue,enabled=!busy) { Text(if(saving) tr("继续保存待办") else tr("继续编辑")) } },
        dismissButton={ AppTextButton(onDismiss,enabled=!busy) { Text(tr("返回编辑")) } })
}

/** The title remains truthful even when notifications are denied completely. */
@Composable fun ReminderReadinessNote(task: TaskContent) {
    if(task.kind==TimeKind.NONE || task.reminders.isEmpty()) return
    val context=LocalContext.current
    var caps by remember { mutableStateOf(capabilities(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { caps=capabilities(context) }
    val issues=caps.issues(task.mode)
    if(issues.isNotEmpty()) {
        Text(if(task.mode==ReminderMode.ALARM) tr("强提醒未就绪") else tr("提醒未就绪"),style=AppType.sectionLabel,color=MaterialTheme.colorScheme.error)
        ContentHint(issues.joinToString("；"))
        AppTextButton({ openSettings(context,caps.repairTarget(task.mode)) }) { Text(tr("检查提醒权限")) }
    }
}
