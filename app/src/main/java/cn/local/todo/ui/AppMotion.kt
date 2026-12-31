package cn.local.todo.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.*
import cn.local.todo.data.Occurrence
import kotlin.math.roundToInt
import cn.local.todo.ui.rememberGlassState

/** One finite motion vocabulary. Compose's duration scale also applies here. */
object AppMotion {
    const val Press = 120
    const val Page = 250
    const val Expand = 360
    const val Collapse = 320
    val Ease = CubicBezierEasing(.2f,0f,0f,1f)
    fun <T> page(): TweenSpec<T> = tween(Page,easing=Ease)
    fun <T> placement(): TweenSpec<T> = tween(280,easing=Ease)
}

data class MotionPage(val kind: String,val item: Occurrence?=null,val name: String?=null,val groupKind: String?=null) {
    val key: String get() = "$kind:${groupKind?.let { "$it:" }.orEmpty()}${item?.id?:name.orEmpty()}"
}

class MotionCoordinator {
    val anchors = mutableMapOf<String,Rect>()
    var cardSource by mutableStateOf<String?>(null)
    var cardTargetId by mutableStateOf<String?>(null)
    var groupTargetKey by mutableStateOf<String?>(null)
    var cardResult by mutableStateOf<String?>(null)
    var pendingOrigin: String? = null
    var addButtonOwned by mutableStateOf(false)
    val activePortals=mutableStateMapOf<String,Boolean>()
    val overlayVisible: Boolean get() = activePortals.values.any { it }
    val completing = mutableStateMapOf<String,Float>()
    val created = mutableStateMapOf<String,Boolean>()
    fun from(key: String?) { pendingOrigin=key }
}
val LocalAppMotion = staticCompositionLocalOf<MotionCoordinator?> { null }

fun Modifier.motionAnchor(key: String,coordinator: MotionCoordinator?): Modifier =
    onGloballyPositioned { coordinator?.anchors?.set(key,it.boundsInWindow()) }

