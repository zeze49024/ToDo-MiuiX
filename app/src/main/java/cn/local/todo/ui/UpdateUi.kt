package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.local.todo.BuildConfig
import cn.local.todo.app
import cn.local.todo.reminder.AlarmPresentation
import cn.local.todo.update.*
import cn.local.todo.ui.GlassState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

private fun updateSize(bytes: Long) = String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)

@Composable fun UpdateSettings(manager: UpdateManager = LocalContext.current.app.updates,compact: Boolean=false) {
    val state by manager.state.collectAsStateWithLifecycle()
    val content: @Composable ColumnScope.()->Unit = {
        ActionRow(tr("检查更新"), when(state.stage) {
            UpdateStage.CHECKING -> tr("正在检查新版本…")
            UpdateStage.DOWNLOADING -> tr("下载中 · {0} / {1}" ,updateSize(state.bytes),updateSize(state.total))
            UpdateStage.VERIFYING -> tr("正在校验安装包…")
            UpdateStage.READY -> tr("新版本已下载，点击安装")
            UpdateStage.FAILED -> state.message ?: tr("下载失败，点击重试")
            else -> state.message ?: tr("当前版本 {0}" ,BuildConfig.VERSION_NAME)
        }, Icons.Outlined.SystemUpdate, onClick = { manager.check(true) })
        FormDivider()
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            UpdateSource.entries.forEach { source ->
                FilterChip(selected = state.source == source, onClick = { manager.setSource(source) },
                    enabled = source.enabled, label = { Text(tr("{0} 源" ,source.label)) }, modifier = Modifier.semantics { testTagsAsResourceId = true }.testTag("update-source-${source.name}"))
            }
        }
        if(state.source == UpdateSource.GITHUB) GithubUpdateNotice()
        state.sourceInfo?.let { ContentHint(it) }
        SettingToggle(tr("接收预发布更新"), state.includeBeta, manager::setIncludeBeta)
    }
    if(compact) Column(verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    else ContentSection(tr("应用更新"), Icons.Outlined.SystemUpdate, tr("GitHub 更新源 · Gitee 暂停使用"),content=content)
}

internal val GITHUB_UPDATE_NOTICE get() = tr("使用GitHub更新源需启用魔法（七根木棍）才能正常使用。无法使用魔法（7根木棍）的用户请在粉丝交流群内手动下载最新.apk软件包更新。")

/** One full-text accessibility node; the visual line travels right-to-left in 35 seconds. */
@Composable private fun GithubUpdateNotice() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsState()
    val style = AppType.caption.copy(fontWeight = FontWeight.Bold)
    val color = if(MaterialTheme.colorScheme.background.luminance() < .5f) Color(0xFFFF858D) else Color(0xFFBA1A1A)
    val textWidth = rememberTextMeasurer().measure(GITHUB_UPDATE_NOTICE, style, softWrap = false, maxLines = 1).size.width.toFloat()
    val offset = remember { Animatable(0f) }
    val density = LocalDensity.current
    val animations = android.provider.Settings.Global.getFloat(context.contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    val staticText=!animations || largeText()
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().testTag("github-update-notice")
        .semantics { testTagsAsResourceId = true }) {
        val width = with(density) { maxWidth.toPx() }
        LaunchedEffect(width, textWidth, lifecycle, staticText) {
            if(staticText) { offset.snapTo(0f); return@LaunchedEffect }
            if(lifecycle != androidx.lifecycle.Lifecycle.State.RESUMED) return@LaunchedEffect
            while(isActive) {
                offset.snapTo(width)
                offset.animateTo(-textWidth, tween(35_000, easing = LinearEasing))
                delay(2_000)
            }
        }
        if(staticText) Text(GITHUB_UPDATE_NOTICE,style=style,color=color)
        else Text(GITHUB_UPDATE_NOTICE, style = style, color = color, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Visible,
            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer {
                translationX = offset.value
            })
    }
}

