package cn.local.todo

import android.app.Application
import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class AttachmentCenterUiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>();private val repo=c.app.repository
    private val inst=InstrumentationRegistry.getInstrumentation();private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null;private lateinit var vm: TodoViewModel
    private lateinit var attachment: Attachment;private lateinit var taskId: String
    private var idle=0L
    @Before fun setup()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        val source=File(c.cacheDir,"来源样例.txt").apply {writeText("真实附件-"+newId())}
        attachment=AttachmentStore(c).import(android.net.Uri.fromFile(source)).copy(name="来源样例.txt");source.delete()
        taskId=repo.create(TaskContent("附件中心界面测试",kind=TimeKind.NONE,category="工作",reminders=emptyList(),attachments=listOf(attachment)))
        vm=TodoViewModel(c.applicationContext as Application,SavedStateHandle())
        scenario=ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun cleanup()=runBlocking<Unit> {
        scenario?.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");Configurator.getInstance().waitForIdleTimeout=idle
        AttachmentCenter(repo).erase(repo.dao.attachmentBin().filter {it.sha256==attachment.sha256}.map {it.id}.toSet())
        repo.state(taskId,TaskState.DELETED);repo.eraseTrash(setOf(taskId))
    }
    private fun find(selector: BySelector): UiObject2 {
        repeat(70) {if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();device.findObject(selector)?.let {return it};Thread.sleep(100)}
        device.takeScreenshot(File(c.getExternalFilesDir(null),"attachment-ui-failure.png"))
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"attachment-ui-failure.xml"))
        throw AssertionError("Missing $selector")
    }
    private fun show(width: Int=390,scale: Float=1f) {
        device.executeShellCommand("wm size ${width}x1100");device.executeShellCommand("wm density 160");Thread.sleep(300)
        scenario!!.onActivity {a->a.setContent {TodoTheme(if(scale>1f) "DARK" else "LIGHT") {CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {SettingsSheet(vm,section="附件中心",onClose={})}}}}
        find(By.res("attachment-center"));Thread.sleep(500)
        for(i in 0 until 100) {if(!vm.busy.value) break;Thread.sleep(100)}
    }
    private fun scrollTo(text: String) {
        repeat(12) { if(device.findObject(By.text(text))!=null) return;device.swipe(200,940,200,300,18);Thread.sleep(150) }
        find(By.text(text))
    }
    private fun awaitDialogClosed() {
        repeat(100) {if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();if(!device.hasObject(By.res("attachment-dialog"))) return;Thread.sleep(100)}
        throw AssertionError("Attachment action did not finish")
    }
    @Test fun phoneShowsSourceDetailsAndEmitsTaskNavigation() {
        show();find(By.res("attachment-search")).click();device.findObject(By.clazz("android.widget.EditText")).text="来源样例";Thread.sleep(700);device.pressBack();Thread.sleep(500)
        find(By.res("attachment-file-${attachment.sha256}")).click();find(By.res("attachment-detail"));find(By.text("本机添加"))
        scrollTo("附件中心界面测试");find(By.text("附件中心界面测试")).click();Thread.sleep(200)
        assertEquals("ATTACHMENT_TASK",vm.widgetRequest.value?.kind);assertEquals(taskId,vm.widgetRequest.value?.taskId)
        device.takeScreenshot(File(c.getExternalFilesDir(null),"attachment-phone-detail.png"))
    }
    @Test fun phoneDeleteConfirmationAndRestoreFlow()=runBlocking<Unit> {
        show();find(By.res("attachment-file-${attachment.sha256}")).click();scrollTo("删除附件关联");find(By.text("删除附件关联")).click()
        find(By.res("attachment-dialog"));assertEquals(1,repo.dao.occurrence(taskId)!!.task().attachments.size)
        find(By.res("attachment-detach-confirm")).click()
        awaitDialogClosed()
        repeat(50) {if(repo.dao.attachmentBin().any {it.sha256==attachment.sha256}) return@repeat;Thread.sleep(100)}
        assertTrue(repo.dao.occurrence(taskId)!!.task().attachments.isEmpty())
        device.pressBack();val filter=find(By.res("attachment-filter-全部附件")).visibleBounds
        device.swipe(350,filter.centerY(),50,filter.centerY(),20)
        find(By.res("attachment-filter-附件回收站")).click();find(By.res("attachment-file-${attachment.sha256}")).click()
        scrollTo("恢复附件关联");find(By.text("恢复附件关联")).click();find(By.res("attachment-restore-confirm")).click()
        awaitDialogClosed()
        repeat(50) {if(repo.dao.occurrence(taskId)!!.task().attachments.isNotEmpty()) return@repeat;Thread.sleep(100)}
        assertEquals(listOf(attachment),repo.dao.occurrence(taskId)!!.task().attachments)
    }
    @Test fun tabletLargeTextAndLongPressSelectionRemainUsable() {
        show(1200,2f);val row=find(By.res("attachment-file-${attachment.sha256}").enabled(true));val bounds=row.visibleBounds
        device.swipe(bounds.centerX(),bounds.centerY(),bounds.centerX(),bounds.centerY(),240)
        find(By.text("全选"));find(By.text("删除"));find(By.text("取消"))
        assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"attachment-tablet-large-selection.png")))
        find(By.text("取消")).click();assertNotNull(device.findObject(By.res("attachment-center")))
    }
    @Test fun imagePreviewOpensInsideApplication()=runBlocking<Unit> {
        val source=File(c.cacheDir,"preview-${newId()}.png")
        val bitmap=android.graphics.Bitmap.createBitmap(120,80,android.graphics.Bitmap.Config.ARGB_8888).apply {eraseColor(android.graphics.Color.rgb(70,140,230))}
        source.outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        attachment=AttachmentStore(c).import(android.net.Uri.fromFile(source)).copy(name="预览样例.png",mime="image/png");source.delete()
        repo.edit(taskId,repo.dao.occurrence(taskId)!!.task().copy(attachments=listOf(attachment)),false)
        show();find(By.res("attachment-file-${attachment.sha256}")).click();scrollTo("预览／打开");find(By.text("预览／打开")).click()
        find(By.text("关闭预览"));assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"attachment-image-preview.png")))
        find(By.text("关闭预览")).click();find(By.res("attachment-detail"))
    }
}
