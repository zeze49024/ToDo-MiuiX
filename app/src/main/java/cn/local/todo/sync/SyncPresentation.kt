package cn.local.todo.sync

/** UI facts only: percentages are meaningful solely for the current attachment direction. */
enum class TransferPhase { SEND, RECEIVE, VERIFY, SAVE, WAIT_PEER }
data class RecordCounts(val tasks: Int=0,val groups: Int=0,val attachments: Int=0)
data class ChangeCounts(val added: Int=0,val updated: Int=0,val deleted: Int=0) {
    val total get()=added+updated+deleted
}
data class AppliedCounts(val tasks: ChangeCounts=ChangeCounts(),val groups: ChangeCounts=ChangeCounts()) {
    val records get()=RecordCounts(tasks.total,groups.total)
}
data class SyncSummary(val sent: AppliedCounts=AppliedCounts(),val received: AppliedCounts=AppliedCounts(),
    val sentFiles: Int=0,val receivedFiles: Int=0,val sentBytes: Long=0,val receivedBytes: Long=0)
data class TransferStatus(val phase: TransferPhase=TransferPhase.VERIFY,val attachments: Boolean=false,
    val counts: RecordCounts=RecordCounts(),val bytes: Long=0,val totalBytes: Long=0) {
    val fraction: Float? get()=if(attachments && totalBytes>0 && phase in listOf(TransferPhase.SEND,TransferPhase.RECEIVE))
        (bytes.toDouble()/totalBytes).coerceIn(0.0,1.0).toFloat() else null
}
fun recordCounts(records: List<SyncRecord>)=RecordCounts(records.count { it.kind==SyncKind.TASK },records.count { it.kind==SyncKind.GROUP },records.flatMap { it.attachments() }.map { it.sha256 }.distinct().size)

/** Count effective writes, not comparison records, dependencies, or already-absent tombstones. */
fun appliedCounts(records: List<SyncRecord>,before: SyncSnapshot,aliases: Map<String,String> = emptyMap()): AppliedCounts {
    val existing=before.records.associateBy { if(it.kind==SyncKind.GROUP) "GROUP:${aliases[it.id]?:it.id}" else it.key }
    fun count(kind: SyncKind): ChangeCounts {
        var add=0;var update=0;var delete=0
        records.filter { it.kind==kind }.forEach { next ->
            val old=existing[next.key]
            when {
                next.deleted -> if(old!=null && !old.deleted) delete++
                old==null || old.deleted -> add++
                old.copy(id=next.id).hash()!=next.hash() -> update++
            }
        }
        return ChangeCounts(add,update,delete)
    }
    return AppliedCounts(count(SyncKind.TASK),count(SyncKind.GROUP))
}
