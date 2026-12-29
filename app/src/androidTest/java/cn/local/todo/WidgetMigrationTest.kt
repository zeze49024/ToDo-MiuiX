package cn.local.todo

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class) class WidgetMigrationTest {
    @Test fun versionOneDatabaseMigratesWithoutLosingTasksOrReminderEvents()=runBlocking {
        val c=ApplicationProvider.getApplicationContext<Context>();val name="widget-migration-fixture.db";c.deleteDatabase(name)
        val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("database-v1.json").bufferedReader().use { it.readText() }).getJSONObject("database")
        val task=TaskContent("升级前的待办",kind=TimeKind.NONE,reminders=emptyList());val serialized=Codec.encodeToString(task)
        val raw=SQLiteDatabase.openOrCreateDatabase(c.getDatabasePath(name),null)
        try {
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) { val entity=entities.getJSONObject(i);val table=entity.getString("tableName");raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table));val indices=entity.optJSONArray("indices");if(indices!=null) for(j in 0 until indices.length()) raw.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table)) }
            val setup=schema.getJSONArray("setupQueries");for(i in 0 until setup.length()) raw.execSQL(setup.getString(i))
            raw.execSQL("INSERT INTO definitions(id,content,version,active,created) VALUES('before',?,1,0,123)",arrayOf(serialized))
            raw.execSQL("INSERT INTO occurrences(id,definitionId,occurrenceKey,content,search,due,date,priority,category,state,ended,version,paused,snoozeUntil,created) VALUES('before','before','undated',?,'升级前的待办',NULL,NULL,0,'','OPEN',NULL,1,0,NULL,123)",arrayOf(serialized))
            raw.execSQL("INSERT INTO events(id,occurrenceId,version,fireAt,mode,kind,state) VALUES('old-reminder','before',1,9999999999999,'NOTIFICATION','POINT','PLANNED')")
            raw.version=1
        } finally { raw.close() }
        val db=Room.databaseBuilder(c,TodoDatabase::class.java,name).addMigrations(Migration1To2,Migration2To3,Migration3To4,Migration4To5,Migration5To6,Migration6To7,Migration7To8).build()
        try { val item=db.dao().occurrence("before")!!;assertFalse(item.pinned);assertEquals("升级前的待办",item.task().title);assertEquals(123L,item.created);assertEquals(1,item.version);assertEquals(9999999999999L,db.dao().event("old-reminder")!!.fireAt) } finally { db.close();c.deleteDatabase(name) }
    }
    @Test fun versionTwoPreservesPinAndLegacyDeletedRowsWithoutCreatingTrash()=runBlocking {
        val c=ApplicationProvider.getApplicationContext<Context>();val name="trash-migration-fixture.db";c.deleteDatabase(name)
        val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("database-v2.json").bufferedReader().use { it.readText() }).getJSONObject("database")
        val task=TaskContent("升级前的待办",kind=TimeKind.NONE,reminders=emptyList());val serialized=Codec.encodeToString(task)
        val raw=SQLiteDatabase.openOrCreateDatabase(c.getDatabasePath(name),null)
        try {
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) { val entity=entities.getJSONObject(i);val table=entity.getString("tableName");raw.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table));val indices=entity.optJSONArray("indices");if(indices!=null) for(j in 0 until indices.length()) raw.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table)) }
            val setup=schema.getJSONArray("setupQueries");for(i in 0 until setup.length()) raw.execSQL(setup.getString(i))
            raw.execSQL("INSERT INTO definitions(id,content,version,active,created) VALUES('before',?,1,0,123)",arrayOf(serialized))
            raw.execSQL("INSERT INTO occurrences(id,definitionId,occurrenceKey,content,search,due,date,priority,category,state,ended,version,paused,snoozeUntil,created,pinned) VALUES('before','before','undated',?,'升级前的待办',NULL,NULL,0,'','DELETED',NULL,1,0,NULL,123,1)",arrayOf(serialized))
            raw.execSQL("INSERT INTO events(id,occurrenceId,version,fireAt,mode,kind,state) VALUES('old-reminder','before',1,9999999999999,'NOTIFICATION','POINT','PLANNED')")
            raw.version=2
        } finally { raw.close() }
        val db=Room.databaseBuilder(c,TodoDatabase::class.java,name).addMigrations(Migration1To2,Migration2To3,Migration3To4,Migration4To5,Migration5To6,Migration6To7,Migration7To8).build()
        try { val item=db.dao().occurrence("before")!!;assertTrue(item.pinned);assertEquals("DELETED",item.state);assertTrue(db.dao().trash().isEmpty());assertEquals("升级前的待办",item.task().title);assertEquals(123L,item.created);assertEquals(1,item.version);assertEquals(9999999999999L,db.dao().event("old-reminder")!!.fireAt) } finally { db.close();c.deleteDatabase(name) }
    }
}
