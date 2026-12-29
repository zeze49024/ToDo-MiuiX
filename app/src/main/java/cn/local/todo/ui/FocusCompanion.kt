package cn.local.todo.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.local.todo.focus.*
import cn.local.todo.i18n.tr
import kotlinx.coroutines.*

/** An independent, thin companion above the unmodified navigation and add button. */
@Composable internal fun FocusCompanion(manager: FocusManager,state: FocusState,modifier: Modifier=Modifier,onError: (String)->Unit={}) {
    val context=LocalContext.current
    val now=focusClock(manager,state)
    val scope=rememberCoroutineScope();var busy by remember {mutableStateOf(false)}
    val paused=state.status==FocusStatus.PAUSED
    val phase=if(paused) tr("已暂停") else if(state.phase==FocusPhase.WORK) tr("专注中") else tr("休息中")
    val accent=focusAccent(state)
    val left=(state.total-state.done).coerceAtLeast(0)
    Box(modifier.navigationCapsuleSurface(LocalGlassState.current)
        .clickable(role=Role.Button,onClickLabel=tr("返回计时")) {context.startActivity(Intent(context,FocusActivity::class.java))}
        .semantics {testTagsAsResourceId=true}.testTag("focus-companion")) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val showMark=maxWidth/LocalDensity.current.fontScale>=300.dp
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(start=12.dp,end=4.dp,top=4.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(showMark) Box(Modifier.size(28.dp).background(accent.copy(alpha=.10f),CircleShape),contentAlignment=Alignment.Center) {
                    Icon(if(state.phase==FocusPhase.WORK) Icons.Outlined.Timer else Icons.Outlined.Coffee,null,Modifier.size(17.dp),tint=accent)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Text(state.title(),Modifier.testTag("focus-companion-title"),style=AppType.groupLabel.copy(fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium),maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(tr("共 {0} 轮 · 余 {1} 轮",state.total,left),Modifier.testTag("focus-companion-rounds"),style=AppType.caption.copy(fontSize=12.sp,lineHeight=16.sp),color=LocalExtra.current.secondary)
                }
                Column(horizontalAlignment=Alignment.End) {
                    Text(FocusNotifications.format(state.remaining(now)),Modifier.testTag("focus-companion-time"),style=AppType.dashboardCount.copy(fontSize=23.sp,lineHeight=27.sp,fontWeight=FontWeight.Medium,fontFeatureSettings="tnum"),color=accent)
                    Text(phase,Modifier.testTag("focus-companion-phase"),style=AppType.caption.copy(fontSize=12.sp,lineHeight=16.sp),color=accent)
                }
                AppIconButton({
                    if(!busy) {busy=true;scope.launch {try {if(paused)manager.resume(state.token) else manager.pause(state.token)}
                        catch(e: CancellationException) {throw e} catch(e: Exception) {onError(e.message?:tr("操作失败，请重试"))} finally {busy=false}}}
                },Modifier.size(48.dp).testTag("focus-companion-pause"),enabled=!busy) {
                    Icon(if(paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,if(paused) tr("继续") else tr("暂停"),Modifier.size(20.dp),tint=accent)
                }
            }
        }
    }
}
