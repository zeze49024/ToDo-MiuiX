package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.AppSettings
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Exercise real entry/exit, saved data, gestures and system motion settings.
 * Mid-transition frames are deliberately captured at 2x duration; the demo
 * recording uses the normal duration. No release-user data is touched. */
@RunWith(AndroidJUnit4::class)
class MotionInteractionTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(instrumentation)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var previous: AppSettings
    private val ids=mutableListOf<String>()
    private val scales=mutableMapOf<String,String>()
    private val title="整理今天的安排"
    @Before fun setup()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.pressMenu()
        val repo=c.app.repository;repo.initialize();previous=c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT",calendarMonth=true,permissionGuidesSeen=previous.permissionGuidesSeen+setOf("NOTIFICATION","ALARM")))
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale")) scales[key]=device.executeShellCommand("settings get global $key").trim()
        ids+=repo.create(TaskContent(title,date=LocalDate.now().minusDays(1).toString(),time="09:00",category="工作",note="先列出重点，再安排时间。",priority=2))
        ids+=repo.create(TaskContent("准备周末出行",date=LocalDate.now().toString(),time="18:00",category="生活",priority=1))
        launch()
    }
    @After fun restore()=runBlocking<Unit> {
        scales.forEach { (key,value) -> device.executeShellCommand(if(value=="null") "settings delete global $key" else "settings put global $key $value") }
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(previous)
        device.pressBack()
    }
    private fun clear() { if(android.os.Build.VERSION.SDK_INT>=34) instrumentation.uiAutomation.clearCache() }
    private fun fresh(selector: BySelector): UiObject2? {
        repeat(50) { clear();device.findObject(selector)?.let { return it };Thread.sleep(100) }
        return null
    }
    private fun text(value: String): UiObject2 = fresh(By.text(value))?:error("Missing text: $value")
    private fun desc(value: String): UiObject2 = fresh(when(value) { "关闭"->By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"));"关闭设置"->By.desc("返回上一页");else->By.desc(value) })?:error("Missing control: $value")
    private fun settle() { Thread.sleep(950);device.waitForIdle();clear() }
    private fun launch() { c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));settle();text(title) }
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-motion-$name.png")) }
    private fun rawClick(node: UiObject2) { val point=node.visibleCenter;device.click(point.x,point.y) }
    private fun swipeComplete() {
        val bounds=(fresh(By.res("task-card-${ids.first()}"))?:error("Missing task card")).visibleBounds
        device.swipe(bounds.left+bounds.width()/12,bounds.centerY(),bounds.right-bounds.width()/12,bounds.centerY(),35)
    }
    @Test fun capturesButtonAndCardSharedPathsAndReverseReturn() {
        device.executeShellCommand("settings put global animator_duration_scale 2");settle()
        shot("home");rawClick(desc("新增待办"));Thread.sleep(250);shot("add-mid")
        settle();text("新建待办");desc("标题");shot("add-open")
        rawClick(desc("关闭"));Thread.sleep(250);shot("add-return-mid");settle()
        text(title);assertFalse(device.hasObject(By.text("新建待办")))
        rawClick(text(title));Thread.sleep(250);shot("detail-mid");settle();text("待办详情");shot("detail-open")
        rawClick(desc("关闭"));Thread.sleep(250);shot("detail-return-mid");settle()
        text(title);desc("新增待办");assertFalse(device.hasObject(By.text("待办详情")))
        swipeComplete();Thread.sleep(100);shot("completion-glow-slow");settle()
    }
    @Test fun rapidReturnAndNavigationDoNotLeaveAnInvisiblePage() {
        repeat(3) {
            val point=desc("新增待办").visibleCenter
            device.click(point.x,point.y);Thread.sleep(80);device.pressBack();settle()
            desc("新增待办");assertFalse(device.hasObject(By.text("新建待办")))
        }
        val first=desc("待办").visibleCenter;val second=desc("日历").visibleCenter;val third=desc("分组").visibleCenter
        device.click(second.x,second.y);Thread.sleep(65);device.click(third.x,third.y);Thread.sleep(65);device.click(first.x,first.y);settle()
        text(title);rawClick(text(title));settle();text("待办详情");rawClick(desc("关闭"));settle();desc("新增待办")
        shot("rapid-return")
    }
    @Test fun disabledSystemAnimationsStillSaveCompleteAndUndo()=runBlocking<Unit> {
        listOf("animator_duration_scale","transition_animation_scale","window_animation_scale").forEach { device.executeShellCommand("settings put global $it 0") };launch()
        rawClick(desc("新增待办"));settle();text("新建待办");val input=desc("标题").parent
        val saved="MotionZero${System.currentTimeMillis()}";input.text=saved;device.waitForIdle();rawClick(desc("保存"));settle()
        val occurrence=withTimeout(10000) { while(true) { val found=c.app.repository.dao.open().firstOrNull { it.task().title==saved };if(found!=null) return@withTimeout found;delay(100) };error("unreachable") }
        ids+=occurrence.id
        desc("新增待办");assertFalse(device.hasObject(By.text("新建待办")))
        swipeComplete();withTimeout(8000) { while(c.app.repository.dao.occurrence(ids.first())!!.state!="COMPLETED") delay(50) }
        text("撤销").click();withTimeout(8000) { while(c.app.repository.dao.occurrence(ids.first())!!.state!="OPEN") delay(50) };settle();text(title)
        shot("zero-duration")
    }
    @Test fun recordsNormalSpeedFlowWithCompletionGlow()=runBlocking<Unit> {
        // Same 448 x 997dp viewport at half pixel resolution, reducing software
        // emulator/encoder overhead without altering the phone layout.
        device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240");launch()
        device.executeShellCommand("settings put global animator_duration_scale 1");settle()
        val file=File(c.getExternalFilesDir(null),"qa-motion-demo.mp4")
        val recording=instrumentation.uiAutomation.executeShellCommand("screenrecord --size 672x1496 --bit-rate 4000000 --time-limit 25 ${file.absolutePath}")
        try {
            Thread.sleep(600)
            rawClick(desc("新增待办"));settle();rawClick(desc("关闭"));settle()
            rawClick(text(title));settle();rawClick(desc("关闭"));settle()
            rawClick(desc("更多"));settle();shot("menu");device.pressBack();settle()
            rawClick(desc("日历"));settle();rawClick(desc("分组"));settle();rawClick(desc("待办"));settle()
            swipeComplete();Thread.sleep(90);shot("completion-glow");settle()
            withTimeout(8000) { while(c.app.repository.dao.occurrence(ids.first())!!.state!="COMPLETED") delay(50) }
            shot("completion-settled")
            Thread.sleep(13000)
        } finally { recording.close() }
    }
    @Test fun buttonSurfaceActuallyResizesAndReturnsOnPhoneAndTablet() {
        // Observe the real surface's measured bounds, plus screenshots. A
        // fixed-size page with an animated clipping mask cannot pass this.
        val config=Configurator.getInstance();val idle=config.waitForIdleTimeout
        File(c.getExternalFilesDir(null),"qa-morph-bounds.txt").writeText("")
        // UiAutomator otherwise waits for the animation to finish before each
        // node lookup, which prevents honest intermediate-frame sampling.
        config.waitForIdleTimeout=0
        try {
            device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240");launch()
            verifyButtonSurface("phone",tablet=false)
            device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160");launch()
            verifyButtonSurface("tablet",tablet=true)
        } finally { config.waitForIdleTimeout=idle }
    }
    @Test fun recordsNormalSpeedButtonOnly() {
        // Retain the same 448x997dp layout at lower pixel resolution for the
        // software emulator's recorder. This is still normal system speed.
        val config=Configurator.getInstance();val idle=config.waitForIdleTimeout
        config.waitForIdleTimeout=0
        try {
            device.executeShellCommand("wm size 336x748");device.executeShellCommand("wm density 120")
            device.executeShellCommand("settings put global animator_duration_scale 1");launch()
            rawClick(desc("新增待办"));settle();text("新建待办")
            val close=desc("关闭").visibleCenter
            device.click(close.x,close.y);settle()
            val add=desc("新增待办").visibleCenter
            val file=File(c.getExternalFilesDir(null),"qa-motion-button.mp4")
            val recording=instrumentation.uiAutomation.executeShellCommand("screenrecord --size 336x748 --bit-rate 1500000 --time-limit 8 ${file.absolutePath}")
            try {
                Thread.sleep(700)
                repeat(2) {
                    device.click(add.x,add.y);Thread.sleep(1200);clear();text("新建待办")
                    device.click(close.x,close.y);Thread.sleep(1200);clear();desc("新增待办")
                    assertFalse(device.hasObject(By.text("新建待办")))
                }
                Thread.sleep(3000)
            } finally { recording.close() }
        } finally { config.waitForIdleTimeout=idle }
    }
    private fun surfaceBounds(): android.graphics.Rect? = try {
        clear();device.findObject(By.res("new-task-morph-surface"))?.visibleBounds
    } catch(_: StaleObjectException) { null } // surface can disappear on this frame
    private fun verifyButtonSurface(name: String,tablet: Boolean) {
        device.executeShellCommand("settings put global animator_duration_scale 1");settle()
        // Warm up the form before collecting the slow, frame-by-frame proof.
        rawClick(desc("新增待办"));settle();text("新建待办");rawClick(desc("关闭"));settle()
        val button=desc("新增待办").visibleBounds
        shot("morph-$name-origin")
        device.executeShellCommand("settings put global animator_duration_scale 12");settle()
        // Extra slow sampling for the software emulator: hierarchy snapshots
        // can otherwise miss most of the reverse trip. Assertions unchanged.
        val opening=mutableListOf<android.graphics.Rect>()
        rawClick(desc("新增待办"))
        repeat(10) { index ->
            Thread.sleep(95);clear()
            surfaceBounds()?.let { opening+=it }
            shot("morph-$name-open-$index")
        }
        Thread.sleep(4800);clear();text("新建待办")
        val expanded=desc("保存").visibleBounds
        if(tablet) {
            assertTrue("Left list retained",device.hasObject(By.text(title)))
            assertTrue("Editor stays in right pane",expanded.centerX()>device.displayWidth/2)
        }
        val intermediate=opening.filter { it.width()>button.width()+8 && it.width()<device.displayWidth-(if(tablet) device.displayWidth/2 else 8) }
        assertTrue("Several physical widths during growth: $opening",intermediate.map { it.width() }.distinct().size>=2)
        assertTrue("Height also grows",intermediate.maxOf { it.height() }>button.height()*2)
        File(c.getExternalFilesDir(null),"qa-morph-bounds.txt").appendText("$name opening surface bounds: $opening\n")
        shot("morph-$name-expanded")
        val closing=mutableListOf<android.graphics.Rect>()
        rawClick(desc("关闭"))
        repeat(10) { index ->
            Thread.sleep(95);clear()
            surfaceBounds()?.let { closing+=it }
            shot("morph-$name-close-$index")
        }
        Thread.sleep(4300);clear();val returned=desc("新增待办").visibleBounds
        assertEquals("Button returns to its source",button,returned)
        assertTrue("Surface shrinks on return: $closing",closing.map { it.width() }.distinct().size>=2)
        assertFalse(device.hasObject(By.text("新建待办")))
        File(c.getExternalFilesDir(null),"qa-morph-bounds.txt").appendText("$name closing surface bounds: $closing\n$name source and returned: $button = $returned\n")
        shot("morph-$name-returned")
        device.executeShellCommand("settings put global animator_duration_scale 1")
    }
}
