package cn.local.todo

import android.graphics.BitmapFactory
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.ui.*
import cn.local.todo.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/** Production surfaces on high-contrast backdrops: opaque on API 29-32,
 * live glass on newer Android. This fixture never enters the release APK. */
@RunWith(AndroidJUnit4::class)
class GlassRenderingTest {
    @Test fun backdropIsBlurredAndStillVisibleInBothThemes() {
        val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for(mode in listOf("LIGHT","DARK")) {
                var density=1f
                lateinit var screenshot: File
                scenario.onActivity { activity ->
                    density=activity.resources.displayMetrics.density
                    screenshot=File(activity.getExternalFilesDir(null),"qa-glass-fixture-${mode.lowercase()}.png")
                    activity.setContent {
                        TodoTheme(mode) {
                            val haze=rememberGlassState()
                            Box(Modifier.fillMaxSize()) {
                                Canvas(Modifier.fillMaxSize().glassSource(haze)) {
                                    val stripe=64.dp.toPx()
                                    // Leave one stripe transparent like the gaps between task cards.
                                    val colors=if(mode=="LIGHT") listOf(Color.Black,Color.Transparent,Color.Cyan)
                                        else listOf(Color.Transparent,Color.White,Color.Cyan)
                                    for(i in 0..(size.width/stripe).toInt()) drawRect(colors[i%3],Offset(i*stripe,0f),Size(stripe,size.height))
                                }
                                Glass(haze,RoundedCornerShape(24.dp),Modifier.align(Alignment.TopCenter).padding(top=96.dp,start=20.dp,end=20.dp).fillMaxWidth()) {
                                    Box(Modifier.fillMaxWidth().height(56.dp),contentAlignment=Alignment.Center) {
                                        Text("搜索待办",color=LocalExtra.current.glassSecondary,style=AppType.searchText)
                                    }
                                }
                                Glass(haze,RoundedCornerShape(24.dp),Modifier.align(Alignment.TopCenter).padding(top=256.dp,start=20.dp,end=20.dp).fillMaxWidth(),tone=GlassTone.Blue) {
                                    Box(Modifier.fillMaxWidth().height(56.dp),contentAlignment=Alignment.Center) {
                                        Text("新增待办",color=androidx.compose.material3.MaterialTheme.colorScheme.primary)
                                    }
                                }
                                Glass(haze,RoundedCornerShape(36.dp),Modifier.align(Alignment.BottomCenter).padding(bottom=56.dp,start=28.dp,end=28.dp).fillMaxWidth()) {
                                    Row(Modifier.fillMaxWidth().height(68.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                                        listOf("首页","全部","日历","历史").forEach { Text(it,color=LocalExtra.current.glassSecondary,style=AppType.navLabel) }
                                    }
                                }
                            }
                        }
                    }
                }
                assertTrue(device.wait(Until.hasObject(By.text("搜索待办")),5000))
                Thread.sleep(1500);device.waitForIdle()
                assertTrue(device.takeScreenshot(screenshot))
                val bitmap=BitmapFactory.decodeFile(screenshot.absolutePath)
                fun red(x: Float,y: Int)=android.graphics.Color.red(bitmap.getPixel((x*density).roundToInt(),y))
                // White -> cyan has a full red-channel step; cyan -> black does not.
                fun jump(y: Int)=abs(red(128f-2/density,y)-red(128f+2/density,y))
                val sourceJump=jump(bitmap.height/2)
                assertTrue("$mode: fixture has a sharp source edge ($sourceJump)",sourceJump>100)
                for(y in listOf((105*density).roundToInt(),(265*density).roundToInt(),bitmap.height-(116*density).roundToInt())) {
                    val glassJump=jump(y)
                    val variation=abs(red(96f,y)-red(224f,y))
                    println("Glass $mode y=$y: source edge=$sourceJump, blurred edge=$glassJump, backdrop variation=$variation")
                    assertTrue("$mode: source edge must be blurred ($glassJump)",glassJump<45)
                    if(usesSolidGlassBackground()) assertTrue("$mode: solid fallback must hide the backdrop ($variation)",variation<=1)
                    else assertTrue("$mode: backdrop must remain visible ($variation)",variation>10)
                }
                bitmap.recycle()
            }
        }
    }

