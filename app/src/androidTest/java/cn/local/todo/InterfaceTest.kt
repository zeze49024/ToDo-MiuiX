package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.*
import androidx.test.platform.app.InstrumentationRegistry
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import java.time.LocalDate
import java.io.File

@RunWith(AndroidJUnit4::class) class InterfaceTest {
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val ids=mutableListOf<String>()
    private lateinit var oldSettings: cn.local.todo.data.AppSettings
    @Before fun seed()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.pressMenu()
        val repo=c.app.repository;repo.initialize()
        oldSettings=c.app.settings.get()
        c.app.settings.set(oldSettings.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,calendarMonth=false,categories=(oldSettings.categories+listOf("学","灵感与长期计划")).distinct(),permissionGuidesSeen=oldSettings.permissionGuidesSeen+setOf("NOTIFICATION","ALARM")))
        val document=File(c.cacheDir,"qa-layout-note.txt").apply { writeText("本文件仅用于原生界面验证。") }
        val hash=cn.local.todo.data.sha256(document)
        val target=File(cn.local.todo.data.AttachmentStore(c).root,hash)
        document.copyTo(target,overwrite=true)
        val attachment=Attachment(name="季度计划说明.txt",mime="text/plain",size=target.length(),sha256=hash,path=hash)
        for(i in 0..15) {
            var task=TaskContent(if(i==0) "检查季度计划" else "示例待办 ${i+1}",date=LocalDate.now().plusDays((i%4-1).toLong()).toString(),time="16:30",priority=(i%3)+1,category=if(i%2==0) "工作" else "生活",note="中文搜索与详情验证")
            if(i==0) task=task.copy(priority=3,note="梳理季度目标，并将需要协作的事项整理成清单。\n下一步：确认时间安排与负责人。",tags=listOf("计划","重要"),checklist=listOf(CheckItem(text="整理当前进度",done=true),CheckItem(text="确认下一阶段目标"),CheckItem(text="同步团队计划")),attachments=listOf(attachment),reminders=listOf(ReminderPoint(beforeMinutes=60),ReminderPoint(beforeMinutes=15),ReminderPoint()))
            if(i==2) task=task.copy(title="整理项目资料并确认下周的交付安排",category="灵感与长期计划")
            if(i==3) task=task.copy(kind=TimeKind.NONE,date=null,category="学")
            ids+=repo.create(task)
        }
        document.delete()
        c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));device.waitForIdle()
    }
    @After fun clean()=runBlocking<Unit> { ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(oldSettings) }
    private fun clearUiCache() { if(android.os.Build.VERSION.SDK_INT>=34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache() }
    private fun fresh(selector: BySelector): UiObject2? {
        repeat(50) { clearUiCache();device.findObject(selector)?.let { return it };Thread.sleep(100) }
        return null
    }
    private fun text(value: String): UiObject2 = fresh(By.text(value))?:error("Missing text: $value")
    private fun desc(value: String): UiObject2 = fresh(when(value) { "关闭"->By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"));"关闭设置"->By.desc("返回上一页");else->By.desc(value) })?:error("Missing control: $value")
    private fun tapText(value: String) {
        repeat(4) { try { text(value).click();device.waitForIdle();clearUiCache();return } catch(_: StaleObjectException) { settle() } }
        error("Text kept changing: $value")
    }
    private fun tapDesc(value: String) {
        repeat(4) { try { desc(value).click();device.waitForIdle();clearUiCache();return } catch(_: StaleObjectException) { settle() } }
        error("Control kept changing: $value")
    }
    private fun screenshot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-$name.png")) }
    private fun settle() { Thread.sleep(1200);device.waitForIdle();clearUiCache() }
    private fun scrollText(value: String,x: Int=device.displayWidth/2) {
        repeat(10) {
            clearUiCache()
            val item=device.findObject(By.text(value))
            // In a tablet's left pane, a partially visible label at the bottom
            // can be under the gesture area. Bring it above the floating bar.
            if(item!=null && (x==device.displayWidth/2 || item.visibleCenter.y in (device.displayHeight/4)..(device.displayHeight*3/4))) return
            device.swipe(x,device.displayHeight*4/5,x,device.displayHeight/3,100);settle()
        }
        text(value)
    }
    @Test fun createsTaskThenCompletesAndReopensThroughHistory()=runBlocking<Unit> {
        tapDesc("新增待办");device.waitForIdle()
        text("新建待办");settle()
        val field=desc("标题").parent
        field.text="界面新增验证";device.waitForIdle();tapDesc("保存")
        screenshot("card-regression-after-save")
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-card-regression-after-save.xml"))
        withTimeout(10000) { while(c.app.repository.dao.open().none { it.task().title=="界面新增验证" }) delay(100) }
        val created=c.app.repository.dao.open().first { it.task().title=="界面新增验证" }.id;ids+=created
        device.waitForIdle();tapDesc("搜索待办");device.wait(Until.findObject(By.clazz("android.widget.EditText")),5000)!!.text="界面新增验证";settle()
        println("UI stage: complete");swipeTask(created);device.waitForIdle();screenshot("complete-swipe")
        withTimeout(5000) { while(c.app.repository.dao.occurrence(created)!!.state!="COMPLETED") delay(100) }
        println("UI stage: history");tapDesc("关闭搜索");settle();tapDesc("更多");tapText("完成历史");text("界面新增验证");settle()
        println("UI stage: reopen");swipeTask(created);device.waitForIdle();screenshot("reopen-swipe")
        withTimeout(5000) { while(c.app.repository.dao.occurrence(created)!!.state!="OPEN") delay(100) }
    }
    private fun swipeTask(id: String) {
        val bounds=(fresh(By.res("task-card-$id"))?:error("Missing card: $id")).visibleBounds
        device.swipe(bounds.left+bounds.width()/12,bounds.centerY(),bounds.right-bounds.width()/12,bounds.centerY(),35)
    }
    @Test fun screenshotsHomeEditorAndCalendarWithRealData() {
        text("检查季度计划");settle();screenshot("home")
        tapText("检查季度计划");text("待办详情");settle();screenshot("details")
        scrollText("同步团队计划");settle();screenshot("details-content")
        scrollText("删除待办");settle();screenshot("details-actions")
        tapDesc("关闭");settle();device.swipe(540,1600,540,650,40);settle();screenshot("home-scroll")
        tapDesc("新增待办");desc("标题");Thread.sleep(600);device.waitForIdle();screenshot("editor")
        tapDesc("关闭");tapDesc("更多");settle();screenshot("more-menu")
        tapText("管理分类与标签");text("分类与标签");text("新建分组");settle();screenshot("settings-groups-direct")
        tapDesc("关闭设置");tapDesc("关闭设置");tapDesc("日历");fresh(By.res("calendar-week"))?:error("Missing week view");settle();screenshot("calendar")
        text("16:00");tapText("4 项待办");text("16:30 · 4 项待办");settle();screenshot("calendar-group");tapText("关闭")
        tapText("月");fresh(By.res("calendar-month"))?:error("Missing month view");settle();screenshot("calendar-month")
        tapDesc("更多");tapText("设置");text("外观");settle();screenshot("settings");tapText("外观");text("跟随系统");settle();screenshot("settings-appearance");tapDesc("关闭设置")
        for((section,name) in listOf("提醒默认值" to "defaults","提醒能力检查" to "capabilities","Xiaomi 后台设置" to "vendor","分类与标签" to "groups","法定工作日日历" to "work-calendar","备份与恢复" to "backup","关于" to "about")) {
            scrollText(section);tapText(section);settle();screenshot("settings-$name")
            if(section=="提醒能力检查") { scrollText("创建强提醒测试");settle();screenshot("settings-capabilities-test") }
            if(section=="提醒默认值") { scrollText("选择闹钟铃声");settle();screenshot("settings-defaults-sound") }
            tapDesc("关闭设置")
        }
        settle();screenshot("settings-lower");tapDesc("关闭设置")
        tapDesc("分组");text("工作");settle();screenshot("groups");tapText("工作");text("检查季度计划");settle();screenshot("group-tasks")
    }
    @Test fun darkThemeLargeTextAndKeyboardKeepSaveVisible()=runBlocking<Unit> {
        val old=c.app.settings.get();val original=android.provider.Settings.System.getFloat(c.contentResolver,"font_scale",1f)
        val oldKeyboard=android.provider.Settings.Secure.getInt(c.contentResolver,"show_ime_with_hard_keyboard",0)
        try {
            c.app.settings.set(old.copy(theme="DARK"));device.executeShellCommand("settings put system font_scale 1.5");device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1");settle()
            text("检查季度计划");settle()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val activity=androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first { it is MainActivity }
                val flags=activity.window.decorView.windowInsetsController!!.systemBarsAppearance
                org.junit.Assert.assertEquals(0,flags and android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
            }
            screenshot("dark-large")
            tapText("检查季度计划");text("待办详情");settle();screenshot("dark-details-large")
            scrollText("同步团队计划");settle();screenshot("dark-details-content-large");tapDesc("关闭")
            tapDesc("更多");settle();screenshot("dark-more-menu-large");tapText("设置");text("外观");settle();screenshot("dark-settings-large")
            tapText("提醒默认值");settle();screenshot("dark-settings-defaults-large");tapDesc("关闭设置");tapDesc("关闭设置")
            tapDesc("新增待办");settle();desc("保存")
            device.wait(Until.findObject(By.clazz("android.widget.EditText")),5000)!!.click();settle()
            val ime=android.provider.Settings.Secure.getString(c.contentResolver,"default_input_method").substringBefore('/')
            org.junit.Assert.assertTrue(device.wait(Until.hasObject(By.pkg(ime)),5000));desc("保存");screenshot("keyboard-large")
            device.pressBack();settle();tapText(LocalDate.now().toString());settle();screenshot("dark-date-picker");device.pressBack()
        } finally { c.app.settings.set(old);device.executeShellCommand("settings put system font_scale $original");device.executeShellCommand("settings put secure show_ime_with_hard_keyboard $oldKeyboard");device.pressBack() }
    }
    @Test fun tabletKeepsMasterContextAndNarrowWindowReturnsToSinglePane()=runBlocking<Unit> {
        try {
            device.executeShellCommand("wm size 2560x1600");device.executeShellCommand("wm density 320");settle()
            c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));settle()
            tapText("检查季度计划");text("待办详情");text("示例待办 5");settle();screenshot("tablet-details")
            tapDesc("编辑");text("编辑待办");text("示例待办 5");settle();screenshot("tablet-editor");tapDesc("关闭")
            tapDesc("日历");fresh(By.res("calendar-week"))?:error("Missing week view");settle();screenshot("tablet-calendar-week")
            tapText("月");fresh(By.res("calendar-agenda"))?:error("Missing daily agenda");settle();screenshot("tablet-calendar-month")
            tapDesc("分组");tapText("工作");text("检查季度计划");settle();screenshot("tablet-group")
            tapDesc("更多");tapText("设置");settle();screenshot("tablet-settings-overview")
            println("Tablet dimensions: ${device.displayWidth} x ${device.displayHeight}")
            scrollText("备份与恢复",device.displayWidth/4)
            println("Backup label bounds: ${text("备份与恢复").visibleBounds}")
            screenshot("tablet-settings-before-selection")
            val backupPoint=text("备份与恢复").visibleCenter;device.click(backupPoint.x,backupPoint.y);settle()
            screenshot("tablet-settings-picked");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-tablet-settings-picked.xml"))
            text("导出完整备份");settle();screenshot("tablet-settings")
            tapDesc("关闭设置");settle();tapDesc("待办");settle();tapText("检查季度计划");text("待办详情")
            device.executeShellCommand("wm size 1200x1800");device.executeShellCommand("wm density 320");settle()
            text("待办详情");org.junit.Assert.assertFalse(device.hasObject(By.text("示例待办 5")));screenshot("split-window-details")
            tapDesc("关闭");text("检查季度计划")
        } finally { device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");settle() }
        Unit
    }
    @Test fun strongReminderQueueAndCompactActionsRemainReachable()=runBlocking<Unit> {
        val previous=cn.local.todo.reminder.BootMirror.ringing(c)
        try {
            val alarmIds=ids.take(2).toSet()
            cn.local.todo.reminder.BootMirror.ringing(c,alarmIds)
            c.startActivity(Intent(c,cn.local.todo.reminder.AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            text("待办提醒");text("完成");text("停止响铃");desc("下一项");settle();screenshot("alarm-queue")
            device.executeShellCommand("wm size 1760x824");device.executeShellCommand("wm density 320");settle()
            text("完成");text("稍后 ${c.app.settings.get().snooze} 分钟");text("停止响铃");desc("下一项");screenshot("alarm-compact")
        } finally {
            cn.local.todo.reminder.BootMirror.ringing(c,previous)
            device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");settle()
        }
    }
}
