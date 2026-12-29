package cn.local.todo

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.InputDevice
import androidx.test.core.app.ActivityScenario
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

@RunWith(AndroidJUnit4::class)
class CardSwipeReleaseTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(inst)
    private lateinit var before: AppSettings
    private lateinit var id: String
    private var scenario: ActivityScenario<MainActivity>?=null
    private var down=0L
    private var x=0f;private var y=0f;private var startX=0f
    private var previousIdle=0L
    private val animationSettings=mutableMapOf<String,String>()
    @Before fun setup()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        previousIdle=Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout=0
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale")) {
            animationSettings[key]=device.executeShellCommand("settings get global $key").trim()
            device.executeShellCommand("settings put global $key 1")
        }
        val repo=c.app.repository;repo.initialize();before=c.app.settings.get()
        c.app.settings.set(before.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT"))
        id=repo.create(TaskContent("抬手才完成测试",kind=TimeKind.NONE,reminders=emptyList()))
        launch()
    }
    @After fun cleanup()=runBlocking<Unit> {
        if(down!=0L) send(MotionEvent.ACTION_CANCEL)
        scenario?.close()
        if(::id.isInitialized) c.app.repository.state(id,TaskState.DELETED)
        if(::before.isInitialized) c.app.settings.set(before)
        for((key,value) in animationSettings) {
            device.executeShellCommand(if(value=="null") "settings delete global $key" else "settings put global $key $value")
        }
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=previousIdle
    }
    private fun find(selector: BySelector): UiObject2 {
        repeat(250) {
            if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
            device.findObject(selector)?.let { return it };Thread.sleep(100)
        }
        device.takeScreenshot(File(c.getExternalFilesDir(null),"beta12-swipe-missing-api${Build.VERSION.SDK_INT}.png"))
        error("Missing $selector")
    }
    private fun card()=find(By.res("task-card-$id"))
    private fun launch() {
        scenario?.close()
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        card();Thread.sleep(400)
    }
    private fun send(action: Int) {
        val event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0)
        event.source=InputDevice.SOURCE_TOUCHSCREEN
        try { assertTrue(inst.uiAutomation.injectInputEvent(event,true)) } finally { event.recycle() }
        if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) down=0
    }
    private fun begin(): Float {
        val r=card().visibleBounds
        startX=r.left+r.width()*.08f;x=startX;y=r.centerY().toFloat()
        down=SystemClock.uptimeMillis();send(MotionEvent.ACTION_DOWN)
        return r.width().toFloat()
    }
    private fun move(distance: Float) {
        val to=startX+distance
        repeat(12) { x+=(to-x)/(12-it);send(MotionEvent.ACTION_MOVE);Thread.sleep(12) }
    }
    private suspend fun expectState(state: String) {
        withTimeout(8000) { while(c.app.repository.dao.occurrence(id)?.state!=state) delay(50) }
    }
    private suspend fun openDuringHold() {
        delay(400)
        assertEquals("OPEN",c.app.repository.dao.occurrence(id)!!.state)
        assertFalse(c.app.repository.dao.logs().any { it.occurrenceId==id && it.action=="COMPLETED" })
    }
    @Test fun thresholdHoldDoesNotCompleteThenReleaseCompletesOnceAndUndoWorks()=runBlocking<Unit> {
        val width=begin();move(width*.5f)
        openDuringHold();find(By.text("松手完成"))
        device.takeScreenshot(File(c.getExternalFilesDir(null),"beta12-swipe-ready-api${Build.VERSION.SDK_INT}.png"))
        send(MotionEvent.ACTION_UP);expectState("COMPLETED")
        assertEquals(1,c.app.repository.dao.logs().count { it.occurrenceId==id && it.action=="COMPLETED" })
        val p=find(By.text("撤销")).visibleCenter;device.click(p.x,p.y);expectState("OPEN");card()
    }
    @Test fun crossingThresholdAndReturningInsideCancelsAtRelease()=runBlocking<Unit> {
        val origin=card().visibleBounds
        val width=begin();move(width*.55f);openDuringHold();find(By.text("松手完成"))
        move(width*.18f);openDuringHold();find(By.text("右滑完成"))
        send(MotionEvent.ACTION_UP);delay(500);expectState("OPEN")
        assertEquals(origin,card().visibleBounds)
    }
    @Test fun shortFastSwipeAndCancellationNeverComplete()=runBlocking<Unit> {
        var width=begin();x=startX+width*.23f;send(MotionEvent.ACTION_MOVE);send(MotionEvent.ACTION_UP)
        delay(500);expectState("OPEN")
        width=begin();move(width*.6f);openDuringHold();send(MotionEvent.ACTION_CANCEL)
        delay(500);expectState("OPEN")
        assertFalse(c.app.repository.dao.logs().any { it.occurrenceId==id && it.action=="COMPLETED" })
    }
    @Test fun tabletUsesActualCardWidthAndStillWaitsForRelease()=runBlocking<Unit> {
        device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160");launch()
        val width=begin();move(width*.27f);openDuringHold();send(MotionEvent.ACTION_UP)
        delay(400);expectState("OPEN")
        begin();move(width*.5f);openDuringHold();find(By.text("松手完成"))
        send(MotionEvent.ACTION_UP);expectState("COMPLETED")
    }
}
