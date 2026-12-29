package cn.local.todo

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.GlassMaterial
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Release204CatalogTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val c=inst.targetContext
    private val device=UiDevice.getInstance(inst)
    private lateinit var scenario: ActivityScenario<MainActivity>
    @Before fun setup() {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("wm size 390x1200");device.executeShellCommand("wm density 160")
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java));Thread.sleep(500)
    }
    @After fun cleanup() {
        scenario.onActivity {it.finish()};scenario.close()
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
    }
    private fun mount(material: GlassMaterial=GlassMaterial.LIQUID,body: @Composable ()->Unit) {
        scenario.onActivity {a->a.setContent {TodoTheme("LIGHT",material) {
            Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {body()}
        }}}
        inst.waitForIdleSync();Thread.sleep(700)
    }
    private fun fresh() {if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()}
    private fun find(tag: String): UiObject2 {fresh();return device.wait(Until.findObject(By.res(tag)),10000)?:error("Missing $tag")}
    private fun shot(name: String) {device.takeScreenshot(File(c.getExternalFilesDir(null),"v204-$name.png"))}
    private var downTime=0L
    private fun touch(action: Int,x: Float,y: Float) {
        if(action==MotionEvent.ACTION_DOWN) downTime=SystemClock.uptimeMillis()
        val prop=MotionEvent.PointerProperties().apply {id=0;toolType=MotionEvent.TOOL_TYPE_FINGER}
        val coords=MotionEvent.PointerCoords().apply {this.x=x;this.y=y;pressure=1f;size=1f}
        val event=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),action,1,arrayOf(prop),arrayOf(coords),0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
        try {scenario.onActivity {a->val p=IntArray(2);a.window.decorView.getLocationOnScreen(p);event.offsetLocation(-p[0].toFloat(),-p[1].toFloat());a.dispatchTouchEvent(event)}} finally {event.recycle()}
    }
    @Test fun switchThumbLabelAndAccessibilityCommitOnceAndCancelDoesNotChangeData() {
        for(material in GlassMaterial.entries) {
            var selected by mutableStateOf(false);var calls=0
            mount(material) {Column(Modifier.fillMaxWidth().padding(horizontal=20.dp).padding(top=200.dp)) {
                SettingToggle("Catalog setting",selected) {selected=it;calls++}
            }}
            val row=find("setting-toggle-Catalog setting").visibleBounds
            device.click(row.right-42,row.centerY());Thread.sleep(400)
            assertTrue(selected);assertEquals("A thumb tap must not also fire the parent row",1,calls)
            device.click(row.left+30,row.centerY());Thread.sleep(400)
            assertFalse(selected);assertEquals(2,calls)
            val x=(row.right-46).toFloat();val y=row.centerY().toFloat()
            touch(MotionEvent.ACTION_DOWN,x,y);Thread.sleep(80)
            touch(MotionEvent.ACTION_MOVE,x+10,y);Thread.sleep(80);touch(MotionEvent.ACTION_CANCEL,x+10,y)
            Thread.sleep(600);assertFalse("Cancelled gestures must not toggle settings",selected);assertEquals(2,calls)
            val root=inst.uiAutomation.rootInActiveWindow
            fun node(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if(n.viewIdResourceName=="setting-toggle-Catalog setting" && n.isClickable)return n
                for(i in 0 until n.childCount) n.getChild(i)?.let {node(it)?.let {found->return found}}
                return null
            }
            assertTrue(node(root)!!.performAction(AccessibilityNodeInfo.ACTION_CLICK));Thread.sleep(400)
            assertTrue(selected);assertEquals(3,calls);shot("switch-${material.name}")
        }
    }
    @Test fun disabledControlsStayDisabledAndSliderAcceptsAccessibleProgress() {
        for(material in GlassMaterial.entries) {
            var switchCalls=0;var buttonCalls=0;var progress by mutableFloatStateOf(.25f)
            mount(material) {Column(Modifier.fillMaxWidth().padding(horizontal=30.dp).padding(top=200.dp),verticalArrangement=Arrangement.spacedBy(24.dp)) {
                AppSwitch(false,{switchCalls++},Modifier.testTag("disabled-switch"),enabled=false)
                AppButton({buttonCalls++},Modifier.testTag("disabled-button"),enabled=false) {Text("Disabled")}
                AppSlider(progress,{progress=it},Modifier.testTag("accessible-slider"))
            }}
            find("disabled-switch").click();find("disabled-button").click();Thread.sleep(300)
            assertEquals(0,switchCalls);assertEquals(0,buttonCalls)
            fun slider(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if(n.rangeInfo!=null)return n
                for(i in 0 until n.childCount)n.getChild(i)?.let {slider(it)?.let {found->return found}}
                return null
            }
            val args=Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,.8f)}
            assertTrue(slider(inst.uiAutomation.rootInActiveWindow)!!.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,args))
            Thread.sleep(500);assertEquals(.8f,progress,.01f);shot("disabled-and-slider-${material.name}")
        }
    }
    @Test fun realDialogRetainsTextEntryConfirmationAndOwnsBack() {
        var open by mutableStateOf(false);var backCalls=0;var confirmed=0;var dismissed=0;var text by mutableStateOf("")
        mount {FullPage("Catalog dialog",{backCalls++}) {
            Column(Modifier.padding(top=pageTopSpace(),start=24.dp,end=24.dp)) {
                AppButton({open=true},Modifier.testTag("open-catalog-dialog")) {Text("Open")}
            }
            if(open) AppAlertDialog({open=false;dismissed++},title={Text("Edit")},text={AppTextField(text,{text=it},Modifier.testTag("catalog-dialog-field"))},
                confirmButton={AppTextButton({confirmed++;open=false},Modifier.testTag("catalog-dialog-confirm")) {Text("Save")}})
        }}
        find("open-catalog-dialog").click();find("catalog-dialog-confirm");device.pressBack();Thread.sleep(400)
        assertFalse(open);assertEquals(1,dismissed);assertEquals(0,backCalls)
        find("open-catalog-dialog").click();find("catalog-dialog-field").text="Keep User Capitalization"
        Thread.sleep(300)
        assertTrue(open);find("catalog-dialog-confirm").click();Thread.sleep(300)
        assertEquals("Keep User Capitalization",text);assertEquals(1,confirmed);assertFalse(open);assertEquals(0,backCalls)
    }
}
