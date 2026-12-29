package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.ui.*
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class Beta4InteractionTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private var haptic="";private var idle=0L
    @Before fun setup() {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        haptic=device.executeShellCommand("settings get system haptic_feedback_enabled").trim()
        device.executeShellCommand("settings put system haptic_feedback_enabled 1")
        HapticProbe.accepted.set(0)
    }
    @After fun restore() {
        device.executeShellCommand(if(haptic=="null") "settings delete system haptic_feedback_enabled" else "settings put system haptic_feedback_enabled $haptic")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun find(s: BySelector): UiObject2= device.wait(Until.findObject(s),8000)?:error("Missing $s")
    private fun motion(action: String,x: Int,y: Int) { device.executeShellCommand("input motionevent $action $x $y") }
    private fun awaitHaptic(expected: Int) {
        val deadline=System.currentTimeMillis()+3000
        while(HapticProbe.accepted.get()<expected && System.currentTimeMillis()<deadline) Thread.sleep(20)
        assertEquals(expected,HapticProbe.accepted.get())
    }
    @Test fun navigationHapticOccursOnlyOnReleaseAndRespectsSystemPreference() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.setContent { TodoTheme("LIGHT") {
                val haze=rememberGlassState();var selected by remember { mutableIntStateOf(0) }
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    FloatingNavigation(haze,selected,{ selected=it },Modifier.fillMaxWidth())
                    GlassButton(Icons.Outlined.Add,"新增待办",{},haptic=true)
                    BatchActions(haze,1,1,true,{}, {},false,{})
                    BatchActions(haze,0,0,false,{}, {},false,{})
                    Text("当前 $selected")
                }
            } } }
            val first=find(By.desc("待办")).visibleCenter;val last=find(By.desc("分组")).visibleCenter
            val before=HapticProbe.accepted.get()
            motion("DOWN",first.x,first.y);motion("MOVE",last.x,last.y)
            assertEquals(before,HapticProbe.accepted.get())
            motion("UP",last.x,last.y);find(By.text("当前 2"))
            assertEquals(before+1,HapticProbe.accepted.get())
            find(By.desc("新增待办")).click();awaitHaptic(before+2)
            find(By.res("batch-pin")).click();awaitHaptic(before+3)
            device.findObjects(By.res("batch-pin")).last().click();assertEquals(before+3,HapticProbe.accepted.get())
            // Releasing outside the capsule cancels without feedback.
            motion("DOWN",last.x,last.y);motion("MOVE",first.x,first.y+300);motion("UP",first.x,first.y+300)
            assertEquals(before+3,HapticProbe.accepted.get())
            device.executeShellCommand("settings put system haptic_feedback_enabled 0")
            find(By.desc("日历")).click();find(By.text("当前 1"))
            find(By.desc("新增待办")).click();assertEquals(before+3,HapticProbe.accepted.get())
        }
    }
    @Test fun largeFontStatisticsKeepAllSevenDateLabelsVisible() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.setContent { TodoTheme("DARK") {
                val d=LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density,2f)) {
                    Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.statusBarsPadding().padding(20.dp)) {
                        Statistic("累计完成",123456,androidx.compose.material3.MaterialTheme.colorScheme.primary,"large")
                        CompletionTrend((0..6).map { LocalDate.of(2030,10,9).plusDays(it.toLong()) to it },androidx.compose.material3.MaterialTheme.colorScheme.primary)
                    }
                }
            } } }
            find(By.res("completion-trend"))
            find(By.text("10月15日 · 6 项"))
            device.takeScreenshot(File(c.getExternalFilesDir(null),"beta4-large-trend.png"))
        }
    }
}
