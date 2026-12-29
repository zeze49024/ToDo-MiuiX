package cn.local.todo.focus

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.ColumnInfo
import androidx.room.Index
import cn.local.todo.domain.Codec
import kotlinx.serialization.Serializable

@Entity(tableName="focus_timer") data class FocusTimerRow(@PrimaryKey val id: Int=1,val payload: String)
@Serializable @Entity(tableName="focus_records",indices=[Index("taskId"),Index("seriesId")]) data class FocusRecordRow(@PrimaryKey val id: String,val ended: Long,val duration: Long,val completed: Boolean,val payload: String,
    @ColumnInfo(defaultValue="NULL") val taskId: String?=null,@ColumnInfo(defaultValue="NULL") val seriesId: String?=null) {
    fun record()=Codec.decodeFromString<FocusRecord>(payload).let {it.copy(taskId=taskId?:it.taskId,seriesId=seriesId?:it.seriesId)}
    companion object {fun from(record: FocusRecord)=FocusRecordRow(record.id,record.ended,record.duration,record.completed,Codec.encodeToString(record),record.taskId,record.seriesId)}
}
