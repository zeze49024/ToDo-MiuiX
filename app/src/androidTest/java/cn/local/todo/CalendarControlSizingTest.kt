package cn.local.todo

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File
import kotlin.math.abs

class CalendarControlSizingTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null
    private var oldIdle=0L
    private var activeInk=0
    private var inactiveInk=0
    @Before fun setup() {
        oldIdle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");scenario=ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun cleanup() { scenario?.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");Configurator.getInstance().waitForIdleTimeout=oldIdle }
    private fun find(tag: String): UiObject2 {
        repeat(80) { if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();device.findObject(By.res(tag))?.let { return it };Thread.sleep(100) }
        throw AssertionError("Missing $tag")
    }
    // Inspect rendered glyphs, not only the text node's full-width layout bounds.
    private fun assertCenteredLabels(month: Boolean, measurements: MutableList<String>) {
        Thread.sleep(650)
        val bitmap=checkNotNull(inst.uiAutomation.takeScreenshot())
        try {
            for((index,tag) in listOf("calendar-mode-month","calendar-mode-week").withIndex()) {
                val slot=find(tag).visibleBounds
                val ink=if((index==0)==month) activeInk else inactiveInk
                var left=slot.right;var top=slot.bottom;var right=slot.left;var bottom=slot.top
                for(y in slot.top+5 until slot.bottom-5) for(x in slot.left+8 until slot.right-8) {
                    val pixel=bitmap.getPixel(x,y)
                    if(abs(Color.red(pixel)-Color.red(ink))<=12 && abs(Color.green(pixel)-Color.green(ink))<=12 && abs(Color.blue(pixel)-Color.blue(ink))<=12) {
                        left=minOf(left,x);top=minOf(top,y);right=maxOf(right,x+1);bottom=maxOf(bottom,y+1)
                    }
                }
                assertTrue("No rendered label found: $tag",right>left && bottom>top)
                val glyph=Rect(left,top,right,bottom)
                measurements+="$tag selected=${(index==0)==month}: slot=$slot glyph=$glyph"
                assertTrue("Label not horizontally centered: ${measurements.last()}",abs(glyph.exactCenterX()-slot.exactCenterX())<=2f)
                assertTrue("Label not vertically centered: ${measurements.last()}",abs(glyph.exactCenterY()-slot.exactCenterY())<=3f)
            }
        } finally { bitmap.recycle() }
    }
    @Test fun compactSwitcherStaysAlignedWithTodayOnPhoneTabletAndLargeText() {
        val measurements=mutableListOf<String>()
        for((width,scale) in listOf(390 to 1f,1200 to 1f,390 to 2f)) {
            device.executeShellCommand("wm size ${width}x1000");device.executeShellCommand("wm density 160");Thread.sleep(500)
            var month by mutableStateOf(true)
            var today=0
            scenario!!.onActivity { a -> a.setContent { TodoTheme(if(scale>1) "DARK" else "LIGHT") {
                activeInk=androidx.compose.material3.MaterialTheme.colorScheme.primary.toArgb()
                inactiveInk=LocalExtra.current.glassSecondary.toArgb()
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                    Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.verticalScroll(rememberScrollState()).padding(20.dp)) {
                        Spacer(Modifier.height(80.dp));CalendarControls(month,{month=it},{today++})
                    }
                }
            } } }
            val mode=find("calendar-mode-switch").visibleBounds;val button=find("calendar-today").visibleBounds
            measurements+="$width / $scale: mode=$mode today=$button"
            assertTrue("Control expanded: $measurements",mode.height() <= if(scale==1f) 52 else 72)
            assertTrue("Mismatched height: $measurements",abs(mode.height()-button.height())<=2)
            assertTrue("Control expanded in width: $measurements",mode.width() in 132..140)
            assertCenteredLabels(true,measurements)
            find("calendar-mode-week").click();Thread.sleep(300);assertFalse(month)
            assertCenteredLabels(false,measurements)
            find("calendar-mode-month").click();Thread.sleep(300);assertTrue(month)
            find("calendar-today").click();Thread.sleep(150);assertEquals(1,today)
            Thread.sleep(650)
            assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"release110-calendar-${width}-${scale}.png")))
        }
        File(c.getExternalFilesDir(null),"release110-calendar-measurements.txt").writeText(measurements.joinToString("\n"))
    }
}
