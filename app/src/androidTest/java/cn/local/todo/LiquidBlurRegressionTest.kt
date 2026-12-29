package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.test.core.app.*
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.GlassMaterial
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

@SdkSuppress(minSdkVersion=33)
class LiquidBlurRegressionTest {
    @Test fun movingLensBlursFineBackgroundBeforeDuringAndAfterPressWithoutBarGrowth()=verifyLens(false)
    @Test fun calendarStyleLensAlsoBlursSourceAndEnlargesWithoutChangingLayout()=verifyLens(true)
    private fun verifyLens(switcher: Boolean) {
        val inst=InstrumentationRegistry.getInstrumentation()
        val device=UiDevice.getInstance(inst)
        val context=ApplicationProvider.getApplicationContext<Context>()
        val idle=Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("wm size 390x1000");device.executeShellCommand("wm density 160");Thread.sleep(700)
        var down=false
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {a -> a.setContent {TodoTheme("LIGHT",GlassMaterial.LIQUID) {
                    val source=rememberGlassState()
                    Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {
                        GlassSource(source,Modifier.fillMaxSize()) {Canvas(Modifier.fillMaxSize()) {
                            val stripe=2.dp.toPx()
                            repeat((size.width/stripe).toInt()+1) {i -> drawRect(if(i%2==0) Color.Black else Color.White,Offset(i*stripe,0f),Size(stripe,size.height))}
                        }}
                        // No foreground glyphs in the measurement patch. The real material
                        // and interaction layers are otherwise identical to the main bar.
                        var selected by remember {mutableIntStateOf(1)}
                        if(switcher) GlassCapsuleTabs(source,selected,{selected=it},List(3) {CapsuleTab("")},Modifier.padding(start=20.dp,top=240.dp).width(320.dp).semantics {testTag="liquid-bottom-tabs"})
                        else GlassCapsuleTabs(source,selected,{selected=it},List(3) {CapsuleTab("")},Modifier.padding(start=20.dp,top=240.dp).width(320.dp))
                    }
                }}}
                val nav=device.wait(Until.findObject(By.res("liquid-bottom-tabs")),15000)?:throw AssertionError("No bar")
                val bounds=nav.visibleBounds
                assertTrue("Normal bar must stay compact: $bounds",bounds.height() in 54..58)
                fun check(phase: String,x: Int=bounds.centerX()) {
                    Thread.sleep(500)
                    val bitmap=checkNotNull(inst.uiAutomation.takeScreenshot())
                    try {
                        val values=(-14..14).map {android.graphics.Color.red(bitmap.getPixel(x+it,bounds.centerY()))}
                        val contrast=values.max()-values.min()
                        println("$phase fine-stripe contrast=$contrast; bounds=${nav.visibleBounds}")
                        assertTrue("Lens exposes a sharp source at $phase: $contrast",contrast<45)
                        assertEquals("Interaction must not inflate layout height",bounds.height(),nav.visibleBounds.height())
                    } finally {bitmap.recycle()}
                    device.takeScreenshot(File(context.getExternalFilesDir(null),"v200-blur-$phase.png"))
                }
                check("rest")
                device.executeShellCommand("input motionevent DOWN ${bounds.centerX()} ${bounds.centerY()}");down=true
                check("pressed")
                val target=bounds.left+bounds.width()*5/6
                device.executeShellCommand("input motionevent MOVE $target ${bounds.centerY()}")
                check("dragged",target)
                device.executeShellCommand("input motionevent UP $target ${bounds.centerY()}");down=false
                check("released",target)
            }
        } finally {
            if(down) device.executeShellCommand("input motionevent UP 0 0")
            device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
            Configurator.getInstance().waitForIdleTimeout=idle
        }
    }
}
