package cn.local.todo

import android.app.DownloadManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.update.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

@RunWith(AndroidJUnit4::class)
class UpdateMirrorTest {
    private val c = ApplicationProvider.getApplicationContext<Context>()
    private val scopes = mutableListOf<CoroutineScope>()
    private val managers = mutableListOf<UpdateManager>()
    private val prefs get() = c.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val release get() = UpdateRelease(BuildConfig.VERSION_CODE.toLong()+1, "1.0.2-beta3", "stable", "2026-10-12",
        listOf("镜像验证"), "${UpdatePolicy.REPOSITORY}/releases/download/v1.0.2-beta3/todo-1.0.2-beta3.apk", 10, "a".repeat(64))
    private class FakeTransfers: UpdateTransfers {
        override val requiresBackgroundVerification = false
        val urls = java.util.Collections.synchronizedList(mutableListOf<String>())
        val progress = ConcurrentHashMap<Long, TransferProgress>()
        override fun enqueue(url: String, release: UpdateRelease): Long {
            urls += url; val id = 900_000L + urls.size
            progress[id] = TransferProgress(DownloadManager.STATUS_RUNNING); return id
        }
        override fun remove(id: Long) { progress.remove(id) }
        override fun progress(id: Long) = progress[id]
        override fun open(id: Long) = ByteArrayInputStream("<html>login</html>".toByteArray())
    }
    private fun manager(fake: FakeTransfers): UpdateManager {
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO); scopes += scope
        return UpdateManager(c, { UpdateIndex(stable=release) }, scope, fake).also { managers += it }
    }
    private fun waitFor(block: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while(!block()) delay(30) }
    }
    private fun record() = UpdatePolicy.json.decodeFromString<UpdateDownload>(prefs.getString("download", null)!!)
    private fun start(fake: FakeTransfers): UpdateManager {
        val manager = manager(fake); manager.check(true)
        waitFor { manager.state.value.stage == UpdateStage.AVAILABLE }
        manager.download(); waitFor { manager.state.value.stage == UpdateStage.DOWNLOADING }
        return manager
    }
    @Before fun before() { c.app.updates.onBackground(); prefs.edit().clear().commit() }
    @After fun after() {
        managers.forEach { it.onBackground() }; scopes.forEach { it.cancel() }
        prefs.edit().clear().commit()
    }
    @Test fun githubFailureNeverStartsGiteeDownload() = runBlocking<Unit> {
        val fake=FakeTransfers(); val manager=start(fake)
        assertTrue(fake.urls.single().startsWith(UpdatePolicy.REPOSITORY))
        fake.progress[record().id]=TransferProgress(DownloadManager.STATUS_FAILED, reason=404)
        manager.refreshDownload();assertEquals(UpdateStage.FAILED,manager.state.value.stage)
        assertEquals(1,fake.urls.size);assertTrue(manager.state.value.message!!.contains("404"))
    }
    @Test fun storageFailureAndCancelKeepSingleSource() = runBlocking<Unit> {
        val fake=FakeTransfers();val manager=start(fake)
        fake.progress[record().id]=TransferProgress(DownloadManager.STATUS_FAILED, reason=DownloadManager.ERROR_INSUFFICIENT_SPACE)
        manager.refreshDownload();assertEquals(UpdateStage.FAILED,manager.state.value.stage)
        assertEquals(1,fake.urls.size);manager.cancel();waitFor { prefs.getString("download",null)==null }
        assertEquals(UpdateStage.AVAILABLE,manager.state.value.stage)
    }
    @Test fun restartMigratesRunningGiteeReceiptAndDropsOldFallback() = runBlocking<Unit> {
        val fake=FakeTransfers()
        val old=release.copy(apkUrl=release.apkUrl.replace("github.com","gitee.com"))
        fake.progress[123]=TransferProgress(DownloadManager.STATUS_RUNNING)
        prefs.edit().putString("source","GITEE").putString("download",UpdatePolicy.json.encodeToString(
            UpdateDownload(123,old,listOf(old.apkUrl,release.apkUrl),0))).commit()
        val manager=manager(fake);waitFor { fake.urls.size==1 }
        assertFalse(fake.progress.containsKey(123))
        assertEquals(listOf(release.apkUrl),fake.urls)
        assertEquals(listOf(release.apkUrl),record().urls);assertEquals(UpdateSource.GITHUB,manager.state.value.source)
        fake.progress[record().id]=TransferProgress(DownloadManager.STATUS_FAILED,reason=503)
        manager.refreshDownload();assertEquals(UpdateStage.FAILED,manager.state.value.stage);assertEquals(1,fake.urls.size)
    }
    @Test fun restartKeepsExistingGithubTransferButRemovesGiteeFallback() = runBlocking<Unit> {
        val fake=FakeTransfers();fake.progress[123]=TransferProgress(DownloadManager.STATUS_RUNNING)
        prefs.edit().putString("download",UpdatePolicy.json.encodeToString(UpdateDownload(123,release,
            listOf(release.apkUrl,release.apkUrl.replace("github.com","gitee.com")),0))).commit()
        val manager=manager(fake);waitFor { manager.state.value.stage==UpdateStage.DOWNLOADING }
        assertTrue(fake.urls.isEmpty());assertEquals(123L,record().id);assertEquals(listOf(release.apkUrl),record().urls)
    }
    @Test fun invalidApkFailsWithoutDisabledMirror() = runBlocking<Unit> {
        val fake=FakeTransfers();val manager=start(fake)
        fake.progress[record().id]=TransferProgress(DownloadManager.STATUS_SUCCESSFUL)
        manager.verifyDownloaded(record().id)
        assertEquals(UpdateStage.FAILED,manager.state.value.stage);assertEquals(1,fake.urls.size)
        assertFalse(prefs.getBoolean("verified",false))
    }
}
