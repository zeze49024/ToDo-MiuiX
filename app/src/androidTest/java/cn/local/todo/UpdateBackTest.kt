package cn.local.todo

import android.content.Context
import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import androidx.lifecycle.ViewModelProvider
import cn.local.todo.ui.*
import cn.local.todo.update.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateBackTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private lateinit var manager: UpdateManager
    private var scenario: ActivityScenario<MainActivity>?=null
    private val page=mutableStateOf(false)
    private var backgroundBack=0
    private fun find(text: String)=device.wait(Until.findObject(By.text(text)),10_000) ?: error("Missing $text")
    private fun waitFor(block: ()->Boolean)=runBlocking { withTimeout(10_000) { while(!block()) delay(30) } }
    @Before fun before()=runBlocking<Unit> {
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        c.app.updates.onBackground();c.getSharedPreferences("app_updates",Context.MODE_PRIVATE).edit().clear().commit()
        c.app.settings.update { it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION) }
        val release=UpdateRelease(BuildConfig.VERSION_CODE.toLong()+1,"1.0.2-beta4","beta","2026-10-12",listOf("测试返回优先级"),
            "${UpdatePolicy.REPOSITORY}/releases/download/v1.0.2-beta4/todo-1.0.2-beta4.apk",1,"a".repeat(64))
        manager=UpdateManager(c,{ UpdateIndex(stable=release.copy(channel="stable")) },scope)
        scenario=ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { activity->activity.setContent { TodoTheme("LIGHT") {
            val state by manager.state.collectAsState()
            val haze=rememberGlassState()
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).glassSource(haze)) {
                    CompositionLocalProvider(LocalBackNavigationEnabled provides !state.dialog) {
                        if(page.value) FullPage("设置返回验证",{ backgroundBack++;page.value=false }) {
                            Spacer(Modifier.height(140.dp));Text("底层设置内容");UpdateSettings(manager)
                        } else Button({ page.value=true },Modifier.padding(start=40.dp,top=220.dp)) { Text("测试进入设置") }
                    }
                }
                UpdateOverlay(manager,haze,true)
            }
        } } }
        // Mount the page AFTER the update overlay callback has been registered.
        find("测试进入设置").click();find("底层设置内容")
        manager.check(true);find("发现新版本")
    }
    @After fun after() {
        scenario?.close();scope.cancel();c.app.updates.onBackground()
        c.getSharedPreferences("app_updates",Context.MODE_PRIVATE).edit().clear().commit()
    }
    @Test fun backButtonClosesOnlyUpdateThenReturnsFromSettingsOnNextBack() {
        device.pressBack();waitFor { !manager.state.value.dialog };find("底层设置内容")
        assertTrue(page.value);assertEquals(0,backgroundBack)
        device.pressBack();find("测试进入设置");assertEquals(1,backgroundBack)
    }
    @Test fun predictiveBackCancellationKeepsModalAndCompletionClosesOnlyModal() {
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackStarted(BackEventCompat(100f,100f,.0f,BackEventCompat.EDGE_RIGHT)) }
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackProgressed(BackEventCompat(70f,100f,.45f,BackEventCompat.EDGE_RIGHT)) }
        Thread.sleep(120)
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
        Thread.sleep(200);assertTrue(manager.state.value.dialog);assertEquals(0,backgroundBack)
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackStarted(BackEventCompat(100f,100f,.0f,BackEventCompat.EDGE_RIGHT)) }
        scenario!!.onActivity { it.onBackPressedDispatcher.dispatchOnBackProgressed(BackEventCompat(30f,100f,.8f,BackEventCompat.EDGE_RIGHT)) }
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor { !manager.state.value.dialog };assertTrue(page.value);assertEquals(0,backgroundBack)
    }
    @Test fun repeatedOpenCloseDoesNotPopUnderlyingPage() {
        repeat(3) {
            device.pressBack();waitFor { !manager.state.value.dialog };assertTrue(page.value)
            manager.show();find("发现新版本")
        }
        assertEquals(0,backgroundBack)
    }
    @Test fun realRightEdgeSwipeClosesUpdateWhenGestureNavigationIsEnabled() {
        if(device.executeShellCommand("settings get secure navigation_mode").trim()!="2") {
            device.pressBack()
        } else {
            device.swipe(device.displayWidth-2,device.displayHeight/2,device.displayWidth/3,device.displayHeight/2,25)
        }
        waitFor { !manager.state.value.dialog };assertTrue(page.value);assertEquals(0,backgroundBack)
    }
    @Test fun realFeatureGuideHostKeepsSettingsPageBehindUpdate() {
        manager.dismiss()
        scenario!!.onActivity { activity->
            val vm=ViewModelProvider(activity)[TodoViewModel::class.java]
            activity.setContent { TodoTheme("LIGHT") { FeatureGuideHost(vm,null,{},manager) } }
        }
        val more=device.wait(Until.findObject(By.desc("更多")),15_000) ?: error("Missing actual home menu")
        more.click();find("设置").click()
        device.wait(Until.findObject(By.desc("返回上一页")),15_000) ?: error("Missing actual settings page")
        manager.show();find("发现新版本")
        device.pressBack();waitFor { !manager.state.value.dialog }
        assertNotNull(device.wait(Until.findObject(By.desc("返回上一页")),10_000))
        device.pressBack()
        assertNotNull(device.wait(Until.findObject(By.desc("更多")),10_000))
    }
}
