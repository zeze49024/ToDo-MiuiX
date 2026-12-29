package cn.local.todo.ui

import cn.local.todo.i18n.tr
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.*
import cn.local.todo.app
import cn.local.todo.focus.*
import cn.local.todo.reminder.capabilities
import kotlinx.coroutines.*

@Composable internal fun focusState(manager: FocusManager): FocusState? {
    val flow=remember(manager) {manager.state}
    return flow.collectAsStateWithLifecycle(initialValue=null).value
}
@Composable internal fun focusClock(manager: FocusManager,state: FocusState?): FocusNow {
    var now by remember {mutableStateOf(manager.now())}
    val scope=rememberCoroutineScope()
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {scope.launch {manager.reconcile();now=manager.now()}}
    LaunchedEffect(state?.token,state?.status,lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(isActive) {
                now=manager.now()
                if(state?.status==FocusStatus.RUNNING && state.remaining(now)==0L) manager.reconcile()
                delay(if(state?.status==FocusStatus.RUNNING) 250 else 1000)
            }
        }
    }
    return now
}

/** Preparation is deliberately short; settings and records have their own surfaces. */
@Composable fun FocusPage(vm: TodoViewModel,top: Dp,bottom: Dp,onPermissions: ()->Unit) {
    val context=LocalContext.current;val manager=context.app.focus
    val state=focusState(manager);val now=focusClock(manager,state)
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    var busy by remember {mutableStateOf(false)};var error by remember {mutableStateOf("")}
    var taskId by rememberSaveable {mutableStateOf<String?>(null)}
    var taskTitle by rememberSaveable {mutableStateOf("")};var title by rememberSaveable {mutableStateOf("")}
    val defaults=FocusConfiguration.normalize(settings.focus)
    var work by rememberSaveable(defaults.work) {mutableIntStateOf(defaults.work)}
    var short by rememberSaveable(defaults.short) {mutableIntStateOf(defaults.short)}
    var long by rememberSaveable(defaults.long) {mutableIntStateOf(defaults.long)}
    var every by rememberSaveable(defaults.every) {mutableIntStateOf(defaults.every)}
    var rounds by rememberSaveable(defaults.rounds) {mutableIntStateOf(defaults.rounds)}
    var tab by rememberSaveable {mutableIntStateOf(-1)}
    var arrangement by rememberSaveable {mutableStateOf(false)}
    var inspect by rememberSaveable {mutableStateOf(false)}
    var editRounds by rememberSaveable {mutableStateOf(false)}
    var adjustedNotice by rememberSaveable {mutableStateOf(false)}
    val plan=FocusPreferences(work,short,long,every,rounds)
    val pending=state!=null && state.status!=FocusStatus.IDLE
    fun enter() {context.startActivity(Intent(context,FocusActivity::class.java))}
    fun savePlan(p: FocusPreferences) {
        work=p.work;short=p.short;long=p.long;every=p.every;rounds=p.rounds
        vm.setting {it.copy(focus=p)}
    }
    LaunchedEffect(state?.status,settings.focus) {
        if(state?.status==FocusStatus.IDLE && settings.focus!=defaults) {
            vm.repo.settings.update {old->old.copy(focus=FocusConfiguration.normalize(old.focus))};adjustedNotice=true
        }
        if(state!=null && state.status!=FocusStatus.IDLE) {tab=-1;arrangement=false}
    }
    var caps by remember {mutableStateOf(capabilities(context))}
    var blocked by remember {mutableStateOf(FocusNotifications.blockedChannels(context))}
    fun begin() {
        if(busy || state?.status!=FocusStatus.IDLE) return
        plan.validate();busy=true;error=""
        scope.launch {
            try {manager.start(taskId,plan,title);title="";taskId=null;taskTitle="";enter()}
            catch(e: CancellationException) {throw e}
            catch(e: Exception) {error=e.message?:tr("无法开始，请重试")}
            finally {busy=false}
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scope.launch {vm.repo.settings.update {old->old.copy(permissionGuidesSeen=(old.permissionGuidesSeen+"focus-notifications").distinct())}}
        caps=capabilities(context);begin()
    }
    fun start() {
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED && "focus-notifications" !in settings.permissionGuidesSeen)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else begin()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {caps=capabilities(context);blocked=FocusNotifications.blockedChannels(context)}
    val day=focusDayNumbers(vm,state,now)
    BoxWithConstraints(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}.testTag("focus-page")) {
        val wide=maxWidth>=840.dp && !largeText()
        val diameter=if(wide) 290.dp else (maxHeight-top-bottom-340.dp).coerceIn(174.dp,218.dp)
        @Composable fun dial() {
            val active=state?.active()==true
            val remaining=if(pending) state!!.remaining(now) else work*60000L
            val label=if(!pending) tr("专注设置") else if(!active) tr("本组已结束") else if(state!!.status==FocusStatus.PAUSED) tr("已暂停") else state.phase.title()
            FocusCircle(FocusNotifications.format(remaining),label,if(!pending) 1f else if(active && state!!.goal>0) remaining.toFloat()/state.goal else 0f,
                if(pending) focusAccent(state!!) else MaterialTheme.colorScheme.primary,diameter,timeTag="focus-preview-time",onEdit=if(!pending && !busy && state!=null) ({tab=0}) else null)
            if(!pending) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
                listOf(25,45,60).forEach {value->
                    Surface(shape=RoundedCornerShape(13.dp),color=if(work==value) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier=Modifier.weight(1f,fill=false).heightIn(min=40.dp).clip(RoundedCornerShape(13.dp)).clickable(enabled=!busy && state!=null,role=Role.Button) {savePlan(plan.copy(work=value))}.testTag("focus-preset-$value")) {
                        Box(Modifier.padding(horizontal=13.dp,vertical=9.dp),contentAlignment=Alignment.Center) {Text(tr("{0} 分钟",value),style=AppType.chipLabel,color=if(work==value) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary,textAlign=TextAlign.Center)}
                    }
                }
            }
        }
        @Composable fun configuration() {
            val shown=if(pending) state!!.plan?:defaults else plan
            FocusRhythmSummary(shown,if(pending) state!!.total else rounds,
                onShort={if(pending) inspect=true else tab=1},onLong={if(pending) inspect=true else tab=1},
                onRounds={if(state?.active()==true && state.plan!=null) editRounds=true else if(pending) inspect=true else tab=2})
            FocusGoalCard(if(pending) state!!.focusTitle else title,if(pending) state!!.taskTitle else taskTitle,
                if(pending) state!!.taskId!=null else taskId!=null,{if(pending) inspect=true else arrangement=true},editable=!pending)
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(tr("每 {0} 轮长休息",shown.every),style=AppType.caption,color=LocalExtra.current.secondary)
                Text(tr("最后一轮后结束"),style=AppType.caption,color=LocalExtra.current.secondary)
            }
            if(error.isNotBlank()) Text(error,style=AppType.caption,color=MaterialTheme.colorScheme.error)
            AppButton({if(pending) enter() else start()},Modifier.fillMaxWidth().heightIn(min=54.dp).testTag(if(pending) "focus-return" else "focus-start"),enabled=!busy && state!=null) {
                Icon(if(pending) Icons.Outlined.OpenInFull else Icons.Outlined.PlayArrow,null,Modifier.size(20.dp));Spacer(Modifier.width(7.dp))
                Text(if(pending) {if(state!!.active()) tr("返回计时") else tr("查看结果")} else if(busy) tr("正在开始…") else tr("开始 {0} 分钟专注",work),textAlign=TextAlign.Center)
            }
            Text(if(pending) {if(state!!.active()) tr("离开全屏后继续计时，阶段结束会自动衔接。") else tr("查看结果并点击完成后，即可配置新一组专注。")}
                else tr("{0} 轮 · 预计 {1}，含休息",rounds,durationLabel(FocusConfiguration.plannedMinutes(plan)*60000L)),
                Modifier.fillMaxWidth(),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
            if(adjustedNotice) {
                ContentHint(tr("已将旧专注配置就近调整到新的范围与步长，正在进行的计时保持不变。"))
                AppTextButton({adjustedNotice=false},Modifier.testTag("focus-adjustment-dismiss")) {Text(tr("知道了"))}
            }
            if(!caps.notification || !caps.exact || blocked.isNotEmpty()) {
                Text(tr("后台提醒未就绪：{0}",if(!caps.notification) tr("通知未开启") else if(blocked.isNotEmpty()) tr("番茄钟通知类别被关闭") else tr("准确提醒未开启，阶段切换可能延迟")),style=AppType.caption,color=MaterialTheme.colorScheme.error)
                AppTextButton({
                    if(blocked.isNotEmpty()) context.startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,blocked.first())) else onPermissions()
                },Modifier.testTag("focus-permissions")) {Text(tr("检查提醒权限"))}
            }
        }
        if(wide) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=40.dp).padding(top=top,bottom=bottom),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max=1000.dp).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(40.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(18.dp)) {FocusTodayStrip(day);dial()}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(14.dp)) {configuration()}
            }
        } else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
            Column(Modifier.widthIn(max=480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=top,bottom=bottom),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                FocusTodayStrip(day);dial();configuration()
            }
        }
    }
    if(tab>=0 && !pending) FocusSettingsSheet(plan,tab,{tab=-1}) {savePlan(it);tab=-1}
    if(arrangement && !pending) FocusArrangementSheet(vm,title,taskId,taskTitle,{arrangement=false}) {t,id,name->title=t;taskId=id;taskTitle=name;arrangement=false}
    if(inspect && pending) FocusSheet(tr("本次安排"),{inspect=false}) {
        Text(state!!.title(),style=AppType.cardTitle)
        state.plan?.let {p->
            Text(tr("专注 {0} 分钟 · 短休息 {1} 分钟 · 长休息 {2} 分钟",p.work,p.short,p.long),style=AppType.body)
            Text(tr("每 {0} 轮长休息",p.every),style=AppType.caption,color=LocalExtra.current.secondary)
        }
        ContentHint(if(state.active()) tr("本组时长保持不变，可调整总轮数。") else tr("查看结果并点击完成后，即可配置新一组专注。"))
    }
    if(editRounds && state?.active()==true && state.plan!=null) FocusRoundsDialog(state,{editRounds=false},error,busy) {total,confirmed->
        if(!busy) {busy=true;scope.launch {try {manager.changeRounds(total,confirmed);editRounds=false} catch(e: CancellationException) {throw e} catch(e: Exception) {error=e.message?:tr("操作失败，请重试")} finally {busy=false}}}
    }
}

