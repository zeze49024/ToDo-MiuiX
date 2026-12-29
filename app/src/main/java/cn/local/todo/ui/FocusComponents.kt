package cn.local.todo.ui

import cn.local.todo.i18n.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.focus.*
import java.time.*

@Composable internal fun focusGreen()=if(LocalExtra.current.dark) Color(0xFF46E89B) else Color(0xFF00864B)
@Composable internal fun focusAccent(state: FocusState)=if(state.phase==FocusPhase.WORK) MaterialTheme.colorScheme.primary else focusGreen()
@Composable internal fun focusOnAccent(state: FocusState)=if(state.phase==FocusPhase.WORK) MaterialTheme.colorScheme.onPrimary else if(LocalExtra.current.dark) Color(0xFF00341B) else Color.White

internal data class FocusDayNumbers(val duration: Long=0,val completed: Int=0)
@Composable internal fun focusDayNumbers(vm: TodoViewModel,state: FocusState?,now: FocusNow): FocusDayNumbers {
    val zone=ZoneId.systemDefault()
    val today=Instant.ofEpochMilli(now.wall).atZone(zone).toLocalDate()
    val flow=remember(today,zone) {vm.repo.dao.observeFocusSince(today.atStartOfDay(zone).toInstant().toEpochMilli())}
    val daily by flow.collectAsStateWithLifecycle(initialValue=emptyList())
    // A just-persisted round must not also appear as an unsaved active round.
    val ongoing=if(state?.active()==true && state.phase==FocusPhase.WORK && daily.none {it.id==state.token}) state.activeSpans(now) else emptyList()
    return FocusDayNumbers(daily.sumOf {FocusEngine.durationOn(it.record().spans,today,zone)}+FocusEngine.durationOn(ongoing,today,zone),
        daily.count {it.completed && Instant.ofEpochMilli(it.ended).atZone(zone).toLocalDate()==today})
}

@Composable internal fun FocusTodayStrip(numbers: FocusDayNumbers) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal=2.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(tr("今日已专注 {0}",durationLabel(numbers.duration)),style=AppType.taskMeta,color=LocalExtra.current.secondary,modifier=Modifier.testTag("focus-today-duration"))
        Text(tr("{0} 个完整番茄",numbers.completed),style=AppType.taskMeta,color=LocalExtra.current.secondary,modifier=Modifier.testTag("focus-today-count"))
    }
}

/** One neutral face and a thin remaining-time ring, used in both preparation and timing. */
@Composable internal fun FocusCircle(time: String,label: String,progress: Float,accent: Color,diameter: Dp,
    modifier: Modifier=Modifier,timeTag: String="focus-time",description: String?=null,onEdit: (()->Unit)?=null) {
    BoxWithConstraints(modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        val actualSize=minOf(maxWidth,diameter)
        val shape=CircleShape
        Box(Modifier.size(actualSize).then(if(onEdit!=null) Modifier.clip(shape).clickable(role=Role.Button,onClick=onEdit).semantics(mergeDescendants=true) {}.testTag("focus-settings-open") else Modifier),contentAlignment=Alignment.Center) {
            val face=MaterialTheme.colorScheme.surface
            val track=LocalExtra.current.divider
            Box(Modifier.fillMaxSize().padding(15.dp).then(if(usesSolidGlassBackground()) Modifier else Modifier.shadow(7.dp,shape,ambientColor=accent.copy(alpha=.05f),spotColor=accent.copy(alpha=.08f))).background(face,shape))
            Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
                val inset=4.dp.toPx();val stroke=Stroke(2.8.dp.toPx(),cap=StrokeCap.Round)
                drawCircle(track.copy(alpha=.75f),radius=size.minDimension/2-inset,style=stroke)
                val fraction=progress.coerceIn(0f,1f)
                if(fraction>0) drawArc(accent,-90f,360f*fraction,false,Offset(inset,inset),Size(size.width-inset*2,size.height-inset*2),style=stroke)
            }
            Column(Modifier.padding(26.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                val style=AppType.dashboardCount.copy(fontSize=if(diameter<=230.dp) 57.sp else 64.sp,lineHeight=76.sp,fontWeight=FontWeight.Normal,fontFeatureSettings="tnum")
                val measurer=rememberTextMeasurer();val density=LocalDensity.current
                val measured=measurer.measure(time,style,softWrap=false).size.width
                val available=with(density) {(actualSize-55.dp).toPx()}
                val fit=minOf(1f,available/measured.coerceAtLeast(1))
                Text(time,style=style.copy(fontSize=style.fontSize*fit,lineHeight=style.lineHeight*fit),color=MaterialTheme.colorScheme.onSurface,maxLines=1,softWrap=false,
                    modifier=Modifier.testTag(timeTag).then(if(description!=null) Modifier.clearAndSetSemantics {contentDescription=description} else Modifier))
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(label,style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.Center,modifier=Modifier.weight(1f,fill=false).testTag(if(onEdit!=null) "focus-settings-label" else "focus-phase"))
                    if(onEdit!=null) Icon(Icons.Outlined.ExpandMore,null,Modifier.size(16.dp),tint=LocalExtra.current.secondary)
                }
            }
        }
    }
}

