package cn.local.todo.ui


import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import cn.local.todo.ui.GlassState
import kotlin.math.*

data class CapsuleTab(val label: String,val icon: ImageVector?=null,val tag: String?=null)

/** Keep short navigation copy visual-only; readers retain the full label. */
internal fun navigationCaption(tab: CapsuleTab,availableDp: Float,fontScale: Float): String {
    if(tab.icon==null || cn.local.todo.i18n.Localizer.locale.language!="en") return tab.label
    val room=availableDp/fontScale.coerceAtLeast(1f)
    return when {
        room<62f && tab.label==cn.local.todo.i18n.tr("日历")->"Cal."
        room<44f && tab.label==cn.local.todo.i18n.tr("分组")->"Grp."
        else->tab.label
    }
}

/** Shared glass, pressure, elastic selector and release-to-commit interaction.
 * Selectable tabs retain accessibility and keyboard activation. */
@Composable fun GlassCapsuleTabs(
    haze: GlassState?,
    selected: Int,
    onSelected: (Int)->Unit,
    tabs: List<CapsuleTab>,
    modifier: Modifier=Modifier,
    enabled: Boolean=true,
    minHeight: Dp=56.dp,
    haptic: Boolean=false,
    allowVerticalScroll: Boolean=false,
) {
    require(tabs.isNotEmpty() && selected in tabs.indices)
    val source=glassBackdrop(haze)
    val feedback=rememberClickFeedback()
    val choose:(Int)->Unit={if(enabled) {if(haptic) feedback();onSelected(it)}}
    val labels=tabs.map {it.label}
    if(liquidGlassEnabled() && source!=null)
        top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow(labels,selected,choose,source,modifier,height=minHeight)
    else top.yukonga.miuix.kmp.basic.TabRow(labels,selected,choose,modifier,height=minHeight)
}
