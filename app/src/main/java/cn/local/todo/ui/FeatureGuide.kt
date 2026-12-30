package cn.local.todo.ui

import cn.local.todo.i18n.tr

import cn.local.todo.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import cn.local.todo.ui.*

private data class GuideTarget(val owner: Any, val bounds: Rect, val reveal: suspend () -> Unit)

/** This session never enters Room, the reminder scheduler or the editor's saved-state cache. */
@Stable
class FeatureGuideSession(val replay: Boolean) {
    var progress by mutableStateOf(FeatureGuideProgress())
    var draft by mutableStateOf(TaskContent("", date = LocalDate.now().toString(), time = "09:00",
        category = tr("生活"), priority = 2, reminders = listOf(ReminderPoint())))
    var created by mutableStateOf(false)
    var completed by mutableStateOf(false)
    var remindersExpanded by mutableStateOf(false)
    var target by mutableStateOf("add")
    var tapProgress by mutableFloatStateOf(-1f)
    var swipeProgress by mutableFloatStateOf(0f)
    var swiping by mutableStateOf(false)
    var elapsed by mutableFloatStateOf(0f)
    var caption by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    var attempt by mutableIntStateOf(0)
    var panelHeight by mutableIntStateOf(0)
    private val createdAt = System.currentTimeMillis()
    private val targets = mutableStateMapOf<String, GuideTarget>()
    var add: (() -> Unit)? = null
    var save: (() -> Unit)? = null
    var open: (() -> Unit)? = null
    var close: (() -> Unit)? = null
    var complete: (() -> Unit)? = null
    var undo: (() -> Unit)? = null

    val sample: Occurrence get() {
        val content = draft.copy(title = draft.title.ifBlank { tr("下班后去散步") })
        return Occurrence(EXAMPLE_ID, EXAMPLE_ID, "guide", Codec.encodeToString(content), "", content.dueMillis(),
            content.date, content.priority, content.category, if (completed) "COMPLETED" else "OPEN", created = createdAt)
    }
    private val companion get() = TaskContent(tr("读几页喜欢的书"), note = tr("每天留一点时间给自己。"), category = tr("学习"),
        kind = TimeKind.NONE, reminders = emptyList())
    val items: List<Occurrence> get() = buildList {
        if (created && !completed) add(sample)
        add(Occurrence("guide-companion", "guide-companion", "guide", Codec.encodeToString(companion), "", null,
            null, 0, tr("学习"), created = createdAt))
    }
    internal fun register(key: String, owner: Any, bounds: Rect, reveal: suspend () -> Unit) { targets[key] = GuideTarget(owner, bounds, reveal) }
    internal fun remove(key: String, owner: Any) { if(targets[key]?.owner===owner) targets.remove(key) }
    fun bounds(key: String = target): Rect? = targets[key]?.bounds
    private suspend fun focus(key: String, text: String) {
        target = key; caption = text; tapProgress = -1f
        withTimeout(6000) {
            while (targets[key] == null) delay(32)
            targets.getValue(key).reveal()
            delay(400)
            while (bounds(key)?.let { it.width > 0 && it.height > 0 } != true) delay(32)
        }
    }
    private suspend fun tap() {
        Animatable(0f).animateTo(1f, tween(480)) { tapProgress = value }
        tapProgress = -1f
    }
    private suspend fun action(block: (() -> Unit)?) {
        checkNotNull(block) { tr("演示界面尚未准备好，请重播本步骤。") }.invoke()
        delay(600)
    }
    suspend fun play() {
        elapsed = 0f; error = null
        when (progress.step) {
            0 -> {
                focus("add", tr("点击待办页右上角的加号，新建待办。"))
                delay(1000); tap(); action(add)
                focus("title", tr("填写标题，简洁地写下要做的事。"))
                val title = tr("下班后去散步")
                title.indices.forEach { draft = draft.copy(title = title.take(it + 1)); delay(180) }
                delay(3000)
            }
            1 -> {
                focus("time", tr("设置截止日期和时间。示例：明天 18:00。"))
                delay(600); tap()
                draft = draft.copy(date = LocalDate.now().plusDays(1).toString(), time = "18:00")
                delay(1000)
                focus("reminders", tr("展开提醒时间，设置到期前 10 分钟提醒。"))
                tap(); remindersExpanded = true; delay(700)
                draft = draft.copy(reminders = listOf(ReminderPoint(beforeMinutes = 10)))
                delay(1000)
                focus("save", tr("点击右上角的勾号保存。实际使用时会按需引导开启提醒权限。"))
                tap(); action(save)
                focus("card", tr("保存后，待办会出现在列表中。"))
                delay(700)
            }
            2 -> {
                focus("card", tr("点击卡片即可查看完整内容。"))
                delay(700); tap(); action(open)
                focus("detail-title", tr("详情中可以查看标题、分类和优先级。"))
                delay(1400)
                focus("detail-time", tr("在时间与提醒板块查看截止时间和提醒点。"))
                delay(1400)
                focus("detail-close", tr("查看后点击返回，回到原来的列表位置。"))
                tap(); action(close)
            }
            3 -> {
                focus("card", tr("向右滑到卡片宽度的三分之一，出现“松手完成”后抬手。"))
                delay(1000); swiping = true
                Animatable(0f).animateTo(.82f, tween(1400, easing = AppMotion.Ease)) { swipeProgress = value }
                delay(500); action(complete)
                swiping = false; swipeProgress = 0f
                focus("undo", tr("完成后会出现“已完成”提示，并提供撤销入口。"))
                delay(2600)
            }
            4 -> {
                focus("undo", tr("如果不小心标记完成，及时点击“撤销”。"))
                delay(1200); tap(); action(undo)
                focus("card", tr("待办已恢复，可以继续处理。实际使用时撤销提示只会短暂保留。"))
                delay(3000)
            }
        }
        elapsed = 1f
        progress = progress.finishStep()
    }
    companion object { const val EXAMPLE_ID = "feature-guide-example" }
}

