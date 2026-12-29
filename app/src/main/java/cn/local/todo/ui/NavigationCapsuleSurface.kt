package cn.local.todo.ui
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.CircleShape

@Composable internal fun Modifier.navigationCapsuleSurface(state:GlassState?)=glassSurface(state,CircleShape)
