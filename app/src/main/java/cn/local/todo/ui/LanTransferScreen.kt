package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.local.todo.sync.*
import cn.local.todo.ui.*
import kotlin.math.min

internal fun transferTitle(ui: LanUi)=when(ui.stage) {
    SyncStage.DONE -> tr("同步完成")
    SyncStage.ERROR -> tr("同步未完成")
    SyncStage.CANCELLED -> tr("本次同步已取消")
    else -> when(ui.transfer?.phase) {
        TransferPhase.SEND -> tr("正在发送")
        TransferPhase.RECEIVE -> tr("正在接收")
        TransferPhase.SAVE -> tr("正在保存")
        TransferPhase.WAIT_PEER -> tr("等待对方确认")
        else -> tr("正在校验")
    }
}

/** A separate window covers the whole phone/tablet, rather than the settings detail pane. */
@Composable internal fun LanTransferScreen(ui: LanUi,onCancel: ()->Unit,onDone: ()->Unit,finishing: Boolean=false) {
    var confirmCancel by remember { mutableStateOf(false) }
    val terminal=ui.stage in listOf(SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED)
    val haze=rememberGlassState()
    Dialog(onDismissRequest={ if(terminal) onDone() else confirmCancel=!confirmCancel },properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false,dismissOnClickOutside=false)) {
        val view=LocalView.current
        val dark=LocalExtra.current.dark
        DisposableEffect(view,terminal,dark) {
            val window=(view.parent as? DialogWindowProvider)?.window
            window?.let { WindowCompat.getInsetsController(it,view).apply { isAppearanceLightStatusBars=!dark;isAppearanceLightNavigationBars=!dark } }
            if(!terminal) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        CompositionLocalProvider(LocalGlassState provides haze) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).semantics { testTagsAsResourceId=true;paneTitle=tr("局域网同步传输") }.testTag("sync-transfer-screen")) {
                val glow=MaterialTheme.colorScheme.primaryContainer
                if(!usesSolidGlassBackground()) GlassSource(haze,Modifier.fillMaxSize()) { Canvas(Modifier.fillMaxSize()) {
                    drawRect(Brush.radialGradient(listOf(glow.copy(alpha=.7f),Color.Transparent),center=Offset(size.width*.5f,size.height*.44f),radius=size.minDimension*.65f))
                } }
                BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                    val wide=maxWidth>=840.dp && !largeText()
                    Column(Modifier.fillMaxSize().padding(horizontal=if(wide) 36.dp else 24.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min=72.dp).padding(vertical=12.dp).testTag("sync-transfer-header"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            if(terminal) GlassButton(Icons.AutoMirrored.Outlined.ArrowBack,tr("返回设备列表"),onDone)
                            Text(tr("局域网同步"),Modifier.weight(1f),style=AppType.sheetTitle)
                            Text(if(ui.stage==SyncStage.DONE) tr("双方已完成") else if(ui.stage==SyncStage.ERROR) tr("需核对") else if(ui.stage==SyncStage.CANCELLED) tr("已结束") else tr("前台同步"),style=AppType.caption,color=if(ui.stage==SyncStage.DONE) LocalExtra.current.low else LocalExtra.current.secondary)
                        }
                        if(wide) Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=24.dp),horizontalArrangement=Arrangement.spacedBy(40.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) { TransferHeading(ui,finishing);LetterStack(ui,Modifier.fillMaxWidth().height(300.dp)) }
                            Column(Modifier.weight(1f).widthIn(max=520.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) { TransferInformation(ui,finishing,onDone,{ confirmCancel=true }) }
                        } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            TransferHeading(ui,finishing)
                            LetterStack(ui,Modifier.fillMaxWidth().height(if(largeText()) 180.dp else 224.dp))
                            TransferInformation(ui,finishing,onDone,{ confirmCancel=true })
                        }
                    }
                }
                if(confirmCancel && !terminal) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.22f)).safeDrawingPadding().padding(24.dp),contentAlignment=Alignment.Center) {
                    Glass(haze,AppShape.card,Modifier.widthIn(max=440.dp).fillMaxWidth().semantics { paneTitle=tr("取消同步确认");dialog() }.testTag("sync-cancel-dialog"),light=.1f) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            Text(tr("取消本次同步？"),style=AppType.sheetTitle)
                            Text(tr("取消会结束当前连接。若已开始保存，请重新连接并核对双方数据。"),style=AppType.body)
                            AppButton({ confirmCancel=false },Modifier.fillMaxWidth().testTag("sync-continue")) { Text(tr("继续同步")) }
                            AppTextButton({ confirmCancel=false;onCancel() },Modifier.fillMaxWidth().testTag("sync-cancel-confirm")) { Text(tr("取消同步"),color=MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun TransferHeading(ui: LanUi,finishing: Boolean) {
    val success=ui.stage==SyncStage.DONE
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(if(success) tr("双方已确认完成") else when(ui.transfer?.phase) { TransferPhase.SEND->tr("数据向外流动");TransferPhase.RECEIVE->tr("数据正在汇入");TransferPhase.SAVE->tr("写入本机数据");else->tr("核对同步状态") },style=AppType.sectionLabel,color=if(success) LocalExtra.current.low else MaterialTheme.colorScheme.primary)
        Text(transferTitle(ui),Modifier.semantics { heading();liveRegion=LiveRegionMode.Polite }.testTag("sync-transfer-title"),style=AppType.detailTitle,textAlign=TextAlign.Center)
        Text("${if(ui.transfer?.phase==TransferPhase.SEND) tr("发送至") else if(ui.transfer?.phase==TransferPhase.RECEIVE) tr("来自") else tr("与")} ${ui.peer?.name?:tr("已选设备")}${if(ui.transfer?.phase !in listOf(TransferPhase.SEND,TransferPhase.RECEIVE)) tr(" 同步") else ""}",style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
        if(finishing) Text(tr("此传输阶段已结束，正在显示下一步"),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
    }
}

/** Same paper-stack geometry as the selected web concept; incoming uses the inverse path. */
@Composable private fun LetterStack(ui: LanUi,modifier: Modifier) {
    val c=LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val running=ui.stage==SyncStage.TRANSFER && ui.transfer?.phase in listOf(TransferPhase.SEND,TransferPhase.RECEIVE)
    val enabled=Settings.Global.getFloat(c.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f
    val cycle=remember { Animatable(.25f) }
    LaunchedEffect(running,enabled,lifecycle,ui.transfer?.phase) {
        if(running && enabled && lifecycle==Lifecycle.State.RESUMED) { cycle.snapTo(0f);cycle.animateTo(1f,infiniteRepeatable(tween(4200,easing=LinearEasing))) }
        else cycle.snapTo(.25f)
    }
    val haze=LocalGlassState.current;val blue=MaterialTheme.colorScheme.primary
    val success=ui.stage==SyncStage.DONE
    val settled=remember { Animatable(1f) }
    LaunchedEffect(success,enabled) {
        if(success && enabled) { settled.snapTo(.86f);settled.animateTo(1f,keyframes { durationMillis=650;1.035f at 420 }) }
        else settled.snapTo(1f)
    }
    val tint=if(success) LocalExtra.current.low else if(ui.stage==SyncStage.ERROR) LocalExtra.current.medium else blue
    val density=LocalDensity.current
    BoxWithConstraints(modifier.clipToBounds().clearAndSetSemantics { },contentAlignment=Alignment.Center) {
        val travel=with(density) { min(136f,maxWidth.value*.41f).dp.toPx() }
        if(running) {
            // Moving sheets use the shared lightweight glass material; only the central sheet samples the backdrop.
            for(i in 0..1) Glass(null,AppShape.card,Modifier.size(112.dp,132.dp).graphicsLayer { rotationZ=if(i==0) 10f else -12f;translationY=(8+i*4).dp.toPx();alpha=.7f },light=.04f) { }
        }
        Glass(haze,if(success) CircleShape else AppShape.card,Modifier.size(if(running) 112.dp else 104.dp,if(running) 132.dp else 104.dp).graphicsLayer { rotationZ=if(running) -5f else 0f;scaleX=settled.value;scaleY=settled.value },light=if(running) .12f else .04f) {
            if(running) Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Notes,null,Modifier.size(28.dp),tint=blue)
                Box(Modifier.width(66.dp).height(3.dp).background(blue.copy(alpha=.4f),CircleShape))
                Box(Modifier.width(40.dp).height(3.dp).background(blue.copy(alpha=.25f),CircleShape))
            } else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { Icon(when {success->Icons.Outlined.Check;ui.stage==SyncStage.ERROR->Icons.Outlined.WifiOff;ui.stage==SyncStage.CANCELLED->Icons.Outlined.Close;ui.transfer?.phase==TransferPhase.SAVE->Icons.Outlined.Save;else->Icons.Outlined.FactCheck},null,Modifier.size(42.dp),tint=tint) }
        }
        if(running) repeat(3) { index ->
            Glass(null,AppShape.card,Modifier.size(72.dp,88.dp).graphicsLayer {
                val raw=(cycle.value+index/3f)%1f
                val p=if(ui.transfer?.phase==TransferPhase.RECEIVE) 1f-raw else raw
                val eased=FastOutSlowInEasing.transform(p)
                val direction=if(ui.transfer?.phase==TransferPhase.RECEIVE) -1f else 1f
                translationX=direction*travel*eased;translationY=-travel*.66f*eased
                scaleX=1f-eased*.48f;scaleY=scaleX;rotationZ=-5f+29f*eased
                alpha=if(!enabled) .75f else min(p*7f,(1f-p)*4f).coerceIn(0f,.9f)
            },light=.06f) { Column(Modifier.fillMaxSize().padding(15.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Box(Modifier.width(40.dp).height(3.dp).background(blue.copy(alpha=.45f),CircleShape))
                Box(Modifier.width(26.dp).height(3.dp).background(blue.copy(alpha=.25f),CircleShape))
            } }
        }
    }
}

private fun byteLabel(bytes: Long)=if(bytes<1024) "$bytes B" else if(bytes<1048576) "${bytes/1024} KB" else String.format(java.util.Locale.ROOT,"%.1f MB",bytes/1048576.0)
@Composable private fun TransferInformation(ui: LanUi,finishing: Boolean,onDone: ()->Unit,onCancel: ()->Unit) {
    val success=ui.stage==SyncStage.DONE
    val terminal=ui.stage in listOf(SyncStage.DONE,SyncStage.ERROR,SyncStage.CANCELLED)
    val p=ui.transfer
    val haze=LocalGlassState.current
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
        if(!terminal) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text(if(p?.attachments==true) tr("本方向附件进度") else tr("当前阶段"),style=AppType.sectionLabel,color=LocalExtra.current.secondary)
                Text(p?.fraction?.let { "${(it*100).toInt()}%" }?:tr("处理中"),Modifier.testTag("sync-progress-text"),style=if(p?.fraction!=null) AppType.dashboardCount else AppType.caption)
            }
            if(p?.fraction!=null) LinearProgressIndicator(progress={ p.fraction!! },modifier=Modifier.fillMaxWidth().testTag("sync-real-progress"))
            else if(!finishing) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if(finishing) tr("传输操作已结束。") else ui.message,style=AppType.body,color=LocalExtra.current.secondary)
            if(p?.fraction!=null) Text("${byteLabel(p.bytes)} / ${byteLabel(p.totalBytes)}",style=AppType.caption,color=LocalExtra.current.secondary)
            val counts=p?.counts?:RecordCounts()
            if(p?.phase==TransferPhase.RECEIVE && !p.attachments) Text(tr("正在接收内容，数量将在校验后确认。"),style=AppType.caption,color=LocalExtra.current.secondary)
            else Glass(haze,AppShape.card,Modifier.fillMaxWidth(),light=.04f) { CountsRow(counts) }
            Text(tr("请保持双方应用在前台打开。本版不提供后台持续同步。"),style=AppType.caption,color=LocalExtra.current.secondary)
        } else {
            Text(ui.message,Modifier.testTag("sync-result-message"),style=AppType.body,color=if(ui.stage==SyncStage.ERROR) LocalExtra.current.medium else LocalExtra.current.secondary)
            if(success) ui.summary?.let { result ->
                Glass(haze,AppShape.card,Modifier.fillMaxWidth(),light=.05f) {
                    Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(tr("本次实际变更"),style=AppType.sectionLabel)
                        ResultChanges(tr("发送 · 对方应用"),result.sent)
                        FormDivider()
                        ResultChanges(tr("接收 · 本机应用"),result.received)
                        FormDivider()
                        Text(tr("附件：已发送 {0} 个（{1}），已接收并校验 {2} 个（{3}）" ,result.sentFiles,byteLabel(result.sentBytes),result.receivedFiles,byteLabel(result.receivedBytes)),style=AppType.caption,color=LocalExtra.current.secondary)
                        Text(tr("已存在且校验一致的附件不重复传输。"),style=AppType.caption,color=LocalExtra.current.secondary)
                        Text(tr("分组关联调整不重复计入待办更新。"),style=AppType.caption,color=LocalExtra.current.secondary)
                    }
                }
            }
            Text(tr("本机：{0} · 对方：{1}" ,if(ui.localCommitted) tr("已保存") else tr("未确认保存"),if(ui.peerCommitted) tr("已确认保存") else tr("未确认保存")),Modifier.testTag("sync-both-status"),style=AppType.caption,color=if(success) LocalExtra.current.low else LocalExtra.current.secondary)
        }
        Glass(haze,AppShape.control,Modifier.fillMaxWidth(),tone=if(terminal) GlassTone.Blue else GlassTone.Neutral) {
            AppTextButton(if(terminal) onDone else onCancel,Modifier.fillMaxWidth().heightIn(min=48.dp).testTag(if(terminal) "sync-finish" else "sync-cancel")) { Text(if(terminal) tr("完成") else tr("取消同步")) }
        }
    }
}
@Composable private fun CountsRow(counts: RecordCounts) {
    if(largeText()) Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(tr("本阶段内容"),style=AppType.sectionLabel);Text(tr("待办 {0} · 分组 {1} · 附件 {2}" ,counts.tasks,counts.groups,counts.attachments),style=AppType.body)
    } else Row(Modifier.fillMaxWidth().padding(18.dp),horizontalArrangement=Arrangement.SpaceAround) {
        listOf(tr("待办") to counts.tasks,tr("分组") to counts.groups,tr("附件") to counts.attachments).forEach { (name,n) -> Column(horizontalAlignment=Alignment.CenterHorizontally) { Text("$n",style=AppType.calendarMonthTitle);Text(name,style=AppType.caption,color=LocalExtra.current.secondary) } }
    }
}
@Composable private fun ResultChanges(label: String,value: AppliedCounts) {
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,style=AppType.settingsLabel,color=MaterialTheme.colorScheme.primary)
        Text(tr("待办：新增 {0} · 更新 {1} · 删除 {2}" ,value.tasks.added,value.tasks.updated,value.tasks.deleted),style=AppType.caption)
        Text(tr("分组：新增 {0} · 更新 {1} · 删除 {2}" ,value.groups.added,value.groups.updated,value.groups.deleted),style=AppType.caption)
    }
}
