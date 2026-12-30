package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.ui.semantics.*

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cn.local.todo.sync.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.capabilities
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

@Composable fun LanSyncPage(vm: TodoViewModel) {
    val context=LocalContext.current
    val controller=remember { LanSyncController(context.applicationContext,vm.repo) }
    val ui by controller.state.collectAsState()
    var presented by remember { mutableStateOf(ui) }
    var transferSince by remember { mutableLongStateOf(0L) }
    // Hold only the presentation, never the real data operation, for a readable short transfer.
    LaunchedEffect(ui) {
        if(presented.stage!=SyncStage.TRANSFER && ui.stage!=SyncStage.TRANSFER && ui.transfer!=null &&
            android.os.SystemClock.elapsedRealtime()-ui.transferStartedAt in 0..999) {
            transferSince=android.os.SystemClock.elapsedRealtime()
            presented=ui.copy(stage=SyncStage.TRANSFER,message=tr("传输阶段已结束。"),transfer=ui.transfer?.copy(phase=TransferPhase.VERIFY))
        }
        if(ui.stage==SyncStage.TRANSFER && presented.stage!=SyncStage.TRANSFER) transferSince=android.os.SystemClock.elapsedRealtime()
        if(presented.stage==SyncStage.TRANSFER && ui.stage!=SyncStage.TRANSFER)
            kotlinx.coroutines.delay((1000L-(android.os.SystemClock.elapsedRealtime()-transferSince)).coerceAtLeast(0L))
        presented=ui
    }
    val fullscreen=presented.stage==SyncStage.TRANSFER || (presented.transfer!=null && presented.stage in listOf(SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED))
    var permission by remember { mutableStateOf(Build.VERSION.SDK_INT<37 || ContextCompat.checkSelfPermission(context,"android.permission.ACCESS_LOCAL_NETWORK")==PackageManager.PERMISSION_GRANTED) }
    var mode by remember { mutableStateOf(SyncMode.BOTH) }
    var error by remember { mutableStateOf<String?>(null) }
    var exit by remember { mutableStateOf(false) }
    var history by remember {mutableStateOf(false)}
    LaunchedEffect(ui.stage) {if(ui.stage !in listOf(SyncStage.IDLE,SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED)) history=false}
    val networkRequest=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> permission=yes;if(yes) controller.start() }
    val scan=rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let { text ->
        runCatching { Invitation.parse(text) }.onSuccess { controller.connect(it,mode,true) }.onFailure { error=it.message }
    } }
    fun scanNow() { scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(tr("扫描另一台设备的待办配对二维码")).setBeepEnabled(false).setOrientationLocked(false)) }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if(yes) scanNow() else error=tr("未授予相机权限，请开启相机权限后扫码，或选择已配对设备连接。") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permission=Build.VERSION.SDK_INT<37 || ContextCompat.checkSelfPermission(context,"android.permission.ACCESS_LOCAL_NETWORK")==PackageManager.PERMISSION_GRANTED }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if(controller.state.value.stage==SyncStage.TRANSFER) controller.cancelSession(background=true) }
    LaunchedEffect(permission) { if(permission) controller.start() }
    DisposableEffect(controller) { onDispose { controller.close() } }
    BackHandler(!fullscreen && ui.stage !in listOf(SyncStage.IDLE,SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED)) { exit=true }
    if(exit) AppAlertDialog(onDismissRequest={ exit=false },title={ Text(tr("取消本次同步？")) },text={ Text(tr("取消当前连接。若已开始保存，请重新连接并核对双方结果。")) },confirmButton={ AppTextButton({ controller.cancelSession();exit=false }) { Text(tr("取消同步")) } },dismissButton={ AppTextButton({ exit=false }) { Text(tr("继续同步")) } })
    if(fullscreen) LanTransferScreen(presented,{ controller.cancelSession() },{ controller.reset() },finishing=ui.stage!=SyncStage.TRANSFER && presented.stage==SyncStage.TRANSFER)
    if(history) SyncHistoryDialog(vm) {history=false}
    if(ui.stage in listOf(SyncStage.IDLE,SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED)) FormCard {
        ActionRow(tr("同步历史"),tr("最近 90 天的本机同步结果"),Icons.Outlined.History,onClick={history=true})
    }
    error?.let { value -> AppAlertDialog(onDismissRequest={ error=null },title={ Text(tr("局域网同步")) },text={ Text(value) },confirmButton={ AppTextButton({ error=null }) { Text(tr("知道了")) } }) }
    if(!permission) {
        ContentSection(tr("局域网访问"),Icons.Outlined.Devices) {
            Text(tr("仅在此页面发现并连接你选择的设备，数据不会上传到云端。"),style=AppType.body)
            AppButton({ networkRequest.launch("android.permission.ACCESS_LOCAL_NETWORK") },Modifier.fillMaxWidth().testTag("sync-permission")) { Text(tr("允许局域网访问")) }
            AppTextButton({ context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${context.packageName}"))) }) { Text(tr("打开系统权限设置")) }
        }
        return
    }
    when(ui.stage) {
        SyncStage.IDLE -> {
            ContentSection(tr("同步方式"),Icons.Outlined.Sync) {
                FormChoice(tr("本次操作"),listOf("双向同步",tr("仅发送")),if(mode==SyncMode.BOTH) "双向同步" else tr("仅发送")) { mode=if(it=="双向同步") SyncMode.BOTH else SyncMode.SEND }
                Text(ui.message,style=AppType.caption,color=LocalExtra.current.secondary)
            }
            ContentSection(tr("扫码连接"),Icons.Outlined.QrCodeScanner) {
                AppButton({ if(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) scanNow() else camera.launch(Manifest.permission.CAMERA) },Modifier.fillMaxWidth().testTag("sync-scan")) { Text(tr("扫描对方二维码")) }
                ui.invitation?.let { invite ->
                    val image=remember(invite.text()) { val m=QRCodeWriter().encode(invite.text(),BarcodeFormat.QR_CODE,480,480);Bitmap.createBitmap(480,480,Bitmap.Config.ARGB_8888).apply { for(y in 0 until 480) for(x in 0 until 480) setPixel(x,y,if(m[x,y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE) }.asImageBitmap() }
                    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) { Image(image,tr("让另一台设备扫描此配对二维码"),Modifier.size(220.dp)) }
                    Text(tr("扫码后双方核对配对码，并各自点击确认。二维码仅在本次打开页面期间有效。"),style=AppType.caption,color=LocalExtra.current.secondary)
                }
            }
            PairedDevices(ui,{ controller.connect(it,mode,false) },controller::forget)
        }
        SyncStage.PAIR -> SyncPairConfirmation(ui,{ controller.decide(true) },{ if(ui.localPairConfirmed) exit=true else controller.decide(false) })
        SyncStage.SELECT -> SyncSelection(ui,controller::choose)
        SyncStage.CONFLICTS -> SyncConflicts(ui,controller)
        SyncStage.PREVIEW -> {
            var visible by remember(ui.plan?.operation) { mutableIntStateOf(100) }
            ContentSection(tr("同步预览"),Icons.Outlined.FactCheck) {
                Text(ui.message,style=AppType.body)
                val plan=ui.plan!!
                val mine=if(ui.initiator) plan.local else plan.remote
                val theirs=if(ui.initiator) plan.remote else plan.local
                DetailValue(tr("本机变更"),tr("{0} 项；对方变更 {1} 项" ,mine.size,theirs.size))
                Text(tr("勾选删除会将对方对应待办移入回收站；分类删除仅移至未分类。重复规则同步后会继续生成未来期次。"),style=AppType.caption,color=LocalExtra.current.secondary)
                listOf(tr("本机") to mine,tr("对方") to theirs).forEach { (label,records) ->
                    Text(label,style=AppType.sectionLabel)
                    records.take(visible).forEach { r -> Text("${if(r.deleted) tr("删除") else tr("更新")} · ${kindLabel(r)} · ${r.title()}",style=AppType.caption,color=if(r.deleted) MaterialTheme.colorScheme.error else LocalExtra.current.secondary) }
                    if(records.size>visible) AppTextButton({ visible+=100 }) { Text(tr("继续显示（还有 {0} 项）" ,records.size-visible)) }
                }
                val caps=capabilities(context)
                val hasStrong=mine.any { it.task?.task?.mode==ReminderMode.ALARM }
                val ready=if(hasStrong) caps.strongReady else caps.ordinaryReady
                if(!ready) Text(tr("本机提醒未就绪：{0}。数据仍可同步。" ,caps.issues(if(hasStrong) ReminderMode.ALARM else ReminderMode.NOTIFICATION).joinToString("、")),style=AppType.caption,color=permissionStatusColor(false))
                AppButton({ controller.decide(true) },Modifier.fillMaxWidth().testTag("sync-preview-accept")) { Text(if(ui.initiator) tr("发送预览供对方确认") else tr("确认接收并同步")) }
                AppTextButton({ controller.decide(false) }) { Text(tr("取消")) }
            }
        }
        SyncStage.CONNECTING,SyncStage.WAIT,SyncStage.TRANSFER -> ContentSection("${if(ui.stage==SyncStage.TRANSFER) tr("正在同步") else tr("连接与确认")}",Icons.Outlined.Sync) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(ui.message,style=AppType.body)
            if(ui.stage==SyncStage.TRANSFER) Text(tr("已传输 {0} KB" ,ui.transferred/1024),style=AppType.caption)
            AppTextButton({ exit=true }) { Text(tr("取消本次同步")) }
        }
        SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED -> ContentSection(if(ui.stage==SyncStage.DONE) tr("同步完成") else tr("同步未完成"),if(ui.stage==SyncStage.DONE) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline) {
            Text(ui.message,style=AppType.body,color=if(ui.stage==SyncStage.ERROR) MaterialTheme.colorScheme.error else LocalExtra.current.secondary)
            AppButton({ controller.reset() },Modifier.fillMaxWidth()) { Text(tr("返回设备列表")) }
        }
    }
}
private fun kindLabel(r: SyncRecord)=when(r.kind) { SyncKind.TASK->tr("待办");SyncKind.GROUP->if(r.group?.tag==true) tr("标签") else tr("分类");SyncKind.RULE->tr("重复与提醒规则");SyncKind.CALENDAR->tr("工作日日历") }
@Composable internal fun SyncPairConfirmation(ui: LanUi,onConfirm: ()->Unit,onCancel: ()->Unit) {
    ContentSection(tr("确认配对码"),Icons.Outlined.VerifiedUser) {
        Text(ui.peer?.name.orEmpty(),style=AppType.settingsLabel)
        Text(if(largeText()) ui.code.chunked(3).joinToString("\n") else ui.code,Modifier.fillMaxWidth().wrapContentWidth().semantics { contentDescription=tr("配对码：")+ui.code.toCharArray().joinToString(" ") }.testTag("sync-pair-code"),style=MaterialTheme.typography.displayMedium,color=MaterialTheme.colorScheme.primary)
        Text(tr("请核对两台设备上的配对码一致。双方都点击确认后才能继续。"),style=AppType.caption,color=LocalExtra.current.secondary)
        FormDivider()
        PairStatus(tr("本机"),ui.localPairConfirmed,"sync-pair-local")
        PairStatus(tr("对方"),ui.peerPairConfirmed,"sync-pair-peer")
        Text(ui.message,Modifier.testTag("sync-pair-feedback"),style=AppType.body,color=MaterialTheme.colorScheme.primary)
        AppButton(onConfirm,Modifier.fillMaxWidth().testTag("sync-pair-accept"),enabled=!ui.localPairConfirmed) { Text(if(ui.localPairConfirmed) tr("已确认，等待对方") else tr("确认配对码")) }
        AppTextButton(onCancel) { Text(tr("取消连接")) }
    }
}
@Composable private fun PairStatus(label: String,confirmed: Boolean,tag: String) {
    Row(Modifier.fillMaxWidth().testTag(tag),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(if(confirmed) Icons.Outlined.CheckCircle else Icons.Outlined.Schedule,null,Modifier.size(20.dp),tint=if(confirmed) LocalExtra.current.low else LocalExtra.current.secondary)
        Text(label,Modifier.weight(1f),style=AppType.body)
        Text(if(confirmed) tr("已确认") else tr("等待确认"),style=AppType.caption,color=if(confirmed) LocalExtra.current.low else LocalExtra.current.secondary)
    }
}
@Composable internal fun PairedDevices(ui: LanUi,onConnect: (Invitation)->Unit,onForget: (String)->Unit) {
    var removing by remember { mutableStateOf<SavedPeer?>(null) }
    removing?.let { peer -> AppAlertDialog(onDismissRequest={ removing=null },title={ Text(tr("移除已配对设备？")) },text={ Text(tr("将移除与 {0} 的配对。待办和分组不会被删除，再次连接时需要重新确认配对。" ,peer.name)) },
        confirmButton={ AppTextButton({ onForget(peer.id);removing=null },Modifier.testTag("sync-forget-confirm"),colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)) { Text(tr("移除设备")) } },
        dismissButton={ AppTextButton({ removing=null },Modifier.testTag("sync-forget-cancel")) { Text(tr("取消")) } }) }
    ContentSection(tr("已配对设备"),Icons.Outlined.Devices) {
        if(ui.peers.isEmpty()) ContentHint(tr("尚无已配对设备。扫码并在双方确认配对码后，会自动记住设备。"))
        ui.peers.forEachIndexed { index,peer ->
            if(index>0) FormDivider()
            val nearby=ui.devices.firstOrNull { it.invitation.identity==peer.id }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { Text(peer.name,style=AppType.settingsLabel);Text(if(nearby==null) tr("未发现 · 请让对方打开同步页面") else tr("可连接"),style=AppType.caption,color=LocalExtra.current.secondary) }
                if(nearby!=null) AppTextButton({ onConnect(nearby.invitation) }) { Text(tr("连接")) }
                AppIconButton({ removing=peer },Modifier.testTag("sync-forget-${peer.id}")) { GlassGlyph(Icons.Outlined.DeleteOutline,tr("删除设备 {0}" ,peer.name),tint=MaterialTheme.colorScheme.error) }
            }
        }
    }
}
@Composable internal fun SyncSelection(ui: LanUi,onConfirm: (Set<String>)->Unit) {
    var chosen by remember(ui.available) { mutableStateOf(emptySet<String>()) }
    var search by remember { mutableStateOf("") };var visible by remember { mutableIntStateOf(50) }
    val available=ui.available
    val groups=available.filter { !it.deleted && it.kind==SyncKind.GROUP }
    val tasks=available.filter { !it.deleted && it.kind==SyncKind.TASK }
    fun members(group: SyncRecord)=tasks.filter { it.task?.category==group.id || group.id in it.task?.tags.orEmpty() }.map { it.key }.toSet()
    fun toggle(record: SyncRecord,checked: Boolean) {
        chosen=if(checked) chosen+record.key+(if(record.kind==SyncKind.GROUP && !record.deleted) members(record) else emptySet())
            else {
                val remaining=chosen-record.key
                if(record.kind!=SyncKind.GROUP || record.deleted) remaining else {
                    val stillCovered=groups.filter { it.key in remaining }.flatMap { members(it) }.toSet()
                    remaining-(members(record)-stillCovered)
                }
            }
        // Unchecking a task also unchecks group selections that would implicitly include it.
        if(!checked && record.kind==SyncKind.TASK && !record.deleted) chosen=chosen-groups.filter { record.key in members(it) }.map { it.key }.toSet()
    }
    ContentSection(tr("选择同步内容"),Icons.Outlined.Checklist) {
        Text(ui.peer?.name?.let { tr("发送给 {0}" ,it) }?:tr("选择本机要发送的内容"),style=AppType.caption,color=LocalExtra.current.secondary)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            SelectionCount(tr("待办"),chosen.count { k -> tasks.any { it.key==k } },Modifier.weight(1f))
            SelectionCount(tr("分组"),chosen.count { k -> groups.any { it.key==k } },Modifier.weight(1f))
            SelectionCount(tr("删除"),chosen.count { k -> available.any { it.key==k && it.deleted } },Modifier.weight(1f),danger=true)
        }
        Text(tr("选择分组会同时选中组内待办；删除记录需要单独勾选。"),style=AppType.caption,color=LocalExtra.current.secondary)
        OutlinedTextField(search,{ search=it;visible=50 },Modifier.fillMaxWidth().testTag("sync-selection-search"),label={ Text(tr("搜索待办、分组或删除记录")) },singleLine=true)
        Row { AppTextButton({ chosen=available.filterNot { it.deleted }.map { it.key }.toSet() },Modifier.testTag("sync-select-all")) { Text(tr("全选内容")) };AppTextButton({ chosen=emptySet() },Modifier.testTag("sync-clear-all")) { Text(tr("清除选择")) } }
    }
    val sections=listOf("待办事项" to tasks,"分类" to groups.filter { it.group?.tag==false },"标签" to groups.filter { it.group?.tag==true },"删除记录" to available.filter { it.deleted })
    sections.forEach { (title,records) ->
        if(records.isNotEmpty()) {
            val matching=records.filter { search.isBlank() || it.title().contains(search,true) }
            if(matching.isNotEmpty()) ContentSection("${tr(title)} · ${matching.size}",when(title) { "待办事项"->Icons.Outlined.Assignment;"删除记录"->Icons.Outlined.DeleteOutline;"标签"->Icons.Outlined.Label;else->Icons.Outlined.FolderOpen }) {
                if(title=="删除记录") Text(tr("仅同步已勾选的删除操作；对方待办会移入回收站。"),style=AppType.caption,color=MaterialTheme.colorScheme.error)
                matching.take(visible).forEach { record ->
                    val meta=record.task?.let { "${it.task.date?:tr("无日期")}${if(it.task.date!=null && it.task.kind!=TimeKind.ALL_DAY) " ${it.task.time}" else ""} · ${when(it.state) { "OPEN"->tr("未完成");"COMPLETED"->tr("已完成");else->tr("已跳过") }}" }?:record.group?.let { tr("{0} 项待办 · 同时选择组内内容" ,members(record).size) }?:tr("删除操作 · 需单独确认")
                    Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .background(if(record.key in chosen) MaterialTheme.colorScheme.primaryContainer.copy(alpha=.55f) else androidx.compose.ui.graphics.Color.Transparent)
                        .toggleable(record.key in chosen,role=androidx.compose.ui.semantics.Role.Checkbox) { toggle(record,it) }
                        .padding(horizontal=8.dp,vertical=12.dp).testTag("sync-option-${record.key}"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Checkbox(record.key in chosen,null)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(record.title(),style=AppType.cardTitle,color=if(record.deleted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            Text(meta,style=AppType.caption,color=LocalExtra.current.secondary)
                        }
                    }
                }
                if(matching.size>visible) AppTextButton({ visible+=50 }) { Text(tr("继续显示（还有 {0} 项）" ,matching.size-visible)) }
            }
        }
    }
    if(available.none { search.isBlank() || it.title().contains(search,true) }) FormCard { ContentHint(if(search.isBlank()) tr("没有可发送的内容，可保持空选以接收对方的内容。") else tr("没有匹配的内容，请调整搜索关键词。")) }
    FormCard {
        Text(tr("已选 {0} 项" ,chosen.size),style=AppType.settingsLabel)
        AppButton({ onConfirm(chosen) },Modifier.fillMaxWidth().testTag("sync-selection-confirm")) { Text(tr("确认所选内容")) }
    }
}
@Composable private fun SelectionCount(label: String,count: Int,modifier: Modifier,danger: Boolean=false) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(count.toString(),style=AppType.dashboardCount,color=if(danger && count>0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text(label,style=AppType.caption,color=LocalExtra.current.secondary)
    }
}
@Composable private fun SyncConflicts(ui: LanUi,controller: LanSyncController) {
    var choices by remember(ui.conflicts) { mutableStateOf(emptyMap<String,Resolution>()) }
    var visible by remember { mutableIntStateOf(20) }
    ContentSection(tr("处理冲突"),Icons.Outlined.CompareArrows) {
        Text(tr("{0} 项冲突 · 已处理 {1} 项" ,ui.conflicts.size,choices.size),style=AppType.settingsLabel)
        ui.conflicts.take(visible).forEach { c ->
            FormDivider();Text("${kindLabel(c.local)} · ${c.local.title()}",style=AppType.sectionLabel)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ConflictValue(tr("本机"),c.local,c.remote,c.localGroups,c.remoteGroups,Modifier.weight(1f))
                ConflictValue(tr("对方"),c.remote,c.local,c.remoteGroups,c.localGroups,Modifier.weight(1f))
            }
            val options=if(c.local.kind==SyncKind.CALENDAR) listOf("保留本机","采用对方") else listOf("保留本机","采用对方",tr("保留两份"))
            FormChoice(tr("处理方式"),options,when(choices[c.key]) { Resolution.LOCAL->"保留本机";Resolution.REMOTE->"采用对方";Resolution.BOTH->tr("保留两份");null->tr("待选择") }) { value -> choices=choices+(c.key to when(value) { "保留本机"->Resolution.LOCAL;"采用对方"->Resolution.REMOTE;else->Resolution.BOTH }) }
            choices[c.key]?.let { choice -> AppTextButton({ choices=choices+ui.conflicts.filter { it.local.kind==c.local.kind }.associate { it.key to choice } }) { Text(tr("应用到本次同类冲突")) } }
        }
        if(ui.conflicts.size>visible) AppTextButton({ visible+=20 }) { Text(tr("继续显示冲突（还有 {0} 项）" ,ui.conflicts.size-visible)) }
        AppButton({ controller.resolve(choices) },Modifier.fillMaxWidth(),enabled=choices.size==ui.conflicts.size) { Text(tr("查看同步预览")) }
    }
}
@Composable private fun ConflictValue(label: String,r: SyncRecord,other: SyncRecord,groups: Map<String,String>,otherGroups: Map<String,String>,modifier: Modifier) {
    var fullNote by remember { mutableStateOf(false) }
    val task=r.task?.task?:r.rule?.task
    if(fullNote) AppAlertDialog(onDismissRequest={ fullNote=false },title={ Text(tr("{0} · 完整备注" ,label)) },text={ androidx.compose.foundation.text.selection.SelectionContainer { Text(task?.note.orEmpty(),Modifier.heightIn(max=400.dp).then(Modifier.verticalScroll(rememberScrollState())),style=AppType.body) } },confirmButton={ AppTextButton({ fullNote=false }) { Text(tr("关闭")) } })
    Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,style=AppType.sectionLabel,color=MaterialTheme.colorScheme.primary)
        if(r.deleted) Text(tr("已删除"),color=MaterialTheme.colorScheme.error,style=AppType.body)
        else {
            val otherFields=conflictFields(other,otherGroups)
            conflictFields(r,groups).forEach { (name,value) ->
                val changed=otherFields[name]!=value
                Text(tr(name),style=AppType.caption,color=LocalExtra.current.secondary)
                Text(if(name=="备注" && value.length>4000) value.take(4000)+"…" else value,style=AppType.caption,color=if(changed) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary)
                if(name=="备注" && value.length>4000) AppTextButton({ fullNote=true }) { Text(tr("阅读完整备注")) }
            }
        }
    }
}
private fun conflictFields(r: SyncRecord,groups: Map<String,String>): Map<String,String> {
    val rows=linkedMapOf(tr("标题") to r.title())
    if(r.deleted) return mapOf(tr("状态") to tr("已删除"))
    r.group?.let { rows[tr("分组类型")]=if(it.tag) tr("标签") else tr("分类") }
    val task=r.task?.task?:r.rule?.task
    if(task!=null) {
        rows["备注"]=task.note.ifBlank { tr("无备注") }
        rows["分类"]=(r.task?.category?:r.rule?.category)?.let { groups[it]?:tr("已移除分类") }?:tr("未分类")
        rows["标签"]=(r.task?.tags?:r.rule?.tags).orEmpty().map { groups[it]?:tr("已移除标签") }.joinToString("、").ifBlank { tr("无标签") }
        rows[tr("截止")]=if(task.kind==TimeKind.NONE) tr("无日期") else "${task.date} ${if(task.kind==TimeKind.ALL_DAY) tr("全天") else task.time}"
        if(task.kind==TimeKind.RANGE) rows["开始"]="${task.startDate} ${task.startTime}"
        rows[tr("时区")]=task.zone
        rows["优先级"]=when(task.priority) { 0->tr("无");1->tr("低");2->tr("中");else->tr("高") }
        rows[tr("提醒")]=if(task.mode==ReminderMode.ALARM) tr("强提醒") else tr("普通通知")
        rows[tr("提醒时间")]=task.reminders.joinToString("；") { p -> p.absoluteAt?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.of(task.zone)).toLocalDateTime().toString() }?:tr("{0} {1} 分钟" ,if(p.anchor=="START") tr("开始前") else tr("截止前"),p.beforeMinutes) }.ifBlank { tr("无提醒") }
        if(task.kind==TimeKind.ALL_DAY) rows[tr("全天提醒时间")]=task.allDayReminder
        rows[tr("催办间隔")]=if(task.overdueMinutes==0) tr("关闭") else tr("{0} 分钟" ,task.overdueMinutes)
        val repeat=task.repeat
        rows[tr("重复规则")]=tr("{0} · 间隔 {1}" ,lanRepeatLabel(repeat.kind),repeat.interval)+
            (if(repeat.weekdays.isEmpty()) "" else tr(" · 星期 {0}" ,repeat.weekdays.sorted().joinToString()))+
            (repeat.count?.let { tr(" · 共 {0} 次" ,it) }?:"")+(repeat.until?.let { tr(" · 截至 {0}" ,it) }?:"")+ 
            (if(repeat.monthlyLast) tr(" · 月末") else "")+(repeat.monthlyWeek?.let { tr(" · 第 {0} 周／星期 {1}" ,it,repeat.monthlyWeekday) }?:"")
        rows[tr("清单")]=task.checklist.joinToString("\n") { "${if(it.done) "☑" else "☐"} ${it.text}" }.ifBlank { tr("无清单") }
        rows[tr("附件")]=task.attachments.joinToString("\n") { "${it.name} · ${it.size/1024} KB" }.ifBlank { tr("无附件") }
    }
    r.task?.let {
        rows[tr("完成状态")]=when(it.state) { "OPEN"->tr("未完成");"COMPLETED"->tr("已完成");else->tr("已跳过") }
        it.ended?.let { time -> rows[tr("结束时间")]=java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString() }
        rows[tr("置顶")]=if(it.pinned) tr("已置顶") else tr("未置顶")
        rows[tr("暂停提醒")]=if(it.paused) tr("已暂停") else tr("未暂停")
        rows[tr("延后")]=it.snoozeUntil?.let { time -> java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString() }?:tr("未延后")
    }
    r.rule?.let { rows[tr("未来重复")]=if(it.active) tr("继续") else tr("停止");rows[tr("生效范围")]="${it.effectiveFrom?:tr("不限开始")}—${it.effectiveUntil?:tr("不限结束")}" }
    r.calendar?.let { val year=Codec.decodeFromString<CalendarYear>(it.data);rows[tr("日历版本")]=year.version;rows[tr("休假日期")]=year.holidays.sorted().joinToString();rows[tr("调休上班")]=year.working.sorted().joinToString() }
    return rows
}
private fun lanRepeatLabel(kind: RepeatKind)=when(kind) { RepeatKind.NONE->tr("不重复");RepeatKind.DAILY->tr("每日");RepeatKind.WEEKLY->tr("每周");RepeatKind.MONTHLY->tr("每月");RepeatKind.YEARLY->tr("每年");RepeatKind.WORKDAY->tr("法定工作日") }
