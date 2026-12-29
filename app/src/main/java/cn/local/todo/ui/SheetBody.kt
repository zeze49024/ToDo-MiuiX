package cn.local.todo.ui

import cn.local.todo.i18n.tr

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.*

// Keep a fixed sheet measurement for stable drag anchors, but constrain the inner body to
// the part currently visible in the window. Its footer remains reachable at every detent.
@Composable fun SheetBody(fraction: Float,content: @Composable ColumnScope.()->Unit) {
    val density=LocalDensity.current;val view=LocalView.current
    val bottom=maxOf(WindowInsets.ime.getBottom(density),WindowInsets.navigationBars.getBottom(density))
    var hiddenPixels by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth().fillMaxHeight(fraction).onGloballyPositioned {
        val overflow=(it.positionInWindow().y+it.size.height-view.height+bottom).toInt().coerceAtLeast(0)
        if(hiddenPixels!=overflow) hiddenPixels=overflow
    }) {
        Column(Modifier.fillMaxSize().padding(bottom=with(density) { hiddenPixels.toDp() }),content=content)
    }
}
@Composable fun ExpandHandle(expanded: Boolean,onExpanded: (Boolean)->Unit) {
    Box(Modifier.fillMaxWidth().height(48.dp).semantics { contentDescription=if(expanded) tr("收起面板") else tr("展开面板") }
        .clickable { onExpanded(!expanded) }.pointerInput(expanded) {
            var distance=0f
            detectVerticalDragGestures(onDragStart={ distance=0f },onVerticalDrag={ change,amount ->
                change.consume();distance+=amount
                if(distance < -24) onExpanded(true)
                if(distance > 24) onExpanded(false)
            })
        },contentAlignment=Alignment.Center) { Box(Modifier.width(32.dp).height(4.dp).background(MaterialTheme.colorScheme.outline,RoundedCornerShape(2.dp))) }
}
