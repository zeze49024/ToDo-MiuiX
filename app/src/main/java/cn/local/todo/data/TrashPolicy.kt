package cn.local.todo.data

import cn.local.todo.i18n.tr

import cn.local.todo.domain.Codec
import java.time.*

object TrashPolicy {
    const val RETENTION = 7 * 24 * 60 * 60 * 1000L
    fun entry(before: Occurrence, at: Long)=TrashEntry(before.id,Codec.encodeToString(before),at,Math.addExact(at,RETENTION))
    fun restorable(entry: TrashEntry,now: Long)=entry.deletedAt<=now && entry.expiresAt>now
    fun remaining(entry: TrashEntry,now: Long): String {
        val left=(entry.expiresAt-now).coerceAtLeast(0)
        return when {
            left==0L->tr("已到期")
            left>=86400000L->tr("剩余 {0} 天" ,(left+86399999)/86400000)
            left>=3600000L->tr("剩余 {0} 小时" ,(left+3599999)/3600000)
            else->tr("剩余 {0} 分钟" ,(left+59999)/60000)
        }
    }
    fun completionTrend(times: List<Long>,today: LocalDate,zone: ZoneId): List<Pair<LocalDate,Int>> {
        val counts=times.groupingBy { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }.eachCount()
        return (6L downTo 0L).map { today.minusDays(it).let { date->date to (counts[date]?:0) } }
    }
}

@kotlinx.serialization.Serializable data class TrashErasure(val ids: Set<String>,val definitions: Set<String>,val hashes: Set<String>)
