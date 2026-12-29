package cn.local.todo

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.ZonedDateTime

/** Real AlarmManager delivery, not a test-launched alarm activity. Special
 * permissions are changed only for the emulator's isolated debug package. */
@RunWith(AndroidJUnit4::class)
class AlarmPresentationTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val ids=mutableListOf<String>()
    private var overlayMode="default"
    private val alarmControl get()=By.pkg(c.packageName).text("停止响铃")
    @Before fun setup()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("cmd statusbar collapse");device.pressMenu()
        c.app.repository.initialize()
        val modes=device.executeShellCommand("appops get ${c.packageName} SYSTEM_ALERT_WINDOW")
        overlayMode=Regex("SYSTEM_ALERT_WINDOW: (\\w+)").find(modes)?.groupValues?.get(1)?:"default"
        assertTrue("Full-screen intent must be granted for this emulator test",capabilities(c).fullScreen)
    }
    @After fun cleanup()=runBlocking<Unit> {
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) }
        device.executeShellCommand("appops set ${c.packageName} SYSTEM_ALERT_WINDOW $overlayMode")
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("cmd statusbar collapse");device.pressMenu()
    }
    private fun overlay(mode: String) { device.executeShellCommand("appops set ${c.packageName} SYSTEM_ALERT_WINDOW $mode") }
    private fun main() { c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));device.waitForIdle();Thread.sleep(500) }
    private fun otherApp() { c.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings")),5000));Thread.sleep(500) }
    private suspend fun alarm(title: String,seconds: Long=5): String {
        val at=ZonedDateTime.now().plusSeconds(seconds).withNano(0)
        return c.app.repository.create(TaskContent(title,date=at.toLocalDate().toString(),time=at.toLocalTime().toString(),zone=at.zone.id,mode=ReminderMode.ALARM)).also { ids+=it }
    }
    private fun appears() { assertTrue("Alarm must take the foreground",device.wait(Until.hasObject(alarmControl),20000)) }
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-alarm-$name.png")) }
    private suspend fun ringing(id: String) { withTimeout(20000) { while(id !in BootMirror.ringing(c)) delay(100) } }
    private suspend fun stopped() { withTimeout(10000) { while(c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id==Notifications.SERVICE_ID }) delay(100) } }

    @Test fun ownAppTakesForegroundAndBackKeepsRingingWithoutRepeatedLaunch()=runBlocking<Unit> {
        overlay("ignore");main();val id=alarm("应用内自动全屏验证")
        appears();shot("foreground")
        device.pressBack();delay(1000)
        assertFalse(device.hasObject(alarmControl));assertTrue(id in BootMirror.ringing(c))
        repeat(3) { RingingService.refresh(c);delay(500) }
        assertFalse("Refresh must respect Back",device.hasObject(alarmControl))
        assertTrue(c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id==Notifications.SERVICE_ID });shot("back-keeps-ringing")
        device.openNotification()
        Thread.sleep(800);device.waitForIdle()
        val notification=device.wait(Until.findObject(By.pkg("com.android.systemui").text("应用内自动全屏验证")),5000)!!
        val point=notification.visibleCenter;device.click(point.x,point.y)
        Thread.sleep(700);shot("notification-clicked")
        appears();device.findObject(alarmControl).click();stopped();assertFalse(id in BootMirror.ringing(c))
    }
    @Test fun grantedOverlayAllowsAlarmToCoverAnotherAppAndHomeStillWorks()=runBlocking<Unit> {
        overlay("allow");assertTrue(capabilities(c).overlay);otherApp();val id=alarm("跨应用自动全屏验证")
        appears();shot("other-app")
        device.pressHome();delay(1000);RingingService.refresh(c);delay(700)
        assertFalse(device.hasObject(alarmControl));assertTrue(id in BootMirror.ringing(c))
        c.app.repository.stopRing(id);stopped()
    }
    @Test fun missingOverlayKeepsNotificationAndOffersTheSettingsEntry()=runBlocking<Unit> {
        overlay("ignore");assertFalse(capabilities(c).overlay);otherApp();val id=alarm("权限缺失回退验证")
        ringing(id);delay(1800)
        assertFalse(device.hasObject(alarmControl))
        assertTrue(c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id==Notifications.SERVICE_ID });shot("permission-fallback")
        c.app.repository.stopRing(id);stopped();main()
        device.wait(Until.findObject(By.desc("更多")),5000)!!.click()
        device.wait(Until.findObject(By.text("设置")),5000)!!.click()
        device.wait(Until.findObject(By.text("提醒能力检查")),5000)!!.click()
        assertTrue(device.wait(Until.hasObject(By.text("显示在其他应用上层")),5000));shot("permission-guide")
        device.findObject(By.text("显示在其他应用上层")).click()
        assertTrue(device.wait(Until.hasObject(By.pkg("com.android.settings")),5000))
    }
    @Test fun screenOffUsesSystemFullScreenIntentAndTurnsScreenOn()=runBlocking<Unit> {
        overlay("ignore");otherApp();val id=alarm("熄屏自动亮屏验证",7)
        device.sleep();assertFalse(device.isScreenOn)
        appears();assertTrue("Alarm must wake the display",device.isScreenOn);shot("screen-off-woken")
        c.app.repository.stopRing(id);stopped()
    }
}
