package cn.local.todo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import cn.local.todo.reminder.ReminderScheduler
import cn.local.todo.sync.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*

class Release201DataTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private fun repo()=TodoRepository(c,Room.inMemoryDatabaseBuilder(c,TodoDatabase::class.java).build(),c.app.settings).also {it.scheduler=ReminderScheduler(c,it)}
    @Test fun version7UpgradeBackfillsAssociationsWithoutLosingExistingRecords()=runBlocking<Unit> {
        val name="v201-migration-${newId()}.db"
        val schema=org.json.JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("schema7.json").bufferedReader().readText()).getJSONObject("database")
        val def=newId();val task=newId();val at=System.currentTimeMillis()-60000
        val record=FocusRecord(newId(),at,at+60000,60000,true,task,"旧版专注",listOf(FocusSpan(at,60000)))
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(c.getDatabasePath(name).apply {parentFile?.mkdirs()},null).use {db ->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val e=entities.getJSONObject(i);db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}",e.getString("tableName")))
                val indices=e.optJSONArray("indices")?:org.json.JSONArray()
                for(j in 0 until indices.length())db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",e.getString("tableName")))
            }
            val content=Codec.encodeToString(TaskContent("升级前待办",kind=TimeKind.NONE,reminders=emptyList()))
            db.execSQL("INSERT INTO definitions(id,content,version,active,effectiveFrom,effectiveUntil,created) VALUES(?,?,1,1,NULL,NULL,?)",arrayOf<Any?>(def,content,at))
            db.execSQL("INSERT INTO occurrences(id,definitionId,occurrenceKey,content,search,due,date,priority,category,state,ended,version,paused,snoozeUntil,created,pinned) VALUES(?,?,'undated',?,'升级前待办',NULL,NULL,0,'','OPEN',NULL,1,0,NULL,?,0)",arrayOf<Any?>(task,def,content,at))
            db.execSQL("INSERT INTO focus_records(id,ended,duration,completed,payload) VALUES(?,?,60000,1,?)",arrayOf<Any?>(record.id,record.ended,Codec.encodeToString(record)))
            db.version=7
        }
        val upgraded=Room.databaseBuilder(c,TodoDatabase::class.java,name).addMigrations(Migration7To8).build()
        try {
            assertEquals(TaskFocusTotals(60000,1,1),upgraded.dao().observeTaskFocusTotals(task,def,false).first())
            assertEquals(def,upgraded.dao().focusRecords().single().record().seriesId)
            assertEquals("升级前待办",upgraded.dao().occurrence(task)!!.task().title)
        } finally {upgraded.close();c.deleteDatabase(name)}
    }
    @Test fun taskStatsKeepCurrentAndSeriesDistinctAcrossFutureEditsAndRoundTrips()=runBlocking<Unit> {
        val r=repo()
        try {
            r.initialize()
            val content=TaskContent("系列专注",date=java.time.LocalDate.now().plusDays(1).toString(),repeat=RepeatRule(RepeatKind.DAILY,count=3),reminders=emptyList())
            val id=r.create(content);val item=r.dao.occurrence(id)!!
            val second=r.dao.occurrencesForDefinition(item.definitionId).first {it.id!=id}
            val at=System.currentTimeMillis()-100000
            fun record(task: String,ms: Long,done: Boolean)=FocusRecord(newId(),at,at+ms,ms,done,task,"系列专注",listOf(FocusSpan(at,ms)),seriesId=item.definitionId)
            listOf(record(id,60000,true),record(id,20000,false),record(second.id,60000,true)).forEach {r.dao.put(FocusRecordRow.from(it))}
            assertEquals(TaskFocusTotals(80000,1,2),r.dao.observeTaskFocusTotals(id,item.definitionId,false).first())
            assertEquals(TaskFocusTotals(140000,2,3),r.dao.observeTaskFocusTotals(id,item.definitionId,true).first())
            assertEquals(1,r.dao.observeTaskFocus(id,item.definitionId,true,1).first().size)
            r.edit(id,content.copy(title="调整后的系列"),true)
            val updated=r.dao.occurrence(id)!!;assertNotEquals(item.definitionId,updated.definitionId)
            assertEquals(item.definitionId,r.dao.definition(updated.definitionId)!!.focusSeriesId)
            val roundTrip=Codec.decodeFromString<FocusRecordRow>(Codec.encodeToString(r.dao.focusRecords().first()))
            assertEquals(item.definitionId,roundTrip.record().seriesId)
        } finally {r.db.close()}
    }
    @Test fun historyPrunesNinetyDaysAndDeletingHistoryCascadesOnlyToDetails()=runBlocking<Unit> {
        val r=repo()
        try {
            r.initialize();val id=r.create(TaskContent("不能随历史清理",kind=TimeKind.NONE,reminders=emptyList()))
            val now=System.currentTimeMillis()
            val expired=SyncHistory(newId(),now-SyncHistoryPolicy.RETENTION-1,"旧设备","peer",SyncMode.BOTH,true)
            val recent=expired.copy(id=newId(),at=now,active=false,outcome=HistoryOutcome.SUCCESS)
            listOf(expired,recent).forEach {h->r.dao.put(h.row());r.dao.putHistoryChanges(listOf(SyncHistoryChange(h.id,0,"RECEIVE","TASK","新增","标题")))}
            r.dao.pruneSyncHistory(now-SyncHistoryPolicy.RETENTION)
            assertEquals(listOf(recent.id),r.dao.syncHistory().map {it.id})
            assertEquals(0,r.dao.observeSyncHistoryCount(expired.id,"RECEIVE").first())
            r.dao.clearSyncHistory();assertEquals(0,r.dao.observeSyncHistoryCount(recent.id,"RECEIVE").first())
            assertEquals("OPEN",r.dao.occurrence(id)!!.state)
        } finally {r.db.close()}
    }
}
