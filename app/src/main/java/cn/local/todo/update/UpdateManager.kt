package cn.local.todo.update

import cn.local.todo.i18n.tr

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.*
import cn.local.todo.MainActivity
import cn.local.todo.R
import cn.local.todo.app
import cn.local.todo.reminder.AlarmPresentation
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File

enum class UpdateStage { IDLE, CHECKING, AVAILABLE, DOWNLOADING, VERIFYING, READY, FAILED }
data class UpdateState(val stage: UpdateStage = UpdateStage.IDLE, val release: UpdateRelease? = null,
    val bytes: Long = 0, val total: Long = 0, val message: String? = null,
    val dialog: Boolean = false, val includeBeta: Boolean = false, val autoInstall: Boolean = false,
    val source: UpdateSource = UpdateSource.GITHUB, val sourceInfo: String? = null)
@Serializable data class UpdateDownload(val id: Long, val release: UpdateRelease,
    val urls: List<String> = emptyList(), val attempt: Int = 0)

/** Process-wide coordinator. Persisted IDs belong to DownloadManager, not an Activity. */
class UpdateManager(private val context: Context, private val fetch: (suspend () -> UpdateIndex)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val transfers: UpdateTransfers = AndroidUpdateTransfers(context)) {
    private val prefs = context.getSharedPreferences("app_updates", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(UpdateState(includeBeta = prefs.getBoolean("beta", false),
        source = UpdateSource.GITHUB))
    val state = mutable.asStateFlow()
    private var polling: Job? = null
    @Volatile var foreground = false; private set
    private var checkJob: Job? = null
    private var channelRevision = 0
    private val record: UpdateDownload? get() = prefs.getString("download", null)?.let {
        runCatching { UpdatePolicy.json.decodeFromString<UpdateDownload>(it) }.getOrNull()
    }
    private val ignored: Set<Long> get() = prefs.getStringSet("ignored", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    private fun file(release: UpdateRelease) = File(context.filesDir, "updates/${release.versionCode}.apk")
    private fun saveRecord(value: UpdateDownload) {
        check(prefs.edit().putString("download", UpdatePolicy.json.encodeToString(value)).commit()) { tr("无法保存下载状态") }
    }

    init {
        prefs.edit().putString("source", UpdateSource.GITHUB.name).commit()
        scope.launch { refreshDownload() }
    }

    fun onForeground() {
        foreground = true
        polling?.cancel()
        polling = scope.launch {
            refreshDownload()
            if(mutable.value.stage == UpdateStage.READY && !prefs.getBoolean("attempted", false)) show()
            if(record == null) check(false)
            while(isActive && foreground) { delay(750); if(record != null) refreshDownload() }
        }
    }
    fun onBackground() { foreground = false; polling?.cancel(); polling = null }

    fun check(manual: Boolean = false) {
        if(record != null) { if(manual) mutable.update { it.copy(dialog = true) }; return }
        if(checkJob?.isActive == true) { if(manual) mutable.update { it.copy(dialog = true) }; return }
        val revision = channelRevision
        mutable.update { it.copy(stage = UpdateStage.CHECKING, message = null, dialog = manual || it.dialog) }
        checkJob = scope.launch {
            try {
                val fetched = fetch?.let { UpdateFetch(it(), mutable.value.source, false) } ?: UpdateClient.fetch(mutable.value.source)
                val index = fetched.index
                if(revision != channelRevision) return@launch
                val current = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                val next = UpdatePolicy.choose(index, current, Build.VERSION.SDK_INT, mutable.value.includeBeta)
                val explicit = manual || mutable.value.dialog
                mutable.update { it.copy(stage = if(next != null) UpdateStage.AVAILABLE else UpdateStage.IDLE,
                    release = next, message = if(next == null && explicit) {
                        if(fetched.fallback) tr("{0} 首选源暂不可用；{1} 备用源清单中没有更新版本" ,mutable.value.source.label,fetched.source.label)
                        else tr("当前已是所选渠道的最新版本")
                    } else null,
                    dialog = next?.let { r -> UpdatePolicy.shouldPrompt(r, explicit, ignored) } ?: explicit,
                    sourceInfo = tr("检查源：{0}{1}" ,fetched.source.label,if(fetched.fallback) tr("（备用源）") else "")) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                if(revision == channelRevision) mutable.update { it.copy(stage = UpdateStage.IDLE,
                    message = if(manual || it.dialog) (e.message?.takeIf { text -> text.any { char -> char.code > 127 } } ?: tr("无法连接更新服务，请检查网络后重试")) else null) }
            }
        }
    }

    fun setIncludeBeta(value: Boolean) {
        channelRevision++; checkJob?.cancel()
        prefs.edit().putBoolean("beta", value).apply()
        mutable.update { it.copy(includeBeta = value) }
        if(record == null) { mutable.update { it.copy(stage = UpdateStage.IDLE, release = null, dialog = false, message = null) }; check(false) }
    }
    fun setSource(source: UpdateSource) {
        if(!source.enabled) return
        // A persisted download keeps its own ordered mirrors, regardless of later settings.
        channelRevision++; checkJob?.cancel()
        prefs.edit().putString("source", source.name).apply()
        mutable.update { it.copy(source = source) }
        if(record == null) {
            mutable.update { it.copy(stage = UpdateStage.IDLE, release = null, dialog = false, message = null, sourceInfo = null) }
            check(false)
        }
    }
    fun dismiss() { mutable.update { it.copy(dialog = false) } }
    fun show() { mutable.update { it.copy(dialog = true) } }
    fun ignore() {
        mutable.value.release?.let { r -> prefs.edit().putStringSet("ignored", (ignored + r.versionCode).map { it.toString() }.toSet()).apply() }
        dismiss()
    }

    fun download() { scope.launch {
        mutex.withLock {
            if(record != null && mutable.value.stage != UpdateStage.FAILED) { show(); return@withLock }
            try {
                val release = mutable.value.release ?: return@withLock
                UpdatePolicy.validate(release)
                val current = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                require(release.versionCode > current && release.minSdk <= Build.VERSION.SDK_INT)
                File(context.filesDir, "updates").listFiles()?.forEach { it.delete() }
                enqueue(release, UpdatePolicy.downloadUrls(release, mutable.value.source), 0, true)
            } catch(e: Exception) { mutable.update { it.copy(stage = UpdateStage.FAILED, message = tr("无法开始下载，请检查存储空间和系统下载管理器后重试"), dialog = true) } }
        }
    } }

    /** Called under mutex, including after process death. Each mirror is tried at most once. */
    private fun enqueue(release: UpdateRelease, urls: List<String>, attempt: Int, dialog: Boolean) {
        require(attempt in urls.indices && urls.size <= 2)
        urls.forEach { UpdatePolicy.validate(release.copy(apkUrl = it)) }
        record?.let { transfers.remove(it.id); WorkManager.getInstance(context).cancelUniqueWork(workName(it.id)) }
        val external = context.getExternalFilesDir("updates") ?: error(tr("下载存储不可用"))
        external.mkdirs()
        external.listFiles()?.filter { it.extension == "apk" }?.forEach { it.delete() }
        val id = transfers.enqueue(urls[attempt], release)
        try { saveRecord(UpdateDownload(id, release, urls, attempt)) }
        catch(e: Exception) { transfers.remove(id); throw e }
        prefs.edit().putBoolean("verified", false).putBoolean("attempted", false).putBoolean("auto", false).remove("failure").commit()
        val label = if(Uri.parse(urls[attempt]).host == "gitee.com") "Gitee" else "GitHub"
        mutable.update { it.copy(stage = UpdateStage.DOWNLOADING, release = release, bytes = 0, total = release.sizeBytes,
            message = if(attempt > 0) tr("首选下载源不可用，已自动切换到 {0} 备用源" ,label) else null,
            dialog = dialog || it.dialog, autoInstall = false, sourceInfo = tr("下载源：{0}{1}" ,label,if(attempt > 0) tr("（备用源）") else "")) }
        scheduleVerification(id)
    }

    private fun downloadFailed(r: UpdateDownload, reason: Int) {
        val retryable = reason in listOf(DownloadManager.ERROR_HTTP_DATA_ERROR, DownloadManager.ERROR_UNHANDLED_HTTP_CODE,
            DownloadManager.ERROR_TOO_MANY_REDIRECTS, DownloadManager.ERROR_UNKNOWN) || reason in 400..599
        if(retryable && r.attempt + 1 in r.urls.indices) {
            try { enqueue(r.release, r.urls, r.attempt + 1, mutable.value.dialog); return }
            catch(_: Exception) { /* Preserve a readable failure and allow explicit retry. */ }
        }
        val explanation = when(reason) {
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> tr("存储空间不足，请清理后重试")
            DownloadManager.ERROR_DEVICE_NOT_FOUND -> tr("下载存储不可用，请检查后重试")
            in 400..599 -> tr("下载源返回 HTTP {0}，请检查发行版附件或稍后重试" ,reason)
            else -> tr("下载失败（系统错误 {0}），请检查网络后重试" ,reason)
        }
        failure(r, explanation)
    }

    fun cancel() { scope.launch { mutex.withLock {
        record?.let { r -> transfers.remove(r.id); WorkManager.getInstance(context).cancelUniqueWork(workName(r.id)); file(r.release).delete() }
        prefs.edit().remove("download").remove("verified").remove("attempted").remove("failure").commit()
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        mutable.update { it.copy(stage = if(it.release != null) UpdateStage.AVAILABLE else UpdateStage.IDLE, bytes = 0, message = tr("下载已取消"), autoInstall = false) }
    } } }

    /** Existing download receipts must not resurrect Gitee after an upgrade or worker restart. */
    private fun activeRecord(): UpdateDownload? {
        val r = record ?: return null
        if(r.release.versionCode <= context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode) return r
        if(prefs.getBoolean("verified", false) && file(r.release).isFile) return r
        val urls = UpdatePolicy.downloadUrls(r.release, UpdateSource.GITHUB)
        val active = r.urls.getOrNull(r.attempt) ?: r.release.apkUrl
        val normalized = r.copy(release = r.release.copy(apkUrl = urls.single()), urls = urls, attempt = 0)
        if(active != urls.single()) {
            enqueue(normalized.release, urls, 0, false)
            return null
        }
        if(normalized != r) saveRecord(normalized)
        return normalized
    }

    suspend fun refreshDownload() = mutex.withLock {
        val r = activeRecord() ?: return@withLock
        val current = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        if(r.release.versionCode <= current) {
            transfers.remove(r.id); file(r.release).delete()
            prefs.edit().remove("download").remove("verified").remove("attempted").remove("failure").commit()
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            mutable.update { UpdateState(includeBeta = it.includeBeta, source = it.source) }; return@withLock
        }
        if(prefs.getBoolean("verified", false) && file(r.release).isFile) {
            mutable.update { it.copy(stage = UpdateStage.READY, release = r.release, total = r.release.sizeBytes,
                bytes = r.release.sizeBytes, autoInstall = prefs.getBoolean("auto", false) && !prefs.getBoolean("attempted", false)) }
            return@withLock
        }
        prefs.getString("failure", null)?.let { failure(r, it); return@withLock }
        try {
                val progress = transfers.progress(r.id) ?: run { failure(r, tr("下载记录已丢失，请重新下载")); return@withLock }
                val status = progress.status
                val bytes = progress.bytes
                when(status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        mutable.update { it.copy(stage = UpdateStage.VERIFYING, release = r.release, bytes = bytes, total = r.release.sizeBytes) }
                        scheduleVerification(r.id)
                        if(foreground) scope.launch { verifyDownloaded(r.id) }
                    }
                    DownloadManager.STATUS_FAILED -> downloadFailed(r, progress.reason)
                    else -> mutable.update { it.copy(stage = UpdateStage.DOWNLOADING, release = r.release, bytes = bytes,
                        total = r.release.sizeBytes, message = if(status == DownloadManager.STATUS_PAUSED) tr("等待网络或系统恢复下载") else null,
                        sourceInfo = tr("下载源：{0}{1}" ,if(Uri.parse(r.urls.getOrNull(r.attempt) ?: r.release.apkUrl).host == "gitee.com") "Gitee" else "GitHub",if(r.attempt > 0) tr("（备用源）") else "")) }
                }
        } catch(e: Exception) { failure(r, tr("无法读取下载进度，请重试")) }
    }

    /** Also runs after process death, via a persisted WorkManager job or the system completion broadcast. */
    suspend fun verifyDownloaded(id: Long): Boolean = mutex.withLock {
        val r = activeRecord()?.takeIf { it.id == id } ?: return@withLock true
        if(prefs.getBoolean("verified", false) && file(r.release).isFile) return@withLock true
        val progress = transfers.progress(id) ?: run { failure(r, tr("下载记录已丢失，请重新下载")); return@withLock true }
        if(progress.status == DownloadManager.STATUS_FAILED) {
            downloadFailed(r, progress.reason); return@withLock true
        }
        if(progress.status != DownloadManager.STATUS_SUCCESSFUL) return@withLock false
        val destination = file(r.release)
        val temporary = File(destination.parentFile, "${r.release.versionCode}.part")
        var bytesVerified = false
        try {
            mutable.update { it.copy(stage = UpdateStage.VERIFYING, release = r.release) }
            destination.parentFile!!.mkdirs()
            transfers.open(id).use { input ->
                temporary.outputStream().use { output -> UpdatePolicy.copyVerified(input, output, r.release) }
            }
            bytesVerified = true
            UpdateApkVerifier.verify(context, temporary, r.release)
            check(temporary.renameTo(destination)) { tr("无法保存安装包") }
            check(prefs.edit().putBoolean("verified", true).putBoolean("auto", foreground && !AlarmPresentation.isAlarmVisible()).commit())
            mutable.update { it.copy(stage = UpdateStage.READY, release = r.release, bytes = r.release.sizeBytes,
                total = r.release.sizeBytes, message = null, autoInstall = prefs.getBoolean("auto", false) && !prefs.getBoolean("attempted", false), dialog = foreground || it.dialog) }
            notifyReady(r.release)
        } catch(e: Exception) {
            temporary.delete(); destination.delete(); transfers.remove(id)
            if(!bytesVerified && r.attempt + 1 in r.urls.indices) {
                try { enqueue(r.release, r.urls, r.attempt + 1, mutable.value.dialog); return@withLock true }
                catch(_: Exception) { /* All sources still require complete verification. */ }
            }
            failure(r, e.message ?: tr("安装包校验失败，请重新下载"))
        }
        true
    }

    private fun failure(r: UpdateDownload, message: String) {
        prefs.edit().putString("failure", message).commit()
        mutable.update { it.copy(stage = UpdateStage.FAILED, release = r.release, message = message, autoInstall = false) }
    }
    private fun workName(id: Long) = "verify-update-$id"
    fun scheduleVerification(id: Long, completed: Boolean = false) {
        if(!transfers.requiresBackgroundVerification) return
        if(record?.id != id) return
        WorkManager.getInstance(context).enqueueUniqueWork(workName(id), if(completed) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<VerifyUpdateWorker>().setInputData(workDataOf("downloadId" to id))
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, java.util.concurrent.TimeUnit.SECONDS).build())
    }
    fun markInstallAttempted() {
        prefs.edit().putBoolean("attempted", true).commit()
        mutable.update { it.copy(autoInstall = false, dialog = false) }
    }
    fun requestInstall() {
        prefs.edit().putBoolean("auto", true).putBoolean("attempted", false).commit()
        mutable.update { it.copy(dialog = true, autoInstall = true) }
    }
    suspend fun installationIntent(): Intent = mutex.withLock {
        val r = record ?: error(tr("请先下载更新"))
        check(prefs.getBoolean("verified", false)) { tr("安装包尚未完成校验") }
        try { UpdateApkVerifier.verify(context, file(r.release), r.release) }
        catch(e: Exception) {
            file(r.release).delete(); prefs.edit().putBoolean("verified", false).commit()
            failure(r, e.message ?: tr("安装包校验失败，请重新下载"))
            throw e
        }
        Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", file(r.release)),
            "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    fun installationError(message: String) { mutable.update { it.copy(message = message, dialog = true, autoInstall = false) } }

    private fun notifyReady(release: UpdateRelease) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("app_updates", tr("应用更新"), NotificationManager.IMPORTANCE_DEFAULT))
        val intent = Intent(context, MainActivity::class.java).putExtra("installUpdate", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, NOTIFICATION_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(context, "app_updates")
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(tr("待办 {0} 已下载" ,release.versionName))
            .setContentText(tr("校验通过，点击安装更新")).setContentIntent(pending).setAutoCancel(true).build()) }
    }
    companion object { const val NOTIFICATION_ID = 1040101 }
}

class VerifyUpdateWorker(context: Context, params: WorkerParameters): CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if(applicationContext.app.updates.verifyDownloaded(inputData.getLong("downloadId", -1))) Result.success() else Result.retry()
    } catch(e: CancellationException) { throw e } catch(e: Exception) { Result.retry() }
}
