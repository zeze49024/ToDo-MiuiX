@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import kotlin.math.sin
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import cn.local.todo.ui.*

import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable fun ReminderHealth(vm: TodoViewModel) {
    val c=LocalContext.current;var caps by remember { mutableStateOf(capabilities(c)) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { caps=capabilities(c) }
    val modes by vm.reminderModes.collectAsStateWithLifecycle()
    val strong="ALARM" in modes
    val ordinary="NOTIFICATION" in modes
    val mode=if(strong && !caps.strongReady) ReminderMode.ALARM else ReminderMode.NOTIFICATION
    if((strong && !caps.strongReady) || (ordinary && !caps.ordinaryReady)) Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surfaceVariant,onClick={ openSettings(c,caps.repairTarget(mode)) }) {
        Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(AppIcons.NotificationReminders,null,modifier=Modifier.size(20.dp));Spacer(Modifier.width(8.dp))
            Text("${if(mode==ReminderMode.ALARM) tr("强提醒未就绪") else tr("提醒未就绪")} · ${caps.issues(mode).firstOrNull().orEmpty()}",style=AppType.caption,modifier=Modifier.weight(1f));Icon(AppIcons.ChevronForward,null)
        }
    }
}
@Composable fun Choice(label: String,values: List<String>,selected: String,onChoose: (String)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.widthIn(max=320.dp)) { AppOutlinedButton({ expanded=true },shape=AppShape.control,border=BorderStroke(.6.dp,LocalExtra.current.divider),colors=ButtonDefaults.outlinedButtonColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow,contentColor=MaterialTheme.colorScheme.onSurface),contentPadding=PaddingValues(horizontal=12.dp,vertical=10.dp)) { Text(tr(selected.ifBlank { label }),Modifier.weight(1f,fill=false),style=AppType.chipLabel);Spacer(Modifier.width(6.dp));Icon(AppIcons.ExpandMore1,null,Modifier.size(16.dp),tint=LocalExtra.current.secondary) }
        AppDropdownMenu(expanded,{ expanded=false }) { values.distinct().forEach { value -> DropdownMenuItem({ Text(tr(value)) },{ onChoose(value);expanded=false }) } }
    }
}
@Composable fun TaskRow(item: Occurrence,now: Long,modifier: Modifier=Modifier,selected: Boolean=false,onOpen: ()->Unit,onComplete: ()->Unit,
    multiSelect: Boolean=false,checked: Boolean=false,selectionLocked: Boolean=false,onSelect: ()->Unit={},onLongPress: (() ->Unit)?=null) {
    val task=remember(item.content) { item.task() };val overdue=item.state=="OPEN" && item.due!=null && item.due<now
    val motion=LocalAppMotion.current
    val cardSource="${LocalCardSource.current}:card:${item.id}"
    val open={ motion?.cardSource=cardSource;onOpen() }
    val completion=motion?.completing?.get(item.id)
    val feedback=completion?:0f
    val confirmed=item.state=="COMPLETED" || feedback>.15f
    val interaction=remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressure by animateFloatAsState(if(pressed) .985f else 1f,tween(AppMotion.Press),label="Card press")
    val pressLight by animateFloatAsState(if(pressed) .08f else 0f,tween(AppMotion.Press),label="Card press light")
    val glow=sin(feedback*Math.PI).toFloat().coerceAtLeast(0f)
    val glowColor=MaterialTheme.colorScheme.primary
    val recent=motion?.created?.get(item.id)==true
    val entry=remember(item.id) { Animatable(if(recent) 0f else 1f) }
    LaunchedEffect(recent) {
        if(recent) {
            entry.snapTo(0f)
            entry.animateTo(1f,tween(260,easing=AppMotion.Ease))
            motion?.created?.remove(item.id)
        }
    }
    val guide=LocalFeatureGuide.current?.takeIf { item.id==FeatureGuideSession.EXAMPLE_ID }
    val wiggle=selectionWiggle(multiSelect,item.id)
    DisposableEffect(item.id) { onDispose { BatchWiggleProbe.angles.remove(item.id) } }
    var demoWidth by remember { mutableIntStateOf(0) }
    var swipeOffset by remember(item.id) { mutableFloatStateOf(0f) }
    var settling by remember(item.id) { mutableStateOf(false) }
    val gesture=remember(item.id) { CardSwipeGesture() }
    val scope=rememberCoroutineScope()
    val haptic=LocalHapticFeedback.current
    val leftThreshold=with(LocalDensity.current) { 56.dp.toPx() }
    val latestComplete by rememberUpdatedState(onComplete)
    val latestOpen by rememberUpdatedState(open)
    fun settle() {
        settling=true
        scope.launch {
            try {
                Animatable(swipeOffset).animateTo(0f,tween(180,easing=AppMotion.Ease)) { swipeOffset=value }
            } finally { swipeOffset=0f;settling=false }
        }
    }
    val shownOffset=swipeOffset+demoWidth*(guide?.swipeProgress?:0f)
    val swipeReady=demoWidth>0 && shownOffset>=demoWidth/3f
    val canSwipe=completion==null && !settling && guide==null && !multiSelect
    Box(modifier) {
    Box(Modifier.motionAnchor("card:${item.id}",motion).featureGuideAnchor("card",guide!=null).onSizeChanged { demoWidth=it.width }
        .graphicsLayer { scaleX=pressure;scaleY=pressure;alpha=entry.value;translationY=12.dp.toPx()*(1f-entry.value);rotationZ=wiggle.value
            if(cn.local.todo.BuildConfig.DEBUG) BatchWiggleProbe.angles[item.id]=wiggle.value }
        .pointerInput(item.id,demoWidth,canSwipe) {
            if(!canSwipe) return@pointerInput
            detectHorizontalDragGestures(
                onDragStart={ gesture.begin(demoWidth.toFloat(),leftThreshold);swipeOffset=0f },
                onHorizontalDrag={ change,amount ->
                    change.consume()
                    val activate=gesture.drag(amount)
                    swipeOffset=gesture.offset
                    if(activate) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onDragEnd={
                    val action=gesture.release()
                    settle()
                    when(action) {
                        CardSwipeAction.COMPLETE -> latestComplete()
                        CardSwipeAction.OPEN_DETAILS -> latestOpen()
                        CardSwipeAction.NONE -> Unit
                    }
                },
                onDragCancel={ gesture.cancel();settle() }
            )
        }) {
        val completing=guide?.swiping==true || shownOffset>=0f
        val swipeColor=if(completing && swipeReady) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
        if(shownOffset!=0f) Box(Modifier.matchParentSize().clip(AppShape.card)
            .background(if(completing && swipeReady) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer).padding(12.dp),
            contentAlignment=if(completing) Alignment.CenterStart else Alignment.CenterEnd) {
            Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Icon(if(completing) AppIcons.MarkAsRead else AppIcons.Info,null,Modifier.size(22.dp),tint=swipeColor)
                Text(if(completing) {
                    if(item.state=="OPEN") { if(swipeReady) tr("松手完成") else tr("右滑完成") }
                    else if(swipeReady) tr("松手重新打开") else tr("右滑重新打开")
                } else tr("详情"),modifier=Modifier.widthIn(max=(with(LocalDensity.current) { kotlin.math.abs(shownOffset).toDp() }-24.dp).coerceAtLeast(24.dp)),
                    style=AppType.caption.copy(fontWeight=FontWeight.SemiBold),color=swipeColor)
            }
        }
        Box(Modifier.fillMaxWidth()) {
        top.yukonga.miuix.kmp.basic.Card(insideMargin=PaddingValues(0.dp),cornerRadius=24.dp,modifier=Modifier
            .graphicsLayer { translationX=shownOffset }.then(if(if(multiSelect) checked else selected) Modifier.border(if(multiSelect) 1.5.dp else 1.dp,MaterialTheme.colorScheme.primary.copy(alpha=.6f),AppShape.card) else Modifier).drawWithContent {
            drawContent()
            if(pressLight>0f) drawRoundRect(Color.White.copy(alpha=pressLight),cornerRadius=androidx.compose.ui.geometry.CornerRadius(24.dp.toPx()))
            if(glow>0f) drawRoundRect(Brush.radialGradient(listOf(glowColor.copy(alpha=glow*.14f),Color.Transparent),center=androidx.compose.ui.geometry.Offset(size.width*.8f,size.height*.2f),radius=size.maxDimension),cornerRadius=androidx.compose.ui.geometry.CornerRadius(24.dp.toPx()))
        }.clip(AppShape.card).combinedClickable(interactionSource=interaction,indication=LocalIndication.current,enabled=completion==null && !selectionLocked,
            onClick={ if(multiSelect) onSelect() else open() },onLongClick=onLongPress,onLongClickLabel=tr("选择待办"))
            .semantics {
                testTagsAsResourceId=true
                if(multiSelect) { this.selected=checked;role=Role.Checkbox;stateDescription=if(checked) tr("已选中") else tr("未选中") }
                customActions=if(multiSelect) emptyList() else listOfNotNull(onLongPress?.let { select -> CustomAccessibilityAction(tr("多选待办")) { if(completion==null && !selectionLocked) { select();true } else false } },CustomAccessibilityAction(if(item.state=="OPEN") tr("完成待办") else tr("重新打开待办")) {
                    if(completion==null) { onComplete();true } else false
                })
            }.testTag("task-card-${item.id}")) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                if(task.category.isNotBlank() || task.priority>0 || multiSelect || item.pinned) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(item.pinned) Icon(AppIcons.Pin,tr("已置顶"),Modifier.size(15.dp),tint=MaterialTheme.colorScheme.primary)
                        if(task.category.isNotBlank()) Row(Modifier.align(Alignment.CenterVertically),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.primary,CircleShape))
                            Text(task.category,style=AppType.taskMeta,color=LocalExtra.current.secondary)
                        }
                        if(task.priority>0) {
                            val x=LocalExtra.current
                            val pair=when(task.priority) { 3->x.high to x.highBg;2->x.medium to x.mediumBg;else->x.low to x.lowBg }
                            CardPill(when(task.priority) { 3->tr("高优先级");2->tr("中优先级");else->tr("低优先级") },color=pair.first,background=pair.second)
                        }
                    }
                    if(multiSelect) AppIconButton(onSelect,Modifier.size(HeaderButtonSize).testTag("batch-check-${item.id}"),enabled=!selectionLocked) {
                        Icon(if(checked) AppIcons.MarkAsRead else AppIcons.NoCardSelected,
                            if(checked) tr("取消选中：{0}" ,task.title) else tr("选中：{0}" ,task.title),Modifier.size(24.dp),
                            tint=if(checked) MaterialTheme.colorScheme.primary else LocalExtra.current.secondary)
                    }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text(task.title,Modifier.fillMaxWidth(),style=AppType.cardTitle,maxLines=if(largeText() || cn.local.todo.i18n.Localizer.locale.language=="en") Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,textDecoration=if(confirmed) TextDecoration.LineThrough else null,
                    color=if(item.state=="OPEN") MaterialTheme.colorScheme.onSurface else LocalExtra.current.secondary)
                Row(Modifier.padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.Top) {
                    val timeColor=if(overdue) MaterialTheme.colorScheme.error else if(task.kind==TimeKind.NONE) LocalExtra.current.secondary else MaterialTheme.colorScheme.primary
                    val timeText=if(overdue) overdueText(now-item.due) else compactTime(task)
                    val timeStyle=AppType.cardTime
                    val lineBox=with(androidx.compose.ui.platform.LocalDensity.current) { timeStyle.lineHeight.toDp() }
                    // MiSans digits and CJK ink sit above the centre of the first line box.
                    val opticalLift=with(androidx.compose.ui.platform.LocalDensity.current) {
                        if(cn.local.todo.i18n.Localizer.locale.language=="en") 0.dp
                        else timeStyle.fontSize.toDp() * 0.10f
                    }
                    Box(Modifier.height(lineBox),contentAlignment=Alignment.Center) {
                        Icon(if(overdue) AppIcons.Schedule else AppIcons.OnThisDay,null,
                            Modifier.size(lineBox*0.8f).offset(y = -opticalLift),tint=timeColor)
                    }
                    // Prefer wrapping a range between its endpoints on narrow,
                    // enlarged-text cards; expose the original time to readers.
                    Text(timeText.replace("–","–\u200B"),modifier=Modifier.weight(1f).clearAndSetSemantics { text=AnnotatedString(timeText) },style=timeStyle,color=timeColor)
                }
                if(task.note.isNotBlank()) Text(task.note,modifier=Modifier.padding(top=8.dp),style=AppType.taskMeta,color=LocalExtra.current.secondary,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(task.mode==ReminderMode.ALARM || item.paused || item.state=="SKIPPED" || item.state=="COMPLETED") {
                    FlowRow(Modifier.padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(task.mode==ReminderMode.ALARM) CardPill(tr("强提醒"),AppIcons.Alarm)
                        if(item.paused) CardPill(tr("已暂停"),AppIcons.NotificationMuted)
                        if(item.state=="SKIPPED") CardPill(tr("已跳过"),AppIcons.JumpNext)
                        if(item.state=="COMPLETED") CardPill(tr("已完成"),AppIcons.MarkAsRead)
                    }
                }
                if(task.checklist.isNotEmpty() || task.attachments.isNotEmpty() || task.repeat.kind!=RepeatKind.NONE || task.tags.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier) { FormDivider() }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(task.checklist.isNotEmpty()) CardMeta(AppIcons.Tasks,"${task.checklist.count { it.done }}/${task.checklist.size}",tr("子任务"))
                        if(task.attachments.isNotEmpty()) CardMeta(AppIcons.File,"${task.attachments.size}",tr("附件"))
                        if(task.repeat.kind!=RepeatKind.NONE) CardMeta(AppIcons.Cycle,repeatLabel(task.repeat.kind),tr("重复"))
                        task.tags.take(2).forEach { Text("#$it",modifier=Modifier,style=AppType.caption.copy(fontSize=12.sp),color=LocalExtra.current.secondary,maxLines=1,overflow=TextOverflow.Ellipsis) }
                        if(task.tags.size>2) Text("+${task.tags.size-2}",style=AppType.caption.copy(fontSize=12.sp),color=LocalExtra.current.secondary)
                    }
                }
            }
        }
    }
    }
    }
}
@Composable private fun CardPill(text: String,icon: androidx.compose.ui.graphics.vector.ImageVector?=null,color: Color=LocalExtra.current.secondary,background: Color=MaterialTheme.colorScheme.surfaceContainerHigh) {
    Surface(shape=CircleShape,color=background) {
        Row(Modifier.padding(horizontal=7.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            if(icon!=null) Icon(icon,null,Modifier.size(13.dp),tint=color)
            Text(text,style=AppType.chipLabel.copy(fontSize=12.sp,lineHeight=19.sp),color=color)
        }
    }
}
@Composable private fun CardMeta(icon: androidx.compose.ui.graphics.vector.ImageVector,text: String,label: String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Icon(icon,label,Modifier.size(14.dp),tint=LocalExtra.current.secondary)
        Text(text,style=AppType.caption.copy(fontSize=12.sp),color=LocalExtra.current.secondary)
    }
}
@Composable fun PriorityBadge(priority: Int) {
    val x=LocalExtra.current;val pair=when(priority) { 3->x.high to x.highBg;2->x.medium to x.mediumBg;else->x.low to x.lowBg }
    Surface(color=pair.second,shape=CircleShape) { Text(tr(when(priority) { 3->"高";2->"中";else->"低" }),Modifier.padding(horizontal=7.dp,vertical=3.dp),style=AppType.chipLabel,color=pair.first) }
}
fun compactTime(task: TaskContent): String {
    val date=task.date?.let(LocalDate::parse)?:return tr("未安排")
    val label=when(date) { LocalDate.now()->tr("今天");LocalDate.now().plusDays(1)->tr("明天");else->date.format(cn.local.todo.i18n.appDateFormatter(if(date.year==LocalDate.now().year) "M月d日" else "yyyy年M月d日")) }
    return when(task.kind) { TimeKind.NONE->tr("未安排");TimeKind.ALL_DAY->tr("{0} · 全天" ,label);TimeKind.RANGE->if(task.startDate==task.date) "$label ${task.startTime}–${task.time}" else "${task.startDate} ${task.startTime}–$label ${task.time}";else->"$label ${task.time}" }
}
fun overdueText(diff: Long)=when { diff<3600000 -> tr("逾期 {0} 分钟" ,(diff/60000).coerceAtLeast(1));diff<86400000->tr("逾期 {0} 小时" ,diff/3600000);else->tr("逾期 {0} 天" ,diff/86400000) }
@Composable private fun EmptyTasks(label: String,onAdd: ()->Unit) { Column(Modifier.fillMaxWidth().padding(vertical=64.dp),horizontalAlignment=Alignment.CenterHorizontally) {
    Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer,CircleShape),contentAlignment=Alignment.Center) { Icon(AppIcons.Log1,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(32.dp)) }
    Spacer(Modifier.height(20.dp));Text(label,style=AppType.sheetTitle);Spacer(Modifier.height(8.dp));Text(tr("添加任务，设置日期和提醒"),style=AppType.body,color=LocalExtra.current.secondary)
    AppTextButton(onAdd) { Text(tr("新增待办")) }
} }
