package cn.local.todo.sync

import cn.local.todo.i18n.tr

import androidx.room.*
import cn.local.todo.data.*
import cn.local.todo.domain.Codec
import kotlinx.serialization.Serializable

@Serializable enum class HistoryOutcome(private val sourceLabel: String) {
    SUCCESS("成功"),FAILED("失败"),CANCELLED("取消"),INTERRUPTED("中断");
    val label get()=tr(sourceLabel)
}
@Serializable data class SyncHistory(val id: String,val at: Long,val peerName: String,val peerId: String,val mode: SyncMode,val initiator: Boolean,
    val outcome: HistoryOutcome=HistoryOutcome.INTERRUPTED,val ended: Long=0,val active: Boolean=true,
    val localCommitted: Boolean=false,val peerCommitted: Boolean=false,val writeStarted: Boolean=false,
    val sentFiles: Int=0,val receivedFiles: Int=0,val sentBytes: Long=0,val receivedBytes: Long=0,
    val message: String=tr("进程在同步结束前退出，最终结果尚未确认，请核对双方数据。")) {
    fun row()=SyncHistoryRow(id,at,Codec.encodeToString(this))
    fun progress(direction: String)=when {
        direction=="RECEIVE" && localCommitted || direction=="SEND" && peerCommitted -> tr("已完成")
        writeStarted -> tr("结果未知")
        else -> tr("未执行")
    }
}
@Entity(tableName="sync_history",indices=[Index("at")])
data class SyncHistoryRow(@PrimaryKey val id: String,val at: Long,val payload: String) {fun record()=Codec.decodeFromString<SyncHistory>(payload)}
@Entity(tableName="sync_history_changes",primaryKeys=["historyId","seq"],indices=[Index("historyId")],
    foreignKeys=[ForeignKey(entity=SyncHistoryRow::class,parentColumns=["id"],childColumns=["historyId"],onDelete=ForeignKey.CASCADE)])
data class SyncHistoryChange(val historyId: String,val seq: Int,val direction: String,val kind: String,val action: String,val title: String)

object SyncHistoryPolicy {
    const val RETENTION=90L*24*60*60*1000
    fun changes(id: String,records: List<SyncRecord>,before: SyncSnapshot,aliases: Map<String,String>,direction: String,offset: Int=0): List<SyncHistoryChange> {
        val existing=before.records.associateBy {if(it.kind==SyncKind.GROUP) "GROUP:${aliases[it.id]?:it.id}" else it.key}
        return records.filter {it.kind in listOf(SyncKind.TASK,SyncKind.GROUP)}.mapNotNull {next ->
            val old=existing[next.key]
            val action=when {
                // Persist stable action keys; only the history UI translates them.
                next.deleted && old!=null && !old.deleted -> "删除"
                next.deleted -> return@mapNotNull null
                old==null || old.deleted -> "新增"
                old.copy(id=next.id).hash()!=next.hash() -> "修改"
                else -> return@mapNotNull null
            }
            SyncHistoryChange(id,0,direction,next.kind.name,action,(if(next.deleted) old?.title()?:next.title() else next.title()).take(500))
        }.mapIndexed {i,c->c.copy(seq=offset+i)}
    }
    fun recovered(record: SyncHistory)=if(!record.active) record else record.copy(active=false,outcome=HistoryOutcome.INTERRUPTED,
        message=tr("上次同步未正常结束。已确认的写入会标为已完成，其余请核对双方数据。"))
}
