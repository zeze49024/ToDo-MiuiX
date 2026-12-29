package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class) class Release102UiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null
    private lateinit var vm: TodoViewModel;private lateinit var before:AppSettings
    private lateinit var id:String;private var idle=0L
    @Before fun setup()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        val repo=c.app.repository;repo.initialize();before=c.app.settings.get()
        c.app.settings.update { it.copy(theme="LIGHT",featureGuideVersion=FEATURE_GUIDE_VERSION,liveUpdates=true) }
        id=repo.create(TaskContent("正式版返回路径验证",kind=TimeKind.NONE,reminders=emptyList()))
        scenario=ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { vm=ViewModelProvider(it)[TodoViewModel::class.java] }
        find(By.desc("新增待办"));Thread.sleep(600)
    }
    @After fun cleanup()=runBlocking<Unit> {
        scenario?.close();c.app.repository.state(id,TaskState.DELETED);c.app.repository.eraseTrash(setOf(id));c.app.settings.set(before)
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun find(selector: BySelector): UiObject2=device.wait(Until.findObject(selector),12000)?:run {
        shot("release102-missing");throw AssertionError("Missing $selector")
    }
    private fun await(test:()->Boolean) { val end=System.currentTimeMillis()+12000;while(!test() && System.currentTimeMillis()<end) Thread.sleep(80);assertTrue(test()) }
    private fun shot(name:String) { Thread.sleep(650);assertTrue(device.takeScreenshot(File(c.getExternalFilesDir(null),"$name.png"))) }
    private fun reminderDefaults() { find(By.desc("更多")).click();find(By.text("设置")).click();find(By.text("提醒默认值")).click();find(By.res("setting-toggle-到期提醒上岛"));Thread.sleep(500) }
    @Test fun addMorphAndCancelAreDistinctFromDetailAndSettingsBack() {
        shot("release102-home-plus")
        find(By.desc("新增待办")).click();find(By.desc("取消编辑"));find(By.res("page-cancel"));assertNull(device.findObject(By.res("page-back")));shot("release102-create-cancel")
        find(By.desc("取消编辑")).click();find(By.desc("新增待办"));Thread.sleep(500)
        find(By.res("task-card-$id")).click();find(By.desc("返回上一页"));find(By.res("page-back"));assertNull(device.findObject(By.res("page-cancel")));shot("release102-detail-back")
        find(By.desc("编辑")).click();find(By.desc("取消编辑"));find(By.res("page-cancel"));find(By.desc("取消编辑")).click();find(By.desc("新增待办"));Thread.sleep(500)
        reminderDefaults();find(By.desc("返回上一页")).click();find(By.text("外观"));find(By.desc("返回上一页")).click();find(By.desc("更多"))
    }
    // Real gestures avoid reusing accessibility objects across animated page updates.
    private fun scrollSettingsDown() {
        device.swipe(device.displayWidth/2,device.displayHeight*4/5,device.displayWidth/2,device.displayHeight*2/5,20)
        Thread.sleep(150)
    }
    private fun assertNoHelpEntries() {
        assertNull(device.findObject(By.text("查看详情")))
        assertNull(device.findObject(By.text("收起详情")))
        assertNull(device.findObject(By.res(java.util.regex.Pattern.compile("setting-details-.*"))))
    }
    @Test fun settingsStayDirectAndTogglePersistsAfterRecreation() {
        reminderDefaults();assertEquals(1,device.findObjects(By.text("到期提醒上岛")).size)
        assertNoHelpEntries();assertTrue(runBlocking { c.app.settings.get().liveUpdates })
        find(By.res("setting-toggle-到期提醒上岛")).click();await { !runBlocking { c.app.settings.get().liveUpdates } }
        scenario!!.recreate();find(By.res("setting-toggle-到期提醒上岛"));assertNoHelpEntries()
        assertFalse(runBlocking { c.app.settings.get().liveUpdates })
        find(By.res("setting-toggle-到期提醒上岛")).click();await { runBlocking { c.app.settings.get().liveUpdates } }
        shot("release102-defaults-direct")
    }
    @Test fun settingsPagesHaveNoHelpEntriesAndAdaptToTabletDark() {
        val pages=listOf("外观","提醒默认值","提醒能力检查","设备后台设置","分类与标签","法定工作日日历","备份与恢复","关于")
        for(page in pages) {
            scenario!!.onActivity { activity->activity.setContent { TodoTheme("LIGHT") { SettingsSheet(vm,section=page,onClose={}) } } }
            find(By.desc("返回上一页"));assertNoHelpEntries();shot("release102-settings-$page")
            repeat(5) { scrollSettingsDown();assertNoHelpEntries() }
            if(page=="提醒能力检查") {
                repeat(8) { if(device.findObject(By.res("test-normal-reminder"))==null) scrollSettingsDown() }
                find(By.res("test-normal-reminder"));assertNull(device.findObject(By.textContains("创建一条 15 秒后的普通提醒测试待办")))
                shot("release102-reminder-tests")
            }
        }
        device.executeShellCommand("wm size 1600x1000");device.executeShellCommand("wm density 160")
        scenario!!.onActivity { activity->activity.setContent { TodoTheme("DARK") { SettingsSheet(vm,section="提醒默认值",onClose={}) } } }
        find(By.res("setting-toggle-到期提醒上岛"));assertNoHelpEntries();shot("release102-defaults-tablet-dark")
    }
}
