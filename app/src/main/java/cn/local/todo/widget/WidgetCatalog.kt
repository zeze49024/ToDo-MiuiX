package cn.local.todo.widget

import cn.local.todo.i18n.tr

import android.content.Context
import android.content.Intent
import android.net.Uri
import cn.local.todo.MainActivity
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.serialization.Serializable
import java.time.*

data class WidgetSpec(val code: String,val name: String,val columns: Int,val rows: Int,val empty: String) {
    val needsTask get()=code in setOf("M02","M04","M05","L04")
    val needsGroup get()=code in setOf("S05","W05","L03")
    val icon get()=when(code) {
        "S05","W05","L03"->cn.local.todo.R.drawable.widget_icon_folder
        "S04","W03"->cn.local.todo.R.drawable.widget_icon_alert
        "S02","M03"->cn.local.todo.R.drawable.widget_icon_clock
        "M02"->cn.local.todo.R.drawable.widget_icon_star
        "M05"->cn.local.todo.R.drawable.widget_icon_repeat
        "W01","W04","L01","L02"->cn.local.todo.R.drawable.widget_icon_calendar
        "M01","L05"->cn.local.todo.R.drawable.widget_icon_chart
        "W02"->cn.local.todo.R.drawable.widget_icon_bell
        else->cn.local.todo.R.drawable.ic_live_notebook
    }
}
object WidgetCatalog {
    val all get()=listOf(
        WidgetSpec("S01",tr("随手新建"),2,1,tr("随时记下一件事")),WidgetSpec("S02",tr("下一件事"),2,1,tr("接下来没有安排")),
        WidgetSpec("S03",tr("今日余量"),2,1,tr("今天已全部完成")),WidgetSpec("S04",tr("逾期待办"),2,1,tr("没有逾期，很好")),WidgetSpec("S05",tr("分组入口"),2,1,tr("分组暂无待办")),
        WidgetSpec("M01",tr("今日进度"),2,2,tr("今天自由安排")),WidgetSpec("M02",tr("置顶事项"),2,2,tr("选择一件重要的事")),WidgetSpec("M03",tr("截止倒计时"),2,2,tr("接下来没有安排")),
        WidgetSpec("M04",tr("清单速览"),2,2,tr("选择一条带清单的待办")),WidgetSpec("M05",tr("重复安排"),2,2,tr("选择一条重复待办")),
        WidgetSpec("W01",tr("今日安排"),4,2,tr("今天没有待办")),WidgetSpec("W02",tr("下次提醒"),4,2,tr("没有已安排的提醒")),WidgetSpec("W03",tr("逾期整理"),4,2,tr("没有逾期，很好")),
        WidgetSpec("W04",tr("一周安排"),4,2,tr("本周自由安排")),WidgetSpec("W05",tr("分组速达"),4,2,tr("选择常用分组")),
        WidgetSpec("L01",tr("月历日程"),4,4,tr("今天没有安排")),WidgetSpec("L02",tr("今日时间轴"),4,4,tr("今天没有安排")),WidgetSpec("L03",tr("分组工作台"),4,4,tr("分组暂无待办")),
        WidgetSpec("L04",tr("清单工作台"),4,4,tr("选择一条带清单的待办")),WidgetSpec("L05",tr("完成回顾"),4,4,tr("完成待办后在这里回顾")))
    fun get(code: String)=all.first { it.code==code }
}
@Serializable data class WidgetConfig(val category: String="",val groups: List<String> = emptyList(),val taskId: String="",
    val theme: String="SYSTEM",val hidden: Boolean=false,val includeOverdue: Boolean=false,val strong: Boolean?=null)
