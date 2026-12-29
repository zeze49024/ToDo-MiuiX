package cn.local.todo

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompleteQueryTest {
    private lateinit var db: TodoDatabase
    @Before fun setup() { db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(),TodoDatabase::class.java).build() }
    @After fun close() { db.close() }
    private suspend fun add(id: String,task: TaskContent,state: String="OPEN",pinned: Boolean=false) {
        val d=Definition("d-$id",Codec.encodeToString(task))
        db.dao().put(d);db.dao().put(Occurrence.create(d,task,id).copy(id=id,state=state,pinned=pinned,created=1))
    }
    @Test fun historyCannotHideMatchingTasksAndCountAlwaysUsesCompleteSet()=runBlocking {
        db.withTransaction {
            repeat(1200) { add("old-$it",TaskContent("旧记录",date="2020-01-01",reminders=emptyList()),"COMPLETED") }
            repeat(205) { add("open-%03d".format(it),TaskContent("新事项 $it",date="2030-01-01",reminders=emptyList(),tags=listOf("工作")),pinned=it==204) }
        }
        val filter=TaskFilter(state="OPEN",tag="工作")
        val page=db.dao().observeMatching(filter.sql(100)).first()
        assertEquals(100,page.size);assertEquals("open-204",page.first().id)
        assertEquals(205,db.dao().observeMatchingCount(filter.sql(count=true)).first())
        val next=db.dao().observeMatching(filter.sql(200)).first()
        assertEquals(page.map { it.id },next.take(100).map { it.id })
        assertEquals(205,db.dao().observeMatching(filter.sql()).first().size)
        assertEquals(1200,db.dao().observeMatchingCount(TaskFilter(history=true).sql(count=true)).first())
    }
    @Test fun exactTagsAndRepeatDateAndSortAreAppliedBeforeLimit()=runBlocking {
        add("noise",TaskContent("标签出现在备注",date="2020-01-01",note="工作",tags=listOf("工作台"),reminders=emptyList()))
        add("match",TaskContent("真实标签",date="2030-10-15",tags=listOf("工作","引号\"和]与|%_"),priority=3,repeat=RepeatRule(RepeatKind.DAILY),reminders=emptyList()))
        val f=TaskFilter(state="OPEN",tag="工作",repeating=true,date="今天",today="2030-10-15",sort="优先级")
        assertEquals("match",db.dao().observeMatching(f.sql(1)).first().single().id)
        assertEquals("match",db.dao().observeMatching(TaskFilter(tag="引号\"和]与|%_").sql(1)).first().single().id)
        val original=db.dao().occurrence("match")!!
        val changed=original.task().copy(tags=listOf("新标签"),repeat=RepeatRule())
        db.dao().put(original.copy(content=Codec.encodeToString(changed)))
        assertTrue(db.dao().observeMatching(f.sql()).first().isEmpty())
        assertEquals(1,db.dao().observeMatchingCount(TaskFilter(tag="新标签").sql(count=true)).first())
        db.dao().eraseOccurrence("match")
        assertEquals(0,db.dao().observeMatchingCount(TaskFilter(tag="新标签").sql(count=true)).first())
    }
    @Test fun calendarIncludesCrossMonthRangesBeyondTheOldHistoryLimit()=runBlocking {
        add("range",TaskContent("跨月安排",date="2030-11-02",startDate="2030-09-29",kind=TimeKind.RANGE,reminders=emptyList()))
        add("outside",TaskContent("其他月份",date="2031-01-01",reminders=emptyList()))
        val filter=TaskFilter(state="OPEN",from="2030-10-01",through="2030-10-31",pinnedFirst=false)
        assertEquals(listOf("range"),db.dao().observeMatching(filter.sql()).first().map { it.id })
    }
}