@Composable internal fun FocusRhythmSummary(plan: FocusPreferences,total: Int=plan.rounds,onShort: ()->Unit,onLong: ()->Unit,onRounds: ()->Unit) {
    Surface(shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked=largeText() || maxWidth/LocalDensity.current.fontScale<260.dp
            val entries=listOf(Triple(tr("短休息"),tr("{0} 分钟",plan.short),onShort),Triple(tr("长休息"),tr("{0} 分钟",plan.long),onLong),Triple(tr("本次总轮数"),tr("{0} 轮",total),onRounds))
            val tags=listOf("focus-short-summary","focus-long-summary","focus-rounds-summary")
            if(stacked) Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=4.dp)) {
                entries.forEachIndexed {index,(label,value,click)->
                    if(index>0) FormDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button,onClick=click).testTag(tags[index]).padding(vertical=10.dp),
                        horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(label,Modifier.weight(1f),style=AppType.taskMeta,color=LocalExtra.current.secondary)
                        Text(if(index==2) total.toString() else value,Modifier.widthIn(max=140.dp),style=AppType.cardTitle,textAlign=TextAlign.End)
                    }
                }
            } else Row(Modifier.fillMaxWidth().padding(vertical=10.dp,horizontal=3.dp),verticalAlignment=Alignment.CenterVertically) {
                entries.forEachIndexed {index,(label,value,click)->
                    if(index>0) VerticalDivider(Modifier.height(32.dp),color=LocalExtra.current.divider)
                    Column(Modifier.weight(1f).heightIn(min=50.dp).clip(RoundedCornerShape(14.dp)).clickable(role=Role.Button,onClick=click)
                        .testTag(tags[index]).padding(horizontal=5.dp,vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)) {
                        Text(label,style=AppType.taskMeta,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
                        Text(value,style=AppType.cardTitle,textAlign=TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable internal fun FocusGoalCard(title: String,taskTitle: String,linked: Boolean,onClick: ()->Unit,modifier: Modifier=Modifier,editable: Boolean=true) {
    Surface(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(role=Role.Button,onClick=onClick).testTag("focus-arrangement-open"),
        shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surface) {
        Row(Modifier.heightIn(min=82.dp).padding(15.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                Icon(if(linked) Icons.Outlined.Link else Icons.Outlined.CenterFocusStrong,null,Modifier.size(19.dp),tint=MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(if(editable) tr("本次目标 · 选填") else tr("本次安排"),style=AppType.taskMeta,color=LocalExtra.current.secondary)
                Text(title.ifBlank {taskTitle.ifBlank {tr("自由专注")}},style=AppType.cardTitle,modifier=Modifier.testTag("focus-goal-title"))
                if(title.isNotBlank() && linked) Text(tr("关联待办 · {0}",taskTitle),style=AppType.caption,color=LocalExtra.current.secondary)
                else if(!linked) Text(tr("未关联待办"),style=AppType.caption,color=LocalExtra.current.secondary)
            }
            Icon(if(editable) Icons.Outlined.ChevronRight else Icons.Outlined.Info,null,Modifier.size(18.dp),tint=LocalExtra.current.secondary)
        }
    }
}

@Composable internal fun FocusRoundIndicator(state: FocusState) {
    Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(9.dp)) {
        if(state.plan!=null) Row(horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.CenterVertically,modifier=Modifier.clearAndSetSemantics {}) {
            val start=(state.done-4).coerceIn(0,(state.total-10).coerceAtLeast(0))
            repeat(minOf(state.total,10)) {offset->val index=start+offset;val current=index==state.done && state.phase==FocusPhase.WORK
                Box(Modifier.size(if(current) 17.dp else 6.dp,6.dp).background(if(index<state.done || current) focusAccent(state) else LocalExtra.current.divider,CircleShape))
            }
        }
        Text(if(state.plan==null) tr("上一版计时 · 保留当前阶段") else tr("已完成 {0} / {1} 轮",state.done,state.total),style=AppType.taskMeta,color=LocalExtra.current.secondary,modifier=Modifier.testTag("focus-round-progress"))
    }
}

@Composable internal fun FocusNextStage(state: FocusState) {
    val plan=state.plan?:return
    val done=state.phase==FocusPhase.WORK && state.done+1>=state.total
    val next=if(state.phase!=FocusPhase.WORK) FocusPhase.WORK else if(state.cycle+1>=state.every) FocusPhase.LONG else FocusPhase.SHORT
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(14.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(if(done) Icons.Outlined.CheckCircle else if(next==FocusPhase.WORK) Icons.Outlined.Timer else Icons.Outlined.Coffee,null,Modifier.size(19.dp),tint=focusAccent(state))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(tr("接下来"),style=AppType.caption,color=LocalExtra.current.secondary)
                Text(if(done) tr("本组完成") else tr("{0} · {1} 分钟",next.title(),plan.minutes(next)),style=AppType.taskMeta)
            }
            Text(if(done) tr("不再进入休息") else tr("自动衔接"),modifier=Modifier.weight(.65f,fill=false),style=AppType.caption,color=LocalExtra.current.secondary,textAlign=TextAlign.End)
        }
    }
}
