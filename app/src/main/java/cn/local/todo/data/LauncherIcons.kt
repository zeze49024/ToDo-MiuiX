package cn.local.todo.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** Update every alias together so exactly one launcher entry remains enabled. */
internal class LauncherIcons(context: Context) {
    private val context = context.applicationContext
    fun apply(logo: AppLogo) {
        val pm = context.packageManager
        if(Build.VERSION.SDK_INT < 33) {
            // Enable the destination before disabling the origin on older systems.
            // A killed switch can be repaired at startup without losing every entry.
            val selected=ComponentName(context.packageName,logo.componentClass(context.packageName))
            if(pm.getComponentEnabledSetting(selected)!=PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                pm.setComponentEnabledSetting(selected,PackageManager.COMPONENT_ENABLED_STATE_ENABLED,PackageManager.DONT_KILL_APP)
            AppLogo.entries.filter { it!=logo }.forEach { candidate ->
                val name=ComponentName(context.packageName,candidate.componentClass(context.packageName))
                if(pm.getComponentEnabledSetting(name)!=PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                    pm.setComponentEnabledSetting(name,PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP)
            }
            return
        }
        val states = AppLogo.entries.map { candidate ->
            PackageManager.ComponentEnabledSetting(
                ComponentName(context.packageName, candidate.componentClass(context.packageName)),
                if(candidate == logo) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP or PackageManager.SYNCHRONOUS
            )
        }
        if(states.any { pm.getComponentEnabledSetting(requireNotNull(it.componentName)) != it.enabledState }) {
            pm.setComponentEnabledSettings(states)
        }
    }
}
