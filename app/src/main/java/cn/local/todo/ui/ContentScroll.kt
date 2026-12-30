package cn.local.todo.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import top.yukonga.miuix.kmp.basic.ScrollBehavior

// The list already reserves the expanded header. Never consume a drag before the list.
@Composable
internal fun ScrollBehavior.contentScrollConnection(): NestedScrollConnection = remember(state) {
    object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (consumed.y != 0f || available.y > 0f) {
                val offset = if (available.y > 0f) 0f else (state.contentOffset + consumed.y).coerceAtMost(0f)
                state.contentOffset = offset
                state.heightOffset = offset
            }
            return Offset.Zero
        }
    }
}
