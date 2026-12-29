package cn.local.todo

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

/** Exercise the real settings button, repository, AlarmManager and notification service. */
@RunWith(AndroidJUnit4::class)
class ReminderCapabilitiesTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val repo=c.app.repository
    private lateinit var settings: AppSettings
    private var scenario: ActivityScenario<MainActivity>?=null
    private val created=mutableSetOf<String>()
    @Before fun before()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        repo.initialize();settings=c.app.settings.get()
        c.app.settings.update { it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION) }
        Configurator.getInstance().waitForIdleTimeout=0
    }
    @After fun after()=runBlocking<Unit> {
        scenario?.close()
        created.forEach { repo.state(it,TaskState.DELETED) }
        c.app.settings.set(settings);repo.reconcile();device.pressHome()
        Configurator.getInstance().waitForIdleTimeout=10_000
    }
    private fun mount(mode: String="LIGHT") {
        scenario?.close();scenario=ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { activity ->
            val vm=ViewModelProvider(activity)[TodoViewModel::class.java]
            activity.setContent { TodoTheme(mode) { SettingsSheet(vm,section="提醒能力检查",onClose={}) } }
        }
    }
    private fun find(text: String): UiObject2 = device.wait(Until.findObject(By.text(text)),8_000) ?: error("Missing $text")
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"$name-api${Build.VERSION.SDK_INT}.png")) }
    private suspend fun testReminder(live: Boolean) {
        repo.setLiveUpdates(live)
        val previous=repo.dao.occurrences().map { it.id }.toSet()
        mount()
        for(i in 0..8) {
            val bounds=device.findObject(By.text("创建普通提醒测试"))?.visibleBounds
            if(bounds!=null && bounds.top>device.displayHeight/4 && bounds.bottom<device.displayHeight*9/10) break
            device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight/3,18)
            delay(150)
        }
        val button=device.wait(Until.findObject(By.text("创建普通提醒测试").enabled(true)),10_000) ?: error("Test button never enabled")
        delay(400);shot("normal-test-before-$live");button.click()
        val task=withTimeout(8_000) {
            while(true) {
                val item=repo.dao.occurrences().firstOrNull { it.id !in previous && it.task().title=="普通提醒测试" }
                if(item!=null) { created+=item.id;return@withTimeout item }
                delay(50)
            }
            error("No test task")
        }
        assertEquals(ReminderMode.NOTIFICATION,task.task().mode)
        assertTrue(task.due!!-System.currentTimeMillis() in 1..16_000)
        shot("normal-test-created-$live")
        device.pressHome()
        val manager=c.getSystemService(NotificationManager::class.java)
        val notification=withTimeout(30_000) {
            while(true) {
                val n=manager.activeNotifications.firstOrNull { it.id==Notifications.id(task.id) }?.notification
                if(n!=null) return@withTimeout n
                delay(100)
            }
            error("Reminder did not fire")
        }
        assertEquals(Notifications.NORMAL,notification.channelId)
        assertNull(notification.fullScreenIntent)
        assertEquals("普通提醒测试",notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        assertTrue(repo.dao.eventsForOccurrence(task.id).any { it.state=="NOTIFIED" })
        assertFalse(task.id in BootMirror.ringing(c))
        assertEquals(if(live) R.drawable.ic_live_notebook else R.drawable.ic_notification,notification.smallIcon.resId)
        assertNull(notification.getLargeIcon())
        device.openNotification();delay(500);shot("normal-test-delivered-$live")
    }
    @Test fun ordinaryTestButtonDeliversWithLiveUpdatesDisabled()=runBlocking { testReminder(false) }
    @Test fun ordinaryTestButtonDeliversWithCurrentLiveUpdatesEnabled()=runBlocking { testReminder(true) }
    @Test fun permissionStatusMatchesActualNotificationPermissionInBothThemes()=runBlocking<Unit> {
        // Grant/revoke outside instrumentation: Android 13+ revocation kills this process.
        val granted=capabilities(c).notification
        for(mode in listOf("LIGHT","DARK")) {
            mount(mode)
            val label=find("通知")
            assertNotNull(label.parent.findObject(By.text(if(granted) "已就绪" else "需检查")))
            delay(400);shot("capabilities-${if(granted) "ready" else "check"}-$mode")
        }
    }
}
