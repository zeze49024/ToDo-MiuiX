package cn.local.todo

import android.content.Intent
import android.os.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import cn.local.todo.i18n.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Release202Beta1FocusTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val c=inst.targetContext
    private val device=UiDevice.getInstance(inst)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var original: AppSettings
    private lateinit var originalTimer: FocusState
    private var originalLanguage=AppLanguage.SIMPLIFIED
    private var idle=0L
    private var taskId=""

    @Before fun setup()=runBlocking<Unit> {
        c.app.repository.initialize();original=c.app.settings.get();originalTimer=c.app.focus.current();originalLanguage=Localizer.choice
        require(c.packageName.endsWith(".debug"))
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(FocusState())))
        c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,focus=FocusPreferences(),material=GlassMaterial.LIQUID,permissionGuidesSeen=it.permissionGuidesSeen+"focus-notifications")}
        inst.runOnMainSync {Localizer.select(AppLanguage.SIMPLIFIED)}
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        if(Build.VERSION.SDK_INT>=33)device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
        if(Build.VERSION.SDK_INT>=31)device.executeShellCommand("appops set ${c.packageName} SCHEDULE_EXACT_ALARM allow")
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("wm size 420x1000");device.executeShellCommand("wm density 180")
        taskId=c.app.repository.create(TaskContent("专注新版交互验证",kind=TimeKind.NONE,reminders=emptyList()))
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).putExtra("widgetRoute","FOCUS"))
        Thread.sleep(650)
    }
    @After fun cleanup()=runBlocking<Unit> {
        inst.runOnMainSync {
            androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().let {monitor->
                androidx.test.runner.lifecycle.Stage.values().flatMap {monitor.getActivitiesInStage(it)}.distinct().filter {it is MainActivity || it is FocusActivity || it is FocusHistoryActivity}.forEach {it.finish()}
            }
        }
        inst.waitForIdleSync();scenario.close()
        c.app.focus.stop();c.app.focus.acknowledge()
        c.app.database.openHelper.writableDatabase.execSQL("DELETE FROM focus_records WHERE taskId=?",arrayOf(taskId))
        c.app.repository.batchState(setOf(taskId),TaskState.DELETED);c.app.repository.eraseTrash(setOf(taskId))
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(originalTimer)))
        c.app.settings.set(original);c.app.focus.reconcile()
        inst.runOnMainSync {Localizer.select(originalLanguage)}
        // Keep this owned software-rendered emulator at phone resolution across
        // the test batch; restoring its 3K panel between tests can stall SystemUI.
        device.executeShellCommand("wm size 420x1000");device.executeShellCommand("wm density 180")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun cache(){
        if(Build.VERSION.SDK_INT>=34)inst.uiAutomation.clearCache()
        else inst.uiAutomation.serviceInfo?.let {inst.uiAutomation.serviceInfo=it}
    }
    private fun find(tag: String): UiObject2 {
        repeat(80){cache();device.findObject(By.res(tag))?.let {return it};Thread.sleep(100)}
        shot("missing-$tag");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"v202b1-missing.xml"));throw AssertionError("Missing $tag")
    }
    private fun show(tag: String): UiObject2 {
        repeat(14){i->cache();device.findObject(By.res(tag))?.takeIf {it.visibleBounds.height()>18}?.let {return it}
            val w=device.displayWidth;val h=device.displayHeight
            if(i<8)device.swipe(w/2,h*4/5,w/2,h/3,16) else device.swipe(w/2,h/3,w/2,h*4/5,16)
            Thread.sleep(180)
        };return find(tag)
    }
    private fun shot(name: String){device.takeScreenshot(File(c.getExternalFilesDir(null),"v202b1-$name.png"))}
    private fun progress(tag: String,value: Float){
        show(tag);cache()
        fun visit(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if(n.viewIdResourceName==tag || n.viewIdResourceName?.endsWith("/$tag")==true)return n
            for(i in 0 until n.childCount)n.getChild(i)?.let {visit(it)?.let {return it}};return null
        }
        fun slider(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if(n.rangeInfo!=null)return n
            for(i in 0 until n.childCount)n.getChild(i)?.let {slider(it)?.let {return it}};return null
        }
        val n=slider(visit(inst.uiAutomation.rootInActiveWindow)?:error("No tag $tag"))?:error("No range $tag")
        assertTrue(n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)}));Thread.sleep(250)
    }
    private fun waitState(status: FocusStatus)=runBlocking {withTimeout(12000){while(c.app.focus.current().status!=status)delay(100)};delay(250)}

    @Test fun draftChangesOnlyCommitOnSaveAndHistoryPreservesThePreparation(){
        find("focus-settings-open");find("focus-history-button");assertTrue(device.hasObject(By.desc("更多")))
        shot("home")
        find("focus-settings-open").click();progress("focus-work",45f);device.pressBack()
        assertEquals(25,runBlocking {c.app.settings.get().focus.work})
        find("focus-settings-open").click();assertEquals("25",find("focus-work-value").text)
        progress("focus-work",45f);find("focus-settings-rest-tab").click();progress("focus-short",10f);progress("focus-long",20f);progress("focus-every",3f)
        shot("settings-rest");show("focus-settings-save").click();Thread.sleep(450)
        assertEquals(FocusPreferences(45,10,20,3,4),runBlocking {c.app.settings.get().focus})
        show("focus-arrangement-open").click();find("focus-title-input").text="整理设计方案"
        show("focus-task-picker").click();find("focus-pick-$taskId").click();show("focus-arrangement-save").click()
        find("focus-history-button").click();find("focus-history-page");shot("history");find("page-back").click()
        show("focus-arrangement-open");assertTrue(device.hasObject(By.textContains("整理设计方案")))
        assertEquals(FocusStatus.IDLE,runBlocking {c.app.focus.current().status})
        scenario.recreate();Thread.sleep(500)
        show("focus-arrangement-open");assertTrue(device.hasObject(By.textContains("整理设计方案")))
        show("focus-start").click();waitState(FocusStatus.RUNNING)
        assertEquals(taskId,runBlocking {c.app.focus.current().taskId});assertEquals("整理设计方案",runBlocking {c.app.focus.current().focusTitle})
        assertEquals(45*60000L,runBlocking {c.app.focus.current().goal})
    }

    @Test fun timerReturnPauseRestEarlyFinishAndQuickCompletionKeepTheRealState(){
        show("focus-arrangement-open").click();show("focus-task-picker").click();find("focus-pick-$taskId").click();show("focus-arrangement-save").click()
        show("focus-start").click();waitState(FocusStatus.RUNNING);find("focus-fullscreen")
        assertFalse(device.hasObject(By.desc("分组")));assertFalse(device.hasObject(By.desc("更多")))
        val first=runBlocking {c.app.focus.current()}
        show("focus-pause-resume").click();waitState(FocusStatus.PAUSED)
        val paused=runBlocking {c.app.focus.current()};Thread.sleep(900)
        assertEquals(paused.remaining,runBlocking {c.app.focus.current().remaining})
        find("focus-edit-rounds").click();progress("focus-rounds-edit-input",5f);show("focus-rounds-save").click();Thread.sleep(400)
        assertEquals(5,runBlocking {c.app.focus.current().total});assertEquals(paused.remaining,runBlocking {c.app.focus.current().remaining})
        find("page-back").click();show("focus-return");assertEquals(first.token,runBlocking {c.app.focus.current().token})
        show("focus-return").click();show("focus-pause-resume").click();waitState(FocusStatus.RUNNING)
        runBlocking {
            val n=c.app.focus.now();val current=c.app.focus.current()
            c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(current.copy(goal=2500,remaining=2500,anchorWall=n.wall-2500,anchorElapsed=n.elapsed-2500,spans=emptyList()))))
            c.app.focus.reconcile()
            withTimeout(10000){while(c.app.focus.current().phase!=FocusPhase.SHORT)delay(100)}
            c.app.focus.pause()
        }
        // The real stage-end heads-up notification temporarily covers the
        // header. Wait for it rather than tapping through SystemUI.
        Thread.sleep(6500);show("focus-time");shot("rest-paused")
        assertEquals(FocusPhase.SHORT,runBlocking {c.app.focus.current().phase})
        find("focus-edit-rounds").click();progress("focus-rounds-edit-input",1f);show("focus-rounds-save").click();find("focus-rounds-end-confirm")
        assertEquals(FocusStatus.PAUSED,runBlocking {c.app.focus.current().status})
        find("focus-rounds-end-confirm").click();waitState(FocusStatus.FINISHED);find("focus-result-heading")
        assertEquals("1",find("focus-result-rounds").text);assertEquals(2500L,runBlocking {c.app.focus.current().focused})
        show("focus-complete-task").click();device.wait(Until.findObject(By.text("确认完成")),5000)!!.click();Thread.sleep(500)
        assertEquals("COMPLETED",runBlocking {c.app.repository.dao.occurrence(taskId)!!.state})
        show("focus-undo-task").click();Thread.sleep(450);assertEquals("OPEN",runBlocking {c.app.repository.dao.occurrence(taskId)!!.state})
        shot("result");show("focus-result-done").click();waitState(FocusStatus.IDLE)
        show("focus-start");Thread.sleep(700) // the outgoing activity must release its touch transition
        find("focus-history-button").click();find("focus-history-page");show("focus-record-${first.token}").click();find("focus-sheet");shot("record-detail")
    }

    @Test fun preparationAndSheetsAdaptAcrossMaterialsLanguagesAndLargeText(){
        val variants=listOf(Triple(GlassMaterial.LIQUID,AppLanguage.ENGLISH,1f),Triple(GlassMaterial.FROSTED,AppLanguage.ENGLISH,1.5f),Triple(GlassMaterial.LIQUID,AppLanguage.JAPANESE,2f),Triple(GlassMaterial.FROSTED,AppLanguage.TRADITIONAL,1f))
        for((material,language,scale) in variants){
            inst.runOnMainSync {Localizer.select(language)}
            scenario.onActivity {a->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme(if(scale>1)"DARK" else "LIGHT",material) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)){FocusPage(vm,24.dp,24.dp,{})}
            }}}
            Thread.sleep(600);show("focus-start")
            val first=show("focus-short-summary").visibleBounds
            val second=find("focus-long-summary").visibleBounds
            val third=find("focus-rounds-summary").visibleBounds
            if(scale>=1.3f){
                assertTrue("Large text uses rows instead of narrow columns",second.top>=first.bottom)
                assertTrue("Rhythm rows do not overlap",third.top>=second.bottom)
            } else assertTrue("Normal text keeps the compact three-column summary",first.centerX()<second.centerX() && second.centerX()<third.centerX())
            show("focus-settings-open");shot("layout-${material.name}-${language.name}-$scale")
            show("focus-settings-open").click();find("focus-work");show("focus-settings-rest-tab").click();show("focus-long");shot("sheet-${material.name}-${language.name}-$scale")
            show("focus-settings-save");device.pressBack()
            val start=show("focus-start");assertTrue(start.visibleBounds.left>=0);assertTrue(start.visibleBounds.right<=device.displayWidth)
        }
    }

    @Test fun normalStopRequiresConfirmationAndKeepsHistoryAvailable() {
        runBlocking {c.app.focus.start(taskId,FocusPreferences(),"结束确认验证")}
        show("focus-return").click();find("focus-fullscreen")
        show("focus-pause-resume").click();waitState(FocusStatus.PAUSED)
        val paused=runBlocking {c.app.focus.current()}
        show("focus-stop").click();find("focus-stop-confirm")
        assertEquals(FocusStatus.PAUSED,runBlocking {c.app.focus.current().status})
        device.wait(Until.findObject(By.text("继续当前计时")),5000)!!.click()
        assertEquals(paused.remaining,runBlocking {c.app.focus.current().remaining})
        show("focus-stop").click();find("focus-stop-confirm").click();waitState(FocusStatus.FINISHED)
        find("focus-result-heading");assertTrue(runBlocking {c.app.focus.current().earlyEnd})
        // Android 10 keeps the ending heads-up touch surface briefly even
        // after acknowledgement. Its PendingIntent opens the old timer, not
        // history, so wait until that system surface has gone.
        Thread.sleep(6500)
        show("focus-result-done").click();waitState(FocusStatus.IDLE)
        show("focus-start");Thread.sleep(700)
        val history=find("focus-history-button")
        android.util.Log.i("Focus202Test","History tap: ${history.visibleBounds}, enabled=${history.isEnabled}")
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"v202b1-before-history.xml"))
        history.click();find("focus-history-page")
        show("focus-record-${paused.token}");shot("normal-stop-history")
    }
}