val LocalFeatureGuide = staticCompositionLocalOf<FeatureGuideSession?> { null }
val LocalReplayFeatureGuide = staticCompositionLocalOf<() -> Unit> { {} }

fun Modifier.featureGuideAnchor(key: String, enabled: Boolean = true): Modifier = composed {
    val guide = LocalFeatureGuide.current
    if (guide == null || !enabled) this else {
        val requester = remember { BringIntoViewRequester() }
        DisposableEffect(guide, key) { onDispose { guide.remove(key, requester) } }
        this.bringIntoViewRequester(requester).onGloballyPositioned {
            guide.register(key, requester, it.boundsInWindow()) { requester.bringIntoView() }
        }
    }
}

@Composable
fun FeatureGuideHost(vm: TodoViewModel, openId: String?, onOpened: () -> Unit) {
    FeatureGuideHost(vm,openId,onOpened,LocalContext.current.app.updates)
}

@Composable
fun FeatureGuideHost(vm: TodoViewModel, openId: String?, onOpened: () -> Unit,
    updates: cn.local.todo.update.UpdateManager) {
    // Read persisted settings before deciding: the ViewModel's default settings are not a migration signal.
    val loaded by remember(vm) { vm.repo.settings.flow.map { it as AppSettings? } }
        .collectAsStateWithLifecycle(initialValue = null)
    var decided by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<FeatureGuideSession?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(loaded) {
        if (!decided && loaded != null) {
            decided = true
            if (loaded!!.featureGuideVersion < FEATURE_GUIDE_VERSION) session = FeatureGuideSession(false)
        }
    }
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && !saving) session?.let { session = FeatureGuideSession(it.replay) }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val guide = session
    val glass = rememberGlassState()
    val updateGlass = rememberGlassState()
    val updateState by updates.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalReplayFeatureGuide provides { if (!saving) session = FeatureGuideSession(true) }) {
        Box(Modifier.fillMaxSize()) {
            if (decided && (guide == null || guide.replay)) {
                GlassSource(updateGlass,Modifier.fillMaxSize().then(if (guide != null || updateState.dialog) Modifier.clearAndSetSemantics { } else Modifier)) {
                    CompositionLocalProvider(LocalBackNavigationEnabled provides !(guide == null && updateState.dialog)) {
                        TodoScreen(vm, if (guide == null) openId else null, onOpened)
                    }
                }
            } else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            if (guide != null) key(guide) {
                CompositionLocalProvider(LocalFeatureGuide provides guide) {
                    GlassSource(glass,Modifier.fillMaxSize().clearAndSetSemantics { }) { TodoScreen(vm, null, {}) }
                    GuideOverlay(guide, glass, saving, onExit = { if (!saving) session = null }, onConfirm = {
                        if (guide.progress.canConfirm && !saving) {
                            saving = true
                            scope.launch {
                                try {
                                    // A previously unfinished user may complete through the settings entry too.
                                    // Rewatching never lowers or clears an existing completion record.
                                    vm.repo.settings.update { it.copy(featureGuideVersion = maxOf(it.featureGuideVersion, FEATURE_GUIDE_VERSION)) }
                                    session = null
                                } catch (e: Exception) {
                                    guide.error = tr("完成状态保存失败，请再次点击“我明白了”。")
                                } finally { saving = false }
                            }
                        }
                    })
                }
            }
            UpdateOverlay(updates, updateGlass, canShow = decided && guide == null)
        }
    }
}