@Serializable data class WidgetUndo(val before: Occurrence,val appliedVersion: Int,val expires: Long)
class WidgetStore(context: Context) {
    private val prefs=context.getSharedPreferences("desktop-widgets-v2",Context.MODE_PRIVATE)
    fun get(id: Int)=prefs.getString("config:$id",null)?.let { runCatching { Codec.decodeFromString<WidgetConfig>(it) }.getOrNull() }?:WidgetConfig()
    fun save(id: Int,value: WidgetConfig) { check(prefs.edit().putString("config:$id",Codec.encodeToString(value)).commit()) }
    /** Keep a running Glance composition in sync with this instance's appearance. */
    fun watch(id: Int,onChange: (WidgetConfig)->Unit): ()->Unit {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if(key==null || key=="config:$id") onChange(get(id))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onChange(get(id))
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun undo(id: Int)=prefs.getString("undo:$id",null)?.let { runCatching { Codec.decodeFromString<WidgetUndo>(it) }.getOrNull() }?.takeIf { it.expires>System.currentTimeMillis() }
    fun saveUndo(id: Int,value: WidgetUndo?) { check(prefs.edit().apply { if(value==null) remove("undo:$id") else putString("undo:$id",Codec.encodeToString(value)) }.commit()) }
    fun forgetUndo(ids: Set<String>) {
        val edit=prefs.edit()
        prefs.all.forEach { (key,value) ->
            if(key.startsWith("undo:") && value is String && runCatching { Codec.decodeFromString<WidgetUndo>(value).before.id in ids }.getOrDefault(false)) edit.remove(key)
        }
        check(edit.commit())
    }
    fun remove(id: Int) { prefs.edit().remove("config:$id").remove("undo:$id").apply() }
}
data class WidgetRoute(val kind: String,val category: String="",val taskId: String="",val date: String="",val strong: Boolean?=null,val nonce: Long=System.nanoTime()) {
    fun intent(context: Context)=Intent(context,MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // Extras are not part of PendingIntent identity. Each destination needs its own stable URI.
        .setData(Uri.Builder().scheme("todo-widget").authority(context.packageName).appendPath(kind)
            .appendQueryParameter("category",category).appendQueryParameter("task",taskId)
            .appendQueryParameter("date",date).appendQueryParameter("strong",strong?.toString().orEmpty()).build())
        .putExtra("widgetRoute",kind).putExtra("widgetCategory",category).putExtra("widgetTask",taskId).putExtra("widgetDate",date)
        .apply { strong?.let { putExtra("widgetStrong",it) };if(kind=="DETAIL") putExtra("id",taskId) }
    companion object { fun from(intent: Intent): WidgetRoute?=intent.getStringExtra("widgetRoute")?.let { kind -> WidgetRoute(kind,intent.getStringExtra("widgetCategory").orEmpty(),intent.getStringExtra("widgetTask").orEmpty(),intent.getStringExtra("widgetDate").orEmpty(),if(intent.hasExtra("widgetStrong")) intent.getBooleanExtra("widgetStrong",false) else null) } }
}
data class WidgetSnapshot(val items: List<Occurrence>,val events: List<ReminderEvent>,val categories: List<String>,val now: Long=System.currentTimeMillis()) {
    val today: LocalDate=Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    fun scoped(config: WidgetConfig)=items.filter { it.state!="DELETED" && (config.category.isBlank() || it.category==config.category) }
    fun open(config: WidgetConfig)=scoped(config).filter { it.state=="OPEN" }.sortedWith(compareBy<Occurrence> { it.due==null }.thenBy { it.due }.thenBy { it.created })
    fun today(config: WidgetConfig)=scoped(config).filter { it.date==today.toString() }
    fun overdue(config: WidgetConfig)=open(config).filter { it.due!=null && it.due<now }
    fun fixed(config: WidgetConfig)=items.firstOrNull { it.id==config.taskId && it.state!="DELETED" }
    fun next(config: WidgetConfig)=if(config.taskId.isNotBlank()) fixed(config) else open(config).firstOrNull { it.due!=null && it.due>=now }
    fun repeat(config: WidgetConfig): Occurrence? {
        val original=fixed(config)?:return null
        return open(config.copy(category="")).firstOrNull { it.definitionId==original.definitionId && it.occurrenceKey>=original.occurrenceKey }?:original
    }
    fun nextReminder(config: WidgetConfig): Pair<Occurrence,ReminderEvent>? {
        val alive=open(config).associateBy { it.id }
        return events.filter { it.state in listOf("PLANNED","REGISTERED") && it.fireAt>=now && it.kind!="LIVE_DUE" }.sortedBy { it.fireAt }
            .firstNotNullOfOrNull { event -> alive[event.occurrenceId]?.takeIf { !it.paused && it.version==event.version }?.let { it to event } }
    }
    fun completed(config: WidgetConfig)=scoped(config).filter { it.state=="COMPLETED" && it.ended!=null }.sortedByDescending { it.ended }
    fun week(config: WidgetConfig,history: Boolean=false): List<Pair<LocalDate,Int>> {
        val start=if(history) today.minusDays(6) else today.minusDays((today.dayOfWeek.value-1).toLong())
        return (0L..6L).map { n -> val date=start.plusDays(n);date to if(history) completed(config).count { Instant.ofEpochMilli(it.ended!!).atZone(ZoneId.systemDefault()).toLocalDate()==date } else open(config).count { it.date==date.toString() } }
    }
}
