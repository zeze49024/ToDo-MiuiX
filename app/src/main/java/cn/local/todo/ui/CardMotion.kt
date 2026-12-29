package cn.local.todo.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import cn.local.todo.BuildConfig
import cn.local.todo.data.Occurrence
import cn.local.todo.ui.rememberGlassState
import android.app.ActivityManager
import android.os.Build
import androidx.compose.ui.platform.LocalContext

object CardDepthMotion {
    const val Duration=260
    const val Retreat=.04f
    val Blur=3.dp
}

/** Read actual graphics-layer properties in debug builds for transition checks. */
data class CardDepthFrame(val scale: Float,val alpha: Float,val blurred: Boolean,val blurPx: Float)
object CardMotionDebugProbe { val layers=mutableMapOf<String,CardDepthFrame>() }
val LocalCardSource=compositionLocalOf { "home" }

/** This layer owns only the list's depth. Detail typography/layout stays fixed. */
@Composable fun Modifier.cardBackdrop(pane: String="master"): Modifier {
    val motion=LocalAppMotion.current?:return this
    val wide=LocalPaneLayout.current.wide
    val context=LocalContext.current
    val blurAllowed=remember(context) { Build.VERSION.SDK_INT>=31 && !context.getSystemService(ActivityManager::class.java).isLowRamDevice }
    val active=motion.cardTargetId!=null || (pane=="master" && motion.groupTargetKey!=null)
    val depth by animateFloatAsState(if(!wide && active) 1f else 0f,
        tween(CardDepthMotion.Duration,easing=AppMotion.Ease),label="List depth")
    return this.semantics { testTagsAsResourceId=true }.testTag("card-list-backdrop-$pane").graphicsLayer {
        // Wide layouts keep the list usable throughout detail entry and exit.
        // Bypass any in-flight phone depth immediately after window resizing.
        val progress=if(wide) 0f else depth
        scaleX=1f-CardDepthMotion.Retreat*progress;scaleY=scaleX
        alpha=1f-.12f*progress
        val blurPx=CardDepthMotion.Blur.toPx()*progress
        renderEffect=if(blurAllowed && blurPx>.05f) BlurEffect(blurPx,blurPx,TileMode.Clamp) else null
        if(BuildConfig.DEBUG) CardMotionDebugProbe.layers[pane]=CardDepthFrame(scaleX,alpha,renderEffect!=null,blurPx)
    }
}

/** Keep outgoing details until their uniform fade finishes. Fixed full-size
 * content and no SizeTransform prevent title reflow or container deformation. */
@Composable fun CardDetailPortal(target: Occurrence?,motion: MotionCoordinator,modifier: Modifier=Modifier,content: @Composable (Occurrence)->Unit) {
    DepthPagePortal(target,{ it.id },motion,"card","card-detail-surface",modifier,content)
}

@Composable fun GroupPagePortal(target: MotionPage?,motion: MotionCoordinator,modifier: Modifier=Modifier,content: @Composable (MotionPage)->Unit) {
    DepthPagePortal(target,{ it.key },motion,"group","group-detail-surface",modifier,content)
}

/** Group lists and task details share fixed page geometry and uniform fading. */
@Composable private fun <T: Any> DepthPagePortal(target: T?,contentKey: (T)->String,motion: MotionCoordinator,slot: String,tag: String,modifier: Modifier,content: @Composable (T)->Unit) {
    val transition=updateTransition(target,label="Depth detail scene")
    val present by transition.animateFloat(transitionSpec={ tween(CardDepthMotion.Duration,easing=AppMotion.Ease) },label="Detail lifetime") { if(it==null) 0f else 1f }
    val active=target!=null || transition.isRunning
    SideEffect { motion.activePortals[slot]=active }
    DisposableEffect(motion,slot) { onDispose { motion.activePortals.remove(slot) } }
    // Retain an input barrier during exit; remove it with the final frame.
    if(target!=null || present>0f) Box(modifier.fillMaxSize().pointerInput(target?.let(contentKey)) {
        awaitPointerEventScope { while(true) { awaitPointerEvent().changes.forEach { it.consume() } } }
    })
    transition.AnimatedContent(modifier=modifier.fillMaxSize(),transitionSpec={
        (fadeIn(tween(CardDepthMotion.Duration,easing=AppMotion.Ease)) togetherWith
            fadeOut(tween(CardDepthMotion.Duration,easing=AppMotion.Ease))).using(null)
    },contentKey={ it?.let(contentKey)?:"empty" }) { item ->
        if(item!=null) {
            val pageHaze=rememberGlassState()
            CompositionLocalProvider(LocalGlassState provides pageHaze) {
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.testTag(tag)
                    .then(if(target?.let(contentKey)!=contentKey(item)) Modifier.clearAndSetSemantics { }.pointerInput(Unit) {
                        awaitPointerEventScope { while(true) { awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
                    } else Modifier)) { content(item) }
            }
        }
    }
}