/** In-window modal keeps Haze's source and effect on the same render surface. */
@Composable fun UpdateOverlay(manager: UpdateManager, glass: GlassState, canShow: Boolean) {
    val state by manager.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var permissionPending by rememberSaveable { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        manager.show()
    }
    var continueInstall by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if(permissionPending) {
            permissionPending = false
            if(context.packageManager.canRequestPackageInstalls()) continueInstall = true
            else manager.installationError(tr("未允许安装更新。你可稍后点击“立即安装”继续，应用仍可正常使用。"))
        }
    }
    fun install() {
        if(opening) return
        opening = true
        scope.launch {
            try {
                val intent = withContext(Dispatchers.IO) { manager.installationIntent() }
                // Do not launch an Activity after the application has moved to the background or an alarm has taken over.
                if(!owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || AlarmPresentation.isAlarmVisible()) { manager.show(); return@launch }
                manager.markInstallAttempted()
                if(!context.packageManager.canRequestPackageInstalls()) {
                    permissionPending = true
                    permissions.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                } else installer.launch(intent)
            } catch(e: Exception) { manager.installationError(e.message ?: tr("无法打开安装界面，请稍后重试")) }
            finally { opening = false }
        }
    }
    LaunchedEffect(continueInstall) { if(continueInstall) { continueInstall = false; install() } }
    val lifecycle by owner.lifecycle.currentStateFlow.collectAsState()
    LaunchedEffect(state.stage, state.autoInstall, canShow, lifecycle) {
        if(canShow && state.stage == UpdateStage.READY && state.autoInstall && !permissionPending && lifecycle == androidx.lifecycle.Lifecycle.State.RESUMED) install()
    }
    val visible = canShow && state.dialog
    var backProgress by remember { mutableFloatStateOf(0f) }
    val latestVisible by rememberUpdatedState(visible)
    LaunchedEffect(visible) { if(visible) focus.clearFocus() }
    PredictiveBackHandler(enabled=visible) { progress ->
        try {
            progress.collect { event -> backProgress=event.progress.coerceIn(0f,1f) }
            if(latestVisible) manager.dismiss()
        } catch(e: CancellationException) { throw e }
        finally { backProgress=0f }
    }
    AnimatedVisibility(visible, enter = fadeIn(AppMotion.page()), exit = fadeOut(AppMotion.page())) {
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha=1f-backProgress*.25f }.background(Color.Black.copy(alpha = .20f))
            .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { manager.dismiss() }
            .safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
            Glass(glass, AppShape.card, Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = maxHeight)
                .testTag("update-dialog").semantics { paneTitle = tr("应用更新"); dialog() }
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }, light = .12f) {
                val lightweight = android.os.Build.VERSION.SDK_INT < 31 || context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
                val readability = if(lightweight) .55f else .08f
                Column(Modifier.fillMaxWidth().then(if(usesSolidGlassBackground()) Modifier.background(solidGlassColor()) else Modifier.background(Brush.verticalGradient(listOf(LocalExtra.current.glass.copy(alpha = readability), LocalExtra.current.glass.copy(alpha = readability * .85f)))))
                    .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Icons.Outlined.SystemUpdate)
                        Text(when(state.stage) {
                            UpdateStage.DOWNLOADING -> tr("正在下载更新")
                            UpdateStage.VERIFYING -> tr("正在校验安装包")
                            UpdateStage.READY -> tr("更新已准备好")
                            UpdateStage.FAILED -> tr("更新暂未完成")
                            UpdateStage.CHECKING -> tr("正在检查更新")
                            else -> if(state.release != null) tr("发现新版本") else tr("应用更新")
                        }, style = AppType.sheetTitle)
                    }
                    state.release?.let { release ->
                        Text("${BuildConfig.VERSION_NAME} → ${release.versionName}", style = AppType.sectionTitle, color = MaterialTheme.colorScheme.primary)
                        Text("${if(release.channel == "beta") tr("Beta 预发布") else tr("正式版")} · ${release.publishedAt.take(10)} · ${updateSize(release.sizeBytes)}",
                            style = AppType.caption, color = LocalExtra.current.secondary)
                        FormDivider()
                        Text(tr("更新内容"), style = AppType.sectionLabel)
                        release.notes.forEach { note ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("•", style = AppType.body, color = MaterialTheme.colorScheme.primary)
                                Text(note, style = AppType.body, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    state.sourceInfo?.let { Text(it, style = AppType.caption, color = LocalExtra.current.secondary) }
                    state.message?.let { Text(it, style = AppType.caption, color = if(state.stage == UpdateStage.FAILED) MaterialTheme.colorScheme.error else LocalExtra.current.secondary) }
                    when(state.stage) {
                        UpdateStage.CHECKING, UpdateStage.VERIFYING -> { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(tr("稍后也可在设置 → 关于中查看进度。"), style = AppType.caption) }
                        UpdateStage.DOWNLOADING -> {
                            LinearProgressIndicator(progress = { (state.bytes.toFloat() / state.total.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            Text("${updateSize(state.bytes)} / ${updateSize(state.total)}", style = AppType.caption)
                            AppTextButton(manager::cancel, Modifier.fillMaxWidth()) { Text(tr("取消下载")) }
                        }
                        UpdateStage.READY -> {
                            Text(if(context.packageManager.canRequestPackageInstalls()) tr("安装将由安卓系统确认。") else tr("下一步可能需要允许此应用安装更新，然后由安卓系统确认。"), style = AppType.caption)
                            AppButton({ install() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !opening) { Text(tr("立即安装")) }
                        }
                        UpdateStage.AVAILABLE, UpdateStage.FAILED -> if(state.release != null) {
                            AppButton(manager::download, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(if(state.stage == UpdateStage.FAILED) tr("重新下载") else tr("立即更新")) }
                        }
                        else -> AppTextButton({ manager.check(true) }, Modifier.fillMaxWidth()) { Text(tr("重新检查")) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        AppTextButton(manager::dismiss) { Text(if(state.release == null) tr("关闭") else tr("稍后")) }
                        if(state.stage == UpdateStage.AVAILABLE) AppTextButton(manager::ignore) { Text(tr("忽略此版本")) }
                    }
                }
            }
        }
    }
}
