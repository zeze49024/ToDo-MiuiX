package cn.local.todo.data

import cn.local.todo.domain.*
import org.junit.Test
import org.junit.Assert.*
import java.time.*

class TrashPolicyTest {
    @Test fun retentionIsExactlySevenDaysAndExpiryBoundaryCannotRestore() {
        val task=TaskContent("原始事项",kind=TimeKind.NONE,reminders=emptyList())
        val def=Definition(newId(),Codec.encodeToString(task));val item=Occurrence.create(def,task,"undated").copy(pinned=true,state="COMPLETED",ended=90)
        val trash=TrashPolicy.entry(item,100)
        assertEquals(604800000L,trash.expiresAt-trash.deletedAt)
        assertEquals(item,trash.before())
        assertTrue(TrashPolicy.restorable(trash,trash.expiresAt-1))
        assertFalse(TrashPolicy.restorable(trash,trash.expiresAt))
        assertFalse(TrashPolicy.restorable(trash,trash.deletedAt-1))
    }
    @Test fun countdownNeverShowsZeroWhileRestorable() {
        val e=TrashEntry("id","",0,604800000)
        assertEquals("剩余 7 天",TrashPolicy.remaining(e,0))
        assertEquals("剩余 1 分钟",TrashPolicy.remaining(e,e.expiresAt-1))
        assertEquals("已到期",TrashPolicy.remaining(e,e.expiresAt))
    }
    @Test fun sevenLocalCalendarDaysIncludeZerosAndExcludeOutsideDates() {
        val zone=ZoneId.of("Asia/Shanghai");val today=LocalDate.of(2026,10,13)
        fun at(date: LocalDate)=date.atStartOfDay(zone).toInstant().toEpochMilli()
        val result=TrashPolicy.completionTrend(listOf(at(today),at(today),at(today.minusDays(6)),at(today.minusDays(7)),at(today.plusDays(1))),today,zone)
        assertEquals(7,result.size);assertEquals(today.minusDays(6),result.first().first)
        assertEquals(1,result.first().second);assertEquals(2,result.last().second)
        assertEquals(3,result.sumOf { it.second })
    }
}