private val guideTitles get() = listOf(tr("新建你的待办"), tr("安排时间与提醒"), tr("查看待办详情"), tr("右滑即可完成"), tr("撤销与恢复"))

@Composable
private fun GuideOverlay(guide: FeatureGuideSession, glass: GlassState, saving: Boolean, onExit: () -> Unit, onConfirm: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val step = guide.progress.step
    LaunchedEffect(guide, step, guide.attempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!guide.progress.ready) {
                try {
                    coroutineScope {
                        val timer = launch {
                            val duration = listOf(8000f, 9500f, 8000f, 7000f, 6000f)[step]
                            var millis = 0f
                            while (true) { delay(50); millis += 50; guide.elapsed = (millis / duration).coerceAtMost(.97f) }
                        }
                        guide.play(); timer.cancel()
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { guide.error = tr("演示未完成，请重播本步骤。") }
            }
        }
    }
    BackHandler { if(!saving) onExit() }
    val density = LocalDensity.current
    val blue = MaterialTheme.colorScheme.primary
    val windowOrigin = remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned {
        windowOrigin.value = it.boundsInWindow().topLeft
    }.semantics { testTagsAsResourceId = true }.testTag("feature-guide")) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val gap = with(density) { 16.dp.toPx() }
        val safeTop = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() } + gap
        val safeBottom = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() } + gap
        val target = guide.bounds()?.translate(-windowOrigin.value)
        val visible = target?.intersect(Rect(0f, safeTop, width, height - safeBottom))?.takeIf { it.width > 1 && it.height > 1 }
        val panelWidth = with(density) { minOf(maxWidth - 32.dp, 420.dp).toPx() }
        val paneCenter = if (maxWidth >= 840.dp && visible != null) visible.center.x else width / 2
        val preferredX = (paneCenter - panelWidth / 2).coerceIn(gap, (width - panelWidth - gap).coerceAtLeast(gap))
        val panelHeight = guide.panelHeight.toFloat()
        val bottomY = height - safeBottom - panelHeight
        val overlapsBottom = visible != null && visible.bottom + gap > bottomY &&
            visible.left < preferredX + panelWidth && visible.right > preferredX
        val aboveY = (visible?.top ?: 0f) - panelHeight - gap
        val sideX = if(overlapsBottom && aboveY < safeTop && visible != null) when {
            visible.right + gap + panelWidth <= width - gap -> width - panelWidth - gap
            visible.left - gap - panelWidth >= gap -> gap
            else -> null
        } else null
        val panelX = sideX ?: preferredX
        val panelY = if(overlapsBottom && sideX == null) aboveY.coerceAtLeast(safeTop) else bottomY.coerceAtLeast(safeTop)
        Canvas(Modifier.fillMaxSize().pointerInput(guide) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        }.clearAndSetSemantics { }) {
            val path = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                if (visible != null) addRoundRect(RoundRect(visible.inflate(5.dp.toPx()), CornerRadius(24.dp.toPx())))
            }
            drawPath(path, Color(0xFF13243B).copy(alpha = .43f))
            if (visible != null) {
                drawRoundRect(blue.copy(alpha = .9f), visible.inflate(5.dp.toPx()).topLeft,
                    visible.inflate(5.dp.toPx()).size, CornerRadius(24.dp.toPx()), style = Stroke(2.dp.toPx()))
                if (guide.tapProgress >= 0) {
                    drawCircle(blue.copy(alpha = (1 - guide.tapProgress) * .5f),
                        18.dp.toPx() + guide.tapProgress * 18.dp.toPx(), visible.center, style = Stroke(2.dp.toPx()))
                }
            }
        }
        if (visible != null && (guide.tapProgress >= 0 || guide.swiping)) {
            val finger = if (guide.swiping) Offset(visible.left + visible.width * (.1f + guide.swipeProgress), visible.center.y) else visible.center
            Box(Modifier.offset { IntOffset((finger.x - 20.dp.toPx()).toInt(), (finger.y - 20.dp.toPx()).toInt()) }
                .size(40.dp).background(blue.copy(alpha = .16f), CircleShape).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.TouchApp, null, Modifier.size(28.dp), tint = blue)
            }
        }
        Glass(glass, AppShape.card, Modifier.offset { IntOffset(panelX.toInt(), panelY.toInt()) }
            .width(with(density) { panelWidth.toDp() }).heightIn(max = maxHeight * .48f)
            .onSizeChanged { guide.panelHeight = it.height }) {
            // A readable inner wash also covers sharp source text on Android 10/11's blur fallback.
            Column(Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha=.88f))
                .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("功能引导 · {0} / {1}" ,step + 1,FEATURE_GUIDE_STEPS), Modifier.weight(1f), style = AppType.caption, color = blue)
                    AppIconButton(onExit, enabled = !saving, modifier = Modifier.size(HeaderButtonSize)) { GlassGlyph(Icons.Outlined.Close, tr("暂时退出引导")) }
                }
                Text(guideTitles[step], style = AppType.sheetTitle)
                Text(guide.caption.ifBlank { tr("正在准备演示…") }, style = AppType.body)
                Text(tr("示例演示，不会修改你的待办或触发提醒"), style = AppType.caption, color = LocalExtra.current.secondary)
                LinearProgressIndicator(progress = { guide.elapsed }, modifier = Modifier.fillMaxWidth(), color = blue)
                guide.error?.let { Text(it, style = AppType.caption, color = MaterialTheme.colorScheme.error) }
                if (guide.error != null && !guide.progress.ready) {
                    AppOutlinedButton({ guide.attempt++ }, Modifier.fillMaxWidth()) { Text(tr("重播本步骤")) }
                } else {
                    AppButton(if (step == FEATURE_GUIDE_STEPS - 1) onConfirm else ({ guide.progress = guide.progress.next() }),
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("guide-next"),
                        enabled = !saving && if (step == FEATURE_GUIDE_STEPS - 1) guide.progress.canConfirm else guide.progress.ready) {
                        Text(if (saving) tr("正在保存…") else if (step == FEATURE_GUIDE_STEPS - 1) tr("我明白了") else if (guide.progress.ready) tr("下一步") else tr("请先看完本步演示"))
                    }
                }
            }
        }
    }
}
