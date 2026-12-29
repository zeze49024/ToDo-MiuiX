package cn.local.todo.sync

import cn.local.todo.domain.*
import cn.local.todo.focus.*
import org.junit.Assert.*
import org.junit.Test

class SyncHistoryPolicyTest {
    private fun task(id: String,title: String)=SyncRecord(SyncKind.TASK,"$id|undated",task=TaskValue(TaskContent(title,kind=TimeKind.NONE,reminders=emptyList()),definitionId=id,occurrenceKey="undated"))
    @Test fun detailsMatchEffectiveWritesAndUseOriginalTitleForDeletion() {
        val old=task("old","原始标题");val same=task("same","未改")
        val group=SyncRecord(SyncKind.GROUP,"group",group=GroupValue(false,"生活"))
        val changes=SyncHistoryPolicy.changes("session",listOf(old.copy(deleted=true,task=null),same,task("new","新任务"),group),SyncSnapshot(listOf(old,same)),emptyMap(),"RECEIVE",3)
        assertEquals(listOf("删除","新增","新增"),changes.map {it.action})
        assertEquals("原始标题",changes.first().title)
        assertEquals(listOf(3,4,5),changes.map {it.seq})
        assertTrue(changes.all {it.direction=="RECEIVE"})
    }
    @Test fun aliasesAndMissingTombstonesDoNotInventChanges() {
        val group=SyncRecord(SyncKind.GROUP,"old",group=GroupValue(false,"生活"))
        assertTrue(SyncHistoryPolicy.changes("id",listOf(group.copy(id="canonical"),SyncRecord(SyncKind.TASK,"absent",deleted=true)),SyncSnapshot(listOf(group)),mapOf("old" to "canonical"),"SEND").isEmpty())
    }
    @Test fun progressDoesNotMistakeAPlanOrUnconfirmedCommitForSuccess() {
        val h=SyncHistory("id",1,"平板","peer",SyncMode.BOTH,true)
        assertEquals("未执行",h.progress("SEND"));assertEquals("未执行",h.progress("RECEIVE"))
        val partial=h.copy(writeStarted=true,peerCommitted=true)
        assertEquals("已完成",partial.progress("SEND"));assertEquals("结果未知",partial.progress("RECEIVE"))
        val recovered=SyncHistoryPolicy.recovered(partial)
        assertFalse(recovered.active);assertEquals(HistoryOutcome.INTERRUPTED,recovered.outcome)
        assertTrue(recovered.peerCommitted);assertEquals(recovered,SyncHistoryPolicy.recovered(recovered))
        assertEquals(90L*24*60*60*1000,SyncHistoryPolicy.RETENTION)
    }
    @Test fun focusSeriesSnapshotSurvivesTransitionsAndLegacyRecordsStillDecode() {
        val now=FocusNow(1800000000000,1000,1)
        val running=FocusEngine.begin(FocusState(),FocusPreferences(work=1,rounds=2),now,newId(),newId(),"待办").copy(seriesId="original-definition")
        val result=FocusEngine.advance(running,now.copy(wall=now.wall+60000,elapsed=now.elapsed+60000))
        assertEquals("original-definition",result.record!!.seriesId)
        assertEquals("original-definition",result.state.seriesId)
        assertEquals("original-definition",Codec.decodeFromString<FocusRecord>(Codec.encodeToString(result.record)).seriesId)
        val oldJson=Codec.encodeToString(result.record.copy(seriesId=null))
        assertNull(Codec.decodeFromString<FocusRecord>(oldJson).seriesId)
    }
}