    @Test fun popupGlassUsesTheLiveBackdropInBothThemes() {
        val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for(mode in listOf("LIGHT","DARK")) {
                var density=1f
                lateinit var screenshot: File
                scenario.onActivity { activity ->
                    density=activity.resources.displayMetrics.density
                    screenshot=File(activity.getExternalFilesDir(null),"qa-glass033-popup-${mode.lowercase()}.png")
                    activity.setContent {
                        TodoTheme(mode) {
                            val haze=rememberGlassState()
                            Box(Modifier.fillMaxSize()) {
                                Canvas(Modifier.fillMaxSize().glassSource(haze)) {
                                    val stripe=64.dp.toPx()
                                    val colors=if(mode=="LIGHT") listOf(Color.Black,Color.Transparent,Color.Cyan)
                                        else listOf(Color.Transparent,Color.White,Color.Cyan)
                                    for(i in 0..(size.width/stripe).toInt()) drawRect(colors[i%3],Offset(i*stripe,0f),Size(stripe,size.height))
                                }
                                Popup(alignment=Alignment.TopCenter,offset=IntOffset(0,(180*density).roundToInt()),properties=PopupProperties(focusable=true)) {
                                    Box(Modifier.width(300.dp).height(112.dp).glassSurface(haze,AppShape.card),contentAlignment=Alignment.Center) {
                                        Text("更多操作",color=LocalExtra.current.glassSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
                assertTrue(device.wait(Until.hasObject(By.text("更多操作")),5000))
                Thread.sleep(1500)
                assertTrue(device.takeScreenshot(screenshot))
                val bitmap=BitmapFactory.decodeFile(screenshot.absolutePath)
                fun red(x:Float,y:Int)=android.graphics.Color.red(bitmap.getPixel((x*density).roundToInt(),y))
                fun jump(y:Int)=abs(red(128f-2/density,y)-red(128f+2/density,y))
                val sourceJump=jump(bitmap.height/2)
                val y=(204*density).roundToInt()
                val glassJump=jump(y)
                val variation=abs(red(96f,y)-red(224f,y))
                println("Popup glass $mode: source=$sourceJump, blurred=$glassJump, variation=$variation")
                assertTrue("Sharp fixture edge",sourceJump>100)
                assertTrue("Popup backdrop blurred ($glassJump)",glassJump<45)
                if(usesSolidGlassBackground()) assertTrue("Popup must be opaque ($variation)",variation<=1)
                else assertTrue("Popup backdrop visible ($variation)",variation>10)
                bitmap.recycle()
            }
        }
    }

    @Test fun lowAndroidUsesFlatOpaqueNeutralBlueAndRedInBothThemes() {
        org.junit.Assume.assumeTrue(usesSolidGlassBackground())
        val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            for(mode in listOf("LIGHT","DARK")) {
                lateinit var screenshot: File
                scenario.onActivity { activity ->
                    screenshot=File(activity.getExternalFilesDir(null),"beta3-solid-${mode.lowercase()}.png")
                    activity.setContent { TodoTheme(mode) {
                        val haze=rememberGlassState()
                        Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }) {
                            Canvas(Modifier.fillMaxSize().glassSource(haze)) {
                                val stripe=32.dp.toPx()
                                for(i in 0..(size.width/stripe).toInt()) drawRect(if(i%2==0) Color.Magenta else Color.Green,Offset(i*stripe,0f),Size(stripe,size.height))
                            }
                            Column(Modifier.padding(top=100.dp,start=24.dp,end=24.dp),verticalArrangement=Arrangement.spacedBy(24.dp)) {
                                GlassTone.entries.forEach { tone ->
                                    Text(tone.name)
                                    Glass(haze,AppShape.card,Modifier.fillMaxWidth().height(80.dp).testTag("solid-${tone.name}"),light=1f,tone=tone) {}
                                }
                            }
                        }
                    } }
                }
                val ready=device.wait(Until.findObject(By.res("solid-Red")),10000)
                assertNotNull(ready);Thread.sleep(500);assertTrue(device.takeScreenshot(screenshot))
                val bitmap=BitmapFactory.decodeFile(screenshot.absolutePath)
                val expected=if(mode=="LIGHT") listOf(0xFFFFFFFF,0xFFB7D7FF,0xFFFFD0D8) else listOf(0xFF182A3C,0xFF2E5174,0xFF76525F)
                GlassTone.entries.forEachIndexed { i,tone ->
                    val bounds=device.findObject(By.res("solid-${tone.name}"))!!.visibleBounds
                    for(x in listOf(.2f,.4f,.6f,.8f)) for(y in listOf(.3f,.5f,.7f)) {
                        assertEquals("$mode $tone must be a flat solid color",expected[i].toInt(),bitmap.getPixel(bounds.left+(bounds.width()*x).toInt(),bounds.top+(bounds.height()*y).toInt()))
                    }
                }
                bitmap.recycle()
            }
        }
    }
}
