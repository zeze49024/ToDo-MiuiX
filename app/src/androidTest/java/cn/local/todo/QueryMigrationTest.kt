package cn.local.todo

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*

class QueryMigrationTest {
    @Test fun upgradesVersion4AndBuildsIndexWithoutChangingTaskContent()=runBlocking {
        val c=ApplicationProvider.getApplicationContext<Context>();val name="beta4-migration-${newId()}.db"
        val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("schema4.json").bufferedReader().readText()).getJSONObject("database")
        val original=TaskContent("升级前待办",date="2030-10-15",tags=listOf("工作"),repeat=RepeatRule(RepeatKind.WEEKLY),reminders=emptyList())
        val item=Occurrence.create(Definition("old-def",Codec.encodeToString(original)),original,"2030-10-15").copy(pinned=true,version=7)
        SQLiteDatabase.openOrCreateDatabase(c.getDatabasePath(name).apply { parentFile?.mkdirs() },null).use { old ->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val e=entities.getJSONObject(i);old.execSQL(e.getString("createSql").replace("\${TABLE_NAME}",e.getString("tableName")))
                val indices=e.optJSONArray("indices")?:org.json.JSONArray()
                for(j in 0 until indices.length()) old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",e.getString("tableName")))
            }
            old.insertOrThrow("occurrences",null,ContentValues().apply {
                put("id",item.id);put("definitionId",item.definitionId);put("occurrenceKey",item.occurrenceKey);put("content",item.content)
                put("search",item.search);put("due",item.due);put("date",item.date);put("priority",item.priority);put("category",item.category)
                put("state",item.state);putNull("ended");put("version",item.version);put("paused",0);putNull("snoozeUntil");put("created",item.created);put("pinned",1)
            })
            old.version=4
        }
        val upgraded=Room.databaseBuilder(c,TodoDatabase::class.java,name).addMigrations(Migration4To5,Migration5To6,Migration6To7,Migration7To8).build()
        try {
            assertEquals(item,upgraded.dao().occurrence(item.id))
            assertEquals(item.id,upgraded.dao().observeMatching(TaskFilter(tag="工作",repeating=true).sql()).first().single().id)
        } finally { upgraded.close();c.deleteDatabase(name) }
    }
}
