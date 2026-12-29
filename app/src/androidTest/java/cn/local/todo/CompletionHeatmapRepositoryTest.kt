package cn.local.todo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.reminder.ReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class CompletionHeatmapRepositoryTest {
    @Test fun fullYearCountsAndDayPagesReactToUndoDeletionAndRestore()=runBlocking<Unit> {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(context,TodoDatabase::class.java).build()
        try {
            val repo=TodoRepository(context,db,SettingsStore(context))
            repo.scheduler=ReminderScheduler(context,repo);repo.initialize()
            val zone=ZoneId.systemDefault();val today=LocalDate.now(zone)
            val start=today.atStartOfDay(zone).toInstant().toEpochMilli()
            val end=today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val task=TaskContent("完成记录",kind=TimeKind.NONE,reminders=emptyList())
            val def=Definition(newId(),Codec.encodeToString(task));repo.dao.put(def)
            val rows=(0..1004).map { index -> Occurrence.create(def,task,"test-$index").copy(state="COMPLETED",ended=start+1000L+index) }
            rows.forEach {repo.dao.put(it)}
            repo.dao.put(Occurrence.create(def,task,"yesterday").copy(state="COMPLETED",ended=start-1))
            for(state in listOf("OPEN","DELETED","SKIPPED")) repo.dao.put(Occurrence.create(def,task,state).copy(state=state,ended=start+3000))
            suspend fun summary()=CompletionHeatmap.from(repo.dao.observeCompletionTimes(CompletionHeatmap.start(today).atStartOfDay(zone).toInstant().toEpochMilli(),end).first(),today,zone)
            assertEquals(1006,summary().total);assertEquals(1005,summary().count(today))
            val firstPage=repo.dao.observeCompletedOnDay(start,end,30).first()
            assertEquals(30,firstPage.size)
            assertEquals(firstPage,repo.dao.observeCompletedOnDay(start,end,60).first().take(30))
            assertEquals(rows.last().id,firstPage.first().id)
            repo.state(rows[0].id,TaskState.OPEN)
            assertEquals(1004,summary().count(today))
            repo.state(rows[1].id,TaskState.DELETED)
            assertEquals(1003,summary().count(today))
            assertEquals(1,repo.restoreTrash(setOf(rows[1].id)))
            assertEquals(1004,summary().count(today))
            assertEquals("COMPLETED",repo.dao.occurrence(rows[1].id)!!.state)
        } finally {db.close()}
    }
}
