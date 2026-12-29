package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.AppSettings
import cn.local.todo.domain.*
import cn.local.todo.ui.CardMotionDebugProbe
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Real application interactions; slow captures identify intermediate frames,
 * while the separately recorded demo uses normal animation speed. */
@RunWith(AndroidJUnit4::class)
class CardMotionInteractionTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(instrumentation)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var previous: AppSettings
    private val scales=mutableMapOf<String,String>()
    private val ids=mutableListOf<String>()
    private val title="整理项目资料并确认下周的工作安排"
    private val other="准备周末出行"
    private var idle=0L
    private var fontScale="1.0"
    @Before fun setup()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        fontScale=device.executeShellCommand("settings get system font_scale").trim()
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale")) scales[key]=device.executeShellCommand("settings get global $key").trim()
        val repo=c.app.repository;repo.initialize();previous=c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT"))
        ids+=repo.create(TaskContent(title,date=LocalDate.now().minusDays(1).toString(),time="09:00",category="工作",priority=3,
            note="整理笔记与附件，逐项确认负责人和交付时间。",tags=listOf("项目","本周"),checklist=listOf(CheckItem(text="整理笔记"),CheckItem(text="确认时间"))))
        ids+=repo.create(TaskContent(other,date=LocalDate.now().toString(),time="18:00",category="生活",priority=1))
        device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240")
        device.executeShellCommand("settings put global animator_duration_scale 1");launch()
    }
    @After fun restore()=runBlocking<Unit> {
        scales.forEach { (key,value) -> device.executeShellCommand(if(value=="null") "settings delete global $key" else "settings put global $key $value") }
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        device.executeShellCommand(if(fontScale=="null") "settings delete system font_scale" else "settings put system font_scale $fontScale")
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(previous)
        Configurator.getInstance().waitForIdleTimeout=idle;device.pressBack()
    }
    private fun clear() { if(android.os.Build.VERSION.SDK_INT>=34) instrumentation.uiAutomation.clearCache() }
    private fun fresh(selector: BySelector): UiObject2 {
        repeat(70) { clear();device.findObject(selector)?.let { return it };Thread.sleep(100) }
        error("Missing $selector")
    }
    private fun text(value: String)=fresh(By.text(value))
    private fun desc(value: String)=fresh(when(value) { "关闭"->By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"));"关闭设置"->By.desc("返回上一页");else->By.desc(value) })
    private fun click(node: UiObject2) { val point=node.visibleCenter;device.click(point.x,point.y) }
    private fun settle() { Thread.sleep(1000);clear() }
    private fun launch() { c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));settle();text(title) }
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-card-$name.png")) }
    private fun scrollToDelete() {
        repeat(10) { clear();if(device.hasObject(By.text("删除待办"))) return
            device.findObject(By.scrollable(true))?.scroll(Direction.DOWN,.65f);Thread.sleep(250)
        }
        text("删除待办")
    }
    @Test fun depthFadeKeepsDetailGeometryAndReturnsToTheSameCard() {
        click(text(title));settle();text("待办详情");click(desc("关闭"));settle()
        val original=text(title).visibleBounds
        device.executeShellCommand("settings put global animator_duration_scale 6")
        shot("phone-origin");click(text(title))
        val layers=mutableListOf<cn.local.todo.ui.CardDepthFrame>()
        val layouts=mutableListOf<android.graphics.Rect>()
        repeat(8) { index -> Thread.sleep(140)
            instrumentation.runOnMainSync { CardMotionDebugProbe.layers["master"]?.let { layers+=it } }
            clear();device.findObject(By.res("card-detail-surface"))?.visibleBounds?.let { layouts+=it }
            shot("phone-open-$index")
        }
        Thread.sleep(1800);text("待办详情");text("时间与提醒");shot("phone-expanded")
        val full=fresh(By.res("card-detail-surface")).visibleBounds
        assertTrue("Background depth progresses: $layers",layers.map { it.scale }.distinct().size>=2)
        assertTrue("Detail remains at its final layout throughout: $layouts",layouts.isNotEmpty() && layouts.all { it==full })
        instrumentation.runOnMainSync {
            val frame=CardMotionDebugProbe.layers["master"]!!
            assertEquals(.96f,frame.scale,.001f)
            assertTrue("Background blur is active",frame.blurred && frame.blurPx>0f)
        }
        click(desc("关闭"));repeat(8) { index -> Thread.sleep(140);shot("phone-close-$index") }
        Thread.sleep(1800);clear();assertEquals("Return preserves card slot",original,text(title).visibleBounds)
        assertFalse(device.hasObject(By.text("待办详情")))
        instrumentation.runOnMainSync {
            val frame=CardMotionDebugProbe.layers["master"]!!
            assertEquals(1f,frame.scale,.001f);assertFalse("Blur removed after exit",frame.blurred)
        }
        File(c.getExternalFilesDir(null),"qa-card-bounds.txt").writeText("phone list depth: $layers\nfixed detail bounds: $layouts\nsource and returned: $original\n")
        shot("phone-returned")
    }
    @Test fun deletingCanBeCancelledAndConfirmedWithoutLosingDetail()=runBlocking<Unit> {
        click(text(title));settle();scrollToDelete();click(text("删除待办"));settle();click(text("取消"));settle()
        text("待办详情");assertEquals("OPEN",c.app.repository.dao.occurrence(ids.first())!!.state);shot("delete-cancel")
        click(text("删除待办"));settle();click(text("仅删除本期"))
        withTimeout(10000) { while(c.app.repository.dao.occurrence(ids.first())!!.state!="DELETED") delay(50) }
        settle();clear();assertFalse(device.hasObject(By.text("待办详情")));desc("新增待办");text(other);shot("delete-result")
    }
    @Test fun completionLeavesTheDetailAndUndoRestoresTheCard()=runBlocking<Unit> {
        click(text(title));settle();click(text("完成"))
        withTimeout(10000) { while(c.app.repository.dao.occurrence(ids.first())!!.state!="COMPLETED") delay(50) }
        settle();assertFalse(device.hasObject(By.text("待办详情")));shot("complete-result")
        click(text("撤销"));withTimeout(10000) { while(c.app.repository.dao.occurrence(ids.first())!!.state!="OPEN") delay(50) }
        settle();text(title);click(text(title));settle();text("待办详情");click(desc("关闭"));settle();desc("新增待办")
    }
    @Test fun tabletRetainsTheListAndSwitchesToAnotherSource() {
        device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160");launch()
        val original=text(title).visibleBounds
        fun assertStableList() {
            instrumentation.runOnMainSync {
                val frame=CardMotionDebugProbe.layers["master"]!!
                assertEquals(1f,frame.scale,.001f);assertEquals(1f,frame.alpha,.001f)
                assertFalse("Tablet list has no depth blur",frame.blurred)
            }
            clear()
            assertEquals(original,device.findObjects(By.text(title)).first { it.visibleCenter.x<device.displayWidth/2 }.visibleBounds)
        }
        click(text(title));repeat(5) { Thread.sleep(80);assertStableList() };settle();assertTrue(desc("关闭").visibleCenter.x>device.displayWidth/2)
        assertTrue("Selected source retained",device.findObjects(By.text(title)).any { it.visibleCenter.x<device.displayWidth/2 })
        shot("tablet-first");click(text(other));settle();assertStableList()
        assertTrue("New detail in right pane",device.findObjects(By.text(other)).any { it.visibleCenter.x>device.displayWidth/2 })
        shot("tablet-second");click(desc("关闭"));settle();text(title);text(other)
        assertFalse(device.hasObject(By.text("待办详情")));shot("tablet-returned")
    }
    @Test fun coloredGlassControlsAndMenuStayInteractiveInBothThemes()=runBlocking<Unit> {
        for(mode in listOf("LIGHT","DARK")) {
            c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme=mode));launch()
            click(fresh(By.res("group-filter-工作")));settle()
            // Compose exposes this choice as checked on Android accessibility.
            val selected=fresh(By.res("group-filter-工作"))
            assertTrue("Selected group is exposed",selected.isChecked)
            assertFalse(fresh(By.res("group-filter-全部")).isChecked)
            fresh(By.res("add-glass-button"));shot("033-${mode.lowercase()}-home")
            val bitmap=android.graphics.BitmapFactory.decodeFile(File(c.getExternalFilesDir(null),"qa-card-033-${mode.lowercase()}-home.png").absolutePath)
            val density=c.resources.displayMetrics.density
            fun blueAt(x:Int,y:Int):Float {
                var sum=0f
                for(dx in -2..2) for(dy in -2..2) {
                    val color=bitmap.getPixel(x+dx,y+dy)
                    sum+=android.graphics.Color.blue(color)-android.graphics.Color.red(color)
                }
                return sum/25f
            }
            val chosen=selected.visibleBounds
            val neutral=fresh(By.res("group-filter-全部")).visibleBounds
            val button=fresh(By.res("add-glass-button")).visibleBounds
            val neutralBlue=blueAt(neutral.centerX(),neutral.top+(10*density).toInt())
            assertTrue("Selected glass has blue tint",blueAt(chosen.centerX(),chosen.top+(10*density).toInt())>neutralBlue+8)
            assertTrue("New task glass has blue tint",blueAt(button.centerX()+(14*density).toInt(),button.centerY()-(10*density).toInt())>neutralBlue+8)
            bitmap.recycle()
            click(desc("更多"));settle();fresh(By.res("more-glass-menu"));shot("033-${mode.lowercase()}-menu")
            click(text("设置"));settle();click(desc("关闭设置"));settle()
            click(desc("新增待办"));settle();text("新建待办");shot("033-${mode.lowercase()}-new")
            click(desc("关闭"));settle();fresh(By.res("add-glass-button"))
        }
    }
    @Test fun interruptedAndDisabledTransitionsLeaveNoOverlay() {
        repeat(3) { click(text(title));Thread.sleep(60);device.pressBack();settle();desc("新增待办");assertFalse(device.hasObject(By.text("待办详情"))) }
        device.executeShellCommand("settings put global animator_duration_scale 0")
        click(text(title));settle();text("待办详情");click(desc("关闭"));settle();text(title);desc("新增待办");shot("zero-duration")
    }
    @Test fun closingScrolledDetailKeepsTheSourceListPosition() {
        val origin=text(title).visibleBounds
        click(text(title));settle();scrollToDelete();shot("scrolled-detail")
        click(desc("关闭"));settle();assertEquals(origin,text(title).visibleBounds)
        assertFalse(device.hasObject(By.text("待办详情")));desc("新增待办");shot("scrolled-return")
    }
    @Test fun darkLargeTextRoundTripPreservesReadableContent()=runBlocking<Unit> {
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="DARK"))
        device.executeShellCommand("settings put system font_scale 1.3");launch()
        click(text(title));settle();text("待办详情");text(title);text("完成");shot("dark-large-detail")
        click(desc("关闭"));settle();text(title);desc("新增待办");shot("dark-large-return")
    }
    @Test fun groupCardReturnsToTheGroupBeforeLeavingIt() {
        click(desc("分组"));settle();click(text("工作"));settle();text(title)
        click(text(title));settle();text("待办详情");click(desc("关闭"));settle()
        assertFalse(device.hasObject(By.text("待办详情")));text(title);text("工作");shot("group-return")
        click(desc("关闭"));settle();desc("新增待办")
    }
    @Test fun recordNormalSpeedCardOpenAndReturn() {
        device.executeShellCommand("wm size 336x748");device.executeShellCommand("wm density 120");launch()
        // Warm the detail before recording to avoid conflating cold composition
        // with the intended motion. Neither timing nor playback is retimed.
        click(text(title));settle();val close=desc("关闭").visibleCenter;device.click(close.x,close.y);settle()
        val origin=text(title).visibleCenter
        val file=File(c.getExternalFilesDir(null),"qa-card-demo.mp4")
        val recording=instrumentation.uiAutomation.executeShellCommand("screenrecord --size 336x748 --bit-rate 1800000 --time-limit 9 ${file.absolutePath}")
        try { Thread.sleep(700);repeat(2) { device.click(origin.x,origin.y);Thread.sleep(1400);device.click(close.x,close.y);Thread.sleep(1400) };Thread.sleep(3000) }
        finally { recording.close() }
        text(title);desc("新增待办")
    }
}
