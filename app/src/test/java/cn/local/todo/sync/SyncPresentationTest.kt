package cn.local.todo.sync

import cn.local.todo.domain.*
import org.junit.Assert.*
import org.junit.Test

class SyncPresentationTest {
    private fun task(id: String,title: String="事项")=SyncRecord(SyncKind.TASK,"$id|undated",task=TaskValue(TaskContent(title,kind=TimeKind.NONE,reminders=emptyList()),definitionId=id,occurrenceKey="undated"))
    @Test fun countsOnlyEffectiveWritesAndKeepsKindsSeparate() {
        val old=task("update");val removed=task("remove");val unchanged=task("same")
        val group=SyncRecord(SyncKind.GROUP,"group",group=GroupValue(false,"生活"))
        val result=appliedCounts(listOf(task("new"),task("update","修改"),removed.copy(deleted=true,task=null),unchanged,
            SyncRecord(SyncKind.TASK,"missing|undated",deleted=true),group),SyncSnapshot(listOf(old,removed,unchanged)))
        assertEquals(ChangeCounts(1,1,1),result.tasks);assertEquals(ChangeCounts(1,0,0),result.groups)
    }
    @Test fun restoredTombstoneIsAddedAndUnknownDeletionIsNotCounted() {
        val t=task("restore");val tomb=t.copy(deleted=true,task=null)
        assertEquals(1,appliedCounts(listOf(t),SyncSnapshot(listOf(tomb))).tasks.added)
        assertEquals(0,appliedCounts(listOf(tomb),SyncSnapshot(emptyList())).tasks.total)
    }
    @Test fun aliasMergeIsNotCountedAsNewGroup() {
        val g=SyncRecord(SyncKind.GROUP,"old",group=GroupValue(false,"生活"))
        assertEquals(0,appliedCounts(listOf(g.copy(id="canonical")),SyncSnapshot(listOf(g)),mapOf("old" to "canonical")).groups.total)
    }
    @Test fun percentageIsOnlyForActualAttachmentDirection() {
        assertEquals(.25f,TransferStatus(TransferPhase.SEND,true,bytes=25,totalBytes=100).fraction!!,0f)
        assertEquals(1f,TransferStatus(TransferPhase.RECEIVE,true,bytes=200,totalBytes=100).fraction!!,0f)
        assertNull(TransferStatus(TransferPhase.SEND,false,bytes=25,totalBytes=100).fraction)
        assertNull(TransferStatus(TransferPhase.SEND,true,totalBytes=0).fraction)
        assertNull(TransferStatus(TransferPhase.SAVE,true,bytes=100,totalBytes=100).fraction)
    }
}
