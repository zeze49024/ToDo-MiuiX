package cn.local.todo.reminder

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class LiveUpdatePresentationTest {
    private fun at(text: String, zone: String="Asia/Shanghai")=LocalDateTime.parse(text).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
    @Test fun todayYesterdayTomorrowAndOtherDatesAreReadable() {
        val now=at("2026-10-12T15:00")
        fun label(date: String)=LiveUpdatePresentation.summary(LiveUpdateInfo(at(date),false,"Asia/Shanghai"),now)
        assertEquals("截止今天 14:30 · 已到期",label("2026-10-12T14:30"))
        assertEquals("截止昨天 18:00 · 已到期",label("2026-10-11T18:00"))
        assertEquals("截止明天 08:05 · 已到期",label("2026-10-13T08:05"))
        assertEquals("截止10月9日 08:05 · 已到期",label("2026-10-09T08:05"))
        assertEquals("截止2025年12月31日 08:05 · 已到期",label("2025-12-31T08:05"))
    }
    @Test fun allDayAndSnoozedRemindersKeepOriginalDeadline() {
        val now=at("2026-10-13T00:05")
        val due=at("2026-10-12T23:59:59")
        assertEquals("截止昨天（全天） · 延后提醒",LiveUpdatePresentation.summary(LiveUpdateInfo(due,true,"Asia/Shanghai",true),now))
        assertEquals("截止昨天 23:59 · 延后提醒",LiveUpdatePresentation.summary(LiveUpdateInfo(due,false,"Asia/Shanghai",true),now))
    }
    @Test fun relativeDayUsesSameTimeZoneAsTaskIncludingMidnightAndDst() {
        val zone="America/New_York"
        assertEquals("截止昨天 23:30 · 已到期",LiveUpdatePresentation.summary(LiveUpdateInfo(at("2026-11-01T23:30",zone),false,zone),at("2026-11-02T00:10",zone)))
        assertEquals("截止今天 00:30 · 已到期",LiveUpdatePresentation.summary(LiveUpdateInfo(at("2026-10-13T00:30"),false,"Asia/Shanghai"),at("2026-10-13T01:00")))
    }
    @Test fun titlesNormalizeWhitespaceWithoutDiscardingFullContent() {
        assertEquals("提交项目周报 并检查 附件",LiveUpdatePresentation.title(" 提交项目周报\n并检查　附件 "))
        assertEquals("待办",LiveUpdatePresentation.title(" \n "))
        assertEquals("买牛奶",LiveUpdatePresentation.compactTitle(" 买牛奶 "))
        assertEquals("abcdef",LiveUpdatePresentation.compactTitle("abcdef"))
        assertEquals("abcde…",LiveUpdatePresentation.compactTitle("abcdefghijk"))
        assertEquals("提交项…",LiveUpdatePresentation.compactTitle("提交项目周报并核对附件"))
    }
    @Test fun emojiFlagsSkinTonesAndCombiningMarksAreNotSplit() {
        assertEquals("🇨🇳…",LiveUpdatePresentation.compactTitle("🇨🇳🇨🇳🇨🇳"))
        assertEquals("👍🏽…",LiveUpdatePresentation.compactTitle("👍🏽👍🏽👍🏽"))
        assertEquals("待办",LiveUpdatePresentation.compactTitle("👨‍👩‍👧‍👦家庭采购事项"))
        assertFalse(LiveUpdatePresentation.compactTitle("e\u0301e\u0301e\u0301e\u0301").endsWith("e…"))
    }
}
