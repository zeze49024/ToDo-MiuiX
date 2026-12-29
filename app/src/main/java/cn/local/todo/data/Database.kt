package cn.local.todo.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import cn.local.todo.domain.*

@Serializable @Entity(tableName="definitions")
data class Definition(@PrimaryKey val id: String, val content: String, val version: Int = 1, val active: Boolean = true,
    val effectiveFrom: String? = null, val effectiveUntil: String? = null, val created: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue="NULL") val focusSeriesId: String? = null) {
    fun task() = Codec.decodeFromString<TaskContent>(content)
}
@Serializable @Entity(tableName="occurrences", indices=[Index(value=["definitionId","occurrenceKey"], unique=true),Index(value=["state","due"]),Index(value=["search"])])
data class Occurrence(@PrimaryKey val id: String, val definitionId: String, val occurrenceKey: String,
    val content: String, val search: String, val due: Long?, val date: String?, val priority: Int,
    val category: String, val state: String = "OPEN", val ended: Long? = null,
    val version: Int = 1, val paused: Boolean = false, val snoozeUntil: Long? = null, val created: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue="0") val pinned: Boolean = false) {
    fun task() = Codec.decodeFromString<TaskContent>(content)
    companion object {
        fun create(definition: Definition, task: TaskContent, key: String) = Occurrence(newId(),definition.id,key,
            Codec.encodeToString(task),(task.title+"\n"+task.note).lowercase(),task.dueMillis(),task.date,task.priority,task.category)
    }
}
@Serializable @Entity(tableName="events",indices=[Index(value=["state","fireAt"]),Index(value=["occurrenceId"])])
data class ReminderEvent(@PrimaryKey val id: String, val occurrenceId: String, val version: Int,
    val fireAt: Long, val mode: String, val kind: String = "POINT", val state: String = "PLANNED",
    val elapsedAt: Long? = null, val boot: Int? = null, val error: String? = null)
@Serializable @Entity(tableName="calendars") data class CalendarEntity(@PrimaryKey val year: Int, val data: String)
@Serializable @Entity(tableName="action_log") data class ActionLog(@PrimaryKey val id: String = newId(), val occurrenceId: String, val action: String, val at: Long = System.currentTimeMillis())
@Entity(tableName="schedule_operations") data class ScheduleOperation(@PrimaryKey val id: Int = 1, val at: Long = System.currentTimeMillis(), val error: String? = null)
@Entity(tableName="restore_settings") data class RestoreSettings(@PrimaryKey val id: Int = 1,val data: String)

@Serializable @Entity(tableName="trash",indices=[Index(value=["expiresAt"])])
data class TrashEntry(@PrimaryKey val occurrenceId: String,val original: String,val deletedAt: Long,val expiresAt: Long) {
    fun before()=Codec.decodeFromString<Occurrence>(original)
}
/** Only a recurrence key, never task content, survives erasure to prevent regeneration. */
@Serializable @Entity(tableName="retired_occurrences",primaryKeys=["definitionId","occurrenceKey"])
data class RetiredOccurrence(val definitionId: String,val occurrenceKey: String)
@Entity(tableName="erasure_jobs") data class ErasureJob(@PrimaryKey val id: String,val data: String)
@Entity(tableName="occurrence_filter", foreignKeys=[ForeignKey(entity=Occurrence::class,parentColumns=["id"],childColumns=["occurrenceId"],onDelete=ForeignKey.CASCADE)])
data class OccurrenceFilter(@PrimaryKey val occurrenceId: String,val tags: String,val repeating: Boolean,val scheduled: Boolean,val startDate: String?,val reminderMode: String?) {
    companion object {
        fun from(item: Occurrence): OccurrenceFilter {
            val task=item.task()
            return OccurrenceFilter(item.id,task.tags.distinct().joinToString("") { tagToken(it) },task.repeat.kind!=RepeatKind.NONE,task.kind!=TimeKind.NONE,task.startDate.takeIf { task.kind==TimeKind.RANGE },task.mode.name.takeIf { task.kind!=TimeKind.NONE && task.reminders.isNotEmpty() })
        }
    }
}

