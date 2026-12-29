package cn.local.todo.focus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.local.todo.ui.*

/** A separate history screen leaves the preparation draft and live timer intact. */
class FocusHistoryActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: TodoViewModel=viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            TodoTheme(settings.theme,settings.material,settings.os4,settings.blur,settings.smooth) {FocusHistoryPage(vm,::finish)}
        }
    }
}
