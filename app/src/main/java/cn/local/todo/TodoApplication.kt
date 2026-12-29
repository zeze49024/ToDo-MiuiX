package cn.local.todo

import android.app.Application
import android.content.Context
import android.os.UserManager
import androidx.room.Room
import androidx.work.*
import cn.local.todo.data.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.collectLatest

class TodoApplication: Application(), androidx.work.Configuration.Provider {
    // A process first created by a direct-boot receiver may not have run Startup's provider.
    // Let WorkManager initialize on demand once credential storage is available.
    override val workManagerConfiguration get()=androidx.work.Configuration.Builder().build()
    val updates by lazy { cn.local.todo.update.UpdateManager(this) }
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    // A process can first start in direct boot. The first unlocked sync page
    // must also be able to start recovery, rather than await an unstarted gate.
    val syncHistoryRecovery by lazy {scope.async {
        runCatching {
            database.dao().pruneSyncHistory(System.currentTimeMillis()-cn.local.todo.sync.SyncHistoryPolicy.RETENTION)
            database.dao().syncHistory().forEach {row->val record=row.record();if(record.active) database.dao().put(cn.local.todo.sync.SyncHistoryPolicy.recovered(record).row())}
        }.onFailure {android.util.Log.e("Todo","Sync history recovery failed",it)}
        Unit
    }}
    val database by lazy { Room.databaseBuilder(this,TodoDatabase::class.java,"todo.db").addMigrations(Migration1To2,Migration2To3,Migration3To4,Migration4To5,Migration5To6,Migration6To7,Migration7To8).build() }
    val focus by lazy {cn.local.todo.focus.FocusManager(this)}
    val settings by lazy { SettingsStore(this) }
    val repository by lazy { TodoRepository(this,database,settings).also { it.scheduler=ReminderScheduler(this,it) } }
    override fun onCreate() {
        super.onCreate();cn.local.todo.i18n.Localizer.initialize(this);Notifications.channels(this);Notifications.installPrivacy(this);AlarmPresentation.install(this)
        scope.launch {cn.local.todo.i18n.Localizer.changes.collectLatest {
            runCatching {
                Notifications.channels(this@TodoApplication)
                if(getSystemService(UserManager::class.java).isUserUnlocked) {
                    focus.refreshNotification()
                    Notifications.refreshLanguage(this@TodoApplication)
                    RingingService.refresh(this@TodoApplication)
                    cn.local.todo.widget.refreshWidgets(this@TodoApplication)
                }
            }.onFailure {android.util.Log.e("Todo","Language surfaces refresh failed",it)}
        }}
        if(getSystemService(UserManager::class.java).isUserUnlocked) {
            scope.launch {runCatching {focus.reconcile()}.onFailure {android.util.Log.e("Todo","Focus recovery failed",it)}}
            scope.launch { runCatching { settings.reconcileMaterial() }.onFailure { android.util.Log.e("Todo","Material compatibility synchronization failed",it) } }
            scope.launch { runCatching { settings.reconcileLogo() }.onFailure { android.util.Log.e("Todo","Launcher icon synchronization failed",it) } }
            scope.launch { runCatching { repository.initialize() }.onFailure { android.util.Log.e("Todo","Initialization failed",it) } }
            syncHistoryRecovery
            WorkManager.getInstance(this).enqueueUniquePeriodicWork("maintenance",ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<MaintenanceWorker>(6,TimeUnit.HOURS).build())
        }
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        cn.local.todo.i18n.Localizer.refresh()
        if(getSystemService(UserManager::class.java).isUserUnlocked) scope.launch { cn.local.todo.widget.refreshWidgets(this@TodoApplication) }
    }
}
val Context.app: TodoApplication get() = applicationContext as TodoApplication
class MaintenanceWorker(context: Context,params: WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result = try {
        val repo=applicationContext.app.repository;repo.purgeExpiredTrash();repo.reconcile();repo.dao.pruneSyncHistory(System.currentTimeMillis()-cn.local.todo.sync.SyncHistoryPolicy.RETENTION);AttachmentStore(applicationContext).collectOrphans(repo);Result.success()
    } catch(e:Exception) { Result.retry() }
}
