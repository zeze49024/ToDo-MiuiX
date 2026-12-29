package cn.local.todo

import android.content.Context
import androidx.lifecycle.ViewModelProvider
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

@RunWith(AndroidJUnit4::class) class PinUiTest {
    @Test fun longPressPinAndUnpinExitSelectionAndKeepOriginalFilter()=runBlocking {
        val inst=InstrumentationRegistry.getInstrumentation();val c=ApplicationProvider.getApplicationContext<Context>();val device=UiDevice.getInstance(inst);val repo=c.app.repository
        repo.initialize();val previous=repo.settings.get();val idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        val category="置顶界面验证";repo.settings.update { it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,categories=it.categories+category) }
        val a=repo.create(TaskContent("原排序第一项",kind=TimeKind.NONE,category=category,reminders=emptyList()))
        val b=repo.create(TaskContent("需要置顶的第二项",kind=TimeKind.NONE,category=category,reminders=emptyList()))
        var scenario: ActivityScenario<MainActivity>?=null
        try {
            device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");scenario=ActivityScenario.launch(MainActivity::class.java)
            lateinit var vm: TodoViewModel;scenario.onActivity { vm=ViewModelProvider(it)[TodoViewModel::class.java];vm.query.value=Query(category=category) }
            fun find(selector: BySelector)=device.wait(Until.findObject(selector),10000)?:error("找不到 $selector")
            find(By.res("task-card-$b")).longClick();find(By.text("已选 1 项"));find(By.res("batch-pin")).click()
            withTimeout(10000) { while(repo.dao.occurrence(b)?.pinned!=true || vm.selection.value.active) delay(100) }
            assertEquals(category,vm.query.value.category)
            withTimeout(10000) { while(vm.tasks.value.firstOrNull()?.id!=b) delay(100) }
            find(By.desc("已置顶"));device.takeScreenshot(File(c.getExternalFilesDir(null),"beta1025-pin.png"))
            find(By.res("task-card-$b")).longClick();find(By.text("取消置顶"));find(By.res("batch-pin")).click()
            withTimeout(10000) { while(repo.dao.occurrence(b)?.pinned!=false || vm.selection.value.active) delay(100) }
            assertFalse(repo.dao.occurrence(a)!!.pinned);assertEquals("OPEN",repo.dao.occurrence(b)!!.state)
        } finally { scenario?.close();repo.batchState(setOf(a,b),TaskState.DELETED);repo.settings.set(previous);Configurator.getInstance().waitForIdleTimeout=idle }
    }
}
