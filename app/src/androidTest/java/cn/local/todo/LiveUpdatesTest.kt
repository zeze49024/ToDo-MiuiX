package cn.local.todo

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.room.Room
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
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class LiveUpdatesTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val manager=c.getSystemService(NotificationManager::class.java)
    private lateinit var before: AppSettings
    private val created=mutableListOf<String>()
    @Before fun setup()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        c.app.repository.initialize();before=c.app.settings.get()
        c.app.repository.setLiveUpdates(true)
    }
    @After fun cleanup()=runBlocking<Unit> {
        for(id in created) c.app.repository.state(id,TaskState.DELETED)
        c.app.settings.set(before);c.app.repository.reconcile()
    }
    private fun task(seconds: Long=3600,reminders: List<ReminderPoint> = listOf(ReminderPoint(beforeMinutes=10))): TaskContent {
        val at=ZonedDateTime.now().plusSeconds(seconds).withNano(0)
        return TaskContent("Live Updates 截止提醒",date=at.toLocalDate().toString(),time=at.toLocalTime().toString(),zone=at.zone.id,reminders=reminders)
    }
    private suspend fun create(content: TaskContent=task()): String=c.app.repository.create(content).also { created+=it }
    private fun active(id: String)=manager.activeNotifications.firstOrNull { it.id==Notifications.id(id) }?.notification
    private suspend fun waitFor(predicate: ()->Boolean) { withTimeout(20_000) { while(!predicate()) delay(100) } }

    @Test fun schedulingAddsDeadlineWithoutDuplicatingConfiguredPointsAndRespectsToggle()=runBlocking<Unit> {
        val db=Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build()
        val repo=TodoRepository(c,db,c.app.settings).also { it.scheduler=ReminderScheduler(c,it) }
        try {
            repo.initialize()
            val lead=repo.create(task())
            val explicit=repo.create(task(reminders=listOf(ReminderPoint())))
            val strong=repo.create(task().copy(mode=ReminderMode.ALARM))
            val none=repo.create(task(reminders=emptyList()))
            val past=repo.create(task(seconds=-3600))
            val allDay=repo.create(task().copy(kind=TimeKind.ALL_DAY))
            assertEquals(1,repo.dao.eventsForOccurrence(lead).count { it.kind=="LIVE_DUE" })
            assertEquals(0,repo.dao.eventsForOccurrence(explicit).count { it.kind=="LIVE_DUE" })
            assertEquals(0,repo.dao.eventsForOccurrence(strong).count { it.kind=="LIVE_DUE" })
            assertEquals(0,repo.dao.eventsForOccurrence(none).count { it.kind=="LIVE_DUE" })
            assertEquals(0,repo.dao.eventsForOccurrence(past).count { it.kind=="LIVE_DUE" })
            assertEquals(repo.dao.occurrence(allDay)!!.due,repo.dao.eventsForOccurrence(allDay).single { it.kind=="LIVE_DUE" }.fireAt)
            repo.reconcile();repo.reconcile()
            assertEquals(1,repo.dao.pending().count { it.occurrenceId==lead && it.kind=="LIVE_DUE" })
            repo.setLiveUpdates(false)
            assertFalse(repo.dao.pending().any { it.kind=="LIVE_DUE" })
            assertEquals(1,repo.dao.pending().count { it.occurrenceId==lead && it.kind=="POINT" })
            assertFalse(c.app.settings.get().liveUpdates)
            repo.setLiveUpdates(true)
            assertEquals(1,repo.dao.pending().count { it.occurrenceId==lead && it.kind=="LIVE_DUE" })
            repo.pause(lead);assertFalse(repo.dao.pending().any { it.occurrenceId==lead })
            repo.resume(lead);assertEquals(1,repo.dao.pending().count { it.occurrenceId==lead && it.kind=="LIVE_DUE" })
            repo.state(lead,TaskState.COMPLETED);assertFalse(repo.dao.pending().any { it.occurrenceId==lead })
        } finally { db.close();c.app.repository.reconcile() }
    }

    @Test fun alarmManagerDeliversIndependentDeadlineNotificationsAndCompletionRemovesOnlyOne()=runBlocking<Unit> {
        val repo=c.app.repository
        val first=create(task(seconds=8))
        val second=create(task(seconds=8).copy(title="第二项同时到期"))
        waitFor { active(first)!=null && active(second)!=null }
        for(id in listOf(first,second)) {
            val n=active(id)!!
            assertEquals(Notifications.NORMAL,n.channelId)
            assertEquals("有待办到期",n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertTrue(n.actions.any { it.title=="完成" })
            if(Build.VERSION.SDK_INT<36 || !LiveUpdates.ready(c)) {
                assertFalse(NotificationCompat.isRequestPromotedOngoing(n))
                assertEquals(0,n.flags and Notification.FLAG_ONGOING_EVENT)
            }
        }
        assertEquals(1,repo.dao.eventsForOccurrence(first).count { it.kind=="LIVE_DUE" && it.state=="NOTIFIED" })
        File(c.getExternalFilesDir(null),"live-accepted-api${Build.VERSION.SDK_INT}.txt").writeText(
            "permission=${LiveUpdates.permitted(c)} ready=${LiveUpdates.ready(c)} flags=${active(first)!!.flags} request=${NotificationCompat.isRequestPromotedOngoing(active(first)!!)}")
        applyAction(c,first,"COMPLETE")
        waitFor { active(first)==null };assertNotNull(active(second))
    }

    @Test fun standardShapePrivacyAndLegacyFallback()=runBlocking<Unit> {
        val id=create()
        val n=Notifications.build(c,id,"私密待办标题","已到期 · 10:00",false,live=true,version=1)
        assertEquals(Notification.VISIBILITY_PRIVATE,n.visibility)
        assertEquals("有待办到期",n.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("解锁后查看待办内容",n.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        assertNull(n.contentView);assertNull(n.bigContentView)
        assertEquals("私密待办标题",n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        if(LiveUpdates.ready(c)) {
            assertTrue(NotificationCompat.isRequestPromotedOngoing(n))
            assertTrue(NotificationCompat.hasPromotableCharacteristics(n))
            assertEquals(LiveUpdatePolicy.DURATION,n.timeoutAfter)
            assertEquals(LiveUpdatePolicy.compactTitle("私密待办标题"),NotificationCompat.getShortCriticalText(n))
            assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT!=0)
        } else assertFalse(NotificationCompat.isRequestPromotedOngoing(n))
        val strong=Notifications.build(c,id,"强提醒","测试",true,live=true)
        assertFalse(NotificationCompat.isRequestPromotedOngoing(strong))
    }

    @Test fun expiryKeepsOrdinaryNotificationAndStaleExpiryCannotEndNewReminder()=runBlocking<Unit> {
        if(!LiveUpdates.ready(c)) {
            val id=create();assertTrue(Notifications.show(c,id,"普通通知兜底","到期",false,live=true,version=1))
            waitFor { active(id)!=null };LiveUpdates.end(c,id,"stale");assertNotNull(active(id));return@runBlocking
        }
        val id=create()
        assertTrue(Notifications.show(c,id,"到期事项","截止 10:00",false,live=true,version=1))
        waitFor { active(id)!=null }
        val oldToken=active(id)!!.extras.getString(LiveUpdates.TOKEN)!!
        assertTrue(Notifications.show(c,id,"再次提醒","截止 10:00",false,live=true,version=1))
        waitFor { active(id)?.extras?.getString(LiveUpdates.TOKEN)!=oldToken }
        val n=active(id)!!
        LiveUpdates.end(c,id,oldToken)
        assertEquals(n.extras.getString(LiveUpdates.TOKEN),active(id)!!.extras.getString(LiveUpdates.TOKEN))
        n.extras.putLong(LiveUpdates.ELAPSED,android.os.SystemClock.elapsedRealtime()+1500)
        LiveUpdates.scheduleEnd(c,n)
        waitFor { active(id)!=null && !active(id)!!.extras.containsKey(LiveUpdates.TOKEN) }
        assertFalse(NotificationCompat.isRequestPromotedOngoing(active(id)!!))
        assertEquals(0,active(id)!!.flags and Notification.FLAG_ONGOING_EVENT)
        // Android 17 may assign its own ordinary-notification timeout (currently 72 hours).
        assertTrue(active(id)!!.timeoutAfter==0L || active(id)!!.timeoutAfter>LiveUpdatePolicy.DURATION)
        assertEquals("再次提醒",active(id)!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(active(id)!!.actions.any { it.title=="完成" })
    }

    @Test fun disablingEndsLiveStateAndDismissedNotificationIsNotResurrected()=runBlocking<Unit> {
        val id=create()
        Notifications.show(c,id,"关闭开关测试","截止时间",false,live=true,version=1)
        waitFor { active(id)!=null }
        val token=active(id)!!.extras.getString(LiveUpdates.TOKEN)
        c.app.repository.setLiveUpdates(false)
        waitFor { active(id)!=null && !NotificationCompat.isRequestPromotedOngoing(active(id)!!) }
        assertEquals(0,active(id)!!.flags and Notification.FLAG_ONGOING_EVENT)
        manager.cancel(Notifications.id(id))
        waitFor { active(id)==null }
        LiveUpdates.end(c,id,token);c.app.repository.reconcile()
        assertNull(active(id))
    }

    @Test fun snoozeUsesExistingIntervalAndCanPromoteAgainAtItsOwnTrigger()=runBlocking<Unit> {
        val repo=c.app.repository
        val id=create(task(seconds=-1,reminders=listOf(ReminderPoint())))
        val deadline=repo.dao.occurrence(id)!!.due
        Notifications.show(c,id,"延后测试","已到期",false,live=true,version=1)
        waitFor { active(id)!=null }
        applyAction(c,id,"SNOOZE",untilOverride=System.currentTimeMillis()+5000)
        assertNull(active(id));assertEquals(deadline,repo.dao.occurrence(id)!!.due)
        waitFor { active(id)!=null }
        assertEquals("NOTIFIED",repo.dao.eventsForOccurrence(id).single { it.kind=="SNOOZE" }.state)
        assertTrue(active(id)!!.extras.getString(Notification.EXTRA_TEXT)!!.startsWith("截止"))
        assertTrue(active(id)!!.extras.getString(Notification.EXTRA_TEXT)!!.endsWith("延后提醒"))
    }

    @Test fun settingsEntryPersistsSelectionAndShowsSystemFallback()=runBlocking<Unit> {
        val oldIdle=Configurator.getInstance().waitForIdleTimeout
        c.app.settings.update { it.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION) }
        fun find(selector: BySelector): UiObject2 {
            repeat(300) {
                if(Build.VERSION.SDK_INT>=34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
                device.findObject(selector)?.let { return it };Thread.sleep(100)
            }
            device.takeScreenshot(File(c.getExternalFilesDir(null),"live-missing-api${Build.VERSION.SDK_INT}.png"))
            device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"live-missing-api${Build.VERSION.SDK_INT}.xml"))
            error("Missing $selector")
        }
        fun click(selector: BySelector) { val p=find(selector).visibleCenter;device.click(p.x,p.y);Thread.sleep(600) }
        Configurator.getInstance().waitForIdleTimeout=0
        val scenario=ActivityScenario.launch<MainActivity>(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        try {
            click(By.desc("更多"));click(By.text("设置"));click(By.text("提醒默认值"))
            find(By.text("到期提醒上岛"))
            device.takeScreenshot(File(c.getExternalFilesDir(null),"live-settings-api${Build.VERSION.SDK_INT}.png"))
            // Compose renders switches as checkable android.view.View nodes in this dialog window.
            val toggle=find(By.checkable(true));val p=toggle.visibleCenter
            device.click(p.x,p.y)
            withTimeout(10_000) { while(c.app.settings.get().liveUpdates) delay(100) }
            scenario.recreate();assertFalse(c.app.settings.get().liveUpdates)
        } finally { scenario.close();Configurator.getInstance().waitForIdleTimeout=oldIdle }
    }

    @Test fun deniedPromotionPermissionStillPostsOrdinaryNotification()=runBlocking<Unit> {
        val id=create()
        val previous=if(Build.VERSION.SDK_INT>=36) Regex("POST_PROMOTED_NOTIFICATIONS: (\\w+)")
            .find(device.executeShellCommand("appops get ${c.packageName} POST_PROMOTED_NOTIFICATIONS"))?.groupValues?.get(1)?:"default" else "default"
        try {
            if(Build.VERSION.SDK_INT>=36) device.executeShellCommand("appops set ${c.packageName} POST_PROMOTED_NOTIFICATIONS ignore")
            assertFalse(LiveUpdates.permitted(c))
            assertTrue(Notifications.show(c,id,"权限未开启仍提醒","已到期",false,live=true,version=1))
            waitFor { active(id)!=null }
            assertFalse(NotificationCompat.isRequestPromotedOngoing(active(id)!!))
            assertEquals(0,active(id)!!.flags and Notification.FLAG_ONGOING_EVENT)
        } finally {
            if(Build.VERSION.SDK_INT>=36) device.executeShellCommand("appops set ${c.packageName} POST_PROMOTED_NOTIFICATIONS $previous")
        }
    }

    @Test fun lockingHidesPrivateTitleAndUnlockRestoresWithoutRestartingLiveDuration()=runBlocking<Unit> {
        val wasDisabled=device.executeShellCommand("locksettings get-disabled").trim()=="true"
        if(wasDisabled) device.executeShellCommand("locksettings set-disabled false")
        val id=create()
        Notifications.show(c,id,"不应在锁屏显示的内容","私密截止时间",false,live=true,version=1)
        waitFor { active(id)!=null }
        val expiry=active(id)!!.extras.getLong(LiveUpdates.ELAPSED)
        try {
            device.sleep();delay(1500);device.wakeUp()
            waitFor { Notifications.locked(c) }
            Notifications.refreshPrivacy(c)
            waitFor { active(id)?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()=="有待办到期" }
            assertEquals("解锁后查看待办内容",active(id)!!.extras.getString(Notification.EXTRA_TEXT))
            assertEquals("有待办到期",active(id)!!.extras.getCharSequence(Notification.EXTRA_TITLE_BIG).toString())
            assertEquals("解锁后查看待办内容",active(id)!!.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
            if(expiry>0) assertEquals(expiry,active(id)!!.extras.getLong(LiveUpdates.ELAPSED))
            // Old Android must also reject direct completion actions until unlocked.
            val intent=Intent(c,ActionReceiver::class.java).putExtra("id",id).putExtra("action","COMPLETE")
            c.sendBroadcast(intent);delay(500)
            assertEquals("OPEN",c.app.repository.dao.occurrence(id)!!.state)
            device.executeShellCommand("wm dismiss-keyguard")
            waitFor { !Notifications.locked(c) };Notifications.refreshPrivacy(c)
            waitFor { active(id)?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()=="不应在锁屏显示的内容" }
            if(expiry>0) assertEquals(expiry,active(id)!!.extras.getLong(LiveUpdates.ELAPSED))
        } finally {
            device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
            if(wasDisabled) device.executeShellCommand("locksettings set-disabled true")
        }
    }
}
