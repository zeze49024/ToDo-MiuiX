package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.local.todo.data.Occurrence
import cn.local.todo.ui.GlassState

@Composable fun selectionWiggle(active: Boolean, id: String): State<Float> {
    val angle = remember { Animatable(0f) }
    val context = LocalContext.current
    fun animationsEnabled() = android.provider.Settings.Global.getFloat(context.contentResolver, "animator_duration_scale", 1f) > 0f
    var enabled by remember { mutableStateOf(animationsEnabled()) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { enabled = animationsEnabled() }
    LaunchedEffect(active, enabled, lifecycle) {
        if(active && enabled && lifecycle == Lifecycle.State.RESUMED) {
            val direction = if(id.hashCode() and 1 == 0) 1f else -1f
            angle.snapTo(-1.25f * direction)
            angle.animateTo(1.25f * direction, infiniteRepeatable(tween(310, easing = LinearEasing), RepeatMode.Reverse))
        } else angle.animateTo(0f, tween(120))
    }
    return angle.asState()
}

@Composable fun RowScope.BatchHeader(count: Int, allSelected: Boolean, enabled: Boolean, ready: Boolean, onAll: () -> Unit, onCancel: () -> Unit) {
    GlassButton(Icons.Outlined.Close, tr("退出多选"), onCancel, enabled = enabled)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(tr("已选 {0} 项" ,count), modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite }, style = AppType.sheetTitle, maxLines = if(largeText()) 3 else 1, overflow = TextOverflow.Ellipsis)
        Text(if(ready) tr("长按多选 · 点击切换选择") else tr("正在加载完整筛选结果…"), style = AppType.caption,
            color = LocalExtra.current.secondary, maxLines = if(largeText()) 3 else 1, overflow = TextOverflow.Ellipsis)
    }
    AppTextButton(onAll, enabled = enabled && ready, modifier = Modifier.semantics { testTagsAsResourceId=true }.testTag("batch-all")) { Text(if(allSelected) tr("取消全选") else tr("全选")) }
}

object BatchWiggleProbe { val angles = java.util.concurrent.ConcurrentHashMap<String, Float>() }

@Composable fun BatchActions(glass: GlassState, selected: Int, open: Int, enabled: Boolean, onComplete: () -> Unit, onDelete: () -> Unit, allPinned: Boolean=false, onPin: ()->Unit={}) {
    val feedback=rememberClickFeedback()
    Glass(glass, if(largeText()) AppShape.card else CircleShape, Modifier.widthIn(max = 560.dp).fillMaxWidth().semantics { testTagsAsResourceId=true }.testTag("batch-actions")) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),maxItemsInEachRow=if(largeText()) 1 else 3) {
            AppTextButton({ feedback();onPin() },Modifier.weight(1f).heightIn(min=48.dp).testTag("batch-pin"),enabled=enabled && selected>0) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) { Icon(Icons.Outlined.PushPin,null,Modifier.size(18.dp));Text(if(allPinned) tr("取消置顶") else tr("置顶"),style=AppType.caption) }
            }
            AppTextButton({ feedback();onComplete() }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("batch-complete"), enabled = enabled && open > 0) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) { Icon(Icons.Outlined.CheckCircle,null,Modifier.size(18.dp));Text(tr("标记完成"),style=AppType.caption) }
            }
            AppTextButton({ feedback();onDelete() }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("batch-delete"), enabled = enabled && selected > 0,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) { Icon(Icons.Outlined.DeleteOutline,null,Modifier.size(18.dp));Text(tr("删除"),style=AppType.caption) }
            }
        }
    }
}

/** A modal on the same Haze render surface, keeping the frosted material live. */
@Composable fun BatchDeleteDialog(items: List<Occurrence>, glass: GlassState, enabled: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit) {
    BackHandler(enabled=LocalBackNavigationEnabled.current) { if(enabled) onCancel() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .20f))
        .pointerInput(enabled) { detectTapGestures { if(enabled) onCancel() } }.safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
        Glass(glass, AppShape.card, Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = maxHeight)
            .testTag("batch-delete-dialog").semantics { paneTitle = tr("确认批量删除"); dialog() }
            .pointerInput(Unit) { detectTapGestures {} }) {
            Column(Modifier.fillMaxWidth().background(if(usesSolidGlassBackground()) solidGlassColor() else LocalExtra.current.glass.copy(alpha = .12f))
                .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(Icons.Outlined.DeleteOutline, tint = MaterialTheme.colorScheme.error)
                Text(tr("删除 {0} 项待办？" ,items.size), style = AppType.sheetTitle)
                items.take(4).forEach { Text("• ${it.task().title}", style = AppType.body, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if(items.size > 4) Text(tr("以及另外 {0} 项" ,items.size - 4), style = AppType.caption, color = LocalExtra.current.secondary)
                Text(tr("删除后移入回收站并保留 7 天；仅处理选中的期次，后续重复继续保留。"), style = AppType.caption, color = LocalExtra.current.secondary)
                AppButton(onConfirm, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("batch-delete-confirm"), enabled = enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text(if(enabled) tr("确认删除") else tr("正在删除…")) }
                AppTextButton(onCancel, Modifier.fillMaxWidth(), enabled = enabled) { Text(tr("取消删除")) }
            }
        }
    }
}
