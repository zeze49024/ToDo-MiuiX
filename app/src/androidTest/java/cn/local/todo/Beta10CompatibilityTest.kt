package cn.local.todo

import android.content.*
import android.os.Build
import android.provider.Settings
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Beta10CompatibilityTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private fun fresh(selector: BySelector): UiObject2 {
        repeat(60) { if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();device.findObject(selector)?.let { return it };Thread.sleep(100) }
        device.takeScreenshot(File(c.getExternalFilesDir(null),"beta10-missing-${Build.VERSION.SDK_INT}.png"))
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"beta10-missing-${Build.VERSION.SDK_INT}.xml"))
        error("Missing $selector")
    }
    private fun click(selector: BySelector) { val point=fresh(selector).visibleCenter;device.click(point.x,point.y);Thread.sleep(700) }
    @Test fun permissionsAreIntroducedByScenarioAndMissingPermissionsDoNotPreventSaving()=runBlocking<Unit> {
        c.app.repository.initialize()
        val before=c.app.settings.get()
        val mode=Regex("SYSTEM_ALERT_WINDOW: (\\w+)").find(device.executeShellCommand("appops get ${c.packageName} SYSTEM_ALERT_WINDOW"))?.groupValues?.get(1)?:"default"
        val names=listOf("Beta10 首次提醒保存","Beta10 再次提醒保存","Beta10 强提醒保存")
        val previousIdle=Configurator.getInstance().waitForIdleTimeout
        var scenario: ActivityScenario<MainActivity>?=null
        try {
            Configurator.getInstance().waitForIdleTimeout=0
            device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
            device.executeShellCommand("appops set ${c.packageName} SYSTEM_ALERT_WINDOW ignore")
            assertFalse(capabilities(c).overlay)
            // Android 13+ runner invocation revokes POST_NOTIFICATIONS beforehand.
            // Older versions have no such runtime permission; missing overlay is exercised instead.
            if(Build.VERSION.SDK_INT>=33) assertFalse(capabilities(c).notification)
            c.app.settings.set(before.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,defaultStrong=false,permissionGuidesSeen=emptyList()))
            scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            fresh(By.desc("新增待办"))
            assertFalse("Opening the app must not ask for permissions",device.hasObject(By.text("设置待办提醒")))
            for((index,name) in names.withIndex()) {
                println("Beta10 editor index=$index")
                if(index==2) { c.app.settings.update { it.copy(defaultStrong=true) };delay(500) }
                click(By.desc("新增待办"));fresh(By.clazz("android.widget.EditText")).text=name
                click(By.desc("保存"))
                if(index!=1) {
                    fresh(By.text(if(index==2) "设置强提醒" else "设置待办提醒"))
                    if(index==0) {
                        scenario.recreate()
                        fresh(By.text("设置待办提醒"));fresh(By.text("继续保存待办"))
                    }
                    device.takeScreenshot(File(c.getExternalFilesDir(null),"beta10-guide-${Build.VERSION.SDK_INT}-$index.png"))
                    click(By.text("继续保存待办"))
                }
                withTimeout(10000) { while(c.app.repository.dao.occurrences().none { it.task().title==name && it.state=="OPEN" }) delay(100) }
                fresh(By.desc("新增待办"))
            }
            val saved=c.app.settings.get()
            assertTrue(saved.permissionGuidesSeen.containsAll(listOf(ReminderMode.ALARM.name,ReminderMode.NOTIFICATION.name)))
            click(By.text(names.last()));fresh(By.text("强提醒未就绪"))
            device.takeScreenshot(File(c.getExternalFilesDir(null),"beta10-not-ready-${Build.VERSION.SDK_INT}.png"))
        } finally {
            scenario?.close()
            c.app.repository.dao.occurrences().filter { it.task().title in names && it.state!="DELETED" }.forEach { c.app.repository.state(it.id,TaskState.DELETED) }
            c.app.settings.set(before)
            device.executeShellCommand("appops set ${c.packageName} SYSTEM_ALERT_WINDOW $mode")
            if(Build.VERSION.SDK_INT>=33) device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
            Configurator.getInstance().waitForIdleTimeout=previousIdle
        }
    }
    @Test fun unavailableVendorSettingsFallBackToAppDetailsThenGeneralSettings() {
        val attempts=mutableListOf<String?>()
        val context=object: ContextWrapper(c) {
            override fun startActivity(intent: Intent) {
                attempts+=intent.action
                if(attempts.size<3) throw ActivityNotFoundException("Emulated missing vendor entry")
            }
        }
        assertTrue(openSettings(context,"overlay"))
        assertEquals(listOf(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Settings.ACTION_SETTINGS),attempts)
    }
    @Test fun legacySystemsDoNotRequireNewerRuntimePermissionSwitches() {
        val caps=capabilities(c)
        if(Build.VERSION.SDK_INT<31) assertTrue(caps.exact)
        if(Build.VERSION.SDK_INT<34) assertTrue(caps.fullScreen)
        assertEquals(DeviceVendor.detect(Build.MANUFACTURER,Build.BRAND),currentVendor())
    }
}
