package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.AppSettings
import cn.local.todo.domain.*
import cn.local.todo.ui.CardMotionDebugProbe
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class CalendarUiTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val day=LocalDate.now()
    private val ids=mutableListOf<String>()
    private lateinit var previous: AppSettings
    private val scales=mutableMapOf<String,String>()
    private var font="1.0";private var idle=0L
    private var scenario:ActivityScenario<MainActivity>?=null
    @Before fun seed()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        font=device.executeShellCommand("settings get system font_scale").trim()
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale")) {
            scales[key]=device.executeShellCommand("settings get global $key").trim();device.executeShellCommand("settings put global $key 1")
        }
        device.executeShellCommand("settings put system font_scale 1.0")
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        c.app.repository.initialize();previous=c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT",calendarMonth=true))
        val content=listOf(
            TaskContent("阅读并整理灵感",kind=TimeKind.ALL_DAY,date=day.toString(),category="生活",note="每天留一点时间，记录值得保留的想法"),
            TaskContent("产品方案讨论",kind=TimeKind.RANGE,date=day.toString(),time="10:00",startDate=day.toString(),startTime="09:00",category="工作",priority=3,note="确认新版的布局、交互与交付计划",checklist=listOf(CheckItem(text="整理设计稿"),CheckItem(text="确认时间"))),
            TaskContent("同步团队进度",date=day.toString(),time="10:30",category="工作",priority=2),
            TaskContent("确认测试设备",date=day.toString(),time="10:30",category="工作",mode=ReminderMode.ALARM),
            TaskContent("提交版本说明",date=day.toString(),time="13:30",category="工作"),
            TaskContent("睡前回顾",date=day.toString(),time="23:45",category="生活"),
            TaskContent("健身与拉伸",date=day.plusDays(1).toString(),time="14:00",category="生活")
        )
        content.forEach { ids+=c.app.repository.create(it) }
        repeat(4) { index -> ids+=c.app.repository.create(TaskContent("重叠会议 ${index+1}",kind=TimeKind.RANGE,date=day.plusDays(1).toString(),time="11:00",startDate=day.plusDays(1).toString(),startTime="09:%02d".format(index*5),category="工作")) }
        phone();launch()
    }
    @After fun clean()=runBlocking<Unit> {
        scales.forEach { (key,value) -> device.executeShellCommand(if(value=="null") "settings delete global $key" else "settings put global $key $value") }
        device.executeShellCommand(if(font=="null") "settings delete system font_scale" else "settings put system font_scale $font")
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(previous)
        scenario?.close();scenario=null
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun phone() { device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240") }
    private fun tablet() { device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160") }
    private fun clear() {
        if(android.os.Build.VERSION.SDK_INT>=33) inst.uiAutomation.clearCache()
        else inst.uiAutomation.serviceInfo=inst.uiAutomation.serviceInfo
    }
    private fun settle() { Thread.sleep(1100);clear() }
    private fun fresh(selector:BySelector):UiObject2 {
        repeat(70) { clear();device.findObject(selector)?.let { if(!it.visibleBounds.isEmpty) return it };Thread.sleep(100) }
        shot("failure");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-calendar034-failure.xml"))
        error("Missing $selector")
    }
    private fun click(node:UiObject2) { val point=node.visibleCenter;device.click(point.x,point.y);settle() }
    private fun launch() {
        scenario?.close()
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        inst.waitForIdleSync();settle()
        dismissTaskbarTutorial()
        click(fresh(By.desc("日历")));fresh(By.res("calendar-page"))
    }
    private fun dismissTaskbarTutorial() {
        clear()
        if(device.hasObject(By.text("Do more with the Taskbar"))) {
            device.findObject(By.text("Done"))?.let(::click)
        }
    }
    private fun scrollSafely(pane:String,direction:Direction) {
        dismissTaskbarTutorial()
        val bounds=fresh(By.res(pane)).visibleBounds
        val density=c.resources.displayMetrics.density
        val top=maxOf(bounds.top,(180*density).toInt())
        val bottom=minOf(bounds.bottom,device.displayHeight-(150*density).toInt())
        val inset=(bottom-top)/8
        if(direction==Direction.DOWN) device.swipe(bounds.centerX(),bottom-inset,bounds.centerX(),top+inset,35)
        else device.swipe(bounds.centerX(),top+inset,bounds.centerX(),bottom-inset,35)
        Thread.sleep(300)
    }
    private fun shot(name:String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-calendar034-$name.png")) }
    private fun assertCount(count:Int) {
        repeat(60) {
            inst.uiAutomation.rootInActiveWindow?.refresh()
            val cell=fresh(By.res("calendar-date-$day"))
            if(cell.contentDescription.orEmpty().contains("$count 项待办") || cell.findObject(By.descContains("$count 项待办"))!=null) return
            Thread.sleep(150)
        }
        shot("count-failure");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-calendar-count-failure.xml"))
        fail("Date exposes $count tasks")
    }
    private fun scrollTo(selector:BySelector,pane:String="calendar-page",direction:Direction=Direction.DOWN):UiObject2 {
        repeat(24) {
            clear();device.findObject(selector)?.let {
                val bounds=it.visibleBounds;val density=c.resources.displayMetrics.density
                if(!bounds.isEmpty && bounds.centerY()>(150*density).toInt() && bounds.bottom<device.displayHeight-(112*density).toInt()) return it
            }
            scrollSafely(pane,direction)
        }
        shot("scroll-failure");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-calendar-scroll-failure.xml"))
        error("Cannot scroll to $selector")
    }
    @Test fun phoneMonthCountsSectionsAndDetailReturnUseOneScrollSurface() {
        shot("phone-month");assertCount(6)
        scrollTo(By.text("全天事项"));scrollTo(By.text("产品方案讨论"));settle();shot("phone-agenda")
        val origin=fresh(By.res("calendar-agenda-card-${ids[1]}")).visibleBounds
        assertTrue("Time rail is left of its content card",fresh(By.text("09:00")).visibleBounds.right<=origin.left)
        click(fresh(By.text("产品方案讨论")));fresh(By.text("待办详情"));shot("phone-detail")
        click(fresh(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"))));assertEquals(origin,fresh(By.res("calendar-agenda-card-${ids[1]}")).visibleBounds)
        shot("phone-returned")
    }
    @Test fun tabletUsesDailyPaneAndKeepsCalendarStableThroughDetail() {
        tablet();launch();fresh(By.res("calendar-agenda"));shot("tablet-month")
        val origin=fresh(By.res("calendar-month")).visibleBounds
        val card=fresh(By.res("calendar-agenda-card-${ids[1]}")).visibleBounds
        click(fresh(By.text("产品方案讨论")));fresh(By.text("待办详情"))
        assertEquals(origin,fresh(By.res("calendar-month")).visibleBounds)
        assertTrue(fresh(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"))).visibleCenter.x>device.displayWidth/2)
        inst.runOnMainSync {
            val frame=CardMotionDebugProbe.layers["master"]!!
            assertEquals(1f,frame.scale,.001f);assertEquals(1f,frame.alpha,.001f);assertFalse(frame.blurred)
        }
        shot("tablet-detail");click(fresh(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"))))
        assertEquals(card,fresh(By.res("calendar-agenda-card-${ids[1]}")).visibleBounds)
        click(fresh(By.res("calendar-mode-week")));shot("tablet-week")
    }
    @Test fun weekColumnsStayAlignedAndSameTimeGroupOpensDetail() {
        click(fresh(By.res("calendar-mode-week")));fresh(By.res("calendar-week"));settle();shot("phone-week")
        val event=fresh(By.res("week-event-${ids[2]}"))
        val header=fresh(By.res("week-date-$day"))
        assertTrue(event.visibleCenter.x in header.visibleBounds.left..header.visibleBounds.right)
        val before=header.visibleBounds.left
        val bounds=fresh(By.res("calendar-week")).visibleBounds
        if(day.dayOfWeek.value>=6) device.swipe(bounds.left+95,bounds.top+35,bounds.left+220,bounds.top+35,25)
        else device.swipe(bounds.right-30,bounds.top+35,bounds.right-155,bounds.top+35,25)
        settle()
        val after=fresh(By.res("week-date-$day")).visibleBounds
        assertNotEquals("Date strip scrolls horizontally",before,after.left)
        assertTrue(fresh(By.res("week-event-${ids[2]}" )).visibleCenter.x in after.left..after.right)
        shot("week-scrolled");click(fresh(By.res("week-event-${ids[2]}")));fresh(By.text("10:30 · 2 项待办"));shot("week-group")
        click(fresh(By.text("同步团队进度")));fresh(By.text("待办详情"));click(fresh(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"))))
        fresh(By.res("calendar-week"))
        val grid=fresh(By.res("week-time-grid"))
        repeat(5) { grid.scroll(Direction.DOWN,1f) };settle()
        val late=fresh(By.res("week-event-${ids[5]}"));assertTrue("Late event retains readable height",late.visibleBounds.height()>70)
        shot("week-late")
    }
    @Test fun darkLargeTextAndEmptyDayKeepClearHierarchy()=runBlocking<Unit> {
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="DARK",calendarMonth=true))
        device.executeShellCommand("settings put system font_scale 1.3");launch();shot("dark-large-month")
        scrollTo(By.text("产品方案讨论"));settle();shot("dark-large-agenda")
        repeat(5) { scrollSafely("calendar-page",Direction.UP) };settle()
        click(fresh(By.res("calendar-mode-week")));fresh(By.res("calendar-week"));shot("dark-large-week")
        click(fresh(By.res("calendar-mode-month")));click(fresh(By.res("calendar-date-${day.plusDays(3)}")))
        scrollTo(By.text("这一天还没有安排"));settle();shot("empty-day")
        fresh(By.text("为这天添加待办"))
    }
    @Test fun completingAndUndoingUpdatesTheCalendarCount()=runBlocking<Unit> {
        tablet();launch()
        scrollTo(By.desc("完成 提交版本说明"),"calendar-agenda").let(::click)
        withTimeout(10000) { while(c.app.repository.dao.occurrence(ids[4])!!.state!="COMPLETED") delay(50) }
        settle();assertCount(5)
        click(fresh(By.text("撤销")))
        withTimeout(10000) { while(c.app.repository.dao.occurrence(ids[4])!!.state!="OPEN") delay(50) }
        settle();assertCount(6)
        shot("tablet-undone")
    }
    @Test fun crowdedWeekShowsReadableAggregateAndKeepsEveryItem() {
        click(fresh(By.res("calendar-date-${day.plusDays(1)}")))
        click(fresh(By.res("calendar-mode-week")));fresh(By.res("calendar-week"))
        val card=fresh(By.res("week-event-${ids[7]}"))
        assertTrue("Crowded group retains a readable width",card.visibleBounds.width()>120)
        click(card);fresh(By.text("重叠安排 · 4 项待办"));shot("week-crowded-group")
        click(fresh(By.text("重叠会议 1")));fresh(By.text("待办详情"));click(fresh(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置"))))
        fresh(By.res("calendar-week"))
    }
}
