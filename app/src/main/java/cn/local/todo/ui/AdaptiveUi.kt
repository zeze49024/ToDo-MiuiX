package cn.local.todo.ui

import cn.local.todo.i18n.tr

import android.annotation.SuppressLint
import androidx.compose.ui.input.nestedscroll.nestedScroll
import top.yukonga.miuix.kmp.utils.overScrollVertical

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.interaction.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.*
import cn.local.todo.ui.*

data class PaneLayout(val wide: Boolean=false,val compact: Boolean=false,val bottom: Dp=0.dp)
val LocalPaneLayout=staticCompositionLocalOf { PaneLayout() }
val LocalGlassState=staticCompositionLocalOf<GlassState?> { null }
// Modal overlays own back navigation while preserving the background page and its state.
val LocalBackNavigationEnabled=staticCompositionLocalOf { true }
private val LocalMeasuredPageTop=compositionLocalOf<Dp?> { null }

// Resolve the radius against the measured diameter, including density rounding.
internal val RoundGlassShape = androidx.compose.foundation.shape.CornerSize(50).let { half ->
    top.yukonga.miuix.kmp.material.GlassShape(half, half, half, half, smoothing = 0f)
}
internal val HeaderButtonSize = top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults.ButtonSize

@Composable
internal fun GlassGlyph(icon: ImageVector, label: String?, tint: Color = MaterialTheme.colorScheme.onSurface) {
    val symbol = remember(icon) {
        when (icon) {
            Icons.Outlined.Add -> MiuixIcons.Symbol.Add
            Icons.Outlined.MoreHoriz -> MiuixIcons.Symbol.More
            Icons.Outlined.Close -> MiuixIcons.Symbol.Close1
            Icons.Outlined.Check -> MiuixIcons.Symbol.Ok
            Icons.Outlined.Edit -> MiuixIcons.Symbol.Edit
            Icons.Outlined.DeleteOutline -> MiuixIcons.Symbol.Delete
            Icons.Outlined.PlayArrow -> MiuixIcons.Symbol.Play
            Icons.Outlined.Pause -> MiuixIcons.Symbol.Pause
            Icons.AutoMirrored.Outlined.ArrowBack, Icons.Outlined.ChevronLeft -> MiuixIcons.Symbol.ChevronBackward
            Icons.Outlined.ChevronRight -> MiuixIcons.Symbol.ChevronForward
            else -> null
        }?.toImageVector()
    }
    if (symbol == null) Icon(icon, label, Modifier.size(24.dp), tint = tint)
    else top.yukonga.miuix.kmp.basic.Icon(
        imageVector = symbol, contentDescription = label, tint = tint,
        modifier = if (icon == Icons.Outlined.MoreHoriz) Modifier.rotate(90f) else Modifier
    )
}

@Composable fun GlassButton(icon: ImageVector,label: String,onClick: ()->Unit,modifier: Modifier=Modifier,enabled: Boolean=true,size: Dp=HeaderButtonSize,tone: GlassTone=GlassTone.Neutral,haptic: Boolean=false) {
    val clickFeedback=rememberClickFeedback()
    val click={if(haptic) clickFeedback();onClick()}
    val palette=top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
    val fill=if(tone==GlassTone.Blue) palette.primary else palette.surfaceContainer
    val tint=when { !enabled->LocalExtra.current.tertiary; tone==GlassTone.Blue->palette.onPrimary
        tone==GlassTone.Red->palette.error;else->palette.onSurface }
    val glyph:@Composable ()->Unit={ GlassGlyph(icon,label,tint) }
    val button=modifier.size(size).then(if(enabled) Modifier else Modifier.semantics { disabled() })
    top.yukonga.miuix.kmp.glass.GlassIconButton(
        onClick={ if(enabled) click() },modifier=button,size=size,shape=RoundGlassShape,
        fill=if(tone==GlassTone.Blue) fill else top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults.buttonFill(),
        backdrop=if(tone==GlassTone.Blue) null else glassBackdrop(LocalGlassState.current),content=glyph)
}

enum class PageNavigation { Back, Cancel }

