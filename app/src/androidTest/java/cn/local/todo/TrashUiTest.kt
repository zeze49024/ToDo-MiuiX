package cn.local.todo

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class) class TrashUiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var scenario: ActivityScenario<MainActivity>?=null
    private lateinit var vm: TodoViewModel;private lateinit var previous: AppSettings
    private lateinit var one:String;private lateinit var two:String;private lateinit var done:String;private lateinit var open:String
    private var idle=0L
    private val ids=mutableSetOf<String>()
    @Before fun setup()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        val repo=c.app.repository;repo.initialize();previous=c.app.settings.get()
        c.app.settings.update { it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,theme="LIGHT") }
        fun task(title:String)=TaskContent(title,kind=TimeKind.NONE,reminders=emptyList(),category="界面回收站验证")
        one=repo.create(task("被删除的已置顶待办").copy(note="详细说明完整保留"));ids+=one;repo.pin(setOf(one),true);repo.state(one,TaskState.DELETED)
        two=repo.create(task("被删除的已完成待办"));ids+=two;repo.state(two,TaskState.COMPLETED);repo.state(two,TaskState.DELETED)
        done=repo.create(task("保留已完成"));ids+=done;repo.state(done,TaskState.COMPLETED)
        open=repo.create(task("保留逾期").copy(kind=TimeKind.TIMED,date=LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1).toString()));ids+=open
        scenario=ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { vm=ViewModelProvider(it)[TodoViewModel::class.java] }
        find(By.text("回收站"))
    }
    @After fun clean()=runBlocking<Unit> {
        scenario?.close();val repo=c.app.repository;repo.batchState(ids,TaskState.DELETED);repo.eraseTrash(ids)
        c.app.settings.set(previous);device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun find(selector: BySelector): UiObject2=device.wait(Until.findObject(selector),10000)?:run {
        device.takeScreenshot(File(c.getExternalFilesDir(null),"trash-ui-missing.png"))
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"trash-ui-missing.xml"))
        throw AssertionError("Missing $selector")
    }
    private fun waitFor(test:()->Boolean) { val end=System.currentTimeMillis()+12000;while(!test() && System.currentTimeMillis()<end) Thread.sleep(80);assertTrue(test()) }
    private fun state(id:String)=runBlocking { c.app.repository.dao.occurrence(id)?.state }
    private fun trash() { find(By.text("回收站")).click();find(By.res("trash-card-$one"));find(By.res("trash-card-$two")) }
    private fun capture(name:String) { Thread.sleep(600);device.takeScreenshot(File(c.getExternalFilesDir(null),name)) }
    @Test fun phoneTrashCardsShowOriginalStateAndSingleRestorePreservesPin() {
        trash();val a=find(By.res("trash-card-$one"));val b=find(By.res("trash-card-$two"))
        assertNotEquals(a.visibleBounds.left,b.visibleBounds.left)
        find(By.text("剩余 7 天"));capture("beta6-trash-phone.png")
        find(By.res("trash-restore-$one")).click();waitFor { state(one)=="OPEN" && !vm.batchBusy.value }
        assertTrue(runBlocking { c.app.repository.dao.occurrence(one)!!.pinned })
        find(By.text("全部")).click();capture("beta6-after-restore.png");find(By.res("task-card-$one"))
    }
    @Test fun batchPermanentDeleteRequiresConfirmationAndClearIncludesAllTrash() {
        trash();find(By.res("trash-card-$one")).longClick();find(By.text("已选 1 项"))
        find(By.text("全选")).click();find(By.text("已选 2 项"));find(By.res("trash-batch-erase")).click()
        find(By.text("永久删除 2 项待办？"));assertEquals("DELETED",state(one));device.pressBack();find(By.res("trash-actions"))
        find(By.res("trash-batch-restore")).click();waitFor { state(one)=="OPEN" && state(two)=="COMPLETED" && !vm.selection.value.active }
        runBlocking { c.app.repository.batchState(setOf(one,two),TaskState.DELETED) };find(By.res("trash-card-$one"))
        find(By.res("trash-clear")).click();find(By.res("trash-erase-confirm")).click();waitFor { state(one)==null && state(two)==null }
        find(By.text("回收站为空"));assertEquals("OPEN",state(open))
    }
    @Test fun myPageShowsGlobalStatisticsHeatmapAndShortcuts() {
        find(By.desc("更多")).click();find(By.text("我的")).click()
        find(By.res("personal-page"));val counts=runBlocking { c.app.repository.dao.observePersonalCounts(System.currentTimeMillis()).first() }
        waitFor { device.hasObject(By.desc("累计完成 ${counts.completed} 项")) }
        find(By.desc("未完成 ${counts.unfinished} 项"))
        find(By.desc("逾期 ${counts.overdue} 项"))
        find(By.res("completion-heatmap"));capture("beta6-my-phone.png")
        find(By.res("my-trash")).click();find(By.res("trash-card-$one"))
        device.pressBack();find(By.text("全部"))
    }
    @Test fun tabletDarkMyAndTrashAdaptToSplitLayout() {
        device.executeShellCommand("wm size 1600x1000");device.executeShellCommand("wm density 160")
        runBlocking { c.app.settings.update { it.copy(theme="DARK") } }
        find(By.desc("更多")).click();find(By.text("我的")).click();find(By.res("personal-page"));find(By.res("completion-heatmap"));capture("beta6-my-tablet-dark.png")
        find(By.res("my-trash")).click();find(By.res("trash-card-$one"));capture("beta6-trash-tablet-dark.png")
        find(By.res("trash-card-$one")).click();find(By.text("已删除待办"));find(By.text("详细说明完整保留"));capture("beta6-trash-detail-tablet.png")
        device.pressBack();find(By.res("trash-card-$one"))
    }
    @Test fun expiryRemovesVisibleCardWithoutReopeningApplication()=runBlocking<Unit> {
        trash();val repo=c.app.repository;val e=repo.dao.trash(one)!!;val expires=System.currentTimeMillis()+2500
        repo.dao.put(e.copy(deletedAt=expires-TrashPolicy.RETENTION,expiresAt=expires))
        waitFor { device.findObject(By.res("trash-card-$one"))==null }
        assertEquals(0,repo.restoreTrash(setOf(one)));assertNotNull(repo.dao.trash(two))
        repo.purgeExpiredTrash();assertNull(repo.dao.occurrence(one))
    }

}
