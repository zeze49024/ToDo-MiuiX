package cn.local.todo

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.os.Build
import android.view.MotionEvent
import android.view.InputDevice
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.AppSettings
import cn.local.todo.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

/** Measure actual capsule bounds in both directions; also verify real IME,
 * query results, interrupted animations and disabled system motion. */
@RunWith(AndroidJUnit4::class)
class SearchMotionTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(instrumentation)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var previous: AppSettings
    private val settings=mutableMapOf<String,String>()
    private val ids=mutableListOf<String>()
    private val first="搜索形变验证甲"
    private val second="搜索形变验证乙"
    private var oldIdle=0L

    @Before fun setup()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale"))
            settings["global $key"]=device.executeShellCommand("settings get global $key").trim()
        for(key in listOf("system font_scale","secure show_ime_with_hard_keyboard"))
            settings[key]=device.executeShellCommand("settings get $key").trim()
        oldIdle=Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout=0
        settings.keys.filter { it.startsWith("global") }.forEach { device.executeShellCommand("settings put $it 1") }
        device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
        device.executeShellCommand("settings put system font_scale 1")
        val repo=c.app.repository;repo.initialize();previous=c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT"))
        ids+=repo.create(TaskContent(first,kind=TimeKind.NONE,date=null))
        ids+=repo.create(TaskContent(second,kind=TimeKind.NONE,date=null))
        phone();launch()
    }
    @After fun restore()=runBlocking<Unit> {
        settings.forEach { (key,value) -> device.executeShellCommand(if(value=="null") "settings delete $key" else "settings put $key $value") }
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(previous)
        Configurator.getInstance().waitForIdleTimeout=oldIdle
        device.pressBack()
    }
    private fun phone() {
        device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240")
    }
    private fun clear() { if(Build.VERSION.SDK_INT>=33) instrumentation.uiAutomation.clearCache() }
    private fun find(selector: BySelector): UiObject2? {
        clear();return try {
            // Android 10 lacks clearCache(). Refresh before returning a node
            // so a removed input cached by accessibility is not treated as live.
            device.findObject(selector)?.also { it.visibleBounds }
        } catch(_: StaleObjectException) { null }
    }
    private fun node(selector: BySelector): UiObject2 {
        repeat(70) { find(selector)?.let { return it };Thread.sleep(100) }
        shot("failure")
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-search-failure.xml"))
        error("Missing $selector")
    }
    private fun waitFor(message: String,check: ()->Boolean) {
        repeat(90) { if(check()) return;Thread.sleep(100) };error(message)
    }
    private fun tap(selector: BySelector) { val point=node(selector).visibleCenter;device.click(point.x,point.y) }
    private fun injectTap(selector: BySelector) {
        val point=node(selector).visibleCenter
        val now=SystemClock.uptimeMillis()
        val down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,point.x.toFloat(),point.y.toFloat(),0)
        val up=MotionEvent.obtain(now,now+50,MotionEvent.ACTION_UP,point.x.toFloat(),point.y.toFloat(),0)
        down.source=InputDevice.SOURCE_TOUCHSCREEN;up.source=InputDevice.SOURCE_TOUCHSCREEN
        try {
            assertTrue(instrumentation.uiAutomation.injectInputEvent(down,false))
            assertTrue(instrumentation.uiAutomation.injectInputEvent(up,false))
        }
        finally { down.recycle();up.recycle() }
    }
    private fun settle() { Thread.sleep(800);clear() }
    private fun launch() {
        c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        node(By.desc("搜索待办"));node(By.text(first));settle()
    }
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-search-$name.png")) }
    private fun bounds(): Rect? = try { find(By.res("search-morph-surface"))?.visibleBounds } catch(_: StaleObjectException) { null }
    private fun keyboardShown(): Boolean = find(By.pkg("com.google.android.inputmethod.latin"))!=null || find(By.pkg("com.android.inputmethod.latin"))!=null

    @Test fun phoneSurfaceGrowsLeftAndReturnsToSameCircle() { verifyGeometry("phone") }
    @Test fun tabletSurfaceUsesLeftPaneAndKeepsMoreFixed() {
        device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160");launch()
        verifyGeometry("tablet")
    }
    private fun verifyGeometry(name: String) {
        // Warm up IME and rendering before sampling intermediate frames.
        tap(By.desc("搜索待办"));node(By.res("search-input"));settle()
        tap(By.desc("关闭搜索"));settle()
        val origin=node(By.res("search-morph-surface")).visibleBounds
        val title=node(By.res("home-header-title")).visibleBounds
        val more=node(By.desc("更多")).visibleBounds
        shot("$name-origin")
        // Slow only this measurement run. Input injection does not wait for
        // accessibility/IME animations, which would miss the reverse frames.
        device.executeShellCommand("settings put global animator_duration_scale 24")
        val opening=mutableListOf<Rect>()
        injectTap(By.desc("搜索待办"))
        repeat(16) { i -> Thread.sleep(80);bounds()?.let { opening+=it };if(i in listOf(1,5,10)) shot("$name-opening-$i") }
        Thread.sleep(9000);node(By.res("search-input"))
        val expanded=node(By.res("search-morph-surface")).visibleBounds
        assertEquals("Expanded starts at title origin",title.left,expanded.left)
        assertEquals("Right edge is fixed",origin.right,expanded.right)
        assertEquals("More never moves",more,node(By.desc("更多")).visibleBounds)
        assertTrue("Actual intermediate widths, not a crossfade: $opening",
            opening.filter { it.width()>origin.width()+4 && it.width()<expanded.width()-4 }.map { it.width() }.distinct().size>=2)
        assertTrue("Opening right edge is stable: $opening",opening.all { kotlin.math.abs(it.right-origin.right)<=1 })
        shot("$name-expanded")
        val closing=mutableListOf<Rect>()
        injectTap(By.desc("关闭搜索"))
        repeat(16) { i -> Thread.sleep(80);bounds()?.let { closing+=it };if(i in listOf(1,5,10)) shot("$name-closing-$i") }
        Thread.sleep(8000)
        assertEquals("Returns to same circle",origin,node(By.res("search-morph-surface")).visibleBounds)
        assertTrue("Actual intermediate widths on reverse: $closing",
            closing.filter { it.width()>origin.width()+4 && it.width()<expanded.width()-4 }.map { it.width() }.distinct().size>=2)
        assertTrue("Closing right edge is stable: $closing",closing.all { kotlin.math.abs(it.right-origin.right)<=1 })
        assertEquals(more,node(By.desc("更多")).visibleBounds)
        assertNull(find(By.res("search-input")))
        if(name=="tablet") assertTrue("Search stays within left pane",expanded.right<device.displayWidth/2)
        File(c.getExternalFilesDir(null),"qa-search-$name-bounds.txt").writeText("origin=$origin\nexpanded=$expanded\nopening=$opening\nclosing=$closing\nmore=$more\n")
        shot("$name-returned")
    }
    @Test fun keyboardBackPreservesQueryThenClosesAndRestoresResults() {
        val more=node(By.desc("更多")).visibleBounds
        tap(By.desc("搜索待办"));val input=node(By.res("search-input"))
        waitFor("Keyboard opens after expansion") { keyboardShown() }
        input.text=first
        waitFor("Filter finds entered query") { find(By.text(first))!=null && find(By.text(second))==null }
        shot("keyboard-query")
        device.pressBack()
        waitFor("First back hides keyboard") { !keyboardShown() }
        assertEquals(first,node(By.res("search-input")).text)
        assertNotNull(find(By.desc("关闭搜索")))
        assertNull(find(By.text(second)))
        assertEquals(more,node(By.desc("更多")).visibleBounds)
        tap(By.desc("更多"));node(By.text("待办工具"));device.pressBack();settle()
        assertEquals(first,node(By.res("search-input")).text)
        device.pressBack();node(By.desc("搜索待办"));settle()
        node(By.text(first));node(By.text(second));assertNull(find(By.res("search-input")))
        // Closing while the IME is up clears it and the query in one action.
        tap(By.desc("搜索待办"));node(By.res("search-input")).text=first
        waitFor("Keyboard reopened") { keyboardShown() }
        tap(By.desc("关闭搜索"));settle()
        waitFor("Close hides keyboard") { !keyboardShown() }
        node(By.text(second));shot("closed-results")
    }
    @Test fun interruptedAndDisabledAnimationsDoNotLeaveStaleFocus() {
        val original=node(By.res("search-morph-surface")).visibleBounds
        val point=node(By.desc("搜索待办")).visibleCenter
        repeat(3) {
            device.click(point.x,point.y);Thread.sleep(70);device.click(point.x,point.y);settle()
            assertEquals(original,node(By.res("search-morph-surface")).visibleBounds)
            assertNull(find(By.res("search-input")));assertFalse(keyboardShown())
        }
        device.executeShellCommand("settings put global animator_duration_scale 0")
        tap(By.desc("搜索待办"));node(By.res("search-input"))
        waitFor("Zero-duration expansion still focuses") { keyboardShown() }
        tap(By.desc("关闭搜索"));settle()
        assertEquals(original,node(By.res("search-morph-surface")).visibleBounds)
        assertFalse(keyboardShown());node(By.text(first));shot("zero-duration")
    }
    @Test fun darkLargeTextSearchRemainsInsideHeader()=runBlocking<Unit> {
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="DARK"))
        device.executeShellCommand("settings put system font_scale 2");launch()
        val title=node(By.res("home-header-title")).visibleBounds
        tap(By.desc("搜索待办"));node(By.res("search-input"));settle()
        val surface=node(By.res("search-morph-surface")).visibleBounds
        assertEquals(title.left,surface.left)
        assertTrue(node(By.res("search-input")).visibleBounds.right<=node(By.res("search-toggle")).visibleBounds.left)
        shot("dark-large-text")
        tap(By.desc("关闭搜索"));settle();node(By.desc("搜索待办"))
    }
}
