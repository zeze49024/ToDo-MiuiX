package cn.local.todo

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModelProvider
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class BatchUiTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null
    private lateinit var vm: TodoViewModel
    private lateinit var previous: AppSettings
    private val ids=mutableListOf<String>()
    private lateinit var first: String;private lateinit var second: String;private lateinit var other: String
    private var idle=0L
    private val scales=mutableMapOf<String,String>()
    private val category="批量界面验证"
    @Before fun setup()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        for(key in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale")) {
            scales[key]=device.executeShellCommand("settings get global $key").trim();device.executeShellCommand("settings put global $key 1")
        }
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        val repo=c.app.repository;repo.initialize();previous=c.app.settings.get()
        c.app.settings.update { it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,theme="LIGHT",categories=(it.categories+category+"另外分组"+"一个需要换行的长名称分组").distinct()) }
        first=repo.create(TaskContent("批量待办一",kind=TimeKind.NONE,category=category,reminders=emptyList(),note="内容层级与多选验证"));ids+=first
        second=repo.create(TaskContent("批量待办二",kind=TimeKind.NONE,category=category,reminders=emptyList()));ids+=second
        other=repo.create(TaskContent("其他分组不受影响",kind=TimeKind.NONE,category="另外分组",reminders=emptyList()));ids+=other
        launch()
    }
    @After fun clean()=runBlocking<Unit> {
        scenario?.close()
        c.app.repository.batchState(ids.toSet(),TaskState.DELETED)
        c.app.settings.set(previous)
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        for((key,value) in scales) device.executeShellCommand(if(value=="null") "settings delete global $key" else "settings put global $key $value")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun launch() {
        scenario=ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { vm=ViewModelProvider(it)[TodoViewModel::class.java];vm.query.value=Query(category=category) }
        find(By.res("task-card-$first"))
    }
    private fun find(selector: BySelector): UiObject2 {
        repeat(150) {
            if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
            device.findObject(selector)?.let { return it };Thread.sleep(100)
        }
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"batch-missing.xml"))
        device.takeScreenshot(File(c.getExternalFilesDir(null),"batch-missing.png"))
        error("Missing $selector")
    }
    private fun waitFor(block: () -> Boolean) {
        repeat(250) { if(block()) return;Thread.sleep(60) };error("State did not settle")
    }
    private fun enter() { find(By.res("task-card-$first")).longClick();find(By.text("已选 1 项"));find(By.res("batch-actions")) }
    private fun state(id: String)=runBlocking { c.app.repository.dao.occurrence(id)!!.state }
    @Test fun longPressSelectsFirstAllCardsWiggleAndSwipeCannotComplete() {
        enter();assertEquals(setOf(first),vm.selection.value.ids)
        waitFor { kotlin.math.abs(BatchWiggleProbe.angles[first]?:0f)>.85f }
        waitFor { kotlin.math.abs(BatchWiggleProbe.angles[second]?:0f)>.85f }
        val before=BatchWiggleProbe.angles[first]!!;Thread.sleep(200)
        assertNotEquals(before,BatchWiggleProbe.angles[first]!!)
        val bounds=find(By.res("task-card-$first")).visibleBounds
        // Stay inside the card: an Android gesture-navigation edge swipe intentionally exits selection.
        device.swipe(bounds.left+bounds.width()/4,bounds.centerY(),bounds.right-10,bounds.centerY(),20)
        Thread.sleep(250);assertTrue(vm.selection.value.active)
        assertEquals("OPEN",state(first));assertEquals(setOf(first),vm.selection.value.ids)
        find(By.res("task-card-$second")).click();find(By.text("已选 2 项"))
        device.takeScreenshot(File(c.getExternalFilesDir(null),"batch-phone.png"))
        device.pressBack();waitFor { !vm.selection.value.active }
        find(By.desc("新增待办"));waitFor { (BatchWiggleProbe.angles[first]?:0f)==0f }
    }
    @Test fun completionExitsAndUndoPreservesFilteredItems() {
        enter();find(By.text("全选")).click();find(By.text("已选 2 项"))
        find(By.text("标记完成")).click()
        waitFor { state(first)=="COMPLETED" && state(second)=="COMPLETED" }
        waitFor { !vm.selection.value.active }
        assertEquals(category,vm.query.value.category);assertEquals("OPEN",state(other))
        find(By.text("撤销")).click()
        waitFor { state(first)=="OPEN" && state(second)=="OPEN" }
        find(By.res("task-card-$first"));find(By.desc("新增待办"))
    }
    @Test fun selectionControlsToggleOnceAndKeepModeWithZeroSelected() {
        enter()
        find(By.desc("选中：批量待办二")).click();find(By.text("已选 2 项"))
        assertEquals(setOf(first,second),vm.selection.value.ids)
        find(By.desc("取消选中：批量待办二")).click();find(By.text("已选 1 项"))
        find(By.desc("取消选中：批量待办一")).click();find(By.text("已选 0 项"))
        Thread.sleep(250);assertTrue(vm.selection.value.ids.isEmpty())
        assertTrue(vm.selection.value.active)
        assertFalse(find(By.res("batch-complete")).isEnabled)
        device.pressBack();waitFor { !vm.selection.value.active }
    }
    @Test fun deletionRequiresGlassConfirmationAndCanBeCanceled() {
        enter();find(By.text("全选")).click();find(By.text("删除")).click()
        find(By.text("删除 2 项待办？"));assertEquals("OPEN",state(first))
        device.takeScreenshot(File(c.getExternalFilesDir(null),"batch-delete.png"))
        find(By.text("取消删除")).click();assertTrue(vm.selection.value.active)
        find(By.text("删除")).click();find(By.text("确认删除")).click()
        waitFor { state(first)=="DELETED" && state(second)=="DELETED" && !vm.selection.value.active }
        assertEquals("OPEN",state(other));assertEquals(category,vm.query.value.category)
    }
    @Test fun selectAllIncludesUnloadedFilteredItemsBeyondOneThousand()=runBlocking<Unit> {
        val repo=c.app.repository
        val content=TaskContent("屏幕外待办",kind=TimeKind.NONE,category=category,reminders=emptyList())
        repo.db.withTransaction { repeat(1003) { i ->
            val task=content.copy(title="屏幕外待办 $i");val def=Definition(newId(),Codec.encodeToString(task));val item=Occurrence.create(def,task,"undated")
            repo.dao.put(def);repo.dao.put(item);ids+=item.id
        } }
        waitFor { vm.results.value.items.size==100 }
        enter();waitFor { vm.results.value.items.size==1005 }
        find(By.text("全选")).click();find(By.text("已选 1005 项"))
        assertEquals(1005,vm.selection.value.ids.size);assertTrue(ids.last() in vm.selection.value.ids)
        assertFalse(other in vm.selection.value.ids)
        device.pressBack();waitFor { !vm.selection.value.active }
    }
    @Test fun tabletDarkLayoutRetainsSelectionAcrossRecreation() {
        device.executeShellCommand("wm size 1600x1000");device.executeShellCommand("wm density 160")
        runBlocking { c.app.settings.update { it.copy(theme="DARK") } }
        find(By.res("task-card-$first"));enter()
        scenario!!.recreate();find(By.text("已选 1 项"));find(By.res("batch-actions"))
        assertEquals(setOf(first),vm.selection.value.ids)
        device.takeScreenshot(File(c.getExternalFilesDir(null),"batch-tablet.png"))
        device.pressBack();waitFor { !vm.selection.value.active };find(By.desc("新增待办"))
    }
    @Test fun compactGroupCardShowsHierarchyLongNamesAndExistingTransition() {
        find(By.text("分组")).click()
        val card=find(By.res("group-card-分类:$category"))
        assertNotNull(card.findObject(By.text("未完成")));assertNotNull(card.findObject(By.text("今日到期 0")))
        find(By.res("group-card-分类:一个需要换行的长名称分组"))
        device.takeScreenshot(File(c.getExternalFilesDir(null),"groups-phone.png"))
        card.click();find(By.text(category));find(By.res("task-card-$first"))
        device.pressBack();find(By.res("group-card-分类:$category"))
    }
}
