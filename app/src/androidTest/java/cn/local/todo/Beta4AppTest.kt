package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Beta4AppTest {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private lateinit var previous: AppSettings
    private var font="";private var idle=0L
    private val ids=mutableListOf<String>()
    @Before fun setup()=runBlocking<Unit> {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        font=device.executeShellCommand("settings get system font_scale").trim()
        previous=c.app.settings.get();c.app.settings.update { it.copy(theme="LIGHT",featureGuideVersion=FEATURE_GUIDE_VERSION) }
    }
    @After fun restore()=runBlocking<Unit> {
        device.executeShellCommand(if(font=="null") "settings delete system font_scale" else "settings put system font_scale $font")
        c.app.repository.db.withTransaction { ids.forEach { c.app.repository.dao.eraseOccurrence(it) } }
        c.app.settings.set(previous);Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun waitFor(test: ()->Boolean) { repeat(150) { if(test()) return;Thread.sleep(80) };error("State did not settle") }
    private fun find(selector: BySelector): UiObject2=device.wait(Until.findObject(selector),8000)?:error("Missing $selector")
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null),"beta4-$name.png")) }
    @Test fun scrollingLoadsMoreAndSelectAllIncludesUnloadedMatches()=runBlocking<Unit> {
        device.executeShellCommand("settings put system font_scale 1")
        val repo=c.app.repository;val category="beta4-${newId()}"
        repo.db.withTransaction { repeat(205) { index ->
            val t=TaskContent("分页待办 $index",category=category,kind=TimeKind.NONE,reminders=emptyList())
            val d=Definition("beta4-definition",Codec.encodeToString(t))
            val item=Occurrence.create(d,t,"$index").copy(id="beta4-page-$index",created=index.toLong());repo.dao.put(item);ids+=item.id
        } }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var vm: TodoViewModel
            scenario.onActivity { vm=ViewModelProvider(it)[TodoViewModel::class.java];vm.query.value=Query(category=category) }
            waitFor { vm.results.value.total==205 && vm.results.value.items.size==100 }
            find(By.res("task-card-beta4-page-0"))
            for(i in 0..35) {
                if(vm.query.value.limit>100) break
                device.swipe(device.displayWidth/2,device.displayHeight*3/4,device.displayWidth/2,device.displayHeight/4,10)
            }
            waitFor { vm.query.value.limit>100 };shot("paging")
            // Long press any currently visible matching card.
            waitFor { vm.results.value.items.size==minOf(vm.query.value.limit,205) }
            Thread.sleep(400)
            var point: android.graphics.Point?=null
            repeat(40) {
                if(point==null) {
                    if(android.os.Build.VERSION.SDK_INT>=33) inst.uiAutomation.clearCache()
                    point=try { device.findObject(By.res(java.util.regex.Pattern.compile("task-card-beta4-page-.*")))?.visibleCenter } catch(_: StaleObjectException) { null }
                    if(point==null) Thread.sleep(100)
                }
            }
            val press=point?:error("No stable visible card after paging")
            device.swipe(press.x,press.y,press.x,press.y,150)
            waitFor { vm.selection.value.active && vm.results.value.items.size==205 && vm.query.value.limit==Int.MAX_VALUE }
            find(By.res("batch-all")).click();waitFor { vm.selection.value.ids.size==205 }
            assertEquals(205,vm.selection.value.ids.size);shot("all-205")
            device.pressBack();waitFor { !vm.selection.value.active }
        }
    }
    @Test fun largeFontSettingsAndHomeRenderAcrossSections()=runBlocking<Unit> {
        device.executeShellCommand("settings put system font_scale 2")
        val task=TaskContent("这是一个较长的待办标题，用来验证大字号下内容能够完整换行显示",note="备注与时间保持清晰的层级",date=java.time.LocalDate.now().toString(),category="工作",reminders=emptyList())
        val item=Occurrence.create(Definition("large-font-fixture",Codec.encodeToString(task)),task,"large").copy(created=0)
        c.app.repository.dao.put(item);ids+=item.id
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var vm: TodoViewModel
            scenario.onActivity { vm=ViewModelProvider(it)[TodoViewModel::class.java] }
            for(section in settingsSections) {
                scenario.onActivity { a -> a.setContent { TodoTheme("LIGHT") { SettingsSheet(vm,section,onClose={}) } } }
                assertTrue(device.wait(Until.hasObject(By.res("settings-content-$section")),4000))
                Thread.sleep(350)
                shot("settings-${settingsSections.indexOf(section)}-large")
            }
            scenario.onActivity { a -> a.setContent { TodoTheme("LIGHT") { TodoScreen(vm,null,{}) } } }
            find(By.res("task-card-${item.id}"));shot("home-large")
            find(By.desc("日历")).click();find(By.res("calendar-month"));shot("calendar-large")
            find(By.desc("新增待办")).click();find(By.desc("保存"));shot("editor-large")
        }
    }
}
