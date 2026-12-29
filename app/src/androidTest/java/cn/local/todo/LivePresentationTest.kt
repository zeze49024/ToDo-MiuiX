package cn.local.todo

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import cn.local.todo.reminder.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class LivePresentationTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val manager=c.getSystemService(NotificationManager::class.java)
    private var key="beta3-presentation-test"
    private var created=false
    private val title="提交项目周报并核对附件"
    @Before fun setup()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        c.app.repository.initialize();Notifications.channels(c)
    }
    @After fun after()=runBlocking<Unit> {
        Notifications.dismiss(c,key)
        if(created) c.app.repository.state(key,TaskState.DELETED)
        device.pressHome()
    }
    private fun info(snoozed: Boolean=false)=LiveUpdateInfo(System.currentTimeMillis()-60_000,false,ZoneId.systemDefault().id,snoozed)
    private fun assertBold(n: Notification) {
        for(key in listOf(Notification.EXTRA_TITLE,Notification.EXTRA_TITLE_BIG)) {
            val text=n.extras.getCharSequence(key) as? android.text.Spanned ?: error("Title lost its bold span: $key")
            assertTrue(text.getSpans(0,text.length,android.text.style.StyleSpan::class.java).any {
                it.style==android.graphics.Typeface.BOLD && text.getSpanStart(it)==0 && text.getSpanEnd(it)==text.length
            })
        }
    }
    @Test fun compactAndExpandedContentUseNotebookBoldTitleAndOnlyDeadlineStatus() {
        val info=info()
        val n=Notifications.build(c,key,title,"旧版冗余文字",false,live=true,version=1,liveInfo=info)
        assertEquals(R.drawable.ic_live_notebook,n.smallIcon.resId)
        assertNull(n.getLargeIcon());assertEquals(0xFF3478F6.toInt(),n.color)
        assertEquals(title,n.extras.getCharSequence(Notification.EXTRA_TITLE).toString());assertBold(n)
        assertEquals(title,n.extras.getCharSequence(Notification.EXTRA_TITLE_BIG).toString())
        assertEquals(LiveUpdatePresentation.summary(info),n.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(LiveUpdatePresentation.summary(info),n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_WHEN,true))
        assertFalse(n.extras.getBoolean(Notification.EXTRA_COLORIZED,false))
        assertNull(n.contentView);assertNull(n.bigContentView)
        assertTrue(n.actions.any { it.title=="完成" && it.getIcon()==null })
        assertTrue(n.actions.any { it.title=="延后" && it.getIcon()==null })
        if(LiveUpdates.ready(c)) {
            assertTrue(NotificationCompat.hasPromotableCharacteristics(n))
            assertEquals(LiveUpdatePolicy.compactTitle(title),NotificationCompat.getShortCriticalText(n))
        }
    }
    @Test fun snoozeUsesOriginalDeadlineAndPrivacyPublicVersionHasNoTitleOrTime() {
        val info=info(true)
        val n=Notifications.build(c,key,title,"旧文字",false,live=true,version=1,liveInfo=info)
        assertEquals(LiveUpdatePresentation.summary(info),n.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(n.extras.getString(Notification.EXTRA_TEXT)!!.endsWith("延后提醒"))
        val public=n.publicVersion
        assertEquals("有待办到期",public.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("解锁后查看待办内容",public.extras.getString(Notification.EXTRA_TEXT))
        assertFalse(public.extras.toString().contains(title))
        assertFalse(public.extras.toString().contains("截止"))
    }
    @Test fun regularEarlyAndStrongNotificationsKeepTheirExistingPresentation() {
        val ordinary=Notifications.build(c,key,"提前提醒","原始提前提醒内容",false)
        assertEquals(R.drawable.ic_notification,ordinary.smallIcon.resId)
        assertEquals("原始提前提醒内容",ordinary.extras.getString(Notification.EXTRA_TEXT))
        assertNull(ordinary.getLargeIcon());assertFalse(NotificationCompat.isRequestPromotedOngoing(ordinary))
        val strong=Notifications.build(c,key,"强提醒","强提醒说明",true,live=true,liveInfo=info())
        assertEquals(R.drawable.ic_notification,strong.smallIcon.resId)
        assertEquals("强提醒说明",strong.extras.getString(Notification.EXTRA_TEXT))
        assertFalse(NotificationCompat.isRequestPromotedOngoing(strong))
    }
    @Test fun realNotificationSystemAcceptsNewTemplateAndExpiryKeepsContent()=runBlocking<Unit> {
        val at=ZonedDateTime.now().plusHours(1)
        key=c.app.repository.create(TaskContent(title,date=at.toLocalDate().toString(),time=at.toLocalTime().toString(),zone=at.zone.id))
        created=true
        val info=info()
        assertTrue(Notifications.show(c,key,title,"旧文本",false,live=true,version=1,liveInfo=info))
        withTimeout(10_000) { while(manager.activeNotifications.none { it.id==Notifications.id(key) }) delay(50) }
        val before=manager.activeNotifications.first { it.id==Notifications.id(key) }.notification
        assertEquals(title,before.extras.getCharSequence(Notification.EXTRA_TITLE).toString());assertBold(before)
        manager.notify(Notifications.id(key),NotificationCompat.Builder(c,before).setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(android.graphics.Bitmap.createBitmap(24,24,android.graphics.Bitmap.Config.ARGB_8888)).build())
        Notifications.refreshPrivacy(c)
        val refreshed=manager.activeNotifications.first { it.id==Notifications.id(key) }.notification
        assertBold(refreshed);assertEquals(R.drawable.ic_live_notebook,refreshed.smallIcon.resId);assertNull(refreshed.getLargeIcon())
        assertTrue(before.extras.getString(Notification.EXTRA_TEXT)!!.startsWith("截止"))
        device.pressHome();delay(400)
        device.takeScreenshot(File(c.getExternalFilesDir(null),"live-chip-api${Build.VERSION.SDK_INT}.png"))
        device.openNotification();delay(500)
        device.takeScreenshot(File(c.getExternalFilesDir(null),"live-presentation-api${Build.VERSION.SDK_INT}.png"))
        File(c.getExternalFilesDir(null),"live-presentation-api${Build.VERSION.SDK_INT}.txt").writeText(
            "permission=${LiveUpdates.permitted(c)} ready=${LiveUpdates.ready(c)} flags=${before.flags} title=${before.extras.getCharSequence(Notification.EXTRA_TITLE)} text=${before.extras.getString(Notification.EXTRA_TEXT)} short=${NotificationCompat.getShortCriticalText(before)}")
        LiveUpdates.end(c,key)
        withTimeout(10_000) {
            while(manager.activeNotifications.first { it.id==Notifications.id(key) }.notification.extras.containsKey(LiveUpdates.TOKEN)) delay(50)
        }
        val ordinary=manager.activeNotifications.first { it.id==Notifications.id(key) }.notification
        assertEquals(title,ordinary.extras.getCharSequence(Notification.EXTRA_TITLE).toString());assertBold(ordinary)
        assertNull(ordinary.getLargeIcon())
        assertEquals(before.extras.getString(Notification.EXTRA_TEXT),ordinary.extras.getString(Notification.EXTRA_TEXT))
        assertFalse(NotificationCompat.isRequestPromotedOngoing(ordinary))
    }
}
