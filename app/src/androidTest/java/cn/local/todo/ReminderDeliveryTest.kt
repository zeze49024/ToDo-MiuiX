package cn.local.todo

import android.content.Context
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.domain.*
import cn.local.todo.reminder.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class) class ReminderDeliveryTest {
    @Test fun alarmManagerDeliversOrdinaryAndStrongReminderAndCompletionStopsService()=runBlocking {
        val c=ApplicationProvider.getApplicationContext<Context>();val repo=c.app.repository
        repo.initialize()
        val target=ZonedDateTime.now(ZoneId.of("Asia/Shanghai")).plusSeconds(8).withNano(0)
        val normal=repo.create(TaskContent("系统通知端到端测试",date=target.toLocalDate().toString(),time=target.toLocalTime().toString(),zone=target.zone.id))
        val strong=repo.create(TaskContent("系统闹钟端到端测试",date=target.toLocalDate().toString(),time=target.toLocalTime().toString(),mode=ReminderMode.ALARM,zone=target.zone.id))
        val second=repo.create(TaskContent("同时响铃队列测试",date=target.toLocalDate().toString(),time=target.toLocalTime().toString(),mode=ReminderMode.ALARM,zone=target.zone.id))
        try {
            withTimeout(30000) { while(repo.dao.events().none { it.occurrenceId==normal && it.state=="NOTIFIED" } || strong !in BootMirror.ringing(c) || second !in BootMirror.ringing(c)) delay(250) }
            withTimeout(10000) { while(c.getSystemService(NotificationManager::class.java).activeNotifications.none { it.id==Notifications.id(normal) }) delay(100) }
            withTimeout(10000) { while(c.getSystemService(NotificationManager::class.java).activeNotifications.none { it.id==Notifications.SERVICE_ID }) delay(250) }
            repo.state(strong,TaskState.COMPLETED)
            withTimeout(5000) { while(strong in BootMirror.ringing(c)) delay(100) }
            assertEquals("COMPLETED",repo.dao.occurrence(strong)!!.state)
            assertTrue(second in BootMirror.ringing(c));assertTrue(c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id==Notifications.SERVICE_ID })
            repo.state(second,TaskState.COMPLETED)
            withTimeout(5000) { while(c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id==Notifications.SERVICE_ID }) delay(100) }
        } finally { repo.state(normal,TaskState.DELETED);repo.state(strong,TaskState.DELETED);repo.state(second,TaskState.DELETED) }
    }
}