data class PersonalCounts(val unfinished: Int,val completed: Int,val overdue: Int)
data class TaskFocusTotals(val duration: Long,val completed: Int,val records: Int)

@Entity(tableName="sync_meta") data class SyncMeta(@PrimaryKey val key: String,val value: String)

@Dao interface TodoDao {
    @Upsert suspend fun put(item: cn.local.todo.sync.SyncHistoryRow)
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun putHistoryChanges(items: List<cn.local.todo.sync.SyncHistoryChange>)
    @Query("SELECT * FROM sync_history WHERE at>=:from ORDER BY at DESC,id") fun observeSyncHistory(from: Long): Flow<List<cn.local.todo.sync.SyncHistoryRow>>
    @Query("SELECT * FROM sync_history") suspend fun syncHistory(): List<cn.local.todo.sync.SyncHistoryRow>
    @Query("SELECT * FROM sync_history_changes WHERE historyId=:id ORDER BY seq LIMIT :limit") fun observeSyncHistoryChanges(id: String,limit: Int): Flow<List<cn.local.todo.sync.SyncHistoryChange>>
    @Query("SELECT count(*) FROM sync_history_changes WHERE historyId=:id AND direction=:direction") fun observeSyncHistoryCount(id: String,direction: String): Flow<Int>
    @Query("DELETE FROM sync_history WHERE id=:id") suspend fun deleteSyncHistory(id: String)
    @Query("DELETE FROM sync_history WHERE at<:from") suspend fun pruneSyncHistory(from: Long)
    @Query("DELETE FROM sync_history") suspend fun clearSyncHistory()
    @Query("SELECT * FROM focus_timer WHERE id=1") fun observeFocus(): Flow<cn.local.todo.focus.FocusTimerRow?>
    @Query("SELECT * FROM focus_timer WHERE id=1") suspend fun focus(): cn.local.todo.focus.FocusTimerRow?
    @Upsert suspend fun put(item: cn.local.todo.focus.FocusTimerRow)
    @Insert(onConflict=OnConflictStrategy.IGNORE) suspend fun put(item: cn.local.todo.focus.FocusRecordRow)
    @Query("SELECT * FROM focus_records ORDER BY ended DESC,id LIMIT :limit") fun observeFocusRecords(limit: Int): Flow<List<cn.local.todo.focus.FocusRecordRow>>
    @Query("SELECT * FROM focus_records WHERE ended>=:from ORDER BY ended DESC") fun observeFocusSince(from: Long): Flow<List<cn.local.todo.focus.FocusRecordRow>>
    @Query("SELECT * FROM focus_records ORDER BY ended DESC,id") suspend fun focusRecords(): List<cn.local.todo.focus.FocusRecordRow>
    @Query("SELECT * FROM focus_records WHERE taskId=:taskId OR (:series=1 AND seriesId=:seriesId) ORDER BY ended DESC,id LIMIT :limit")
    fun observeTaskFocus(taskId: String,seriesId: String,series: Boolean,limit: Int=100000): Flow<List<cn.local.todo.focus.FocusRecordRow>>
    @Query("SELECT COALESCE(SUM(duration),0) AS duration, COALESCE(SUM(CASE WHEN completed=1 THEN 1 ELSE 0 END),0) AS completed, COUNT(*) AS records FROM focus_records WHERE taskId=:taskId OR (:series=1 AND seriesId=:seriesId)")
    fun observeTaskFocusTotals(taskId: String,seriesId: String,series: Boolean): Flow<TaskFocusTotals>
    @Query("SELECT * FROM occurrences WHERE id=:id") fun observeOccurrence(id: String): Flow<Occurrence?>
    @Query("DELETE FROM focus_records") suspend fun clearFocusRecords()
    @Query("SELECT DISTINCT category FROM occurrences WHERE state!='DELETED' AND category!=''") fun observeCategories(): Flow<List<String>>
    @Query("SELECT DISTINCT f.tags FROM occurrence_filter f JOIN occurrences o ON o.id=f.occurrenceId WHERE o.state!='DELETED'") fun observeTagTokens(): Flow<List<String>>
    @Query("SELECT DISTINCT f.reminderMode FROM occurrence_filter f JOIN occurrences o ON o.id=f.occurrenceId WHERE o.state='OPEN' AND o.paused=0 AND f.reminderMode IS NOT NULL") fun observeReminderModes(): Flow<List<String>>
    @RawQuery(observedEntities=[Occurrence::class,OccurrenceFilter::class])
    fun observeMatching(query: androidx.sqlite.db.SupportSQLiteQuery): Flow<List<Occurrence>>
    @RawQuery(observedEntities=[Occurrence::class,OccurrenceFilter::class])
    fun observeMatchingCount(query: androidx.sqlite.db.SupportSQLiteQuery): Flow<Int>
    @Upsert suspend fun putFilter(item: OccurrenceFilter)
    @Upsert suspend fun putOccurrence(item: Occurrence)
    @Transaction suspend fun put(item: Occurrence) { putOccurrence(item);putFilter(OccurrenceFilter.from(item)) }
    @Query("SELECT * FROM sync_meta") suspend fun syncMeta(): List<SyncMeta>
    @Query("SELECT * FROM sync_meta WHERE `key`=:key") suspend fun syncMeta(key: String): SyncMeta?
    @Upsert suspend fun put(item: SyncMeta)
    @Query("DELETE FROM sync_meta WHERE `key`=:key") suspend fun eraseSyncMeta(key: String)
    @Query("DELETE FROM sync_meta") suspend fun clearSyncMeta()
    @Query("SELECT * FROM occurrences WHERE state != 'DELETED' AND (:state = '' OR state = :state) AND (:q = '' OR instr(search,:q)>0) AND (:category = '' OR category = :category) AND (:priority < 0 OR priority = :priority) ORDER BY CASE WHEN pinned=1 AND state='OPEN' THEN 0 ELSE 1 END, CASE WHEN due IS NULL THEN 1 ELSE 0 END, due, created LIMIT :limit")
    fun observe(q: String = "",state: String = "",category: String = "",priority: Int = -1,limit: Int = 1000): Flow<List<Occurrence>>
    @Query("SELECT * FROM occurrences WHERE id = :id") suspend fun occurrence(id: String): Occurrence?
    @Query("SELECT * FROM occurrences WHERE id IN (:ids)") suspend fun occurrencesByIds(ids: List<String>): List<Occurrence>
    @Query("SELECT * FROM definitions WHERE id = :id") suspend fun definition(id: String): Definition?
    @Query("SELECT * FROM occurrences") suspend fun occurrences(): List<Occurrence>
    @Query("SELECT * FROM occurrences WHERE definitionId = :id") suspend fun occurrencesForDefinition(id: String): List<Occurrence>
    @Query("SELECT occurrenceKey FROM occurrences WHERE definitionId = :id") suspend fun occurrenceKeys(id: String): List<String>
    @Query("SELECT occurrenceKey FROM retired_occurrences WHERE definitionId=:id") suspend fun retiredKeys(id: String): List<String>
    @Query("SELECT * FROM erasure_jobs") suspend fun erasureJobs(): List<ErasureJob>
    @Upsert suspend fun put(item: ErasureJob)
    @Query("DELETE FROM erasure_jobs WHERE id=:id") suspend fun eraseJob(id: String)
    @Query("SELECT * FROM retired_occurrences") suspend fun retired(): List<RetiredOccurrence>
    @Upsert suspend fun put(item: RetiredOccurrence)
    @Upsert suspend fun put(item: TrashEntry)
    @Query("SELECT * FROM trash ORDER BY deletedAt DESC") fun observeTrash(): Flow<List<TrashEntry>>
    @Query("SELECT * FROM trash ORDER BY deletedAt DESC") suspend fun trash(): List<TrashEntry>
    @Query("SELECT * FROM trash WHERE occurrenceId=:id") suspend fun trash(id: String): TrashEntry?
    @Query("DELETE FROM trash WHERE occurrenceId=:id") suspend fun deleteTrash(id: String)
    @Query("DELETE FROM trash") suspend fun clearTrash()
    @Query("DELETE FROM retired_occurrences") suspend fun clearRetired()
    @Query("DELETE FROM retired_occurrences WHERE definitionId=:id") suspend fun deleteRetired(id: String)
    @Query("DELETE FROM occurrences WHERE id=:id") suspend fun eraseOccurrence(id: String)
    @Query("DELETE FROM definitions WHERE id=:id") suspend fun eraseDefinition(id: String)
    @Query("DELETE FROM events WHERE occurrenceId=:id") suspend fun eraseEvents(id: String)
    @Query("DELETE FROM action_log WHERE occurrenceId=:id") suspend fun eraseLogs(id: String)
    @Query("SELECT count(CASE WHEN state='OPEN' THEN 1 END) AS unfinished, count(CASE WHEN state='COMPLETED' THEN 1 END) AS completed, count(CASE WHEN state='OPEN' AND due<:now THEN 1 END) AS overdue FROM occurrences")
    fun observePersonalCounts(now: Long): Flow<PersonalCounts>
    @Query("SELECT ended FROM occurrences WHERE state='COMPLETED' AND ended>=:from AND ended<:until")
    fun observeCompletionTimes(from: Long,until: Long): Flow<List<Long>>
    @Query("SELECT * FROM occurrences WHERE state='COMPLETED' AND ended>=:from AND ended<:until ORDER BY ended DESC,id LIMIT :limit")
    fun observeCompletedOnDay(from: Long,until: Long,limit: Int): Flow<List<Occurrence>>
    @Query("SELECT * FROM definitions") suspend fun definitions(): List<Definition>
    @Query("SELECT * FROM calendars") suspend fun calendars(): List<CalendarEntity>
    @Query("SELECT * FROM action_log") suspend fun logs(): List<ActionLog>
    @Query("SELECT * FROM events") suspend fun events(): List<ReminderEvent>
    @Query("SELECT * FROM events WHERE id = :id") suspend fun event(id: String): ReminderEvent?
    @Query("SELECT * FROM events WHERE state IN ('PLANNED','REGISTERED') ORDER BY fireAt") suspend fun pending(): List<ReminderEvent>
    @Query("SELECT e.* FROM events e INNER JOIN occurrences o ON e.occurrenceId = o.id WHERE e.state IN ('PLANNED','REGISTERED') AND o.state='OPEN' AND o.paused=0 AND o.version=e.version ORDER BY e.fireAt") suspend fun pendingAlive(): List<ReminderEvent>
    @Query("SELECT EXISTS(SELECT 1 FROM events WHERE occurrenceId=:id AND kind='OVERDUE' AND state IN ('PLANNED','REGISTERED'))") suspend fun hasOverdue(id: String): Boolean
    @Query("SELECT * FROM events WHERE occurrenceId=:id") suspend fun eventsForOccurrence(id: String): List<ReminderEvent>
    @Query("SELECT * FROM events WHERE state = 'RINGING' ORDER BY fireAt") suspend fun ringing(): List<ReminderEvent>
    @Query("UPDATE events SET state = :state, error = :error WHERE id = :id") suspend fun eventState(id: String,state: String,error: String? = null)
    @Query("UPDATE events SET state = 'CANCELLED' WHERE occurrenceId = :id AND state IN ('PLANNED','REGISTERED','DISPATCHING','RINGING','NOTIFIED')") suspend fun cancelEvents(id: String)
    @Query("DELETE FROM events WHERE kind = 'OVERDUE' AND occurrenceId = :id AND state IN ('PLANNED','REGISTERED')") suspend fun clearOverdue(id: String)
    @Query("SELECT * FROM occurrences WHERE state = 'OPEN' ORDER BY due") suspend fun open(): List<Occurrence>
    @Query("SELECT * FROM occurrences WHERE state='OPEN' AND (date<=:today OR due IS NULL) ORDER BY CASE WHEN due IS NULL THEN 1 ELSE 0 END, due LIMIT 5") suspend fun widgetRows(today: String): List<Occurrence>
    @Query("SELECT count(*) FROM occurrences WHERE state='OPEN' AND date=:today") suspend fun todayCount(today: String): Int
    @Query("SELECT count(*) FROM occurrences WHERE state='OPEN' AND due<:now") suspend fun overdueCount(now: Long): Int
    @Upsert suspend fun put(item: Definition)
    @Upsert suspend fun put(item: ReminderEvent)
    @Upsert suspend fun put(item: CalendarEntity)
    @Insert suspend fun log(item: ActionLog)
    @Upsert suspend fun dirty(item: ScheduleOperation = ScheduleOperation())
    @Query("DELETE FROM schedule_operations") suspend fun clean()
    @Query("SELECT * FROM schedule_operations LIMIT 1") suspend fun operation(): ScheduleOperation?
    @Query("DELETE FROM definitions") suspend fun clearDefinitions()
    @Query("DELETE FROM occurrences") suspend fun clearOccurrences()
    @Query("DELETE FROM events") suspend fun clearEvents()
    @Query("DELETE FROM calendars") suspend fun clearCalendars()
    @Query("DELETE FROM action_log") suspend fun clearLogs()
    @Upsert suspend fun put(item: RestoreSettings)
    @Query("SELECT * FROM restore_settings LIMIT 1") suspend fun restoreSettings(): RestoreSettings?
    @Query("DELETE FROM restore_settings") suspend fun clearRestoreSettings()
    @Query("SELECT * FROM attachment_origins") suspend fun attachmentOrigins(): List<AttachmentOrigin>
    @Upsert suspend fun put(item: AttachmentOrigin)
    @Query("DELETE FROM attachment_origins") suspend fun clearAttachmentOrigins()
    @Query("SELECT * FROM attachment_bin") suspend fun attachmentBin(): List<AttachmentBinEntry>
    @Upsert suspend fun put(item: AttachmentBinEntry)
    @Query("DELETE FROM attachment_bin WHERE id=:id") suspend fun eraseAttachmentBin(id: String)
    @Query("DELETE FROM attachment_bin") suspend fun clearAttachmentBin()
}
@Database(entities=[Definition::class,Occurrence::class,ReminderEvent::class,CalendarEntity::class,ActionLog::class,ScheduleOperation::class,RestoreSettings::class,TrashEntry::class,RetiredOccurrence::class,ErasureJob::class,SyncMeta::class,OccurrenceFilter::class,AttachmentOrigin::class,AttachmentBinEntry::class,cn.local.todo.focus.FocusTimerRow::class,cn.local.todo.focus.FocusRecordRow::class,cn.local.todo.sync.SyncHistoryRow::class,cn.local.todo.sync.SyncHistoryChange::class],version=8,exportSchema=true)
abstract class TodoDatabase: RoomDatabase() { abstract fun dao(): TodoDao }
val Migration7To8=object: androidx.room.migration.Migration(7,8) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_history (id TEXT NOT NULL PRIMARY KEY, at INTEGER NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_history_at ON sync_history(at)")
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_history_changes (historyId TEXT NOT NULL, seq INTEGER NOT NULL, direction TEXT NOT NULL, kind TEXT NOT NULL, action TEXT NOT NULL, title TEXT NOT NULL, PRIMARY KEY(historyId,seq), FOREIGN KEY(historyId) REFERENCES sync_history(id) ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_history_changes_historyId ON sync_history_changes(historyId)")
        db.execSQL("ALTER TABLE definitions ADD COLUMN focusSeriesId TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE focus_records ADD COLUMN taskId TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE focus_records ADD COLUMN seriesId TEXT DEFAULT NULL")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_focus_records_taskId ON focus_records(taskId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_focus_records_seriesId ON focus_records(seriesId)")
        db.query("SELECT id,payload FROM focus_records").use { rows -> while(rows.moveToNext()) {
            val record=Codec.decodeFromString<cn.local.todo.focus.FocusRecord>(rows.getString(1))
            db.execSQL("UPDATE focus_records SET taskId=?, seriesId=(SELECT definitionId FROM occurrences WHERE id=?) WHERE id=?",arrayOf(record.taskId,record.taskId,rows.getString(0)))
        } }
    }
}
val Migration6To7=object: androidx.room.migration.Migration(6,7) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS focus_timer (id INTEGER NOT NULL PRIMARY KEY, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS focus_records (id TEXT NOT NULL PRIMARY KEY, ended INTEGER NOT NULL, duration INTEGER NOT NULL, completed INTEGER NOT NULL, payload TEXT NOT NULL)")
    }
}
val Migration5To6=object: androidx.room.migration.Migration(5,6) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS attachment_origins (attachmentId TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, acquiredAt INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS attachment_bin (id TEXT NOT NULL PRIMARY KEY, sha256 TEXT NOT NULL, links TEXT NOT NULL, deletedAt INTEGER NOT NULL, expiresAt INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_attachment_bin_expiresAt ON attachment_bin (expiresAt)")
    }
}
val Migration1To2=object: androidx.room.migration.Migration(1,2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("ALTER TABLE occurrences ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0") }
}