@Composable fun MotionDisclosure(visible: Boolean,content: @Composable ColumnScope.()->Unit) {
    AnimatedVisibility(visible,enter=fadeIn(tween(180))+expandVertically(AppMotion.page()),exit=fadeOut(tween(140))+shrinkVertically(AppMotion.page())) {
        Column(verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}

/** Retain the origin and outgoing page until reverse motion ends. New-task
 * entry uses a physically resizing button surface. Settings and profile slide within their pane; group pages and task details use their shared depth/fade portal. */
@Composable fun MotionPortal(
    target: MotionPage?,coordinator: MotionCoordinator,modifier: Modifier=Modifier,slot: String="primary",
    content: @Composable (MotionPage)->Unit,
) {
    var retained by remember { mutableStateOf<MotionPage?>(target) }
    var originKey by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf<Rect?>(null) }
    var host by remember { mutableStateOf(Rect.Zero) }
    val progress=remember { Animatable(if(target==null) 0f else 1f) }
    val keyboard=LocalSoftwareKeyboardController.current
    SideEffect { if(target!=null && target.key==retained?.key) retained=target }
    LaunchedEffect(target?.key) {
        if(target!=null) {
            if(retained==null) {
                originKey=coordinator.pendingOrigin
                origin=originKey?.let { coordinator.anchors[it] }
                coordinator.pendingOrigin=null
                progress.snapTo(0f)
            }
            // A new editor opened from another page still owns the add-button
            // origin. Do not reuse the previous details/menu origin.
            if(target.kind=="add" && coordinator.pendingOrigin!=null) {
                originKey=coordinator.pendingOrigin
                origin=originKey?.let { coordinator.anchors[it] }
                coordinator.pendingOrigin=null
            }
            retained=target
            coordinator.activePortals[slot]=true
            if(progress.value==0f && coroutineContext[MotionDurationScale]?.scaleFactor!=0f) {
                // Allow the final-size content to compose/layout before the
                // transition clock starts, especially on a cold editor entry.
                withFrameNanos { }
                withFrameNanos { }
            }
            progress.animateTo(1f,tween(AppMotion.Expand,easing=AppMotion.Ease))
        } else if(retained!=null) {
            keyboard?.hide()
            progress.animateTo(0f,tween(AppMotion.Collapse,easing=AppMotion.Ease))
            retained=null
            coordinator.activePortals.remove(slot)
            if(slot=="primary") coordinator.addButtonOwned=false
        } else if(slot=="primary") {
            coordinator.addButtonOwned=false
        }
    }
    DisposableEffect(coordinator,slot) { onDispose {
        coordinator.activePortals.remove(slot)
        if(slot=="primary") coordinator.addButtonOwned=false
    } }
    Box(modifier.onGloballyPositioned { host=it.boundsInWindow() }) {
        // Render the source surface on the very first requested frame too;
        // LaunchedEffect captures the origin before advancing its clock.
        val page=retained?:target
        if(page!=null && host.width>0f && host.height>0f) {
            val density=LocalDensity.current
            val targetRect=Rect(Offset.Zero,Size(host.width,host.height))
            val effectiveOriginKey=originKey?:if(page.kind=="add") coordinator.pendingOrigin else null
            val measured=(origin?:effectiveOriginKey?.let { coordinator.anchors[it] })?.translate(-host.topLeft)
            // On a tablet the source may be in the master pane. Project its
            // centre onto this pane, retaining its proportions and safe bounds.
            val source=measured?.let {
                val w=it.width.coerceIn(1f,host.width)
                val h=it.height.coerceIn(1f,host.height)
                val x=(it.center.x-w/2).coerceIn(0f,host.width-w)
                val y=(it.center.y-h/2).coerceIn(0f,host.height-h)
                Rect(x,y,x+w,y+h)
            }
            val startRadius=with(density) { 24.dp.toPx() }
            val moving by remember { derivedStateOf { progress.value<.999f } }
            val background=MaterialTheme.colorScheme.background
            val sourceColor=if(originKey?.startsWith("card:")==true) MaterialTheme.colorScheme.surface else background
            if(page.kind=="add" && effectiveOriginKey=="add" && source!=null) {
                ButtonPageMorph(source,targetRect,progress,closing=target==null) { content(page) }
            } else {
            val slide=page.kind=="settings" || page.kind=="my"
            Box(Modifier.fillMaxSize().graphicsLayer {
                val p=progress.value.coerceIn(0f,1f)
                if(slide) {
                    translationX=size.width*(1f-p)
                    clip=true
                    return@graphicsLayer
                }
                alpha=if(source==null) p else 1f
                shape=PortalShape(source?.let { lerp(it,targetRect,p) }?:targetRect,startRadius*(1f-p))
                clip=true
            }.drawBehind { drawRect(lerp(sourceColor,background,progress.value)) }) {
                // Consume empty-area taps as well as control taps; no click can
                // leak to the retained list while this page is closing.
                Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while(true) { val event=awaitPointerEvent();event.changes.forEach { it.consume() } } } })
                Box(Modifier.fillMaxSize().graphicsLayer { if(!slide) { alpha=progress.value;translationY=with(density) { 8.dp.toPx() }*(1f-progress.value) } }
                    .then(if(target==null) Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
                        awaitPointerEventScope { while(true) { awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
                    } else Modifier)) {
                    MotionContent(page,contentKey={ it.key }) { content(it) }
                }

            }
            }
        }
    }
}

/** One surface owns the button and page for the entire trip. Its measured
 * width/height and placement change, rather than revealing a stationary page.
 * The editor is measured once at destination constraints and uniformly scaled
 * inside that surface, so labels grow with it without reflowing or stretching.
 * The editor's backdrop is independent of the originating glass backdrop. */
