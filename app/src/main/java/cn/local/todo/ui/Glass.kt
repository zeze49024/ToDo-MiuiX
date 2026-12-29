package cn.local.todo.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.blur.*
import kotlinx.coroutines.delay
import android.app.ActivityManager
import android.os.Build
import androidx.compose.ui.platform.LocalContext

enum class GlassTone { Neutral, Blue, Red }

fun usesSolidGlassBackground(): Boolean = GlassPolicy.solidBackground(Build.VERSION.SDK_INT)

@Composable internal fun solidGlassColor(tone: GlassTone = GlassTone.Neutral): Color = when(tone) {
    GlassTone.Neutral -> MaterialTheme.colorScheme.surface
    GlassTone.Blue -> if(LocalExtra.current.dark) Color(0xFF2E5174) else Color(0xFFB7D7FF)
    GlassTone.Red -> if(LocalExtra.current.dark) Color(0xFF76525F) else Color(0xFFFFD0D8)
}

/** Shared live glass and its safe opaque fallback. Lighting stays at the rim,
 * so presses do not cover the backdrop with a solid foreground fill. */
@Composable fun Glass(
    state: GlassState?,
    shape: Shape,
    modifier: Modifier=Modifier,
    light: Float=0f,
    tone: GlassTone=GlassTone.Neutral,
    layerBlock: (GraphicsLayerScope.()->Unit)?=null,
    content: @Composable ()->Unit,
) {
    Box(modifier.glassSurface(state,shape,light,tone,layerBlock)) { content() }
}

/** The same material can decorate popup surfaces without an opaque wrapper. */
@Composable fun Modifier.glassSurface(state: GlassState?,shape: Shape,light: Float=0f,tone: GlassTone=GlassTone.Neutral,layerBlock: (GraphicsLayerScope.()->Unit)?=null): Modifier {
    val transformed=if(layerBlock==null) this else graphicsLayer(layerBlock)
    val source=glassBackdrop(state?:LocalGlassState.current)
    val base=solidGlassColor(tone)
    val radius=(shape as? androidx.compose.foundation.shape.CornerBasedShape)
    if(source==null || radius==null) return transformed.clip(shape).background(base)
    if(liquidGlassEnabled()) {
        val outline=top.yukonga.miuix.kmp.material.GlassShape(radius.topStart,radius.topEnd,radius.bottomEnd,radius.bottomStart)
        return transformed.glass(backdrop=source,shape=outline,tint=base.copy(alpha=.32f+light*.1f))
    }
    return transformed.textureBlur(backdrop=source,shape=shape,blurRadius=25f,
        colors=BlurDefaults.blurColors(blendColors=listOf(BlendColorEntry(base.copy(alpha=.7f)))))
}

@Composable fun glassInteractionLight(
    interaction: MutableInteractionSource,
    activationKey: Any?=null,
    enabled: Boolean=true,
): Float {
    if(usesSolidGlassBackground() || liquidGlassEnabled()) return 0f
    val pressed by interaction.collectIsPressedAsState()
    val light=remember { Animatable(0f) }
    var previousKey by remember { mutableStateOf(activationKey) }
    LaunchedEffect(pressed,activationKey,enabled) {
        val activated=activationKey!=null && activationKey!=previousKey
        previousKey=activationKey
        when {
            !enabled->light.snapTo(0f)
            pressed->light.animateTo(1f,tween(100))
            activated->{
                light.animateTo(.8f,tween(110))
                delay(65)
                light.animateTo(0f,tween(360))
            }
            light.value>0f->{ delay(65);light.animateTo(0f,tween(360)) }
        }
    }
    return light.value
}
