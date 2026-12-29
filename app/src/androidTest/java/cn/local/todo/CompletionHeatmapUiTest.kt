package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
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
import java.time.*

class CompletionHeatmapUiTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null
    private var idle=0L
    private val ids=mutableSetOf<String>()
    @Before fun setup() {
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        device.executeShellCommand("wm size 390x1200");device.executeShellCommand("wm density 160");Thread.sleep(800)
        scenario=ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun cleanup() {
        scenario?.close()
        runBlocking {if(ids.isNotEmpty()) {context.app.repository.batchState(ids,TaskState.DELETED);context.app.repository.eraseTrash(ids)}}
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun find(tag: String): UiObject2 {
        repeat(100) {if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache();device.findObject(By.res(tag))?.let {return it};Thread.sleep(100)}
        device.takeScreenshot(File(context.getExternalFilesDir(null),"v200-heatmap-missing.png"))
        device.dumpWindowHierarchy(File(context.getExternalFilesDir(null),"v200-heatmap-missing.xml"))
        throw AssertionError("Missing $tag")
    }
    private fun show(tag: String): UiObject2 {
        repeat(10) {
            if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
            device.findObject(By.res(tag))?.takeIf {it.visibleBounds.height()>15}?.let {return it}
            device.swipe(190,1000,190,550,20);Thread.sleep(300)
        }
        return find(tag)
    }
    private fun await(message: String,check: ()->Boolean) {repeat(80) {if(check()) return;Thread.sleep(100)};assertTrue(message,check())}
    @Test fun chartSupportsPhoneTabletLargeTextDayTapAndAccessibleDateControls() {
        val today=LocalDate.of(2026,10,17);val zone=ZoneId.of("Asia/Shanghai")
        val times=(0..364).flatMap {offset -> List(offset%6) {today.minusDays(offset.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()}}
        val data=CompletionHeatmap.from(times,today,zone)
        for((width,scale) in listOf(390 to 1f,1200 to 1f,390 to 2f)) {
            device.executeShellCommand("wm size ${width}x1200");Thread.sleep(600)
            var selected by mutableStateOf(today.minusDays(1))
            scenario!!.onActivity { a -> a.setContent { TodoTheme(if(scale>1) "DARK" else "LIGHT") {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().padding(20.dp).semantics {testTagsAsResourceId=true}) {
                        Text("完成热力图",style=AppType.sectionTitle)
                        CompletionHeatmapChart(data,selected,{selected=it})
                    }
                }
            }}}
            val grid=find("completion-heatmap-grid");Thread.sleep(800)
            val rect=grid.visibleBounds
            val cellHeight=(rect.height()-18)/7f
            val y=rect.top+(today.dayOfWeek.value-1)*(cellHeight+3)+cellHeight/2
            device.click(rect.right-4,y.toInt())
            await("Day cell must select today at $width/$scale") {selected==today}
            assertFalse(find("heatmap-next-day").isEnabled)
            find("heatmap-previous-day").click();await("Previous day") {selected==today.minusDays(1)}
            find("heatmap-next-day").click();await("Next day") {selected==today}
            await("Rendered date must follow selection") {
                if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
                device.hasObject(By.text("2026年10月17日"))
            }
            Thread.sleep(400)
            assertTrue(device.takeScreenshot(File(context.getExternalFilesDir(null),"v200-heatmap-$width-$scale.png")))
        }
    }
    @Test fun personalDayListOpensTasksAndUpdatesAfterDeletionAndRestore() {
        val repo=context.app.repository
        val today=LocalDate.now();val zone=ZoneId.systemDefault()
        lateinit var current:String;lateinit var previous:String
        runBlocking {
            repo.initialize()
            suspend fun make(title: String,date: LocalDate): String {
                val id=repo.create(TaskContent(title,kind=TimeKind.NONE,reminders=emptyList()))
                ids+=id;repo.state(id,TaskState.COMPLETED)
                repo.dao.put(repo.dao.occurrence(id)!!.copy(ended=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()-1000))
                return id
            }
            current=make("热力图今日待办",today);previous=make("热力图昨日待办",today.minusDays(1))
        }
        var opened=""
        lateinit var vm: TodoViewModel
        scenario!!.onActivity {a -> vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme("LIGHT") {
            PersonalPage(vm,{}, {}, {},onOpen={opened=it.id})
        }}}
        show("heatmap-task-$current").click();await("Open the selected day's task") {opened==current}
        find("heatmap-previous-day").click();show("heatmap-task-$previous")
        runBlocking {repo.state(previous,TaskState.DELETED)}
        await("Deleted completion must leave the visible list") {device.findObject(By.res("heatmap-task-$previous"))==null}
        runBlocking {assertEquals(1,repo.restoreTrash(setOf(previous)))}
        show("heatmap-task-$previous")
        assertTrue(device.takeScreenshot(File(context.getExternalFilesDir(null),"v200-personal-day-list.png")))
    }
}