val Migration2To3=object: androidx.room.migration.Migration(2,3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS trash (occurrenceId TEXT NOT NULL PRIMARY KEY, original TEXT NOT NULL, deletedAt INTEGER NOT NULL, expiresAt INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS erasure_jobs (id TEXT NOT NULL PRIMARY KEY, data TEXT NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_trash_expiresAt ON trash (expiresAt)")
        db.execSQL("CREATE TABLE IF NOT EXISTS retired_occurrences (definitionId TEXT NOT NULL, occurrenceKey TEXT NOT NULL, PRIMARY KEY(definitionId,occurrenceKey))")
    }
}

val Migration3To4=object: androidx.room.migration.Migration(3,4) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) { db.execSQL("CREATE TABLE IF NOT EXISTS sync_meta (`key` TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)") }
}

val Migration4To5=object: androidx.room.migration.Migration(4,5) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS occurrence_filter (occurrenceId TEXT NOT NULL PRIMARY KEY, tags TEXT NOT NULL, repeating INTEGER NOT NULL, scheduled INTEGER NOT NULL, startDate TEXT, reminderMode TEXT, FOREIGN KEY(occurrenceId) REFERENCES occurrences(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.query("SELECT id,content FROM occurrences").use { cursor ->
            while(cursor.moveToNext()) {
                val task=Codec.decodeFromString<TaskContent>(cursor.getString(1))
                db.execSQL("INSERT INTO occurrence_filter VALUES(?,?,?,?,?,?)",arrayOf<Any?>(cursor.getString(0),task.tags.distinct().joinToString("") { tagToken(it) },if(task.repeat.kind!=RepeatKind.NONE) 1 else 0,if(task.kind!=TimeKind.NONE) 1 else 0,task.startDate.takeIf { task.kind==TimeKind.RANGE },task.mode.name.takeIf { task.kind!=TimeKind.NONE && task.reminders.isNotEmpty() }))
            }
        }
    }
}
