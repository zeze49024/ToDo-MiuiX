package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class FocusUiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null
    private var timerScenario: ActivityScenario<FocusActivity>?=null
    private lateinit var settings: AppSettings
    private var idle=0L
    private var task=""
    @Before fun setup()=runBlocking<Unit> {
        c.app.repository.initialize();settings=c.app.settings.get();c.app.focus.stop();c.app.focus.acknowledge()
        c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,permissionGuidesSeen=it.permissionGuidesSeen+"focus-notifications",focus=FocusPreferences())}
        if(android.os.Build.VERSION.SDK_INT>=33) device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
        if(android.os.Build.VERSION.SDK_INT>=31) device.executeShellCommand("appops set ${c.packageName} SCHEDULE_EXACT_ALARM allow")
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("wm size 390x1200");device.executeShellCommand("wm density 160");Thread.sleep(700)
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).putExtra("widgetRoute","FOCUS"))
    }
    @After fun cleanup()=runBlocking<Unit> {
        inst.runOnMainSync {androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().let {monitor ->
            androidx.test.runner.lifecycle.Stage.values().flatMap {monitor.getActivitiesInStage(it)}.distinct().filter {it is MainActivity || it is FocusActivity}.forEach {it.finish()}}}
        inst.waitForIdleSync()
        if(scenario?.state==androidx.lifecycle.Lifecycle.State.DESTROYED) scenario?.close()
        if(timerScenario?.state==androidx.lifecycle.Lifecycle.State.DESTROYED) timerScenario?.close()
        c.app.focus.stop();c.app.focus.acknowledge();c.app.settings.set(settings)
        if(task.isNotEmpty()) {c.app.repository.batchState(setOf(task),TaskState.DELETED);c.app.repository.eraseTrash(setOf(task))}
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun find(tag: String): UiObject2 {
        repeat(100) {if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();device.findObject(By.res(tag))?.let {return it};Thread.sleep(100)}
        device.takeScreenshot(File(c.getExternalFilesDir(null),"beta3-missing.png"));device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"beta3-missing.xml"))
        throw AssertionError("Missing $tag")
    }
    private fun show(tag: String): UiObject2 {
        repeat(12) {i ->
            if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
            device.findObject(By.res(tag))?.takeIf {it.visibleBounds.height()>15}?.let {return it}
            val x=device.displayWidth/2;val h=device.displayHeight
            if(i<6) device.swipe(x,h*4/5,x,h/3,20) else device.swipe(x,h/3,x,h*4/5,20)
            Thread.sleep(200)
        }
        return find(tag)
    }
    private fun waitState(expected: FocusStatus) {runBlocking {withTimeout(15000) {while(c.app.focus.current().status!=expected) delay(100)}};Thread.sleep(300)}
    @Test fun configureStartFullScreenReturnAdjustPauseAndFinishResult() {
        runBlocking {task=c.app.repository.create(TaskContent("为发布准备新功能",kind=TimeKind.NONE,reminders=emptyList()))}
        show("focus-work").text="1";show("focus-short").text="1";show("focus-long").text="2";show("focus-every").text="2"
        show("focus-title-input").text="论文写作"
        show("focus-task-picker").click();find("focus-pick-$task").click()
        show("focus-rounds-input").text="3";show("focus-start").click();waitState(FocusStatus.RUNNING)
        find("focus-fullscreen");assertEquals("论文写作",find("focus-session-title").text)
        assertFalse(device.hasObject(By.desc("分组")));assertFalse(device.hasObject(By.desc("更多")))
        val token=runBlocking {c.app.focus.current().token}
        find("page-back").click();show("focus-return");assertEquals(token,runBlocking {c.app.focus.current().token})
        assertEquals(FocusStatus.RUNNING,runBlocking {c.app.focus.current().status})
        show("focus-return").click();show("focus-pause-resume").click();waitState(FocusStatus.PAUSED)
        val frozen=runBlocking {c.app.focus.current().remaining};Thread.sleep(1000);assertEquals(frozen,runBlocking {c.app.focus.current().remaining})
        find("focus-edit-rounds").click();find("focus-rounds-edit-input").text="5";find("focus-rounds-save").click();Thread.sleep(400)
        assertEquals(5,runBlocking {c.app.focus.current().total});assertEquals(frozen,runBlocking {c.app.focus.current().remaining})
        show("focus-pause-resume").click();waitState(FocusStatus.RUNNING)
        show("focus-stop").click();find("focus-stop-confirm").click();waitState(FocusStatus.FINISHED)
        find("focus-result-heading");assertTrue(runBlocking {c.app.focus.current().earlyEnd})
        device.takeScreenshot(File(c.getExternalFilesDir(null),"beta3-result-interrupted.png"))
        show("focus-result-done").click();waitState(FocusStatus.IDLE)
        assertEquals("",show("focus-title-input").text);assertEquals("5",show("focus-rounds-input").text)
        assertEquals("OPEN",runBlocking {c.app.database.dao().occurrence(task)!!.state})
        assertTrue(runBlocking {c.app.database.dao().focusRecords().any {it.record().taskId==task && it.record().focusTitle=="论文写作" && !it.completed}})
    }
    @Test fun loweringRoundsRequiresSecondConfirmationBeforeFinishing() {
        runBlocking {
            c.app.focus.start(title="降低轮数验证");delay(200);c.app.focus.pause()
            val s=c.app.focus.current().copy(done=2,focused=120000)
            c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(s)))
        }
        FocusNotifications.open(c).send();find("focus-edit-rounds").click()
        find("focus-rounds-edit-input").text="1";find("focus-rounds-save").click();find("focus-rounds-end-confirm")
        assertEquals(4,runBlocking {c.app.focus.current().total});assertEquals(FocusStatus.PAUSED,runBlocking {c.app.focus.current().status})
        find("focus-rounds-end-confirm").click();waitState(FocusStatus.FINISHED)
        assertEquals("2",find("focus-result-rounds").text);assertTrue(runBlocking {c.app.focus.current().earlyEnd})
    }
    @Test fun finalRoundStaysOnResultUntilDoneAndNotificationReturnsFromGroups() {
        val group=device.wait(Until.findObject(By.desc("分组")),15000)?:throw AssertionError("No group tab")
        group.click();assertTrue(device.wait(Until.hasObject(By.text("分类")),10000))
        runBlocking {
            c.app.focus.start(preferences=FocusPreferences(work=1,rounds=1),title="一轮专注")
            val n=c.app.focus.now();val s=c.app.focus.current().copy(goal=3000,remaining=3000,anchorWall=n.wall,anchorElapsed=n.elapsed,spans=emptyList())
            c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(s)));c.app.focus.reconcile()
        }
        FocusNotifications.open(c).send();find("focus-fullscreen");waitState(FocusStatus.FINISHED)
        assertEquals("1",find("focus-result-rounds").text);Thread.sleep(600);find("focus-result-done")
        device.takeScreenshot(File(c.getExternalFilesDir(null),"beta3-result-completed.png"))
        device.pressBack();show("focus-return").click();find("focus-result-done").click();waitState(FocusStatus.IDLE)
        show("focus-start");assertTrue(device.hasObject(By.desc("分组")))
    }
    @Test fun fullScreenTimerAdaptsToPhoneTabletDarkAndLargeText() {
        runBlocking {c.app.focus.start(title="深度阅读与知识整理，专心做好眼前这一件事")}
        timerScenario=ActivityScenario.launch(FocusActivity::class.java)
        for((width,scale) in listOf(390 to 1f,1200 to 1f,390 to 2f)) {
            device.executeShellCommand("wm size ${width}x1200");Thread.sleep(700)
            timerScenario!!.onActivity {a ->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme(if(scale>1) "DARK" else "LIGHT",GlassMaterial.LIQUID) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {FocusTimerPage(vm,{a.finish()})}
            }}}
            val time=show("focus-time");assertTrue(time.visibleBounds.width()>100);assertTrue(time.visibleBounds.height()>20)
            assertFalse(device.hasObject(By.desc("分组")))
            val header=device.wait(Until.findObject(By.text("专注空间")),5000)?:throw AssertionError("Missing shared focus header")
            assertTrue("Shared header uses sheet title sizing",header.visibleBounds.height()>=25)
            assertTrue("Shared header is centred",kotlin.math.abs(header.visibleBounds.centerX()-device.displayWidth/2)<8)
            find("page-back");find("focus-edit-rounds")
            device.takeScreenshot(File(c.getExternalFilesDir(null),"beta5-timer-$width-$scale.png"))
            show("focus-pause-resume")
        }
    }
    @Test fun configurationAdaptsToCompactTabletAndLargeText() {
        for((width,scale) in listOf(390 to 1f,1200 to 1f,390 to 2f)) {
            device.executeShellCommand("wm size ${width}x844");Thread.sleep(500)
            scenario!!.onActivity {a ->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme(if(scale>1) "DARK" else "LIGHT",GlassMaterial.LIQUID) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {FocusPage(vm,24.dp,24.dp,{})}
            }}}
            show("focus-work");device.takeScreenshot(File(c.getExternalFilesDir(null),"beta4-config-$width-$scale.png"))
            val start=show("focus-start");assertTrue(start.isEnabled);assertTrue(start.visibleBounds.width()>100)
            show("focus-rounds-input");show("focus-title-input")
        }
    }
}