/** A page in either the single window or the independently scrolling detail pane. */
// chromeModifier targets the floating header, rather than the page root.
@SuppressLint("ModifierParameter")
@Composable fun FullPage(title: String,onClose: ()->Unit,closeLabel: String?=null,action: (@Composable ()->Unit)?=null,chromeModifier: Modifier=Modifier,paintBackground: Boolean=true,navigation: PageNavigation=PageNavigation.Back,translateTitle: Boolean=true,content: @Composable ColumnScope.()->Unit) {
    val pane=LocalPaneLayout.current;val haze=rememberGlassState()
    val density=LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    val scroll=top.yukonga.miuix.kmp.basic.MiuixScrollBehavior()
    val expand=!pane.wide && !pane.compact
    val reserved=if(headerHeight>0.dp) headerHeight+8.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()+if(expand) 116.dp else 64.dp
    BackHandler(enabled=LocalBackNavigationEnabled.current,onBack=onClose)
    CompositionLocalProvider(LocalGlassState provides haze,LocalMeasuredPageTop provides reserved) {
        Box(Modifier.fillMaxSize().then(if(paintBackground) Modifier.background(MaterialTheme.colorScheme.background) else Modifier).imePadding()) {
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                GlassSource(haze,Modifier.fillMaxSize().padding(bottom=pane.bottom)
                    .overScrollVertical(onOffsetChanged={scroll.state.overscrollOffset=it})
                    .nestedScroll(scroll.nestedScrollConnection)) { Column(Modifier.fillMaxSize(),content=content) }
            }
            val back:@Composable ()->Unit={
                GlassButton(if(navigation==PageNavigation.Back) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Close,
                    closeLabel?:if(navigation==PageNavigation.Back) tr("返回上一页") else tr("取消编辑"),onClose,
                    modifier=Modifier.semantics { testTagsAsResourceId=true }.testTag(if(navigation==PageNavigation.Back) "page-back" else "page-cancel").featureGuideAnchor("detail-close",title=="待办详情"))
            }
            val caption=if(translateTitle) tr(title) else title
            val bar=Modifier.fillMaxWidth().onSizeChanged { size->
                headerHeight=maxOf(headerHeight,with(density){size.height.toDp()})
            }.then(chromeModifier)
            val actions:@Composable RowScope.()->Unit={if(action!=null) Box(Modifier.widthIn(max=144.dp)) {action()}}
            top.yukonga.miuix.kmp.glass.GlassTopAppBar(
                buttonSize=HeaderButtonSize,buttonShape=RoundGlassShape,
                isContentScrolled=true,title=caption,modifier=bar,expandable=expand,backdrop=glassBackdrop(haze),
                navigationIcon=back,actions=actions,scrollBehavior=scroll)

        }
    }
}

@Composable fun pageTopSpace(): Dp = LocalMeasuredPageTop.current?: (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + (if(LocalPaneLayout.current.compact) 72.dp else 112.dp)+headerExtra())
@Composable fun PageTopGradient() {
    Box(Modifier.fillMaxWidth().height(pageTopSpace()).background(Brush.verticalGradient(0f to MaterialTheme.colorScheme.background,.70f to MaterialTheme.colorScheme.background.copy(alpha=.97f),1f to Color.Transparent)))
}
@Composable fun FormCard(modifier: Modifier=Modifier,content: @Composable ColumnScope.()->Unit) {
    top.yukonga.miuix.kmp.basic.Card(modifier.fillMaxWidth().animateContentSize(AppMotion.page()),insideMargin=PaddingValues(0.dp)) { Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content) }
}
@Composable fun FormChoice(label: String,values: List<String>,selected: String,displayValue: (String)->String={tr(it)},onChoose: (String)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val shownLabel=tr(label);val shownValue=displayValue(selected)
        val stacked=LocalDensity.current.fontScale>=1.3f || (maxWidth<360.dp && shownLabel.length+shownValue.length>26)
        if(stacked) Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable {expanded=true}.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(shownLabel,Modifier.testTag("form-choice-label"),style=AppType.body)
                Text(shownValue,Modifier.testTag("form-choice-value"),style=AppType.taskMeta,color=LocalExtra.current.secondary)
            }
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(20.dp).testTag("form-choice-chevron"),tint=LocalExtra.current.secondary)
        } else
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable { expanded=true }.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(shownLabel,Modifier.weight(1f).testTag("form-choice-label"),style=AppType.body)
            Text(shownValue,Modifier.weight(1f,fill=false).testTag("form-choice-value"),style=AppType.taskMeta,color=LocalExtra.current.secondary)
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(20.dp).testTag("form-choice-chevron"),tint=LocalExtra.current.secondary)
        }
        AppDropdownMenu(expanded,{ expanded=false }) { values.distinct().forEach { value -> DropdownMenuItem({ Text(displayValue(value)) },{ onChoose(value);expanded=false }) } }
    }
}
@Composable fun FormAction(label: String,value: String="",onClick: ()->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked=value.isNotBlank() && (LocalDensity.current.fontScale>=1.3f || (maxWidth<360.dp && label.length+value.length>26))
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable(onClick=onClick).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if(stacked) Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(label,style=AppType.body)
                Text(value,style=AppType.taskMeta,color=LocalExtra.current.secondary)
            } else {
                Text(label,Modifier.weight(1f),style=AppType.body)
                if(value.isNotBlank()) Text(value,Modifier.weight(1f,fill=false),style=AppType.taskMeta,color=LocalExtra.current.secondary)
            }
            Icon(Icons.Outlined.ChevronRight,null,Modifier.size(20.dp),tint=LocalExtra.current.secondary)
        }
    }
}

@Composable fun FormDivider() { HorizontalDivider(color=LocalExtra.current.divider.copy(alpha=.75f)) }
@Composable fun EmptyState(title: String,description: String,icon: ImageVector=Icons.Outlined.TaskAlt,action: String?=null,onAction: ()->Unit={}) {
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=64.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
        Icon(icon,null,Modifier.size(52.dp),tint=LocalExtra.current.tertiary)
        Text(title,style=AppType.sheetTitle)
        Text(description,style=AppType.taskMeta,color=LocalExtra.current.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        if(action!=null) AppButton(onAction,Modifier.heightIn(min=52.dp)) { Text(action) }
    }
}
