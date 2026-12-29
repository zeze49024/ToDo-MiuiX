package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import java.io.File

class LanSyncUiTest {
    @Test fun android17DenialShowsPermissionGuideInsteadOfStartingListener()=runBlocking<Unit> {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=37 && InstrumentationRegistry.getArguments().getString("syncPermissionDenied")=="true")
        val c=ApplicationProvider.getApplicationContext<Context>();val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED,androidx.core.content.ContextCompat.checkSelfPermission(c,"android.permission.ACCESS_LOCAL_NETWORK"))
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { activity -> val vm=ViewModelProvider(activity)[TodoViewModel::class.java];activity.setContent { TodoTheme("LIGHT") { SettingsSheet(vm,section="局域网同步",onClose={}) } } }
            assertTrue(device.wait(Until.hasObject(By.res("sync-permission")),15000));assertNull(device.findObject(By.res("sync-scan")))
            assertNull(device.findObject(By.desc("让另一台设备扫描此配对二维码")))
        } finally { scenario.close() }
    }
    @Test fun syncPageShowsRealQrAndTabletDarkLayoutWithBackArrow()=runBlocking<Unit> {
        val c=ApplicationProvider.getApplicationContext<Context>();val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        val before=c.app.settings.get();val idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        c.app.settings.update { it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION) }
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        fun render(theme: String) { scenario.onActivity { activity -> val vm=ViewModelProvider(activity)[TodoViewModel::class.java];activity.setContent { TodoTheme(theme) { SettingsSheet(vm,section="局域网同步",onClose={}) } } } }
        try {
            render("LIGHT")
            assertTrue(device.wait(Until.hasObject(By.res("sync-scan")),15000))
            assertNotNull(device.findObject(By.desc("返回上一页")))
            assertTrue(device.wait(Until.hasObject(By.desc("让另一台设备扫描此配对二维码")),10000))
            assertNull(device.findObject(By.text("配对码备用")))
            device.takeScreenshot(File(c.getExternalFilesDir(null),"lan-phone-light.png"))
            device.executeShellCommand("wm size 1600x1000");device.executeShellCommand("wm density 160")
            render("DARK");assertTrue(device.wait(Until.hasObject(By.res("sync-scan")),15000));Thread.sleep(700)
            device.takeScreenshot(File(c.getExternalFilesDir(null),"lan-tablet-dark.png"))
            assertNull(device.findObject(By.text("查看详情")))
        } finally { scenario.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");c.app.settings.set(before);Configurator.getInstance().waitForIdleTimeout=idle }
    }
}
