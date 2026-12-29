package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.domain.*
import cn.local.todo.sync.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class LanBeta2UiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>?=null
    private var idle=0L
    @Before fun setup() {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        scenario=ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun cleanup() { scenario?.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");Configurator.getInstance().waitForIdleTimeout=idle }
    private fun render(theme: String="LIGHT",content: @Composable ()->Unit) { scenario!!.onActivity { activity -> activity.setContent { TodoTheme(theme) { FullPage("局域网同步",{}) {
        Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }.verticalScroll(rememberScrollState()).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) { Spacer(Modifier.height(pageTopSpace()));content();Spacer(Modifier.height(48.dp)) }
    } } } } }
    private fun find(tag: String)=device.wait(Until.findObject(By.res(tag)),12000)?:throw AssertionError("Missing $tag")
    private fun scrollTo(tag: String): UiObject2 { repeat(12) { device.findObject(By.res(tag))?.let { return it };device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight/3,20);Thread.sleep(150) };return find(tag) }
    private fun shot(name: String) { Thread.sleep(350);assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"$name.png"))) }
    @Test fun bothConfirmationStatusesAreVisibleAndLocalButtonDisables() {
        var ui by mutableStateOf(LanUi(stage=SyncStage.PAIR,peer=SavedPeer("fixture","测试平板"),code="123456",message="请双方确认配对码。"))
        render { SyncPairConfirmation(ui,{ ui=ui.copy(localPairConfirmed=true,message="本机已确认，等待对方确认配对码…") },{}) }
        assertTrue(device.wait(Until.hasObject(By.text("123456")),12000));assertEquals(2,device.findObjects(By.text("等待确认")).size)
        find("sync-pair-accept").click()
        assertTrue(device.wait(Until.hasObject(By.text("本机已确认，等待对方确认配对码…")),5000))
        assertFalse(find("sync-pair-accept").isEnabled);assertTrue(ui.localPairConfirmed);assertFalse(ui.peerPairConfirmed)
        shot("lan-beta2-pair-waiting")
        ui=ui.copy(peerPairConfirmed=true,message="双方已确认配对码，正在继续…")
        assertTrue(device.wait(Until.hasObject(By.text("双方已确认配对码，正在继续…")),5000));val end=System.currentTimeMillis()+5000;while(device.findObjects(By.text("已确认")).size!=2 && System.currentTimeMillis()<end) Thread.sleep(80);assertEquals(2,device.findObjects(By.text("已确认")).size)
    }
    @Test fun deletingDeviceRequiresConfirmationAndCancelKeepsDevice() {
        var ui by mutableStateOf(LanUi(peers=listOf(SavedPeer("fixture","小米平板"))))
        var calls=0
        render { PairedDevices(ui,{}, { calls++;ui=ui.copy(peers=emptyList()) }) }
        find("sync-forget-fixture").click();(device.wait(Until.findObject(By.text("移除设备")),12000)?:throw AssertionError("Missing remove confirmation"));assertEquals(0,calls)
        shot("lan-beta2-remove-confirm-light")
        (device.wait(Until.findObject(By.text("取消")),12000)?:throw AssertionError("Missing cancel")).click();find("sync-forget-fixture");assertEquals(0,calls)
        render("DARK") { PairedDevices(ui,{}, { calls++;ui=ui.copy(peers=emptyList()) }) }
        shot("lan-beta2-remove-dark")
        find("sync-forget-fixture").click();(device.wait(Until.findObject(By.text("移除设备")),12000)?:throw AssertionError("Missing remove confirmation")).click()
        assertTrue(device.wait(Until.gone(By.res("sync-forget-fixture")),5000));assertEquals(1,calls)
    }
    @Test fun selectionSeparatesKindsAndAllNeverSelectsDeletes() {
        val group=SyncRecord(SyncKind.GROUP,"g",group=GroupValue(false,"生活"))
        val tag=SyncRecord(SyncKind.GROUP,"tag",group=GroupValue(true,"采购"))
        val task=SyncRecord(SyncKind.TASK,"d|undated",task=TaskValue(TaskContent("买牛奶",kind=TimeKind.NONE,reminders=emptyList()),category="g",tags=listOf("tag"),definitionId="d",occurrenceKey="undated"))
        val tomb=SyncRecord(SyncKind.TASK,"old|undated",deleted=true,label="已删除的示例")
        val ui=LanUi(stage=SyncStage.SELECT,available=listOf(group,tag,task,tomb));var selected:Set<String>?=null
        render { SyncSelection(ui,{ selected=it }) }
        find("sync-select-all").click();shot("lan-beta2-selection-phone")
        scrollTo("sync-selection-confirm").click()
        assertEquals(setOf(group.key,tag.key,task.key),selected);assertFalse(tomb.key in selected!!)
        // Changing one task does not leave a selected group that secretly re-selects it.
        render { SyncSelection(ui,{ selected=it }) }
        repeat(8) { device.swipe(device.displayWidth/2,device.displayHeight/3,device.displayWidth/2,device.displayHeight*4/5,15) }
        find("sync-clear-all").click()
        scrollTo("sync-option-${group.key}").click()
        scrollTo("sync-selection-confirm").click();assertEquals(setOf(group.key,task.key),selected)
        repeat(8) { device.swipe(device.displayWidth/2,device.displayHeight/3,device.displayWidth/2,device.displayHeight*4/5,15) }
        scrollTo("sync-option-${task.key}").click();scrollTo("sync-selection-confirm").click();assertTrue(selected!!.isEmpty())
        device.executeShellCommand("wm size 1600x1000");device.executeShellCommand("wm density 160")
        render("DARK") { SyncSelection(ui,{ selected=it }) };Thread.sleep(500);shot("lan-beta2-selection-tablet-dark")
    }
}
