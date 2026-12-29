package cn.local.todo

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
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
import java.time.LocalDate

/** Regression coverage for removing the completion control in masonry cards.
 * Only emulator debug data is seeded; settings and display overrides are restored. */
@RunWith(AndroidJUnit4::class)
class TaskCardLayoutTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(instrumentation)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var previous: AppSettings
    private val ids=mutableListOf<String>()
    private val settings=mutableMapOf<String,String>()
    private var oldIdle=0L
    private val title="完成季度方案并发送给团队"
    private val note="核对预算与交付时间，确认最后一版文档。"
    private val time="明天 14:30"

    @Before fun seed()=runBlocking<Unit> {
        oldIdle=Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        for(key in listOf("system font_scale","global animator_duration_scale","global transition_animation_scale","global window_animation_scale")) {
            settings[key]=device.executeShellCommand("settings get $key").trim()
            device.executeShellCommand("settings put $key 1")
        }
        val repo=c.app.repository;repo.initialize();previous=c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="LIGHT"))
        val day=LocalDate.now().plusDays(1).toString()
        val attachment=Attachment(name="方案.pdf",mime="application/pdf",size=20,sha256="card-layout-fixture",path="card-layout-fixture")
        val tasks=listOf(
            TaskContent(title,note=note,date=day,time="14:30",category="工作",priority=3,mode=ReminderMode.ALARM,reminders=emptyList(),
                checklist=listOf(CheckItem(text="核对预算",done=true),CheckItem(text="确认文档")),attachments=listOf(attachment),tags=listOf("季度规划")),
            TaskContent("下班后去跑步",note="带上耳机，沿河跑 5 公里。",kind=TimeKind.RANGE,date=day,time="19:10",startDate=day,startTime="18:30",category="生活",priority=1,reminders=emptyList()),
            TaskContent("预订周末体检",date=day,time="20:00",category="生活",priority=3,reminders=emptyList()),
            TaskContent("读完这周的书",date=day,time="21:00",category="学习",reminders=emptyList(),checklist=listOf(CheckItem(text="阅读"))),
            TaskContent("提交报销材料",date=day,time="22:00",category="工作",note="核对收据与发票，整理后提交。",reminders=emptyList(),attachments=listOf(attachment),tags=listOf("财务")),
            TaskContent("整理旅行灵感",kind=TimeKind.NONE,date=null,category="生活",note="把想去的地方先记下来，慢慢安排。",attachments=listOf(attachment),tags=listOf("旅行"))
        )
        tasks.forEach { ids+=repo.create(it) }
        phone();launch()
    }
    @After fun restore()=runBlocking<Unit> {
        settings.forEach { (key,value) -> device.executeShellCommand(if(value=="null") "settings delete $key" else "settings put $key $value") }
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        ids.forEach { c.app.repository.state(it,TaskState.DELETED) };c.app.settings.set(previous)
        Configurator.getInstance().waitForIdleTimeout=oldIdle;device.pressBack()
    }
    private fun phone() { device.executeShellCommand("wm size 672x1496");device.executeShellCommand("wm density 240") }
    private fun clear() { if(Build.VERSION.SDK_INT>=33) instrumentation.uiAutomation.clearCache() }
    private fun find(selector: BySelector): UiObject2? {
        clear();return try { device.findObject(selector)?.also { it.visibleBounds } } catch(_: StaleObjectException) { null }
    }
    private fun node(selector: BySelector): UiObject2 {
        repeat(60) { find(selector)?.let { return it };Thread.sleep(100) }
        shot("failure");device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"qa-card-layout-failure.xml"))
        error("Missing $selector")
    }
    private fun tap(selector: BySelector) { val p=node(selector).visibleCenter;device.click(p.x,p.y) }
    private fun settle() { Thread.sleep(800);clear() }
    private fun launch() {
        c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        node(By.res("task-card-${ids.first()}"));settle()
    }
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"qa-card-layout-$name.png")) }
    private fun swipe(id: String,right: Boolean,distance: Float=.82f) {
        val r=node(By.res("task-card-$id")).visibleBounds
        val inset=(r.width()*.08f).toInt()
        val start=if(right) r.left+inset else r.right-inset
        val end=(start+(if(right) 1 else -1)*r.width()*distance).toInt()
        device.swipe(start,r.centerY(),end,r.centerY(),35)
    }
    private suspend fun state(id: String,value: String) {
        withTimeout(8000) { while(c.app.repository.dao.occurrence(id)?.state!=value) delay(60) }
    }
    private fun verifyHierarchy() {
        val r=node(By.res("task-card-${ids.first()}")).visibleBounds
        val titleBounds=node(By.text(title)).visibleBounds
        val timeBounds=node(By.text(time)).visibleBounds
        val noteBounds=node(By.text(note)).visibleBounds
        assertTrue("Time follows title",timeBounds.top>=titleBounds.bottom)
        assertTrue("Time precedes notes",noteBounds.top>=timeBounds.bottom)
        assertTrue("Content fits the card",listOf(titleBounds,timeBounds,noteBounds).all { r.contains(it) })
        assertNull("Completion icon button removed",find(By.desc("完成 $title")))
        assertNull("Reopen icon button removed",find(By.desc("重新打开 $title")))
        File(c.getExternalFilesDir(null),"qa-card-layout-bounds.txt").appendText("card=$r;title=$titleBounds;time=$timeBounds;note=$noteBounds\n")
    }
    @Test fun lightAndDarkCardsKeepTimeAboveNotesWithoutCompletionButtons()=runBlocking<Unit> {
        verifyHierarchy();shot("phone-light")
        c.app.settings.set(previous.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION,theme="DARK"));settle();verifyHierarchy();shot("phone-dark")
    }
    @Test fun swipeCompletesUndoRestoresAndHistorySwipeReopens()=runBlocking<Unit> {
        val id=ids.first();val origin=node(By.res("task-card-$id")).visibleBounds
        swipe(id,true,.1f);settle();state(id,"OPEN")
        val r=node(By.res("task-card-$id")).visibleBounds
        device.swipe(r.centerX(),r.centerY(),r.centerX()+2,r.centerY()+25,20);settle();state(id,"OPEN")
        swipe(id,false);node(By.text("待办详情"));settle();tap(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置")));settle()
        assertEquals("Detail exit retains slot",origin,node(By.res("task-card-$id")).visibleBounds)
        swipe(id,true);state(id,"COMPLETED");node(By.text("撤销"));shot("completed")
        tap(By.text("撤销"));state(id,"OPEN");settle()
        assertEquals("Undo restores original slot",origin,node(By.res("task-card-$id")).visibleBounds)
        swipe(id,true);state(id,"COMPLETED");settle()
        tap(By.desc("更多"));tap(By.text("完成历史"));node(By.res("task-card-$id"));settle()
        assertNull(find(By.desc("重新打开 $title")));shot("history")
        swipe(id,true);state(id,"OPEN")
    }
    @Test fun narrowLargeTextAndTabletKeepCardContentInsideItsBounds()=runBlocking<Unit> {
        device.executeShellCommand("wm size 480x1280");device.executeShellCommand("wm density 240")
        device.executeShellCommand("settings put system font_scale 1.5");launch();verifyHierarchy();shot("narrow-large")
        device.executeShellCommand("settings put system font_scale 1")
        device.executeShellCommand("wm size 1280x800");device.executeShellCommand("wm density 160");launch()
        val origin=node(By.res("task-card-${ids.first()}")).visibleBounds;verifyHierarchy();shot("tablet")
        tap(By.text(title));node(By.text("待办详情"));settle()
        assertEquals("Tablet source stays in place",origin,node(By.res("task-card-${ids.first()}")).visibleBounds)
        tap(By.desc(java.util.regex.Pattern.compile("返回上一页|取消编辑|取消配置")));settle()
        assertEquals(origin,node(By.res("task-card-${ids.first()}")).visibleBounds)
    }
    private fun accessibilityCard(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if(root.viewIdResourceName=="task-card-${ids.first()}") return root
        for(i in 0 until root.childCount) root.getChild(i)?.let { child -> accessibilityCard(child)?.let { return it } }
        return null
    }
    @Test fun accessibilityCompletionActionWorksWithoutVisibleButtonOrAnimations()=runBlocking<Unit> {
        device.executeShellCommand("settings put global animator_duration_scale 0");settle()
        val root=instrumentation.uiAutomation.rootInActiveWindow
        val card=accessibilityCard(root)?:error("Accessible card not found")
        val action=card.actionList.firstOrNull { it.label=="完成待办" }?:error("Completion accessibility action missing")
        assertTrue(card.performAction(action.id));state(ids.first(),"COMPLETED")
        tap(By.text("撤销"));state(ids.first(),"OPEN");settle();node(By.text(title));shot("accessibility-undo")
    }
}
