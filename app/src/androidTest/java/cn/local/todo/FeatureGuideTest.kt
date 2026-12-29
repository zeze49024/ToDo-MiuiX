package cn.local.todo

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.AppSettings
import cn.local.todo.domain.Codec
import cn.local.todo.ui.FEATURE_GUIDE_VERSION
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FeatureGuideTest {
    private val c = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var previous: AppSettings
    private var oldIdle = 0L
    private val systemValues = mutableMapOf<String, String>()
    private var definitions = ""
    private var occurrences = ""
    private var events = ""
    private var logs = ""
    @Before fun setup() = runBlocking<Unit> {
        oldIdle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
        for (key in listOf("system font_scale", "global animator_duration_scale", "global transition_animation_scale", "global window_animation_scale")) {
            systemValues[key] = device.executeShellCommand("settings get $key").trim()
            device.executeShellCommand("settings put $key 1")
        }
        c.app.repository.initialize(); previous = c.app.settings.get()
        c.app.settings.set(previous.copy(featureGuideVersion = 0, theme = "LIGHT"))
        val dao = c.app.repository.dao
        definitions = Codec.encodeToString(dao.definitions())
        occurrences = Codec.encodeToString(dao.occurrences())
        events = Codec.encodeToString(dao.events())
        logs = Codec.encodeToString(dao.logs())
    }
    @After fun restore() = runBlocking<Unit> {
        c.app.settings.set(previous)
        systemValues.forEach { (key, value) -> device.executeShellCommand(if (value == "null") "settings delete $key" else "settings put $key $value") }
        device.executeShellCommand("wm size reset"); device.executeShellCommand("wm density reset")
        Configurator.getInstance().waitForIdleTimeout = oldIdle
        device.pressHome()
    }
    private fun clear() { if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache() }
    private fun find(selector: BySelector): UiObject2? {
        clear(); return try { device.findObject(selector)?.also { it.visibleBounds } } catch (_: StaleObjectException) { null }
    }
    private fun node(selector: BySelector, timeout: Long = 18000): UiObject2 {
        val until = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < until) { find(selector)?.let { return it }; Thread.sleep(100) }
        shot("failure"); device.dumpWindowHierarchy(File(c.getExternalFilesDir(null), "qa-guide-failure.xml"))
        error("Missing $selector")
    }
    private fun tap(selector: BySelector) { val point = node(selector).visibleCenter; device.click(point.x, point.y) }
    private fun shot(name: String) { device.takeScreenshot(File(c.getExternalFilesDir(null), "qa-guide-$name.png")) }
    private fun launch() {
        c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }
    private fun phone() { device.executeShellCommand("wm size 672x1496"); device.executeShellCommand("wm density 240") }
    private fun watchAll(prefix: String) = runBlocking<Unit> {
        for (step in 1..5) {
            node(By.text("功能引导 · $step / 5"))
            assertFalse(node(By.res("guide-next")).isEnabled)
            // Programmatic tapping cannot bypass the disabled watch gate.
            tap(By.res("guide-next")); Thread.sleep(250)
            assertNotNull(find(By.text("功能引导 · $step / 5")))
            Thread.sleep(1300); shot("$prefix-step-$step-playing")
            withTimeout(18000) { while (find(By.res("guide-next"))?.isEnabled != true) {
                assertNull("Demo must not fail silently", find(By.text("重播本步骤")))
                delay(150)
            } }
            shot("$prefix-step-$step-watched")
            assertEquals(0, c.app.settings.get().featureGuideVersion)
            if (step < 5) tap(By.res("guide-next"))
        }
        assertEquals("我明白了", node(By.res("guide-next")).children.firstOrNull()?.text ?: node(By.text("我明白了")).text)
        // All animations have completed, but acknowledgement has not: no completion persisted yet.
        assertEquals(0, c.app.settings.get().featureGuideVersion)
        tap(By.text("我明白了"))
        withTimeout(8000) { while (c.app.settings.get().featureGuideVersion != FEATURE_GUIDE_VERSION) delay(80) }
        assertUntouched()
    }
    private suspend fun assertUntouched() {
        val dao = c.app.repository.dao
        assertEquals(definitions, Codec.encodeToString(dao.definitions()))
        assertEquals(occurrences, Codec.encodeToString(dao.occurrences()))
        assertEquals(events, Codec.encodeToString(dao.events()))
        assertEquals(logs, Codec.encodeToString(dao.logs()))
        assertNull(dao.occurrence("feature-guide-example"))
    }
    @Test fun phoneFullWatchAcknowledgementAndManualReplay() = runBlocking<Unit> {
        phone(); launch(); watchAll("phone")
        launch(); node(By.desc("更多")); Thread.sleep(500)
        assertNull(find(By.res("feature-guide")))
        tap(By.desc("更多")); tap(By.text("设置")); tap(By.text("关于"))
        tap(By.text("重新观看功能引导")); node(By.text("功能引导 · 1 / 5")); shot("manual-replay")
        device.pressBack()
        node(By.text("重新观看功能引导"))
        assertEquals(FEATURE_GUIDE_VERSION, c.app.settings.get().featureGuideVersion)
        launch(); node(By.desc("更多")); assertNull(find(By.res("feature-guide"))); assertUntouched()
    }
    @Test fun incompleteBackgroundAndExitRestartAtFirstStep() = runBlocking<Unit> {
        phone(); launch(); node(By.text("功能引导 · 1 / 5"))
        withTimeout(15000) { while (find(By.res("guide-next"))?.isEnabled != true) delay(100) }
        tap(By.res("guide-next")); node(By.text("功能引导 · 2 / 5"))
        device.pressHome(); Thread.sleep(400)
        c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        node(By.text("功能引导 · 1 / 5")); assertFalse(node(By.res("guide-next")).isEnabled)
        device.pressBack(); node(By.desc("更多"))
        assertEquals(0, c.app.settings.get().featureGuideVersion)
        launch(); node(By.text("功能引导 · 1 / 5")); assertUntouched()
    }
    @Test fun unfinishedUserCanAcknowledgeThroughSettingsEntry() = runBlocking<Unit> {
        phone(); launch(); node(By.text("功能引导 · 1 / 5")); device.pressBack()
        node(By.desc("更多")); tap(By.desc("更多")); tap(By.text("设置")); tap(By.text("关于"))
        tap(By.text("重新观看功能引导")); watchAll("settings-first-completion")
        launch(); node(By.desc("更多")); assertNull(find(By.res("feature-guide")))
    }
    @Test fun tabletDarkLargeFontReducedMotionCompletesAllAnchoredSteps() = runBlocking<Unit> {
        device.executeShellCommand("wm size 1920x1200"); device.executeShellCommand("wm density 240")
        device.executeShellCommand("settings put system font_scale 1.3")
        device.executeShellCommand("settings put global animator_duration_scale 0")
        device.executeShellCommand("settings put global transition_animation_scale 0")
        device.executeShellCommand("settings put global window_animation_scale 0")
        c.app.settings.set(previous.copy(featureGuideVersion = 0, theme = "DARK"))
        launch(); watchAll("tablet-dark")
        launch(); node(By.desc("更多")); assertNull(find(By.res("feature-guide")))
    }
}
