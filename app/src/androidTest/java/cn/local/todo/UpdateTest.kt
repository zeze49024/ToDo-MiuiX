package cn.local.todo

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.ui.*
import cn.local.todo.update.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class UpdateTest {
    private val c = ApplicationProvider.getApplicationContext<Context>()
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val jobs = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scenario: ActivityScenario<MainActivity>? = null
    private val installedCode=BuildConfig.VERSION_CODE.toLong()
    private fun release(code: Long = installedCode+1, channel: String = "stable") = UpdateRelease(code, "1.0.2", channel, "2026-10-12",
        listOf("新增磨砂玻璃更新弹窗，显示更新内容。", "优化右滑完成与提醒体验。"),
        "${UpdatePolicy.REPOSITORY}/releases/download/v1.0.2/todo-1.0.2.apk", 60_000_000, "a".repeat(64))
    @Before fun setup() = runBlocking<Unit> {
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard")
        c.app.updates.onBackground()
        c.getSharedPreferences("app_updates", Context.MODE_PRIVATE).edit().clear().commit()
        c.app.settings.update { it.copy(featureGuideVersion = FEATURE_GUIDE_VERSION) }
    }
    @After fun cleanup() {
        jobs.cancel(); scenario?.close(); c.app.updates.onBackground()
        c.getSharedPreferences("app_updates", Context.MODE_PRIVATE).edit().clear().commit()
        device.executeShellCommand("wm size reset"); device.executeShellCommand("wm density reset")
    }
    private fun manager(index: UpdateIndex) = UpdateManager(c, { index }, jobs)
    @Test fun sourceDefaultsToGithubAndMigratesGiteeWithoutChangingBetaOrIgnoredVersions() {
        val prefs = c.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
        prefs.edit().putString("source", "GITEE").putBoolean("beta", true).putStringSet("ignored",setOf("50")).commit()
        val manager = manager(UpdateIndex(stable=release()))
        assertEquals(UpdateSource.GITHUB, manager.state.value.source)
        assertEquals("GITHUB", prefs.getString("source", null)); assertTrue(manager.state.value.includeBeta)
        assertEquals(setOf("50"),prefs.getStringSet("ignored",null))
        manager.setSource(UpdateSource.GITEE)
        assertEquals(UpdateSource.GITHUB, manager.state.value.source)
        assertEquals(UpdateSource.GITHUB, manager(UpdateIndex()).state.value.source)
    }
    @Test fun disabledGiteeAndFullSingleLineGithubNoticeSurviveReopen() {
        val manager = manager(UpdateIndex())
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { activity -> activity.setContent { TodoTheme("LIGHT") {
            Column(Modifier.fillMaxSize().padding(20.dp)) { UpdateSettings(manager) }
        } } }
        val github = device.wait(Until.findObject(By.text("GitHub 源")), 10_000)!!
        assertTrue(github.isEnabled)
        val gitee=device.findObject(By.res("update-source-GITEE")); assertNotNull(gitee)
        assertFalse(gitee.isEnabled);gitee.click();assertEquals(UpdateSource.GITHUB, manager.state.value.source)
        val notice = device.wait(Until.findObject(By.res("github-update-notice")), 10_000)!!
        val texts=notice.findObjects(By.text(GITHUB_UPDATE_NOTICE));assertEquals(1,texts.size)
        assertTrue(notice.visibleBounds.height() < 100)
        Thread.sleep(3000)
        val dir=File(c.getExternalFilesDir(null),"beta10251").apply { mkdirs() }
        device.takeScreenshot(File(dir,"update-light.png"))
        scenario!!.onActivity { activity -> activity.setContent { TodoTheme("DARK") {
            Column(Modifier.fillMaxSize().padding(20.dp)) { UpdateSettings(manager) }
        } } }
        Thread.sleep(3000);device.takeScreenshot(File(dir,"update-dark.png"))
        assertEquals(UpdateSource.GITHUB, manager(UpdateIndex()).state.value.source)
    }
    private fun waitFor(test: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while(!test()) delay(60) }
    }
    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(65536)
            while(true) { val n = stream.read(buffer); if(n == -1) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
    private fun mount(manager: UpdateManager, mode: String = "LIGHT", gate: State<Boolean>? = null) {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.onActivity { activity -> activity.setContent {
            TodoTheme(mode) {
                val haze = rememberGlassState()
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().background(Color(0xFFEFF6FF)).glassSource(haze)) {
                        repeat(30) { Text("待办背景内容 · 冰蓝玻璃效果") }
                    }
                    UpdateOverlay(manager, haze, gate?.value ?: true)
                }
            }
        } }
    }
    @Test fun ignoredVersionPersistsButManualCheckStillShowsIt() {
        val manager = manager(UpdateIndex(stable = release()))
        manager.check(); waitFor { manager.state.value.stage == UpdateStage.AVAILABLE }
        assertTrue(manager.state.value.dialog)
        manager.ignore(); assertFalse(manager.state.value.dialog)
        val reopened = manager(UpdateIndex(stable = release()))
        reopened.check(); waitFor { reopened.state.value.stage == UpdateStage.AVAILABLE }
        assertFalse(reopened.state.value.dialog)
        reopened.check(true); waitFor { reopened.state.value.stage == UpdateStage.AVAILABLE && reopened.state.value.dialog }
        val newer = manager(UpdateIndex(stable = release(installedCode+2)))
        newer.check(); waitFor { newer.state.value.stage == UpdateStage.AVAILABLE }
        assertTrue(newer.state.value.dialog)
    }
    @Test fun betaOptInPersistsAndNoDowngradeOccursWhenDisabled() {
        val index = UpdateIndex(stable = release(installedCode), beta = release(installedCode+1, "beta"))
        val manager = manager(index)
        manager.check(); waitFor { manager.state.value.stage == UpdateStage.IDLE }
        assertNull(manager.state.value.release)
        manager.setIncludeBeta(true); waitFor { manager.state.value.stage == UpdateStage.AVAILABLE }
        assertEquals("beta", manager.state.value.release!!.channel)
        val reopened = manager(index)
        assertTrue(reopened.state.value.includeBeta)
        manager.setIncludeBeta(false); waitFor { manager.state.value.stage == UpdateStage.IDLE }
        assertNull(manager.state.value.release)
    }
    @Test fun automaticNetworkErrorIsQuietManualErrorIsReadable() {
        val manager = UpdateManager(c, { error("发布渠道尚未准备好，请稍后重试") }, jobs)
        manager.check(); waitFor { manager.state.value.stage == UpdateStage.IDLE }
        assertFalse(manager.state.value.dialog); assertNull(manager.state.value.message)
        manager.check(true); waitFor { manager.state.value.stage == UpdateStage.IDLE && manager.state.value.message != null }
        assertTrue(manager.state.value.dialog)
        assertTrue(manager.state.value.message!!.contains("发布渠道"))
    }
    @Test fun glassDialogShowsNotesAndCanBeDismissed() {
        val manager = manager(UpdateIndex(stable = release()))
        mount(manager); manager.check(true)
        val heading = device.wait(Until.findObject(By.text("发现新版本")), 15_000)
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null), "update-phone.xml"))
        File(c.getExternalFilesDir(null), "update-dialog-phone.png").also { device.takeScreenshot(it) }
        assertNotNull(heading)
        assertNotNull(device.findObject(By.text("新增磨砂玻璃更新弹窗，显示更新内容。")))
        assertNotNull(device.findObject(By.text("立即更新")))
        File(c.getExternalFilesDir(null), "update-dialog-phone.png").also { device.takeScreenshot(it) }
        device.findObject(By.text("稍后")).click()
        assertTrue(device.wait(Until.gone(By.text("发现新版本")), 4000))
        assertFalse(manager.state.value.dialog)
    }
    @Test fun dialogWaitsForGuideGateAndAdaptsToTabletDarkTheme() {
        device.executeShellCommand("wm size 1600x1000"); device.executeShellCommand("wm density 160")
        val manager = manager(UpdateIndex(stable = release()))
        val gate = mutableStateOf(false)
        mount(manager, "DARK", gate); manager.check(true)
        waitFor { manager.state.value.stage == UpdateStage.AVAILABLE }
        assertNull(device.findObject(By.text("发现新版本")))
        scenario!!.onActivity { gate.value = true }
        val heading = device.wait(Until.findObject(By.text("发现新版本")), 15_000)
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null), "update-tablet.xml"))
        File(c.getExternalFilesDir(null), "update-dialog-tablet.png").also { device.takeScreenshot(it) }
        assertNotNull(heading)
        File(c.getExternalFilesDir(null), "update-dialog-tablet.png").also { device.takeScreenshot(it) }
        device.findObject(By.text("忽略此版本")).click()
        assertTrue(device.wait(Until.gone(By.text("发现新版本")), 4000))
    }
    @Test fun downloadCanBeCanceledWithoutChangingTasks() {
        val manager = manager(UpdateIndex(stable = release()))
        val before = runBlocking { c.app.repository.dao.occurrences().size }
        manager.check(true); waitFor { manager.state.value.stage == UpdateStage.AVAILABLE }
        manager.download(); waitFor { manager.state.value.stage in listOf(UpdateStage.DOWNLOADING, UpdateStage.FAILED) }
        manager.cancel(); waitFor { c.getSharedPreferences("app_updates", Context.MODE_PRIVATE).getString("download", null) == null && manager.state.value.stage == UpdateStage.AVAILABLE }
        assertEquals(UpdateStage.AVAILABLE, manager.state.value.stage)
        assertEquals(before, runBlocking { c.app.repository.dao.occurrences().size })
    }
    @Test fun installedApkCannotBeUsedAsAnUpgradeOrOtherPackage() {
        val file = File(c.applicationInfo.sourceDir)
        val r = release(installedCode).copy(versionName = BuildConfig.VERSION_NAME, sizeBytes = file.length(), sha256 =
            hash(file))
        try { UpdateApkVerifier.verify(c, file, r); fail("Must reject wrong package") }
        catch(e: IllegalArgumentException) { assertTrue(e.message!!.contains("应用标识")) }
    }
    @Test fun officialUpgradeVerifiesAndWrongSignerIsRejected() {
        val official = c.createPackageContext("cn.local.todo", Context.CONTEXT_IGNORE_SECURITY)
        val file = File(c.getExternalFilesDir(null), "stable-candidate.apk")
        val flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val old = official.packageManager.getPackageInfo(official.packageName, flags).signingInfo?.apkContentsSigners
        val next = c.packageManager.getPackageArchiveInfo(file.absolutePath, flags)?.signingInfo?.apkContentsSigners
        println("OFFICIAL_CERTIFICATES old=${old?.map { hashBytes(it.toByteArray()) }} next=${next?.map { hashBytes(it.toByteArray()) }} package=${official.packageName}")
        fun descriptor(apk: File) = release(installedCode).copy(versionName = BuildConfig.VERSION_NAME.removeSuffix("-debug"), sizeBytes = apk.length(), sha256 =
            hash(apk))
        UpdateApkVerifier.verify(official, file, descriptor(file))
        val bad = File(c.getExternalFilesDir(null), "wrong-signer.apk")
        try { UpdateApkVerifier.verify(official, bad, descriptor(bad)); fail("Must reject different signing certificate") }
        catch(e: IllegalArgumentException) { assertTrue(e.message!!.contains("签名")) }
    }
    private fun hashBytes(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