/** Fullscreen uses the same hierarchy as preparation, without app navigation. */
@Composable fun FocusTimerPage(vm: TodoViewModel,onExit: ()->Unit) {
    val context=LocalContext.current;val manager=context.app.focus
    val state=focusState(manager);val now=focusClock(manager,state)
    val scope=rememberCoroutineScope();var busy by remember {mutableStateOf(false)};var error by remember {mutableStateOf("")}
    var showStop by rememberSaveable {mutableStateOf(false)};var showRounds by rememberSaveable {mutableStateOf(false)}
    fun action(block: suspend ()->Unit) {
        if(busy)return;busy=true;error=""
        scope.launch {try {block()} catch(e: CancellationException) {throw e} catch(e: Exception) {error=e.message?:tr("操作失败，请重试")} finally {busy=false}}
    }
    LaunchedEffect(state?.status) {if(state?.status==FocusStatus.IDLE)onExit();if(state?.status==FocusStatus.FINISHED){showStop=false;showRounds=false}}
    Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}.testTag("focus-fullscreen")) {
        FullPage(if(state?.status==FocusStatus.FINISHED) tr("本组结果") else if(state?.phase==FocusPhase.SHORT || state?.phase==FocusPhase.LONG) tr("休息片刻") else tr("专注空间"),
            onExit,closeLabel=tr("返回专注页"),chromeModifier=Modifier.testTag("focus-header"),action={
                if(state?.active()==true && state.plan!=null) GlassButton(Icons.Outlined.Tune,tr("调整重复轮数"),{showRounds=true},Modifier.testTag("focus-edit-rounds"))
                else if(state?.status==FocusStatus.FINISHED) GlassButton(Icons.Outlined.History,tr("专注记录"),{context.startActivity(Intent(context,FocusHistoryActivity::class.java))})
                else Spacer(Modifier.size(48.dp))
            }) {
            if(state==null) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {CircularProgressIndicator()}
            else if(state.status!=FocusStatus.IDLE) BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal=20.dp)) {
                val top=pageTopSpace();val wide=maxWidth>=840.dp && !largeText()
                val diameter=if(wide) 350.dp else (maxHeight-top-340.dp).coerceIn(176.dp,240.dp)
                val accent=focusAccent(state)
                @Composable fun heading() {
                    FocusPhaseBadge(state)
                    Text(if(state.phase==FocusPhase.WORK) state.title() else if(state.phase==FocusPhase.LONG) tr("留一点时间，慢慢恢复。") else tr("站起来，松一口气。"),
                        Modifier.fillMaxWidth().testTag("focus-session-title"),style=AppType.sheetTitle.copy(fontSize=22.sp,lineHeight=30.sp),textAlign=TextAlign.Center)
                    if(state.phase!=FocusPhase.WORK) Text(tr("本轮休息结束后自动进入专注"),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
                    else if(state.focusTitle.isNotBlank() && state.taskId!=null) Text(tr("关联待办 · {0}",state.taskTitle),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
                }
                @Composable fun controls() {
                    FocusRoundIndicator(state);FocusNextStage(state)
                    AppButton({action {if(state.status==FocusStatus.RUNNING)manager.pause() else manager.resume()}},Modifier.fillMaxWidth().heightIn(min=54.dp).testTag("focus-pause-resume"),enabled=!busy,
                        colors=ButtonDefaults.buttonColors(containerColor=accent,contentColor=focusOnAccent(state))) {
                        Icon(if(state.status==FocusStatus.RUNNING) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,null);Spacer(Modifier.width(7.dp));Text(if(state.status==FocusStatus.RUNNING) tr("暂停") else tr("继续"))
                    }
                    TextButton({showStop=true},Modifier.testTag("focus-stop"),enabled=!busy) {Text(tr("结束本组"),color=LocalExtra.current.secondary,style=AppType.taskMeta)}
                    Text(tr("返回后仍继续计时"),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
                    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error,style=AppType.caption)
                }
                @Composable fun timer() {
                    val left=state.remaining(now);val seconds=(left+999)/1000
                    FocusCircle(FocusNotifications.format(left),if(state.status==FocusStatus.PAUSED) tr("已暂停") else tr("剩余时间"),if(state.goal>0)left.toFloat()/state.goal else 0f,accent,diameter,
                        description=tr("剩余 {0} 分 {1} 秒",seconds/60,seconds%60))
                }
                when {
                    state.status==FocusStatus.FINISHED->FocusResult(vm,state,top,busy,{action {manager.acknowledge()}},error)
                    wide->Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=top+16.dp,bottom=24.dp,start=24.dp,end=24.dp),
                        horizontalArrangement=Arrangement.spacedBy(40.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.weight(1f),contentAlignment=Alignment.Center){timer()}
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){heading();controls()}
                    }
                    else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=top+8.dp,bottom=20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        heading();timer();controls()
                    }
                }
            }
        }
        if(showStop && state?.active()==true) AppAlertDialog(onDismissRequest={if(!busy)showStop=false},modifier=Modifier.semantics {testTagsAsResourceId=true},title={Text(tr("结束本组专注？"))},text={Text(tr("当前未完成的专注将按实际时长保存为中断；已完成的轮次保留。休息和暂停时间不计入。"))},
            confirmButton={AppTextButton({action {manager.stop();showStop=false}},Modifier.testTag("focus-stop-confirm"),enabled=!busy){Text(tr("确认结束本组"),color=MaterialTheme.colorScheme.error)}},
            dismissButton={AppTextButton({showStop=false},enabled=!busy){Text(tr("继续当前计时"))}})
        if(showRounds && state?.active()==true && state.plan!=null) FocusRoundsDialog(state,{showRounds=false},error,busy) {total,confirmed->action {manager.changeRounds(total,confirmed);showRounds=false}}
    }
}

