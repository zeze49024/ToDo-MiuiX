package cn.local.todo

import android.os.Bundle
import android.app.ActivityManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.local.todo.ui.*

class MainActivity: ComponentActivity() {
    private val openId=mutableStateOf<String?>(null)
    private val widgetRoute=mutableStateOf<cn.local.todo.widget.WidgetRoute?>(null)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);enableEdgeToEdge();openId.value=intent.getStringExtra("id");widgetRoute.value=cn.local.todo.widget.WidgetRoute.from(intent)
        setContent {
            val vm: TodoViewModel=viewModel();val settings by vm.settings.collectAsStateWithLifecycle()
            LaunchedEffect(widgetRoute.value) { widgetRoute.value?.let { vm.widgetRequest.value=it };widgetRoute.value=null }
            val appLocale=cn.local.todo.i18n.Localizer.locale
            LaunchedEffect(settings.logo,appLocale) {
                if(Build.VERSION.SDK_INT>=33) setTaskDescription(ActivityManager.TaskDescription.Builder()
                    .setLabel(cn.local.todo.i18n.Localizer.context(this@MainActivity).getString(R.string.app_name)).setIcon(settings.logo.launcherResource).build())
                else {
                    @Suppress("DEPRECATION")
                    val description=ActivityManager.TaskDescription(cn.local.todo.i18n.Localizer.context(this@MainActivity).getString(R.string.app_name),
                        ContextCompat.getDrawable(this@MainActivity,settings.logo.launcherResource)?.toBitmap(128,128),0xFFEEF6FF.toInt())
                    setTaskDescription(description)
                }
            }
            TodoTheme(settings.theme,settings.material,settings.os4,settings.blur,settings.smooth) { FeatureGuideHost(vm,openId.value) { openId.value=null } }
        }
    }
    override fun onStart() { super.onStart();app.updates.onForeground();if(intent.getBooleanExtra("installUpdate",false)) { app.updates.requestInstall();intent.removeExtra("installUpdate") } }
    override fun onStop() { app.updates.onBackground();super.onStop() }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent);setIntent(intent);openId.value=intent.getStringExtra("id");widgetRoute.value=cn.local.todo.widget.WidgetRoute.from(intent);if(intent.getBooleanExtra("installUpdate",false)) { app.updates.requestInstall();intent.removeExtra("installUpdate") } }
}
