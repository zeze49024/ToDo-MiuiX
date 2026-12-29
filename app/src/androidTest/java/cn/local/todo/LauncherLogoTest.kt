package cn.local.todo

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Compile now; execute on the dedicated emulator when APK packaging resumes. */
@RunWith(AndroidJUnit4::class)
class LauncherLogoTest {
    @Test fun allFiveChoicesPersistResolveOneLauncherAndSurviveActivityRecreation() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = context.app.settings
        val before = store.get()
        try {
            for(logo in AppLogo.entries) {
                store.update { it.copy(logo=logo) }
                assertEquals(logo,SettingsStore(context).get().logo)
                val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
                @Suppress("DEPRECATION") val entries = context.packageManager.queryIntentActivities(launch,0)
                assertEquals(1,entries.size)
                assertEquals(logo.componentClass(context.packageName),entries.single().activityInfo.name)
                assertEquals("cn.local.todo.MainActivity",entries.single().activityInfo.targetActivity)
                assertNotNull(entries.single().loadIcon(context.packageManager))
                val intent = Intent.makeMainActivity(ComponentName(context.packageName,logo.componentClass(context.packageName)))
                ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                    scenario.recreate()
                    assertEquals(logo,SettingsStore(context).get().logo)
                }
                // Startup reconciliation must preserve a non-default selection.
                store.reconcileLogo()
                @Suppress("DEPRECATION") val resolved=context.packageManager.resolveActivity(launch,0)
                assertEquals(logo.componentClass(context.packageName),resolved!!.activityInfo.name)
            }
            // Backup restore uses set(), and must switch the launcher as well as preferences.
            store.set(before.copy(logo=AppLogo.B))
            store.set(before.copy(logo=AppLogo.C))
            assertEquals(AppLogo.C,SettingsStore(context).get().logo)
        } finally { store.set(before);store.reconcileLogo() }
    }
}