@Composable private fun FocusPhaseBadge(state: FocusState) {
    val accent=focusAccent(state)
    Row(Modifier.background(accent.copy(alpha=.12f),CircleShape).padding(horizontal=13.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Icon(if(state.status==FocusStatus.PAUSED) Icons.Outlined.Pause else if(state.phase==FocusPhase.WORK) Icons.Outlined.Timer else Icons.Outlined.Coffee,null,Modifier.size(15.dp),tint=accent)
        Text(if(state.status==FocusStatus.PAUSED) tr("{0}已暂停",state.phase.title()) else tr("{0}进行中",state.phase.title()),style=AppType.chipLabel,color=accent)
    }
}

@Composable private fun FocusResult(vm: TodoViewModel,state: FocusState,top: Dp,busy: Boolean,onDone: ()->Unit,error: String) {
    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        Column(Modifier.widthIn(max=580.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=top+20.dp,bottom=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(20.dp)) {
            Box(Modifier.size(60.dp).background(MaterialTheme.colorScheme.surface,RoundedCornerShape(21.dp)),contentAlignment=Alignment.Center) {Icon(Icons.Outlined.Check, null,Modifier.size(28.dp),tint=focusGreen())}
            Text(if(state.earlyEnd) tr("本组已提前结束") else tr("这一段专注，完成了。"),Modifier.testTag("focus-result-heading"),style=AppType.detailTitle.copy(fontSize=24.sp,lineHeight=34.sp),textAlign=TextAlign.Center)
            Text(state.title(),style=AppType.taskMeta,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(durationLabel(state.focused),Modifier.testTag("focus-result-duration"),style=AppType.dashboardCount.copy(fontSize=40.sp,lineHeight=50.sp,fontFeatureSettings="tnum"),textAlign=TextAlign.Center)
                Text(tr("实际专注时长"),style=AppType.caption,color=LocalExtra.current.secondary)
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                Text("${state.done}",Modifier.testTag("focus-result-rounds"),style=AppType.sectionTitle)
                Text(tr("个完整番茄"),style=AppType.caption,color=LocalExtra.current.secondary)
            }
            if(state.taskId!=null) FormCard {
                Text(tr("关联待办"),style=AppType.caption,color=LocalExtra.current.secondary)
                Text(state.taskTitle,style=AppType.cardTitle)
                FocusQuickComplete(vm,state)
            }
            Text(if(state.earlyEnd) tr("记录已保存，未完成的专注阶段不计入完成轮数。") else tr("记录已保存，休息和暂停不计入专注时长。"),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
            if(error.isNotBlank()) Text(error,style=AppType.caption,color=MaterialTheme.colorScheme.error)
            AppButton(onDone,Modifier.fillMaxWidth().heightIn(min=54.dp).testTag("focus-result-done"),enabled=!busy) {Text(tr("完成"))}
        }
    }
}

internal fun durationLabel(millis: Long): String {
    val seconds=millis.coerceAtLeast(0)/1000
    return if(seconds<60) tr("{0} 秒",seconds) else if(seconds<3600) tr("{0} 分钟",seconds/60) else tr("{0} 小时 {1} 分",seconds/3600,(seconds%3600)/60)
}
