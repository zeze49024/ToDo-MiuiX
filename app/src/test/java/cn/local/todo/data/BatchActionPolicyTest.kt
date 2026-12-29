package cn.local.todo.data

import cn.local.todo.domain.*
import org.junit.Assert.*
import org.junit.Test

class BatchActionPolicyTest {
    private val item = Occurrence.create(Definition("def", ""), TaskContent("样例", kind=TimeKind.NONE), "undated")
    @Test fun completionOnlyChangesOpenOccurrences() {
        assertTrue(BatchActionPolicy.canApply(item,TaskState.COMPLETED))
        assertFalse(BatchActionPolicy.canApply(item.copy(state="COMPLETED"),TaskState.COMPLETED))
        assertFalse(BatchActionPolicy.canApply(item.copy(state="DELETED"),TaskState.COMPLETED))
    }
    @Test fun deleteAllowsHistoryButDoesNotDeleteTwice() {
        assertTrue(BatchActionPolicy.canApply(item.copy(state="COMPLETED"),TaskState.DELETED))
        assertFalse(BatchActionPolicy.canApply(item.copy(state="DELETED"),TaskState.DELETED))
        assertFalse(BatchActionPolicy.canApply(item,TaskState.OPEN))
    }
    @Test fun undoRequiresSameOccurrenceStateAndVersion() {
        val entry=BatchEntry(item,2)
        assertTrue(BatchActionPolicy.canUndo(item.copy(state="COMPLETED",version=2),entry))
        assertFalse(BatchActionPolicy.canUndo(item.copy(state="COMPLETED",version=3),entry))
        assertFalse(BatchActionPolicy.canUndo(item.copy(state="DELETED",version=2),entry))
        assertFalse(BatchActionPolicy.canUndo(item.copy(id="another",state="COMPLETED",version=2),entry))
    }
}