@Composable private fun ButtonPageMorph(
    from: Rect,to: Rect,progress: Animatable<Float,AnimationVector1D>,closing: Boolean,
    content: @Composable ()->Unit,
) {
    val density=LocalDensity.current
    val background=MaterialTheme.colorScheme.background
    val iconColor=MaterialTheme.colorScheme.onSurface
    val dark=LocalExtra.current.dark
    val ice=if(dark) Color(0xFF9AC7FF) else Color(0xFFAFD5FF)
    val pageHaze=rememberGlassState()
    val buttonRadius=with(density) { (from.height/2f).toDp() }
    val shape=RoundedCornerShape(buttonRadius*(1f-progress.value))
    val solid=((progress.value-.06f)/.50f).coerceIn(0f,1f)
    val opaque=usesSolidGlassBackground()
    val startFill=solidGlassColor(GlassTone.Neutral)
    // Empty areas consume input too. On reverse, no outgoing control can run
    // twice or leak a click into the retained list.
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope { while(true) { awaitPointerEvent().changes.forEach { it.consume() } } }
    })
    Layout(modifier=Modifier.fillMaxSize(),content={
        Box(Modifier.semantics { testTagsAsResourceId=true }.testTag("new-task-morph-surface").graphicsLayer {
            this.shape=shape;clip=true
            shadowElevation=with(density) { (if(opaque) 4.dp else 14.dp).toPx() }*(1f-progress.value)
            ambientShadowColor=if(opaque) Color.Black.copy(alpha=.06f) else ice.copy(alpha=.09f)
            spotShadowColor=Color.Black.copy(alpha=if(dark) .20f else .12f)
        }) {
            if(opaque) Box(Modifier.matchParentSize().background(lerp(startFill,background,solid)))
            if(solid<1f) Glass(LocalGlassState.current,shape,Modifier.matchParentSize().graphicsLayer { alpha=1f-solid },light=.12f*(1f-progress.value),tone=GlassTone.Neutral) { }
            Box(Modifier.matchParentSize().background(background.copy(alpha=solid)))
            Layout(modifier=Modifier.fillMaxSize().then(if(closing || progress.value<.95f) Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
                awaitPointerEventScope { while(true) { awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
            } else Modifier),content={
                CompositionLocalProvider(LocalGlassState provides pageHaze) { Box(Modifier.fillMaxSize()) { content() } }
            }) { children,constraints ->
                val editor=children.single().measure(Constraints.fixed(to.width.roundToInt(),to.height.roundToInt()))
                val contentScale=constraints.maxWidth.toFloat()/editor.width
                layout(constraints.maxWidth,constraints.maxHeight) {
                    editor.placeWithLayer(0,0) {
                        transformOrigin=TransformOrigin(0f,0f)
                        scaleX=contentScale;scaleY=contentScale
                        alpha=((progress.value-.14f)/.62f).coerceIn(0f,1f)
                    }
                }
            }
            Icon(AppIcons.Add,null,Modifier.align(Alignment.Center).size(26.dp).graphicsLayer {
                alpha=(1f-progress.value/.24f).coerceIn(0f,1f)
            },tint=iconColor)
        }
    }) { children,constraints ->
        val bounds=lerp(from,to,progress.value.coerceIn(0f,1f))
        val surface=children.single().measure(Constraints.fixed(bounds.width.roundToInt().coerceAtLeast(1),bounds.height.roundToInt().coerceAtLeast(1)))
        layout(constraints.maxWidth,constraints.maxHeight) {
            surface.place(bounds.left.roundToInt(),bounds.top.roundToInt())
        }
    }
}

private class PortalShape(val bounds: Rect,val radius: Float): Shape {
    override fun createOutline(size: Size,layoutDirection: LayoutDirection,density: Density): Outline =
        Outline.Rounded(RoundRect(bounds,CornerRadius(radius,radius)))
}

/** Small, direction-aware page movement, without stretching content. */
@Composable fun <T> MotionContent(target: T,modifier: Modifier=Modifier,direction: (T,T)->Int={ _,_->1 },contentKey: (T)->Any?={ it },content: @Composable (T)->Unit) {
    val pixels=with(LocalDensity.current) { 18.dp.roundToPx() }
    AnimatedContent(targetState=target,modifier=modifier,transitionSpec={
        val sign=direction(initialState,targetState)
        (fadeIn(AppMotion.page())+slideInHorizontally(AppMotion.page()) { pixels*sign }) togetherWith
            (fadeOut(tween(180))+slideOutHorizontally(AppMotion.page()) { -pixels*sign }) using SizeTransform(clip=false)
    },contentKey=contentKey,label="Page content",content= { content(it) })
}
