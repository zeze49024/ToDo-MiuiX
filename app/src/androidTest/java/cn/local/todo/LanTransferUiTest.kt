package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.sync.*
import cn.local.todo.ui.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class LanTransferUiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>?=null
    private var oldIdle=0L
    @Before fun setup() {
        oldIdle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        scenario=ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun cleanup() { scenario?.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");Configurator.getInstance().waitForIdleTimeout=oldIdle }
    private fun find(tag: String)=device.wait(Until.findObject(By.res(tag)),10000)?:throw AssertionError("Missing $tag")
    private fun visible(text: String) { assertTrue(text,device.wait(Until.hasObject(By.text(text)),8000)) }
    private fun shot(name: String) { Thread.sleep(400);assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"$name.png"))) }
    @Test fun actualDirectionProgressAndBackConfirmation() {
        var ui by mutableStateOf(LanUi(stage=SyncStage.TRANSFER,peer=SavedPeer("fixture","测试平板"),message="正在发送附件…",transfer=TransferStatus(TransferPhase.SEND,true,RecordCounts(3,1,1),bytes=25,totalBytes=100)))
        var finished by mutableStateOf(false)
        scenario!!.onActivity { it.setContent { TodoTheme { if(!finished) LanTransferScreen(ui,{ ui=ui.copy(stage=SyncStage.CANCELLED,message="已取消。尚未开始写入。") },{ finished=true }) } } }
        find("sync-transfer-screen");visible("正在发送");visible("25%")
        assertTrue(find("sync-transfer-header").findObjects(By.clickable(true)).isEmpty())
        shot("lan-beta5-sending")
        ui=ui.copy(transfer=ui.transfer!!.copy(phase=TransferPhase.RECEIVE,bytes=60));visible("正在接收");visible("60%");shot("lan-beta5-receiving")
        device.pressBack();find("sync-cancel-dialog");find("sync-continue").click();assertTrue(device.wait(Until.gone(By.res("sync-cancel-dialog")),6000));visible("正在接收")
        device.pressBack();find("sync-cancel-confirm").click();visible("本次同步已取消");find("sync-finish").click()
        assertTrue(device.wait(Until.gone(By.res("sync-transfer-screen")),6000));assertTrue(finished)
    }
    @Test fun resultRemainsUntilDoneAndLargeTabletIsScrollable() {
        device.executeShellCommand("wm size 1600x1000");device.executeShellCommand("wm density 160")
        val ui=LanUi(stage=SyncStage.DONE,peer=SavedPeer("fixture","测试手机"),message="双方同步完成。",transfer=TransferStatus(TransferPhase.VERIFY),localCommitted=true,peerCommitted=true,
            summary=SyncSummary(AppliedCounts(ChangeCounts(2,1,0),ChangeCounts(1,0,0)),AppliedCounts(ChangeCounts(1,0,1)),1,2,2048,4096))
        var finished by mutableStateOf(false)
        scenario!!.onActivity { it.setContent { TodoTheme("DARK") { if(!finished) LanTransferScreen(ui,{}, {finished=true}) } } }
        visible("同步完成");visible("发送 · 对方应用");visible("接收 · 本机应用");shot("lan-beta5-tablet-result")
        assertTrue(device.hasObject(By.desc("返回设备列表")))
        Thread.sleep(1400);find("sync-transfer-screen");assertFalse(finished)
        scenario!!.onActivity { it.setContent { TodoTheme("DARK") { val d=LocalDensity.current;CompositionLocalProvider(LocalDensity provides Density(d.density,2f)) { if(!finished) LanTransferScreen(ui,{}, {finished=true}) } } } }
        find("sync-transfer-screen");shot("lan-beta5-large-result")
        repeat(8) { if(device.findObject(By.res("sync-finish"))==null) device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight/3,20) }
        find("sync-finish").click();assertTrue(device.wait(Until.gone(By.res("sync-transfer-screen")),6000))
    }
    @Test fun verificationNeverInventsPercentageAndErrorKeepsCommitStatus() {
        var ui by mutableStateOf(LanUi(stage=SyncStage.TRANSFER,peer=SavedPeer("fixture","测试手机"),message="正在保存本机数据。",transfer=TransferStatus(TransferPhase.SAVE)))
        scenario!!.onActivity { it.setContent { TodoTheme { LanTransferScreen(ui,{}, {}) } } }
        visible("正在保存");visible("处理中");assertFalse(device.hasObject(By.res("sync-real-progress")))
        assertTrue(find("sync-transfer-header").findObjects(By.clickable(true)).isEmpty())
        ui=ui.copy(transfer=TransferStatus(TransferPhase.RECEIVE));visible("正在接收内容，数量将在校验后确认。")
        ui=ui.copy(stage=SyncStage.ERROR,message="连接已中断，请核对双方数据。",localCommitted=true,peerCommitted=false)
        visible("同步未完成");visible("本机：已保存 · 对方：未确认保存");shot("lan-beta5-interrupted")
    }
}
