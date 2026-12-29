package cn.local.todo.focus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import cn.local.todo.MainActivity
import cn.local.todo.ui.*

/** A real screen: app navigation and its floating create control are not composed here. */
class FocusActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);enableEdgeToEdge()
        setContent {
            val vm: TodoViewModel=viewModel();val settings by vm.settings.collectAsStateWithLifecycle()
            TodoTheme(settings.theme,settings.material,settings.os4,settings.blur,settings.smooth) {FocusTimerPage(vm,::leave)}
        }
    }
    private fun leave() {
        if(isFinishing) return
        startActivity(Intent(this,MainActivity::class.java).putExtra("widgetRoute","FOCUS")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
