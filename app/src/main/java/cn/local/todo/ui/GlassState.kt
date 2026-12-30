package cn.local.todo.ui

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import cn.local.todo.data.GlassMaterial
import top.yukonga.miuix.kmp.blur.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

val LocalGlassMaterial=staticCompositionLocalOf { GlassMaterial.LIQUID }
internal val LocalBlur=staticCompositionLocalOf { true }
private val Capturing=compositionLocalOf { emptySet<GlassState>() }

@Stable class GlassState internal constructor(internal val layer:LayerBackdrop?,internal val owner:android.view.View)
@Composable fun rememberGlassState():GlassState {
    val layer=if(glassRendering()!=GlassRendering.SOLID) rememberLayerBackdrop() else null
    val owner=LocalView.current
    return remember(layer,owner) { GlassState(layer,owner) }
}
@Composable internal fun lowMemoryGlass():Boolean {
    val context=LocalContext.current
    return remember(context) { context.getSystemService(ActivityManager::class.java)?.isLowRamDevice==true }
}
@Composable internal fun glassRendering()=if(!LocalBlur.current || !top.yukonga.miuix.kmp.material.isRuntimeShaderSupported() || lowMemoryGlass()) GlassRendering.SOLID
    else GlassPolicy.rendering(android.os.Build.VERSION.SDK_INT,LocalGlassMaterial.current,false)
@Composable internal fun liquidGlassEnabled()=LocalGlassMaterial.current==GlassMaterial.LIQUID
@Composable internal fun glassBackdrop(state:GlassState?)=state?.takeUnless { it in Capturing.current || LocalView.current!==it.owner }?.layer
@Composable fun Modifier.glassSource(state:GlassState):Modifier=state.layer?.let { layerBackdrop(it) }?:this
@Composable fun GlassSource(state:GlassState,modifier:Modifier=Modifier,content:@Composable BoxScope.()->Unit) {
    Box(modifier.glassSource(state).background(MiuixTheme.colorScheme.surface)) {
        CompositionLocalProvider(Capturing provides Capturing.current+state) { content() }
    }
}

// Mount at the same pane origin as GlassSource. Sample the live layer at 1:1 scale,
// with extra pixels beyond the fade so the blur kernel cannot clamp at the seam.
@Composable
internal fun HeaderBlur(source: GlassState?, scrolled: Boolean) {
    val layer = glassBackdrop(source)?.graphicsLayer ?: return
    val visibility = androidx.compose.animation.core.animateFloatAsState(
        if (scrolled) 1f else 0f, label = "header blur"
    )
    if (!scrolled && visibility.value == 0f) return
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
        top.yukonga.miuix.kmp.basic.TopAppBarDefaults.CollapsedHeight
    val fadeEnd = bar + 24.dp
    Spacer(Modifier.fillMaxWidth().height(fadeEnd + 40.dp)
        .graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
            alpha = visibility.value
        }
        .drawWithCache {
            val mask = Brush.verticalGradient(
                0f to Color.Black, 0.4f to Color.Black,
                0.64f to Color.Black.copy(alpha = 0.86f),
                0.85f to Color.Black.copy(alpha = 0.25f),
                1f to Color.Transparent, endY = fadeEnd.toPx()
            )
            onDrawWithContent {
                drawContent()
                drawRect(mask, blendMode = BlendMode.DstIn)
            }
        }
        .graphicsLayer {
            val radius = 12.dp.toPx()
            renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        }
        .drawWithCache { onDrawBehind { drawLayer(layer) } })
}
