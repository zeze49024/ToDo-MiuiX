package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NavigationInteractionTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private lateinit var previous: cn.local.todo.data.AppSettings
    private var fontScale="1.0"
    @Before fun setup()=runBlocking<Unit> {
        previous=c.app.settings.get();fontScale=device.executeShellCommand("settings get system font_scale").trim()
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.pressMenu()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT",calendarMonth=true))
        launch();Thread.sleep(700)
    }
    @After fun restore()=runBlocking<Unit> {
        c.app.settings.set(previous)
        device.executeShellCommand("settings put system font_scale $fontScale")
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
    }
    private fun launch() { c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));device.waitForIdle() }
    private fun nav(label: String): UiObject2 { if(android.os.Build.VERSION.SDK_INT>=33) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache();return device.wait(Until.findObject(By.desc(label)),5000)?:error("Missing tab $label") }
    private fun selected(label: String): Boolean {
        var node: UiObject2?=nav(label)
        // Android exposes a selected Tab as selected but not clickable, so
        // inspect that state before looking for an actionable ancestor.
        while(node!=null) { if(node.isSelected) return true;if(node.isClickable) return false;node=node.parent }
        return false
    }
    private fun expect(label: String) { repeat(30) { if(selected(label)) return;Thread.sleep(100) };fail("Tab not selected: $label") }
    private fun shot(name: String) { Thread.sleep(150);device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-nav-$name.png")) }
    private fun motion(action: String,x: Int,y: Int) { device.executeShellCommand("input motionevent $action $x $y") }

    @Test fun draggingPreviewsUntilReleaseThenSnapsAndTapStillWorks() {
        val first=nav("待办").visibleCenter;val last=nav("分组").visibleCenter
        motion("DOWN",first.x,first.y)
        try {
            motion("MOVE",(first.x+last.x)/2,first.y)
            assertTrue(selected("待办"));assertFalse(selected("日历"));shot("drag-preview")
            motion("MOVE",last.x,last.y);shot("drag-last")
        } finally { motion("UP",last.x,last.y) }
        expect("分组");Thread.sleep(600);shot("released-groups")
        device.swipe(last.x,last.y,first.x,first.y,24);expect("待办")
        nav("日历").click();expect("日历")
        assertTrue(device.wait(Until.hasObject(By.res("calendar-month")),5000));shot("tap-calendar")
    }
    @Test fun leavingTheBarCancelsTheDestinationPreview() {
        val first=nav("待办").visibleCenter;val last=nav("分组").visibleCenter
        val outsideY=first.y-350
        motion("DOWN",first.x,first.y)
        try { motion("MOVE",last.x,last.y);motion("MOVE",last.x,outsideY) }
        finally { motion("UP",last.x,outsideY) }
        Thread.sleep(600);expect("待办");assertFalse(selected("分组"));shot("cancelled")
    }
    @Test fun tabletDarkLargeTextTracksAndEditingDisablesNavigation()=runBlocking<Unit> {
        device.executeShellCommand("wm size 2560x1600");device.executeShellCommand("wm density 320")
        device.executeShellCommand("settings put system font_scale 1.5")
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="DARK",calendarMonth=true));Thread.sleep(700);launch();Thread.sleep(700)
        val first=nav("待办").visibleCenter;val middle=nav("日历").visibleCenter
        device.swipe(first.x,first.y,middle.x,middle.y,24);expect("日历");shot("tablet-dark-large")
        val last=nav("分组").visibleCenter
        device.wait(Until.findObject(By.desc("新增待办")),5000)!!.click()
        assertTrue(device.wait(Until.hasObject(By.text("新建待办")),5000))
        // The editor intentionally hides the retained navigation from accessibility.
        // Attempt the gesture at its previously measured bounds, then verify the
        // destination after closing the editor instead of querying hidden nodes.
        device.swipe(middle.x,middle.y,last.x,last.y,24);Thread.sleep(500)
        assertTrue(device.hasObject(By.text("新建待办")));shot("tablet-edit-disabled")
        device.wait(Until.findObject(By.desc("取消编辑")),5000)!!.click();expect("日历")
    }
}
