package cn.local.todo

import android.content.Intent
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.GlassMaterial
import cn.local.todo.focus.*
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Release2011Rc1UiTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val c=inst.targetContext
    private val device=UiDevice.getInstance(inst)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private var idle=0L
    @Before fun setup() {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("wm size 420x1200");device.executeShellCommand("wm density 160")
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java));Thread.sleep(600)
    }
    @After fun cleanup() {
        scenario.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun mount(material: GlassMaterial,dark: Boolean=false,body: @Composable ()->Unit) {
        scenario.onActivity {it.setContent {TodoTheme(if(dark) "DARK" else "LIGHT",material) {
            Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {body()}
        }}}
        inst.waitForIdleSync();Thread.sleep(650)
    }
    private fun find(tag: String): UiObject2 {
        if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
        return device.wait(Until.findObject(By.res(tag)),6000)?:error("Missing $tag")
    }
    private fun shot(name: String) {device.takeScreenshot(File(c.getExternalFilesDir(null),"rc1-$name.png"))}
    private var down=0L
    private fun touch(action: Int,x: Float,y: Float) {
        if(action==MotionEvent.ACTION_DOWN) down=SystemClock.uptimeMillis()
        val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
        try {scenario.onActivity {a->val p=IntArray(2);a.window.decorView.getLocationOnScreen(p);event.offsetLocation(-p[0].toFloat(),-p[1].toFloat());a.dispatchTouchEvent(event)}} finally {event.recycle()}
    }
    private fun setProgress(tag: String,value: Float) {
        if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
        fun tagged(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if(n.viewIdResourceName==tag || n.viewIdResourceName?.endsWith("/$tag")==true) return n
            for(i in 0 until n.childCount) n.getChild(i)?.let {tagged(it)?.let {return it}}
            return null
        }
        fun range(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if(n.rangeInfo!=null) return n
            for(i in 0 until n.childCount) n.getChild(i)?.let {range(it)?.let {return it}}
            return null
        }
        val node=range(tagged(inst.uiAutomation.rootInActiveWindow)?:error("No slider tag $tag"))?:error("No slider range $tag")
        assertTrue(node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)}))
        Thread.sleep(350)
    }
    @Test fun navigationMatchesFrostedHeightAndKeepsReleaseSelection() {
        for(dark in listOf(false,true)) for(material in GlassMaterial.entries) {
            var selected by mutableIntStateOf(0)
            mount(material,dark) {
                val glass=rememberGlassState()
                Column(Modifier.padding(top=220.dp,start=20.dp,end=20.dp)) {
                    Box(Modifier.fillMaxWidth().testTag("rc1-nav")) {FloatingNavigation(glass,selected,{selected=it})}
                }
            }
            val bounds=find("rc1-nav").visibleBounds
            assertEquals(56,bounds.height())
            val x=(bounds.left+65).toFloat();val y=(bounds.bottom-28).toFloat()
            shot("nav-${material.name}-$dark-idle")
            touch(MotionEvent.ACTION_DOWN,x,y);Thread.sleep(220)
            touch(MotionEvent.ACTION_MOVE,x+130,y);Thread.sleep(220)
            assertEquals(bounds,find("rc1-nav").visibleBounds);assertEquals(0,selected)
            shot("nav-${material.name}-$dark-held")
            touch(MotionEvent.ACTION_UP,x+130,y);Thread.sleep(400)
            assertTrue(selected>0)
        }
    }
    @Test fun discreteSlidersAcceptAccessibleTargetsAndSlowDragsInBothMaterials() {
        for(material in GlassMaterial.entries) {
            var work by mutableIntStateOf(25);var rounds by mutableIntStateOf(4)
            mount(material) {Column(Modifier.padding(top=180.dp,start=24.dp,end=24.dp)) {
                FocusSlider("Work (minutes)",work,{work=it},FocusConfiguration.work,"rc1-work")
                FocusSlider("Rounds",rounds,{rounds=it},FocusConfiguration.rounds,"rc1-rounds")
            }}
            setProgress("rc1-work",87f);assertEquals(85,work)
            setProgress("rc1-rounds",12.6f);assertEquals(13,rounds)
            setProgress("rc1-work",25f)
            val bounds=find("rc1-work").visibleBounds
            val start=bounds.left+bounds.width()*(20f/115f)
            val y=bounds.centerY().toFloat()
            touch(MotionEvent.ACTION_DOWN,start,y)
            for(i in 1..45) {touch(MotionEvent.ACTION_MOVE,start+i*3,y);Thread.sleep(12)}
            touch(MotionEvent.ACTION_UP,start+135,y);Thread.sleep(450)
            assertTrue("Slow drags must accumulate across steps: $work",work>=45)
            assertEquals(0,work%5);shot("sliders-${material.name}")
        }
    }
    @Test fun searchStillExpandsEditsAndClosesWithOneMaterialSurface() {
        for(material in GlassMaterial.entries) {
            var expanded by mutableStateOf(false);var query by mutableStateOf("")
            mount(material) {SearchHeader("Tasks",AppType.pageTitle,expanded,query,{query=it},{expanded=!expanded},Modifier.padding(top=160.dp,start=20.dp,end=20.dp).fillMaxWidth())}
            find("search-toggle").click();Thread.sleep(600)
            find("search-input").text="Find Me";Thread.sleep(300)
            assertEquals("Find Me",query);shot("search-${material.name}-expanded")
            find("search-toggle").click();Thread.sleep(600);assertFalse(expanded)
            assertTrue(find("search-morph-surface").visibleBounds.width()<=50)
        }
    }
    @Test fun roundsDialogNeverChangesLegacyPlanBeforeApplyAndConfirmsEarlyEnd() {
        val now=FocusNow(1800000000000,1000,1)
        val state=FocusEngine.begin(FocusState(),FocusPreferences(rounds=30),now,"token").copy(done=5)
        var saved: Int?=null;var confirmed=false
        mount(GlassMaterial.LIQUID) {FocusRoundsDialog(state,{},"",false,{n,yes->saved=n;confirmed=yes})}
        find("focus-rounds-edit-input");assertNull(saved);assertEquals(30,state.total)
        setProgress("focus-rounds-edit-input",3f)
        find("focus-rounds-save").click();Thread.sleep(400);assertNull(saved)
        find("focus-rounds-end-confirm").click();Thread.sleep(300)
        assertEquals(3,saved);assertTrue(confirmed);assertEquals(30,state.total)
    }
}
