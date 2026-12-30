package cn.local.todo.ui

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
