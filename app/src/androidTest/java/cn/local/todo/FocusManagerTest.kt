package cn.local.todo

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class FocusManagerTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val dao get()=c.app.database.dao()
    private val manager get()=c.app.focus
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private lateinit var settings: AppSettings
    private lateinit var saved: FocusState
    private lateinit var records: List<FocusRecordRow>
    @Before fun setup()=runBlocking<Unit> {
        c.app.repository.initialize();settings=c.app.settings.get();saved=manager.current();records=dao.focusRecords()
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        if(android.os.Build.VERSION.SDK_INT>=33) device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
        if(android.os.Build.VERSION.SDK_INT>=31) device.executeShellCommand("appops set ${c.packageName} SCHEDULE_EXACT_ALARM allow")
        manager.stop();manager.acknowledge();dao.clearFocusRecords();c.app.settings.update {it.copy(focus=FocusPreferences(work=1))}
    }
    @After fun cleanup()=runBlocking<Unit> {
        manager.stop();manager.acknowledge();dao.clearFocusRecords();records.forEach {dao.put(it)}
        dao.put(FocusTimerRow(payload=Codec.encodeToString(saved)));c.app.settings.set(settings);manager.reconcile()
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
    }
    private fun runningNotification()=c.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull {it.tag==FocusNotifications.TAG && it.id==1}?.notification
    @Test fun compactNotificationSeparatesPhaseAndCountdownFromPrivateDetails()=runBlocking<Unit> {
        val now=manager.now()
        val state=FocusEngine.begin(FocusState(),FocusPreferences(),now,newId(),title="私密关联待办",focusTitle="测试专注标题")
        val notification=FocusNotifications.notification(c,state,now,true)
        assertEquals("专注中",notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("剩余时间",notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString().contains("测试专注标题"))
        assertEquals(now.wall+25*60000,notification.`when`)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(cn.local.todo.R.drawable.ic_focus_timer,notification.smallIcon.resId)
        assertNull(notification.contentView);assertNull(notification.bigContentView)
        assertFalse(notification.publicVersion.extras.toString().contains("测试专注标题"))
        assertEquals("android.app.Notification\$BigTextStyle",notification.extras.getString(Notification.EXTRA_TEMPLATE))
        if(android.os.Build.VERSION.SDK_INT>=36) assertTrue(notification.hasPromotableCharacteristics())
        val paused=FocusNotifications.notification(c,FocusEngine.pause(state,now),now,true)
        assertEquals("专注已暂停",paused.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertFalse(paused.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertFalse(NotificationCompat.isRequestPromotedOngoing(paused))
        assertEquals("剩余 25:00",paused.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        val rest=FocusNotifications.notification(c,state.copy(phase=FocusPhase.SHORT),now,true)
        assertEquals("短休息中",rest.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        // System clock gets a true deadline, including elapsed work and a paused interval.
        val later=now.copy(wall=now.wall+83_000,elapsed=now.elapsed+83_000)
        val advanced=FocusNotifications.notification(c,state,later,true)
        assertEquals(advanced.`when`-later.wall,state.remaining(later))
        assertEquals(notification.`when`,advanced.`when`)
        val frozen=FocusEngine.pause(state,later)
        val resumedAt=later.copy(wall=later.wall+120_000,elapsed=later.elapsed+120_000)
        val resumed=FocusNotifications.notification(c,FocusEngine.resume(frozen,resumedAt),resumedAt,true)
        assertEquals(resumedAt.wall+frozen.remaining,resumed.`when`)
        assertEquals(resumed.`when`,resumed.publicVersion.`when`)
        assertTrue(resumed.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
        assertTrue(resumed.publicVersion.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        if(android.os.Build.VERSION.SDK_INT>=36) {
            assertEquals("专注中",notification.extras.getCharSequence("android.shortCriticalText").toString())
            assertEquals("专注中",resumed.extras.getCharSequence("android.shortCriticalText").toString())
            assertEquals("专注中",resumed.publicVersion.extras.getCharSequence("android.shortCriticalText").toString())
            assertEquals("短休息中",rest.extras.getCharSequence("android.shortCriticalText").toString())
            val longRest=FocusNotifications.notification(c,state.copy(phase=FocusPhase.LONG),now,true)
            assertEquals("长休息中",longRest.extras.getCharSequence("android.shortCriticalText").toString())
            assertNull(paused.extras.getCharSequence("android.shortCriticalText"))
        }
    }
    @Test fun postedLiveChipUsesPhaseTextAndPausingClearsIt()=runBlocking<Unit> {
        Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=36)
        c.app.settings.update {it.copy(liveUpdates=true)}
        manager.start(preferences=FocusPreferences(work=25),title="仅在展开中查看的标题")
        withTimeout(5000) {while(runningNotification()==null) delay(100)}
        val posted=checkNotNull(runningNotification())
        assertEquals("专注中",posted.extras.getCharSequence("android.shortCriticalText").toString())
        assertTrue(posted.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertNull(posted.contentView)
        device.pressHome();delay(1600)
        assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"stable200-focus-chip.png")))
        manager.pause()
        withTimeout(5000) {while(runningNotification()?.extras?.getCharSequence("android.shortCriticalText")!=null) delay(50)}
        val paused=checkNotNull(runningNotification())
        assertNull(paused.extras.getCharSequence("android.shortCriticalText"))
        assertFalse(NotificationCompat.isRequestPromotedOngoing(paused))
        manager.resume()
        withTimeout(5000) {while(runningNotification()?.extras?.getCharSequence("android.shortCriticalText")?.toString()!="专注中") delay(50)}
        assertEquals("专注中",checkNotNull(runningNotification()).extras.getCharSequence("android.shortCriticalText").toString())
    }
    @Test fun acceptedStartSurvivesCallerScopeCancellation()=runBlocking<Unit> {
        val caller=launch(start=CoroutineStart.UNDISPATCHED) {manager.start()}
        caller.cancelAndJoin()
        assertEquals(FocusStatus.RUNNING,manager.current().status)
        assertNotNull(runningNotification())
    }
    @Test fun persistedPauseResumeAndStaleActionsAreSafe()=runBlocking<Unit> {
        manager.start();val started=manager.current();delay(250);manager.pause()
        val paused=manager.current();assertEquals(FocusStatus.PAUSED,paused.status)
        delay(300);assertEquals(paused.remaining,FocusManager(c).current().remaining)
        val rebuilt=FocusManager(c);rebuilt.resume("stale-token");assertEquals(FocusStatus.PAUSED,rebuilt.current().status)
        rebuilt.resume(started.token);assertEquals(FocusStatus.RUNNING,manager.current().status)
        rebuilt.pause("stale-token");assertEquals(FocusStatus.RUNNING,manager.current().status)
        delay(200);manager.stop()
        val record=dao.focusRecords().single().record()
        assertFalse(record.completed);assertTrue(record.duration in 400..20000);record.validate()
        assertEquals(FocusStatus.FINISHED,manager.current().status);assertTrue(manager.current().earlyEnd)
    }
    @Test fun finalAlarmFinishesWhileLockedWithoutExtraRest()=runBlocking<Unit> {
        val id=c.app.repository.create(TaskContent("番茄钟不自动完成待办",kind=TimeKind.NONE,reminders=emptyList()))
        try {
            manager.start(id,FocusPreferences(work=1,rounds=1));val now=manager.now();val state=manager.current().copy(goal=3000,remaining=3000,anchorWall=now.wall,anchorElapsed=now.elapsed,spans=emptyList())
            dao.put(FocusTimerRow(payload=Codec.encodeToString(state)));manager.reconcile()
            val notification=checkNotNull(runningNotification())
            assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
            assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT!=0)
            assertEquals(Notification.VISIBILITY_PRIVATE,notification.visibility)
            assertEquals(1,notification.actions.size)
            if(android.os.Build.VERSION.SDK_INT<36) assertFalse(NotificationCompat.isRequestPromotedOngoing(notification))
            device.pressHome();device.sleep()
            withTimeout(20000) {while(manager.current().status!=FocusStatus.FINISHED) delay(100)}
            val result=manager.current();assertEquals(FocusPhase.SHORT,result.next);assertEquals(1,result.cycle)
            repeat(3) {manager.reconcile()}
            val record=dao.focusRecords().single().record();assertTrue(record.completed);assertEquals(3000L,record.duration)
            assertEquals("OPEN",dao.occurrence(id)!!.state)
            assertNull(runningNotification())
            assertTrue(c.getSystemService(NotificationManager::class.java).activeNotifications.any {it.tag==FocusNotifications.TAG && it.id==2})
            delay(1000);assertEquals(FocusStatus.FINISHED,manager.current().status)
        } finally {device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");c.app.repository.batchState(setOf(id),TaskState.DELETED);c.app.repository.eraseTrash(setOf(id))}
    }
    @Test fun lockedAlarmsAutomaticallyMoveWorkRestWorkAndCountOnlyWork()=runBlocking<Unit> {
        manager.start(preferences=FocusPreferences(work=1,short=1,rounds=2),title="自动阶段测试")
        suspend fun shorten() {
            val now=manager.now();dao.put(FocusTimerRow(payload=Codec.encodeToString(manager.current().copy(goal=2000,remaining=2000,anchorWall=now.wall,anchorElapsed=now.elapsed,spans=emptyList()))));manager.reconcile()
        }
        suspend fun awaitPhase(phase: FocusPhase) {withTimeout(20000) {while(manager.current().phase!=phase) delay(100)}}
        device.pressHome();device.sleep();shorten();awaitPhase(FocusPhase.SHORT)
        assertEquals(1,manager.current().done);assertEquals(2000L,manager.current().focused)
        withTimeout(10000) {while(manager.current().noticePosted.isBlank()) delay(50)}
        val first=manager.current().noticePosted;assertTrue(first.isNotBlank())
        shorten();awaitPhase(FocusPhase.WORK);assertEquals(1,manager.current().done)
        shorten();withTimeout(20000) {while(manager.current().status!=FocusStatus.FINISHED) delay(100)}
        assertEquals(2,manager.current().done);assertEquals(4000L,manager.current().focused)
        assertEquals(2,dao.focusRecords().size);assertTrue(dao.focusRecords().all {it.completed})
        assertNotEquals(first,manager.current().noticePosted)
    }
    @Test fun roundChangesAreAtomicAndNewGroupClearsTitleAndAssociation()=runBlocking<Unit> {
        manager.start(title="本次标题");delay(100);manager.pause();val before=manager.current()
        manager.changeRounds(8);assertEquals(before.remaining,manager.current().remaining);assertEquals(8,c.app.settings.get().focus.rounds)
        dao.put(FocusTimerRow(payload=Codec.encodeToString(manager.current().copy(done=2,focused=120000))))
        assertTrue(runCatching {manager.changeRounds(2)}.isFailure);assertEquals(8,manager.current().total)
        manager.changeRounds(2,true);assertEquals(FocusStatus.FINISHED,manager.current().status);assertTrue(manager.current().earlyEnd)
        assertEquals(2,manager.current().done);assertTrue(manager.current().focused>120000)
        assertTrue(runCatching {manager.start()}.isFailure)
        manager.acknowledge();manager.start();assertEquals("自由专注",manager.current().title());assertNull(manager.current().taskId)
        assertEquals(2,manager.current().total)
    }
    @Test fun dismissedLiveNotificationStaysHiddenUntilExplicitResume()=runBlocking<Unit> {
        manager.start();val token=manager.current().token
        manager.hide(token);manager.reconcile();assertNull(runningNotification())
        assertEquals(FocusStatus.RUNNING,manager.current().status)
        manager.pause();manager.resume();withTimeout(10000) {while(runningNotification()==null) delay(50)};assertNotNull(runningNotification())
    }
    @Test fun backupsRoundTripFocusHistoryAndSettingsWithoutReplacingActiveTimer()=runBlocking<Unit> {
        val now=manager.now();val record=FocusRecord(newId(),now.wall-2000,now.wall-1000,1000,true,null,"备份专注",listOf(FocusSpan(now.wall-2000,1000)))
        dao.put(FocusRecordRow.from(record));manager.start();manager.pause();val token=manager.current().token
        val file=File(c.cacheDir,"focus-test-${newId()}.zip")
        val backups=BackupManager(c,c.app.repository)
        try {
            backups.export(Uri.fromFile(file));val prepared=backups.prepare(Uri.fromFile(file))
            assertEquals(record,prepared.data.focusRecords.single().record())
            dao.clearFocusRecords();c.app.settings.update {it.copy(focus=FocusPreferences(work=17))}
            backups.restore(prepared)
            assertEquals(record,dao.focusRecords().single().record());assertEquals(1,c.app.settings.get().focus.work)
            assertEquals(token,manager.current().token);assertEquals(FocusStatus.PAUSED,manager.current().status)
        } finally {file.delete()}
    }
}
