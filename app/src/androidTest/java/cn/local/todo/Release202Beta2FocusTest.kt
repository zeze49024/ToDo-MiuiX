package cn.local.todo

import android.content.Intent
import android.os.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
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

class Release202Beta2FocusTest {
    private val inst=InstrumentationRegistry.getInstrumentation();private val c=inst.targetContext
    private val device=UiDevice.getInstance(inst)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var original: AppSettings;private lateinit var timer: FocusState
    private var language=AppLanguage.SIMPLIFIED;private var idle=0L
    @Before fun setup()=runBlocking<Unit> {
        require(c.packageName.endsWith(".debug"));c.app.repository.initialize()
        original=c.app.settings.get();timer=c.app.focus.current();language=Localizer.choice
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(FocusState())))
        c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,material=GlassMaterial.LIQUID,focus=FocusPreferences(),permissionGuidesSeen=it.permissionGuidesSeen+"focus-notifications")}
        inst.runOnMainSync {Localizer.select(AppLanguage.SIMPLIFIED)}
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("wm size 420x1000");device.executeShellCommand("wm density 180")
        if(Build.VERSION.SDK_INT>=33)device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
        if(Build.VERSION.SDK_INT>=31)device.executeShellCommand("appops set ${c.packageName} SCHEDULE_EXACT_ALARM allow")
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).putExtra("widgetRoute","FOCUS"));Thread.sleep(800)
    }
    @After fun cleanup()=runBlocking<Unit> {
        inst.runOnMainSync {androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().let {monitor->
            androidx.test.runner.lifecycle.Stage.values().flatMap {monitor.getActivitiesInStage(it)}.distinct().filter {it is MainActivity || it is FocusActivity}.forEach {it.finish()}
        }}
        inst.waitForIdleSync();scenario.close()
        val current=c.app.focus.current();c.app.focus.stop();c.app.focus.acknowledge()
        if(current.sessionId.isNotBlank()) c.app.database.dao().focusRecords().filter {it.record().sessionId==current.sessionId}.forEach {
            c.app.database.openHelper.writableDatabase.execSQL("DELETE FROM focus_records WHERE id=?",arrayOf(it.id))
        }
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(timer)));c.app.settings.set(original);c.app.focus.reconcile()
        inst.runOnMainSync {Localizer.select(language)};Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun cache(){if(Build.VERSION.SDK_INT>=34)inst.uiAutomation.clearCache() else inst.uiAutomation.serviceInfo?.let {inst.uiAutomation.serviceInfo=it}}
    private fun find(tag: String): UiObject2 {repeat(80){cache();device.findObject(By.res(tag))?.let {return it};Thread.sleep(100)};shot("missing-$tag");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"v202b2-missing.xml"));throw AssertionError("Missing $tag")}
    private fun show(tag: String): UiObject2 {repeat(10){cache();device.findObject(By.res(tag))?.takeIf {it.visibleBounds.height()>18}?.let {return it};device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight/3,15);Thread.sleep(150)};return find(tag)}
    private fun absent(tag: String) {Thread.sleep(300);cache();assertFalse(tag,device.hasObject(By.res(tag)))}
    private fun shot(name: String){device.takeScreenshot(File(c.getExternalFilesDir(null),"v202b2-$name.png"))}
    private fun progress(tag: String,value: Float){
        show(tag);cache()
        fun visit(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if(n.viewIdResourceName==tag || n.viewIdResourceName?.endsWith("/$tag")==true)return n
            for(i in 0 until n.childCount)n.getChild(i)?.let {visit(it)?.let {return it}};return null
        }
        fun slider(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {if(n.rangeInfo!=null)return n;for(i in 0 until n.childCount)n.getChild(i)?.let {slider(it)?.let {return it}};return null}
        val n=slider(visit(inst.uiAutomation.rootInActiveWindow)?:error(tag))?:error(tag)
        assertTrue(n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)}));Thread.sleep(220)
    }
    private fun waitState(status: FocusStatus)=runBlocking {withTimeout(8000){while(c.app.focus.current().status!=status)delay(100)};delay(300)}

    @Test fun settingsRoundSaveBottomTabsAndDismissalsKeepDraftsSeparate(){
        find("focus-settings-open").click();find("focus-settings-save");absent("focus-sheet-close")
        assertTrue(find("focus-settings-tabs").visibleBounds.top>find("focus-work").visibleBounds.bottom)
        shot("settings-header")
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"v202b2-settings-header.xml"))
        val save=find("focus-settings-save").visibleBounds;assertTrue("Save remains reachable: $save",save.width()>=36 && save.height()>=48)
        progress("focus-work",45f)
        device.click(device.displayWidth/2,90);absent("focus-sheet")
        assertEquals(25,runBlocking {c.app.settings.get().focus.work})
        find("focus-settings-open").click();assertEquals("25",find("focus-work-value").text);progress("focus-work",60f)
        val h=find("focus-sheet-handle").visibleBounds;device.swipe(h.centerX(),h.centerY(),h.centerX(),h.centerY()+140,20);absent("focus-sheet")
        assertEquals(25,runBlocking {c.app.settings.get().focus.work})
        find("focus-settings-open").click();progress("focus-work",45f);find("focus-settings-rest-tab").click();progress("focus-short",10f)
        shot("settings-rest");find("focus-settings-save").click();absent("focus-sheet")
        assertEquals(FocusPreferences(45,10,15,4,4),runBlocking {c.app.settings.get().focus})
        find("focus-settings-open").click();progress("focus-work",90f);device.pressBack();absent("focus-sheet")
        assertEquals(45,runBlocking {c.app.settings.get().focus.work})
    }
    @Test fun navigationOpensActiveTimerAndFreezesWhilePaused(){
        runBlocking {c.app.focus.start(preferences=FocusPreferences(work=120),title="整理设计评审材料")}
        absent("focus-companion")
        find("focus-nav-time").click()
        find("focus-pause-resume").click()
        waitState(FocusStatus.PAUSED)
        find("page-back").click()
        val frozen=find("focus-nav-time").text
        assertTrue(frozen.startsWith("119:") || frozen=="120:00")
        Thread.sleep(1100)
        assertEquals(frozen,find("focus-nav-time").text)
        find("focus-nav-time").click()
        find("focus-pause-resume").click()
        waitState(FocusStatus.RUNNING)
        find("page-back").click()
        runBlocking {c.app.focus.stop()}
        absent("focus-nav-time")
    }
    @Test fun aboutShowsCurrentAndFiveRecentHistoricalVersions(){
        assertEquals((7 downTo 3).map {"3.0.0-beta$it"},historicalAboutReleases.map {it.version})
        scenario.onActivity {a->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme("LIGHT",GlassMaterial.FROSTED) {Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {AboutPage(vm,{}, {})}}}}
        find("about-current-release");historicalAboutReleases.forEach {show(it.tag)}
        shot("about-five-history");absent("about-beta4-release")
    }
}
