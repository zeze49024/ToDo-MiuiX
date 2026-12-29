package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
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

/** Compiled in beta9; run on the dedicated emulator when APK packaging resumes. */
@RunWith(AndroidJUnit4::class)
class Beta9InteractionTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var previous: AppSettings
    private val ids=mutableListOf<String>()
    private val scales=mutableMapOf<String,String>()
    private var idle=0L
    private var scenario: ActivityScenario<MainActivity>?=null
    private val first="Beta9 工作";private val second="Beta9 生活"
    @Before fun seed()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale")) {
            scales[key]=device.executeShellCommand("settings get global $key").trim()
            device.executeShellCommand("settings put global $key 1")
        }
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        c.app.repository.initialize();previous=c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT",calendarMonth=true,categories=listOf(first,second),tags=listOf(first)))
        ids+=c.app.repository.create(TaskContent("Beta9 分组交互测试",kind=TimeKind.NONE,category=first,tags=listOf(first)))
        ids+=c.app.repository.create(TaskContent("Beta9 第二组",kind=TimeKind.NONE,category=second))
        device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240")
        launch()
    }
    @After fun clean()=runBlocking<Unit> {
        scenario?.close()
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(previous)
        scales.forEach { (key,value) -> device.executeShellCommand(if(value=="null") "settings delete global $key" else "settings put global $key $value") }
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun fresh(selector: BySelector): UiObject2 {
        repeat(70) { if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();device.findObject(selector)?.let { return it };Thread.sleep(100) }
        error("Missing $selector")
    }
    private fun settle() { Thread.sleep(900);if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache() }
    private fun click(selector: BySelector) { val p=fresh(selector).visibleCenter;device.click(p.x,p.y);settle() }
    private fun launch() {
        scenario?.close()
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        inst.waitForIdleSync();settle()
    }
    private fun motion(action: String,x: Int,y: Int) { device.executeShellCommand("input motionevent $action $x $y") }
    private fun tabIsSelected(tag: String): Boolean {
        var node: UiObject2?=fresh(By.res(tag))
        while(node!=null) { if(node.isSelected || node.isChecked) return true;node=node.parent }
        return false
    }
    @Test fun calendarDragPreviewsCommitsOnReleaseAndCancelsOutside() {
        click(By.desc("日历"))
        val month=fresh(By.res("calendar-mode-month")).visibleCenter
        val week=fresh(By.res("calendar-mode-week")).visibleCenter
        motion("DOWN",month.x,month.y)
        try { motion("MOVE",week.x,week.y);assertTrue(tabIsSelected("calendar-mode-month")) }
        finally { motion("UP",week.x,week.y) }
        settle();assertTrue(tabIsSelected("calendar-mode-week"));fresh(By.res("calendar-week"))
        motion("DOWN",week.x,week.y)
        try { motion("MOVE",month.x,month.y);motion("MOVE",month.x,month.y-150) }
        finally { motion("UP",month.x,month.y-150) }
        settle();assertTrue(tabIsSelected("calendar-mode-week"))
        click(By.res("calendar-mode-month"));fresh(By.res("calendar-month"))
    }
    @Test fun phoneGroupDepthAndNestedDetailReturnPreserveTheOrigin() {
        click(By.desc("分组"))
        val selector=By.res("group-card-分类:$first")
        val origin=fresh(selector).visibleBounds
        click(selector);fresh(By.res("group-detail-surface"))
        inst.runOnMainSync { val frame=CardMotionDebugProbe.layers["master"]!!;assertEquals(.96f,frame.scale,.001f);assertEquals(android.os.Build.VERSION.SDK_INT>=31 && !c.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice,frame.blurred) }
        click(By.text("Beta9 分组交互测试"));fresh(By.text("待办详情"))
        click(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置")));fresh(By.res("group-detail-surface"))
        click(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置")));assertEquals(origin,fresh(selector).visibleBounds)
        inst.runOnMainSync { val frame=CardMotionDebugProbe.layers["master"]!!;assertEquals(1f,frame.scale,.001f);assertFalse(frame.blurred) }
    }
    @Test fun tabletGroupsSwitchOnlyTheRightPaneAndSeparateSameNamedTags() {
        device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160");launch()
        click(By.desc("分组"))
        val selector=By.res("group-card-分类:$first")
        val origin=fresh(selector).visibleBounds
        click(selector);fresh(By.res("group-detail-surface"))
        assertEquals(origin,fresh(selector).visibleBounds)
        assertTrue(fresh(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"))).visibleCenter.x>device.displayWidth/2)
        inst.runOnMainSync { val frame=CardMotionDebugProbe.layers["master"]!!;assertEquals(1f,frame.scale,.001f);assertEquals(1f,frame.alpha,.001f);assertFalse(frame.blurred) }
        click(By.res("group-card-分类:$second"));fresh(By.text("Beta9 第二组"))
        assertEquals(origin,fresh(selector).visibleBounds)
        click(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置")));click(By.res("group-filter-标签"))
        click(By.res("group-card-标签:$first"));fresh(By.text("Beta9 分组交互测试"))
        click(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置")));fresh(By.res("group-card-标签:$first"))
    }
}
