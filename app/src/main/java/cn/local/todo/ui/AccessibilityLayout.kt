package cn.local.todo.ui

import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Minimum readable card width scales with the user's font, rather than shrinking text. */
fun cardColumns(width: Float,fontScale: Float): Int {
    val baseline=if(width>=580f) 3 else 2
    return minOf(baseline,((width-40f+12f)/(152f*fontScale.coerceAtLeast(1f)+12f)).toInt().coerceAtLeast(1))
}
@Composable fun adaptiveCardColumns(width: Dp)=cardColumns(width.value,LocalDensity.current.fontScale)
@Composable fun largeText()=LocalDensity.current.fontScale>=1.5f
@Composable fun headerExtra(): Dp=((LocalDensity.current.fontScale-1f).coerceAtLeast(0f)*32f).dp

/** Uses Android's UI haptic API without overriding system or per-view preferences. */
internal object HapticProbe { val accepted=java.util.concurrent.atomic.AtomicInteger() }
@Composable fun rememberClickFeedback(): ()->Unit {
    val view=LocalView.current
    return remember(view) {{
        val allowed=view.isHapticFeedbackEnabled && Settings.System.getInt(view.context.contentResolver,Settings.System.HAPTIC_FEEDBACK_ENABLED,1)!=0
        if(allowed) {
            if(cn.local.todo.BuildConfig.DEBUG) HapticProbe.accepted.incrementAndGet()
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }}
}
