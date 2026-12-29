package cn.local.todo.data

import cn.local.todo.domain.TaskState

data class BatchEntry(val before: Occurrence, val appliedVersion: Int)
data class BatchReceipt(val state: TaskState, val entries: List<BatchEntry>)

object BatchActionPolicy {
    fun canApply(item: Occurrence, state: TaskState) = when(state) {
        TaskState.COMPLETED -> item.state == "OPEN"
        TaskState.DELETED -> item.state != "DELETED"
        else -> false
    }
    fun canUndo(current: Occurrence, entry: BatchEntry) = current.id == entry.before.id &&
        current.state == "COMPLETED" && current.version == entry.appliedVersion
}
