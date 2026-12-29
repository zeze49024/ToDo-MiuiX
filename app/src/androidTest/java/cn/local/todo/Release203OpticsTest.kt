package cn.local.todo

import android.content.Intent
import android.os.SystemClock
import android.view.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.GlassMaterial
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Release203OpticsTest {
    @Test fun holdingSelectedTabEnlargesTheRefractingLensWithoutGrowingTheBar() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=33)
        val inst=InstrumentationRegistry.getInstrumentation();val c=inst.targetContext;val device=UiDevice.getInstance(inst)
        var selected by mutableIntStateOf(0)
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("wm size 390x1200");device.executeShellCommand("wm density 160")
        val scenario=ActivityScenario.launch<MainActivity>(Intent(c,MainActivity::class.java))
        try {
            Thread.sleep(650)
            scenario.onActivity {it.setContent {TodoTheme("LIGHT",GlassMaterial.LIQUID) {
                val source=rememberGlassState()
                Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {
                    GlassSource(source,Modifier.fillMaxSize()) {Canvas(Modifier.fillMaxSize()) {
                        repeat(30) {i->drawRect(if(i%2==0)Color(0xFFC2D8EF) else Color(0xFFF1F7FF),Offset(i*16.dp.toPx(),0f),Size(16.dp.toPx(),size.height))}
                    }}
                    Row(Modifier.align(Alignment.BottomCenter).padding(horizontal=20.dp,vertical=220.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        FloatingNavigation(source,selected,{selected=it},Modifier.weight(1f).testTag("v203-optics"))
                        CompositionLocalProvider(LocalGlassState provides source) {GlassButton(Icons.Outlined.Add,"独立新建",{},size=56.dp)}
                    }
                }
            }}}
            inst.waitForIdleSync();Thread.sleep(800)
            inst.uiAutomation.clearCache()
            val bar=device.wait(Until.findObject(By.res("v203-optics")),10000)!!.visibleBounds
            val target=device.wait(Until.findObject(By.desc(cn.local.todo.i18n.tr("待办"))),10000)!!.visibleBounds
            val rest=File(c.getExternalFilesDir(null),"v203-lens-rest.png");val pressed=File(c.getExternalFilesDir(null),"v203-lens-pressed.png")
            device.takeScreenshot(rest)
            val now=SystemClock.uptimeMillis()
            fun touch(action: Int) {
                val properties=MotionEvent.PointerProperties().apply {id=0;toolType=MotionEvent.TOOL_TYPE_FINGER}
                val coords=MotionEvent.PointerCoords().apply {x=target.centerX().toFloat();y=target.centerY().toFloat();pressure=1f;size=1f}
                val event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,1,arrayOf(properties),arrayOf(coords),0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
                try {scenario.onActivity {a->val origin=IntArray(2);a.window.decorView.getLocationOnScreen(origin);event.offsetLocation(-origin[0].toFloat(),-origin[1].toFloat());a.dispatchTouchEvent(event)}} finally {event.recycle()}
            }
            touch(MotionEvent.ACTION_CANCEL)
            try {
                // Software GPU shader compilation can delay the first pressed frame.
                touch(MotionEvent.ACTION_DOWN);Thread.sleep(2500);inst.waitForIdleSync();device.takeScreenshot(pressed)
                assertEquals(0,selected);assertEquals(bar.height(),device.findObject(By.res("v203-optics"))!!.visibleBounds.height())
            } finally {touch(MotionEvent.ACTION_UP);touch(MotionEvent.ACTION_CANCEL)}
            Thread.sleep(1200)
            val released=File(c.getExternalFilesDir(null),"v203-lens-released.png");device.takeScreenshot(released)
            touch(MotionEvent.ACTION_DOWN);Thread.sleep(350);touch(MotionEvent.ACTION_CANCEL);Thread.sleep(1200)
            val cancelled=File(c.getExternalFilesDir(null),"v203-lens-cancelled.png");device.takeScreenshot(cancelled)
            val finalImage=android.graphics.BitmapFactory.decodeFile(released.path)
            val cancelImage=android.graphics.BitmapFactory.decodeFile(cancelled.path)
            val a=android.graphics.BitmapFactory.decodeFile(rest.path);val b=android.graphics.BitmapFactory.decodeFile(pressed.path)
            var changed=0;var rim=0
            for(y in bar.top-12 until bar.bottom+12)for(x in bar.left until target.right+16) if(a.getPixel(x,y)!=b.getPixel(x,y)) {changed++;if(y<bar.top || y>=bar.bottom)rim++}
            var afterRelease=0;var afterCancel=0
            for(y in bar.top-12 until bar.bottom+12)for(x in bar.left until target.right+16) {
                if(a.getPixel(x,y)!=finalImage.getPixel(x,y))afterRelease++
                if(a.getPixel(x,y)!=cancelImage.getPixel(x,y))afterCancel++
            }
            println("Returned pixels release=$afterRelease cancel=$afterCancel")
            assertTrue("Release must restore the static non-refracting capsule",afterRelease<maxOf(100,changed/6))
            assertTrue("Cancellation must remove optical effects too",afterCancel<maxOf(100,changed/6))
            finalImage.recycle();cancelImage.recycle()
            a.recycle();b.recycle();println("Held selected lens changed=$changed outer rim=$rim")
            assertTrue("Holding the selected tab must visibly enlarge and refract its edge",changed>150 && rim>10)
            assertEquals("The capture copy must not duplicate accessibility controls",1,device.findObjects(By.desc(cn.local.todo.i18n.tr("待办"))).size)
        } finally {scenario.onActivity {it.finish()};scenario.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")}
    }
}
