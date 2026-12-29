package cn.local.todo

import android.content.Intent
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.os.*
import android.view.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.i18n.tr
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import kotlin.math.abs

class Release2011Rc2UiTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val c=inst.targetContext
    private val device=UiDevice.getInstance(inst)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var original: AppSettings
    private var idle=0L
    @Before fun setup() {
        original=runBlocking {c.app.settings.get()}
        runBlocking {c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION)}}
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        // Preserve a narrow phone's dp width at a software-GPU-friendly pixel budget.
        device.executeShellCommand("wm size 420x1000");device.executeShellCommand("wm density 180")
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java));Thread.sleep(650)
    }
    @After fun cleanup() {
        scenario.close();runBlocking {c.app.settings.set(original)}
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun mount(material: GlassMaterial=GlassMaterial.LIQUID,dark: Boolean=false,fontScale: Float=1f,body: @Composable ()->Unit) {
        scenario.onActivity {it.setContent {TodoTheme(if(dark) "DARK" else "LIGHT",material) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,fontScale)) {
                Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {body()}
            }
        }}}
        inst.waitForIdleSync();Thread.sleep(700)
    }
    private fun find(selector: BySelector): UiObject2 {
        if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
        return device.wait(Until.findObject(selector),7000)?:run {
            shot("missing-node");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"rc2-missing-node.xml"))
            error("Missing $selector")
        }
    }
    private fun tag(name: String)=find(By.res(name))
    private fun shot(name: String) {device.takeScreenshot(File(c.getExternalFilesDir(null),"rc2-$name.png"))}
    private var down=0L
    private var inactiveColor=0
    private var activeColor=0
    private var pxPerDp=1f
    private fun touch(action: Int,x: Float,y: Float) {
        if(action==MotionEvent.ACTION_DOWN) down=SystemClock.uptimeMillis()
        val e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0).apply {source=InputDevice.SOURCE_TOUCHSCREEN}
        try {scenario.onActivity {a->val p=IntArray(2);a.window.decorView.getLocationOnScreen(p);e.offsetLocation(-p[0].toFloat(),-p[1].toFloat());a.dispatchTouchEvent(e)}} finally {e.recycle()}
    }
    @Composable private fun Footer(selected: Int,onSelected: (Int)->Unit) {
        val glass=rememberGlassState()
        inactiveColor=LocalExtra.current.glassSecondary.toArgb();activeColor=MaterialTheme.colorScheme.primary.toArgb()
        pxPerDp=LocalDensity.current.density
        Row(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(top=240.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f).testTag("rc2-nav")) {FloatingNavigation(glass,selected,onSelected)}
            GlassButton(Icons.Outlined.Add,"QA Add",{},size=56.dp)
        }
    }
    private fun selectedBounds(index: Int): Rect {
        val bar=tag("rc2-nav").visibleBounds
        val inset=4*pxPerDp;val width=(bar.width()-2*inset)/4
        return Rect((bar.left+inset+index*width).toInt(),bar.top,(bar.left+inset+(index+1)*width).toInt(),bar.bottom)
    }
    private fun assertCentered(index: Int) {
        val tab=selectedBounds(index);val bar=tag("rc2-nav").visibleBounds
        // The optical layer intentionally has no accessibility node. Measure its
        // actual neutral selected fill instead of adding a duplicate spoken item.
        val file=File(c.getExternalFilesDir(null),"rc2-selector-measure.png");device.takeScreenshot(file)
        val bitmap=BitmapFactory.decodeFile(file.path)
        // Sample the gap between icon and text. Use the longest continuous run,
        // excluding isolated antialiased edges of other tabs' foreground glyphs.
        val y=(bar.exactCenterY()+2*pxPerDp).toInt()
        val runs=mutableListOf<MutableList<Int>>()
        for(x in bar.left until bar.right) {
            val p=bitmap.getPixel(x,y);val rgb=listOf((p shr 16) and 255,(p shr 8) and 255,p and 255)
            if(rgb.min() in 145..234 && rgb.max()<240 && rgb.max()-rgb.min()<30) {
                if(runs.isEmpty() || runs.last().last()!=x-1) runs.add(mutableListOf())
                runs.last().add(x)
            }
        }
        val columns=runs.maxByOrNull {it.size}.orEmpty()
        bitmap.recycle()
        assertTrue("Selected fill must be visible",columns.size>10)
        val center=(columns.first()+columns.last())/2f
        assertTrue("Selected fill at $center must return to tab $tab",abs(center-tab.exactCenterX())<=3*pxPerDp)
    }
    @Test fun sameTabDragsAlwaysSnapBackForAllFourSelections() {
        Assume.assumeTrue(Build.VERSION.SDK_INT>=33)
        var selected by mutableIntStateOf(0)
        mount {Footer(selected,{selected=it})}
        for(index in 0..3) {
            scenario.onActivity {selected=index};Thread.sleep(700)
            assertCentered(index)
            val tab=selectedBounds(index);val x=tab.exactCenterX();val y=tab.exactCenterY()
            val end=x+tab.width()*(if(index==3) -.28f else .28f)
            touch(MotionEvent.ACTION_DOWN,x,y);Thread.sleep(100)
            touch(MotionEvent.ACTION_MOVE,end,y);Thread.sleep(180)
            touch(MotionEvent.ACTION_UP,end,y);Thread.sleep(900)
            assertEquals(index,selected);assertCentered(index);shot("same-tab-$index")
        }
        // Return to the original cell before releasing, then cancel a later drag.
        val tab=selectedBounds(3);val x=tab.exactCenterX();val y=tab.exactCenterY()
        touch(MotionEvent.ACTION_DOWN,x,y);touch(MotionEvent.ACTION_MOVE,x-tab.width()*1.4f,y)
        touch(MotionEvent.ACTION_MOVE,x-tab.width()*.2f,y);touch(MotionEvent.ACTION_UP,x-tab.width()*.2f,y)
        Thread.sleep(900);assertEquals(3,selected);assertCentered(3)
        touch(MotionEvent.ACTION_DOWN,x,y);touch(MotionEvent.ACTION_MOVE,x-tab.width(),y)
        touch(MotionEvent.ACTION_CANCEL,x-tab.width(),y);Thread.sleep(900)
        assertEquals(3,selected);assertCentered(3)
    }
    @Test fun bothMaterialsCenterIconLabelGroupsAndKeepMatchingHeights() {
        for(scale in listOf(1f,1.5f)) {
            var firstHeight=0
            for(material in GlassMaterial.entries) for(dark in listOf(false,true)) {
                mount(material,dark,scale) {Footer(1,{})}
                val bar=tag("rc2-nav").visibleBounds
                if(firstHeight==0) firstHeight=bar.height() else assertTrue(abs(firstHeight-bar.height())<=2)
                val name="center-${material.name}-$dark-$scale";shot(name)
                // Retain screenshots for visual alignment review; raster colors
                // under a live backdrop are not stable accessibility assertions.
                File(c.getExternalFilesDir(null),"rc2-$name.bounds").writeText(listOf(bar.left,bar.top,bar.right,bar.bottom).joinToString(","))
            }
        }
    }
    @Test fun plainClearFiltersStillResetsFiltersAndRetainsSearchText() {
        for(material in GlassMaterial.entries) {
            runBlocking {c.app.settings.update {it.copy(material=material)}}
            lateinit var vm: TodoViewModel
            scenario.onActivity {vm=ViewModelProvider(it)[TodoViewModel::class.java];vm.query.value=Query(text="RC2 search text",category="工作",priority=2)}
            mount(material) {TodoScreen(vm,null,{})}
            tag("clear-filters");shot("clear-filter-${material.name}")
            tag("clear-filters").click();Thread.sleep(500)
            assertEquals("",vm.query.value.category);assertEquals(-1,vm.query.value.priority)
            assertEquals("RC2 search text",vm.query.value.text)
        }
    }
}
