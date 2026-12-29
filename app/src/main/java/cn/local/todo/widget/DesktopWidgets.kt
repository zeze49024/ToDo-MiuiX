package cn.local.todo.widget

import cn.local.todo.i18n.tr

import android.appwidget.AppWidgetManager
import android.content.*
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.UserManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.glance.*
import androidx.glance.action.*
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.*
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import androidx.work.*
import androidx.room.withTransaction
import cn.local.todo.app
import cn.local.todo.data.*
import cn.local.todo.domain.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

val WidgetTaskKey=ActionParameters.Key<String>("occurrence")
val WidgetCheckKey=ActionParameters.Key<String>("check")
val WidgetCommandKey=ActionParameters.Key<String>("command")

/** Standard Android providers. Each catalog entry has its own stable identity and picker preview. */
class DesktopWidget(val code: String): GlanceAppWidget() {
    override val sizeMode=SizeMode.Exact
    override suspend fun provideGlance(context: Context,id: GlanceId) {
        val widgetId=GlanceAppWidgetManager(context).getAppWidgetId(id)
        val config=WidgetStore(context).get(widgetId)
        val unlocked=context.getSystemService(UserManager::class.java).isUserUnlocked
        val snapshot=if(unlocked) {
            val repo=context.app.repository
            repo.db.withTransaction { WidgetSnapshot(repo.dao.occurrences(),repo.dao.events(),repo.settings.get().categories) }
        } else WidgetSnapshot(emptyList(),emptyList(),emptyList())
        val undo=if(unlocked && !config.hidden) WidgetStore(context).undo(widgetId) else null
        provideContent {
            // update() may recompose an already running Glance session without
            // rerunning provideGlance. Observe per-instance settings rather than
            // keeping its initial theme/target/privacy selection frozen.
            val liveConfig by produceState(config,widgetId) {
                val stop=WidgetStore(context).watch(widgetId) { value=it }
                awaitDispose { stop() }
            }
            WidgetContent(context,widgetId,WidgetCatalog.get(code),liveConfig,snapshot,if(liveConfig.hidden) null else undo,unlocked)
        }
    }
}

open class DesktopWidgetReceiver(private val code: String): GlanceAppWidgetReceiver() {
    override val glanceAppWidget get()=DesktopWidget(code)
    override fun onDeleted(context: Context,ids: IntArray) { ids.forEach { WidgetStore(context).remove(it) };super.onDeleted(context,ids);WidgetRefresh.schedule(context) }
    override fun onEnabled(context: Context) { super.onEnabled(context);WidgetRefresh.schedule(context) }
    override fun onDisabled(context: Context) { super.onDisabled(context);WidgetRefresh.schedule(context) }
}
class S01Receiver: DesktopWidgetReceiver("S01")
class S02Receiver: DesktopWidgetReceiver("S02")
class S03Receiver: DesktopWidgetReceiver("S03")
class S04Receiver: DesktopWidgetReceiver("S04")
class S05Receiver: DesktopWidgetReceiver("S05")
class M01Receiver: DesktopWidgetReceiver("M01")
class M02Receiver: DesktopWidgetReceiver("M02")
class M03Receiver: DesktopWidgetReceiver("M03")
class M04Receiver: DesktopWidgetReceiver("M04")
class M05Receiver: DesktopWidgetReceiver("M05")
class W01Receiver: DesktopWidgetReceiver("W01")
class W02Receiver: DesktopWidgetReceiver("W02")
class W03Receiver: DesktopWidgetReceiver("W03")
class W04Receiver: DesktopWidgetReceiver("W04")
class W05Receiver: DesktopWidgetReceiver("W05")
class L01Receiver: DesktopWidgetReceiver("L01")
class L02Receiver: DesktopWidgetReceiver("L02")
class L03Receiver: DesktopWidgetReceiver("L03")
class L04Receiver: DesktopWidgetReceiver("L04")
class L05Receiver: DesktopWidgetReceiver("L05")

data class WidgetColors(val dark: Boolean) {
    val text=Color(if(dark) 0xFFF0F6FF else 0xFF17273D)
    val secondary=Color(if(dark) 0xFFB4C5DA else 0xFF566A82)
    val blue=Color(if(dark) 0xFFA9C9FF else 0xFF2865DE)
    val green=Color(if(dark) 0xFF93DDC1 else 0xFF27755F)
    val red=Color(if(dark) 0xFFFFB3B5 else 0xFFA93742)
    val band=Color(if(dark) 0xFF263D55 else 0xFFDDEBFC)
}
private fun glassBitmap(dark: Boolean): Bitmap {
    val bitmap=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888);val c=Canvas(bitmap)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    if(cn.local.todo.ui.usesSolidGlassBackground()) {
        p.color=if(dark) 0xFF182A3C.toInt() else android.graphics.Color.WHITE
        c.drawRoundRect(0f,0f,160f,160f,12f,12f,p)
        return bitmap
    }
    p.shader=LinearGradient(0f,0f,145f,160f,if(dark) intArrayOf(0xFF243B53.toInt(),0xFF14283D.toInt(),0xFF1B3550.toInt()) else intArrayOf(0xFFF9FCFF.toInt(),0xFFEDF5FF.toInt(),0xFFE7F1FE.toInt()),null,Shader.TileMode.CLAMP)
    c.drawRoundRect(0f,0f,160f,160f,12f,12f,p)
    p.shader=null;p.color=if(dark) 0x557AA4D0 else 0xDDFFFFFF.toInt();p.style=Paint.Style.STROKE;p.strokeWidth=1f
    c.drawRoundRect(.7f,.7f,159.3f,159.3f,12f,12f,p)
    return bitmap
}
private val glassLight by lazy { glassBitmap(false) };private val glassDark by lazy { glassBitmap(true) }
private fun buttonBitmap(dark: Boolean): Bitmap {
    val bitmap=Bitmap.createBitmap(240,48,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap);val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    if(cn.local.todo.ui.usesSolidGlassBackground()) {
        paint.color=if(dark) 0xFF284A70.toInt() else 0xFFE3EEFE.toInt()
        canvas.drawRoundRect(.5f,.5f,239.5f,47.5f,24f,24f,paint)
        return bitmap
    }
    paint.shader=LinearGradient(0f,0f,240f,48f,if(dark) intArrayOf(0xFF365575.toInt(),0xFF263D55.toInt()) else intArrayOf(0xFFEAF3FF.toInt(),0xFFDCEAFE.toInt()),null,Shader.TileMode.CLAMP)
    canvas.drawRoundRect(.5f,.5f,239.5f,47.5f,24f,24f,paint);paint.shader=null;paint.style=Paint.Style.STROKE;paint.strokeWidth=1f;paint.color=if(dark) 0x668DAEDD else 0xFFFFFFFF.toInt();canvas.drawRoundRect(.5f,.5f,239.5f,47.5f,24f,24f,paint);return bitmap
}
private val buttonLight by lazy { buttonBitmap(false) };private val buttonDark by lazy { buttonBitmap(true) }

@Composable private fun WidgetContent(c: Context,id: Int,spec: WidgetSpec,config: WidgetConfig,data: WidgetSnapshot,undo: WidgetUndo?,unlocked: Boolean) {
    val dark=when(config.theme) { "DARK"->true;"LIGHT"->false;else->c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES }
    val colors=WidgetColors(dark);val size=LocalSize.current;val large=c.resources.configuration.fontScale>1.25f
    val configAction=actionStartActivity(Intent(c,WidgetConfigurationActivity::class.java)
        .setData(android.net.Uri.parse("todo-widget://${c.packageName}/$id/settings"))
        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id))
    val default=defaultRoute(spec,config,data)
    val bodyAction=actionStartActivity(default.intent(c))
    if(c.resources.configuration.fontScale>=1.5f) {
        AccessibleWidget(c,id,spec,config,data,undo,unlocked,colors,bodyAction,configAction)
        return
    }
    Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(ImageProvider(if(dark) glassDark else glassLight))
        .cornerRadius(24.dp).clickable(bodyAction).padding(if(spec.rows==1) 10.dp else 14.dp)) {
        if(spec.rows==1) {
            Row(GlanceModifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
                if(unlocked && !config.hidden && !large && spec.code in setOf("S01","S03","S04","S05")) {
                    val number=when(spec.code) { "S01"->"+";"S03"->"${data.today(config).count { it.state=="OPEN" }+if(config.includeOverdue) data.overdue(config).count { it.date!=data.today.toString() } else 0}";"S04"->"${data.overdue(config).size}";else->"▤" }
                    if(spec.code in setOf("S01","S05")) Image(ImageProvider(if(spec.code=="S01") cn.local.todo.R.drawable.widget_icon_plus else cn.local.todo.R.drawable.widget_icon_folder),null,GlanceModifier.size(40.dp).padding(5.dp),colorFilter=ColorFilter.tint(ColorProvider(colors.blue)))
                    else WText(number,colors,30,true,blue=true,modifier=GlanceModifier.width(42.dp))
                    Spacer(GlanceModifier.width(6.dp))
                }
                Column(GlanceModifier.defaultWeight().fillMaxHeight().clickable(bodyAction),verticalAlignment=Alignment.CenterVertically) {
                    WText(if(!unlocked) tr("解锁后查看") else if(config.hidden) spec.name else when(spec.code) { "S01"->tr("新建待办");"S02"->data.next(config)?.let { timeLabel(it) }?:spec.empty;"S05"->config.category.ifBlank { tr("选择分组") };else->spec.name },colors,14,true,if(large) 1 else 2)
                    if(unlocked && !config.hidden) WText(when(spec.code) {
                        "S01"->tr("随时记下一件事");"S02"->data.next(config)?.task()?.title?:tr("点击安排下一件事")
                        "S03"->tr("{0} 项未完成" ,data.today(config).count { it.state=="OPEN" }+if(config.includeOverdue) data.overdue(config).count { it.date!=data.today.toString() } else 0)
                        "S04"->tr("{0} 项逾期" ,data.overdue(config).size);else->tr("{0} 项待办" ,data.open(config).size)
                    },colors,if(large) 10 else 12,false,1,secondary=true) else WText(if(unlocked) tr("内容已隐藏 · 打开应用查看") else tr("解锁后恢复内容"),colors,11,secondary=true)
                }
                Image(ImageProvider(cn.local.todo.R.drawable.widget_icon_more),tr("设置{0}" ,spec.name),GlanceModifier.size(48.dp).padding(12.dp).clickable(configAction),colorFilter=ColorFilter.tint(ColorProvider(colors.secondary)))
            }
        } else {
            Row(GlanceModifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Image(ImageProvider(spec.icon),null,GlanceModifier.size(19.dp),colorFilter=ColorFilter.tint(ColorProvider(colors.blue)))
                Spacer(GlanceModifier.width(7.dp));WText(spec.name,colors,13,true,1,modifier=GlanceModifier.defaultWeight().clickable(bodyAction))
                Image(ImageProvider(cn.local.todo.R.drawable.widget_icon_more),tr("设置{0}" ,spec.name),GlanceModifier.size(48.dp).padding(12.dp).clickable(configAction),colorFilter=ColorFilter.tint(ColorProvider(colors.secondary)))
            }
            if(!unlocked || config.hidden) {
                Spacer(GlanceModifier.defaultWeight());WText(if(unlocked) tr("内容已隐藏") else tr("解锁后查看"),colors,20,true,2)
                WText(if(unlocked) tr("点击进入应用查看") else tr("解锁后恢复本地待办"),colors,12,secondary=true);Spacer(GlanceModifier.defaultWeight())
            } else if((spec.needsTask && data.fixed(config)==null) || (spec.needsGroup && (if(spec.code=="W05") config.groups.isEmpty() else config.category.isBlank()))) {
                Spacer(GlanceModifier.defaultWeight());WText(if(config.taskId.isNotBlank()) tr("原待办已删除") else if(spec.needsTask) spec.empty else tr("请选择分组"),colors,17,true,3)
                WButton(tr("重新选择"),colors,configAction);Spacer(GlanceModifier.defaultWeight())
            } else {
                val rowHeight=if(large) 68f else 50f
                val fixed=when(spec.code) { "W01"->124f;"L02"->if(large) 185f else 158f;"L03"->if(large) 300f else 228f;"L04"->if(large) 270f else 210f;"L05"->if(large) 300f else 260f;else->100f }
                val rows=((size.height.value-fixed-(if(undo!=null) 48f else 0f))/rowHeight).toInt().coerceIn(0,4)
                when(spec.code) {
                    "M01"->ProgressRing(data.today(config),colors)
                    "M02"->{ val item=data.fixed(config)!!;WText(when(item.task().kind) { TimeKind.ALL_DAY->tr("全天");TimeKind.NONE->tr("未安排");else->item.task().time },colors,if(large) 22 else 28,true,1,blue=true);WText(item.task().title,colors,if(large) 14 else 16,true,if(large) 1 else 2);Spacer(GlanceModifier.defaultWeight());WText(if(item.state=="COMPLETED") tr("已完成") else item.date?.let { tr("{0} 截止" ,it.takeLast(5)) }?:tr("暂无截止时间"),colors,11,secondary=true) }
                    "M03"->{ val item=data.next(config);if(item==null) WEmpty(spec,colors) else if(item.due==null) { WText(tr("未设置截止时间"),colors,17,true,2);WText(item.task().title,colors,14,true,2) } else {
                        val minutes=((item.due?:data.now)-data.now)/60000
                        val label=when { item.state=="COMPLETED"->tr("已完成");minutes<0->tr("已到期");minutes>=1440->tr("{0} 天" ,minutes/1440);minutes>=60->"${minutes/60}:${(minutes%60).toString().padStart(2,'0')}";else->tr("{0} 分" ,minutes) }
                        WText(label,colors,if(large) 24 else 30,true,1,blue=true);WText(item.task().title,colors,14,true,if(large) 1 else 2);Spacer(GlanceModifier.defaultWeight());WText(tr("估算{0} · {1} {2}" ,if(minutes in 60..1439) tr(" · 时:分") else "",item.date?.takeLast(5),item.task().time),colors,10,secondary=true)
                    } }
                    "M04","L04"->{ val item=data.fixed(config)!!;val task=item.task();WText(task.title,colors,if(spec.code=="L04") 20 else 14,true,if(large) 1 else 2)
                        WText(tr("{0} / {1} 子项完成{2}" ,task.checklist.count { it.done },task.checklist.size,if(item.state=="COMPLETED") tr(" · 待办已完成") else ""),colors,11,secondary=true)
                        if(spec.code=="L04") { WProgress(task.checklist.count { it.done },task.checklist.size,colors);Spacer(GlanceModifier.height(6.dp)) }
                        task.checklist.take(if(spec.code=="M04") (if(large) 1 else 2) else rows.coerceAtLeast(1)).forEach { check ->
                            Row(GlanceModifier.fillMaxWidth().height(if(spec.code=="M04") (if(large) 32.dp else 24.dp) else 48.dp),verticalAlignment=Alignment.CenterVertically) {
                                if(spec.code=="L04") Image(ImageProvider(if(check.done) cn.local.todo.R.drawable.widget_icon_check else cn.local.todo.R.drawable.widget_icon_circle),"${if(check.done) tr("取消勾选") else tr("勾选")}：${check.text}",GlanceModifier.size(48.dp).padding(12.dp).clickable(actionRunCallback<WidgetTaskAction>(actionParametersOf(WidgetCommandKey to "CHECK",WidgetTaskKey to item.id,WidgetCheckKey to check.id))),colorFilter=ColorFilter.tint(ColorProvider(if(check.done) colors.green else colors.secondary)))
                                else WText(if(check.done) "✓ " else "○ ",colors,14)
                                WText(check.text,colors,13,false,1,modifier=GlanceModifier.defaultWeight())
                            }
                        }
                        Spacer(GlanceModifier.defaultWeight());if(spec.code=="L04") WText(tr("勾选只修改子项"),colors,11,secondary=true)
                    }
                    "M05"->{ val item=data.repeat(config)!!;WText(item.task().time,colors,if(large) 22 else 28,true,1,blue=true);WText(item.task().title,colors,14,true,if(large) 1 else 2);Spacer(GlanceModifier.defaultWeight());WText(if(item.state=="OPEN") tr("下次 {0}" ,item.date?.takeLast(5)) else tr("本期已完成"),colors,11,secondary=true) }
                    "W01","L02"->{ val today=data.today(config).filter { it.state=="OPEN" }.sortedWith(compareBy<Occurrence> { it.task().kind!=TimeKind.ALL_DAY }.thenBy { it.due })
                        if(spec.code=="L02") WText(tr("{0}月{1}日 · 余 {2} 项" ,data.today.monthValue,data.today.dayOfMonth,today.size),colors,20,true)
                        if(today.isEmpty()) WEmpty(spec,colors) else today.take(if(spec.code=="W01") rows.coerceIn(1,2) else rows.coerceIn(1,4)).forEach { WTask(c,it,colors,true) }
                        Spacer(GlanceModifier.defaultWeight());if(spec.code=="L02" || size.height.value>=if(large) 200 else 180) WButton(tr("查看全部 {0} 项" ,today.size),colors,actionStartActivity(WidgetRoute("TODAY",config.category).intent(c)))
                    }
                    "W02"->{ val next=data.nextReminder(config);if(next==null) WEmpty(spec,colors) else {
                        Row(GlanceModifier.fillMaxWidth()) { Column(GlanceModifier.width(if(large) 98.dp else 90.dp)) { WText(clock(next.second.fireAt),colors,27,true,blue=true);WText(tr("下次提醒"),colors,11,secondary=true) };Spacer(GlanceModifier.width(12.dp));Column(GlanceModifier.defaultWeight()) { WText(next.first.task().title,colors,16,true,2);WText(tr("截止 {0}" ,timeLabel(next.first)),colors,11,secondary=true);WText(if(next.second.mode=="ALARM") tr("强提醒") else tr("普通通知"),colors,11,secondary=true) } }
                        Spacer(GlanceModifier.defaultWeight());if(!large || size.height.value>=210) WButton(tr("提醒设置"),colors,actionStartActivity(WidgetRoute("SETTINGS").intent(c)))
                    } }
                    "W03"->{ val items=data.overdue(config).sortedWith(compareByDescending<Occurrence> { it.priority }.thenBy { it.due });if(items.isEmpty()) WEmpty(spec,colors) else {
                        WText(tr("{0} 项待重新安排" ,items.size),colors,if(large) 16 else 20,true);WTask(c,items.first(),colors,false);Spacer(GlanceModifier.defaultWeight());if(!large || size.height.value>=230) WButton(tr("调整时间"),colors,actionStartActivity(WidgetRoute("EDIT",taskId=items.first().id).intent(c)))
                    } }
                    "W04"->{ WWeek(data.week(config),data.today,colors);Spacer(GlanceModifier.defaultWeight());WText(tr("按截止日期统计 · 打开周日历"),colors,11,secondary=true) }
                    "W05"->{ Row(GlanceModifier.fillMaxWidth()) { config.groups.take(3).forEach { group -> val items=data.items.filter { it.state=="OPEN" && it.category==group }
                        Column(GlanceModifier.defaultWeight().padding(5.dp).clickable(actionStartActivity(WidgetRoute("GROUP",group).intent(c)))) { WText(group,colors,12,true,if(large) 1 else 2);WText("${items.size}",colors,if(large) 24 else 30,true,blue=true);WText(tr("今天 {0} 项" ,items.count { it.date==data.today.toString() }),colors,10,secondary=true) }
                    } };Spacer(GlanceModifier.defaultWeight()) }
                    "L01"->{ WMonth(c,data,config,colors,large);Spacer(GlanceModifier.height(6.dp));WText(tr("今日安排 · {0} 项" ,data.today(config).count { it.state=="OPEN" }),colors,13,true)
                        if(size.height.value>=380 && !large) data.today(config).filter { it.state=="OPEN" }.sortedBy { it.due }.take(if(size.height.value<460) 1 else 2).forEach { WTask(c,it,colors,false) }
                        Spacer(GlanceModifier.defaultWeight());WButton(tr("新建今日待办"),colors,actionStartActivity(WidgetRoute("ADD",date=data.today.toString()).intent(c))) }
                    "L03"->{ val items=data.scoped(config);WText(config.category,colors,if(large) 20 else 22,true,if(large) 1 else 2);WText(tr("{0} 项待办" ,items.count { it.state=="OPEN" }),colors,if(large) 22 else 27,true,blue=true);ProgressSummary(items,colors,compact=true)
                        data.open(config).take(rows.coerceIn(0,3)).forEach { WTask(c,it,colors,false) };Spacer(GlanceModifier.defaultWeight())
                        WButton(tr("新建分组待办"),colors,actionStartActivity(WidgetRoute("ADD",config.category).intent(c))) }
                    "L05"->{ val history=data.week(config,true);WText(tr("近 7 日完成 {0} 项" ,history.sumOf { it.second }),colors,23,true,blue=true);WWeek(history,data.today,colors,chart=true);WText(tr("最近完成"),colors,13,true)
                        data.completed(config).take(rows.coerceIn(0,3)).forEach { WTask(c,it,colors,false) };Spacer(GlanceModifier.defaultWeight());WButton(tr("查看完成历史"),colors,actionStartActivity(WidgetRoute("HISTORY",config.category).intent(c))) }
                }
                if(undo!=null) WButton(tr("已完成 · 撤销"),colors,actionRunCallback<WidgetTaskAction>(actionParametersOf(WidgetCommandKey to "UNDO")))
            }
        }
    }
}
private fun defaultRoute(spec: WidgetSpec,config: WidgetConfig,data: WidgetSnapshot): WidgetRoute=when(spec.code) {
    "S01"->WidgetRoute("ADD",config.category,strong=config.strong)
    "S02","M03"->data.next(config)?.let { WidgetRoute("DETAIL",taskId=it.id) }?:WidgetRoute("ADD",config.category)
    "M02","M04","L04"->data.fixed(config)?.let { WidgetRoute("DETAIL",taskId=it.id) }?:WidgetRoute("HOME")
    "M05"->data.repeat(config)?.let { WidgetRoute("DETAIL",taskId=it.id) }?:WidgetRoute("HOME")
    "S04","W03"->WidgetRoute("OVERDUE",config.category)
    "S05","L03"->WidgetRoute("GROUP",config.category)
    "W05"->WidgetRoute("GROUP")
    "L01"->WidgetRoute("MONTH",config.category)
    "W04"->WidgetRoute("WEEK",config.category)
    "L05"->WidgetRoute("HISTORY",config.category)
    "W02"->data.nextReminder(config)?.let { WidgetRoute("DETAIL",taskId=it.first.id) }?:WidgetRoute("SETTINGS")
    else->WidgetRoute(if(spec.code=="S03" && config.includeOverdue) "TODAY_OVERDUE" else "TODAY",config.category)
}
/** Fixed launcher cells use a concise, readable summary at large font sizes. */
@Composable private fun AccessibleWidget(c: Context,id: Int,spec: WidgetSpec,config: WidgetConfig,data: WidgetSnapshot,undo: WidgetUndo?,unlocked: Boolean,colors: WidgetColors,body: Action,settings: Action) {
    val size=LocalSize.current
    val shortTitle=when(spec.code) {
        "S01"->tr("新建");"S02","M03"->tr("下一项");"S03","M01","W01"->tr("今日");"S04","W03"->tr("逾期")
        "S05","W05","L03"->tr("分组");"M02"->tr("置顶");"M04","L04"->tr("清单");"M05"->tr("重复")
        "W02"->tr("提醒");"W04"->tr("本周");"L01"->tr("月历");"L02"->tr("日程");else->tr("回顾")
    }
    val item=when {
        spec.needsTask->data.fixed(config)
        spec.code=="M05"->data.repeat(config)
        spec.code=="W02"->data.nextReminder(config)?.first
        spec.code in setOf("S04","W03")->data.overdue(config).firstOrNull()
        else->data.next(config)
    }
    val summary=when {
        !unlocked->tr("解锁后查看");config.hidden->tr("内容已隐藏")
        spec.needsTask && item==null->tr("请重新选择待办")
        spec.code=="S01"->tr("记下一件事")
        spec.code=="M01"->data.today(config).let { tr("{0} / {1} 项完成" ,it.count { row -> row.state=="COMPLETED" },it.size) }
        spec.code=="M03"->item?.let { task ->
            val minutes=task.due?.let { (it-data.now)/60000 }
            when { minutes==null->tr("未设置时间");minutes<0->tr("已到期");minutes>=1440->tr("还剩 {0} 天" ,minutes/1440);minutes>=60->tr("还剩 {0} 小时" ,minutes/60);else->tr("还剩 {0} 分钟" ,minutes) }
        }?:spec.empty
        spec.code=="W04"->tr("本周 {0} 项" ,data.week(config).sumOf { it.second })
        spec.code=="W05"->tr("{0} 项待办" ,data.items.count { it.state=="OPEN" && it.category in config.groups })
        spec.code=="S03"->tr("{0} 项未完成" ,data.today(config).count { it.state=="OPEN" }+if(config.includeOverdue) data.overdue(config).count { it.date!=data.today.toString() } else 0)
        spec.code in setOf("S04","W03")->tr("{0} 项逾期" ,data.overdue(config).size)
        spec.code in setOf("S05","L03")->tr("{0} 项待办" ,data.open(config).size)
        spec.code in setOf("M04","L04")->item?.task()?.let { tr("{0} / {1} 子项完成" ,it.checklist.count { row -> row.done },it.checklist.size) }?:spec.empty
        spec.code=="M02"->if(item?.state=="COMPLETED") tr("已完成") else item?.task()?.title?:spec.empty
        spec.code=="L05"->tr("完成 {0} 项" ,data.week(config,true).sumOf { it.second })
        spec.code=="L01"->tr("{0}月 · 今日 {1} 项" ,data.today.monthValue,data.today(config).size)
        spec.code=="W02"->data.nextReminder(config)?.let { clock(it.second.fireAt)+tr(" 提醒") }?:tr("暂无提醒")
        spec.code in setOf("S02","M03","M05")->item?.task()?.title?:spec.empty
        else->tr("{0} 项未完成" ,data.today(config).count { it.state=="OPEN" })
    }
    Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(ImageProvider(if(colors.dark) glassDark else glassLight)).cornerRadius(24.dp).clickable(body).padding(10.dp)) {
        Row(GlanceModifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            WText(if(spec.rows==1) "$shortTitle · $summary" else shortTitle,colors,12,true,2,modifier=GlanceModifier.defaultWeight())
            Image(ImageProvider(cn.local.todo.R.drawable.widget_icon_more),tr("设置{0}" ,spec.name),GlanceModifier.size(48.dp).padding(12.dp).clickable(settings),colorFilter=ColorFilter.tint(ColorProvider(colors.secondary)))
        }
        if(spec.rows>1 || size.height.value>=100) WText(summary,colors,13,true,if(spec.rows>1) 3 else 1,blue=unlocked && !config.hidden)
        if(spec.rows==1) {
            // The two-line heading retains the summary and the body's original action.
            Spacer(GlanceModifier.defaultWeight())
        } else if(size.height.value>=320 && unlocked && !config.hidden && item!=null) {
            Spacer(GlanceModifier.height(12.dp))
            WText(item.task().title,colors,14,true,2,modifier=GlanceModifier.clickable(actionStartActivity(WidgetRoute("DETAIL",taskId=item.id).intent(c))))
            WText(timeLabel(item),colors,12,false,2,secondary=true)
            if(spec.code=="L04") item.task().checklist.take(1).forEach { check ->
                Row(GlanceModifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Image(ImageProvider(if(check.done) cn.local.todo.R.drawable.widget_icon_check else cn.local.todo.R.drawable.widget_icon_circle),"${if(check.done) tr("取消勾选") else tr("勾选")}：${check.text}",GlanceModifier.size(48.dp).padding(12.dp).clickable(actionRunCallback<WidgetTaskAction>(actionParametersOf(WidgetCommandKey to "CHECK",WidgetTaskKey to item.id,WidgetCheckKey to check.id))),colorFilter=ColorFilter.tint(ColorProvider(colors.blue)))
                    WText(check.text,colors,12,false,2,modifier=GlanceModifier.defaultWeight())
                }
            }
            if(item.state=="OPEN" && spec.code in setOf("W01","L02","L03")) Image(ImageProvider(cn.local.todo.R.drawable.widget_icon_circle),tr("完成待办：{0}" ,item.task().title),GlanceModifier.size(48.dp).padding(12.dp).clickable(actionRunCallback<WidgetTaskAction>(actionParametersOf(WidgetCommandKey to "COMPLETE",WidgetTaskKey to item.id))),colorFilter=ColorFilter.tint(ColorProvider(colors.blue)))
        }
        if(undo!=null && unlocked && !config.hidden && size.height.value>=180) { Spacer(GlanceModifier.defaultWeight());WButton(tr("撤销完成"),colors,actionRunCallback<WidgetTaskAction>(actionParametersOf(WidgetCommandKey to "UNDO"))) }
    }
}
private fun clock(millis: Long)=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(cn.local.todo.i18n.appDateFormatter("HH:mm"))
private fun timeLabel(item: Occurrence): String { val t=item.task();return when { t.kind==TimeKind.NONE->tr("未安排");t.kind==TimeKind.ALL_DAY->tr("{0} 全天" ,t.date?.takeLast(5));else->"${t.date?.takeLast(5)} ${t.time}" } }
@Composable private fun WText(text: String,c: WidgetColors,size: Int=14,bold: Boolean=false,lines: Int=1,secondary: Boolean=false,blue: Boolean=false,modifier: GlanceModifier=GlanceModifier) {
    Text(text,modifier,style=TextStyle(color=ColorProvider(if(blue) c.blue else if(secondary) c.secondary else c.text),fontSize=size.sp,fontWeight=if(bold) FontWeight.Bold else FontWeight.Normal),maxLines=lines)
}
@Composable private fun WButton(text: String,c: WidgetColors,action: Action) {
    Row(GlanceModifier.fillMaxWidth().height(48.dp).background(ImageProvider(if(c.dark) buttonDark else buttonLight)).padding(horizontal=12.dp).clickable(action),verticalAlignment=Alignment.CenterVertically,horizontalAlignment=Alignment.CenterHorizontally) { WText(text,c,12,true,blue=true) }
}
@Composable private fun ColumnScope.WEmpty(spec: WidgetSpec,c: WidgetColors) { Spacer(GlanceModifier.defaultWeight());WText(spec.empty,c,17,true,3);WText(tr("点击打开应用"),c,11,secondary=true);Spacer(GlanceModifier.defaultWeight()) }
@Composable private fun WTask(context: Context,item: Occurrence,c: WidgetColors,complete: Boolean) {
    Row(GlanceModifier.fillMaxWidth().height(if(context.resources.configuration.fontScale>1.25f) 68.dp else 50.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(GlanceModifier.width(if(context.resources.configuration.fontScale>1.25f) 76.dp else 66.dp)) { WText(when(item.task().kind) { TimeKind.ALL_DAY->tr("全天");TimeKind.NONE->tr("未安排");else->item.task().time },c,16,true,blue=true);WText(if(item.state=="COMPLETED") tr("已完成") else item.date?.takeLast(5)?:tr("未安排"),c,10,secondary=true) }
        Spacer(GlanceModifier.width(10.dp));Column(GlanceModifier.defaultWeight().clickable(actionStartActivity(WidgetRoute("DETAIL",taskId=item.id).intent(context)))) { WText(item.task().title,c,14,true,2);WText(item.category.ifBlank { tr("未分类") },c,11,secondary=true) }
        if(complete) Image(ImageProvider(cn.local.todo.R.drawable.widget_icon_circle),tr("完成待办：{0}" ,item.task().title),GlanceModifier.size(48.dp).padding(12.dp).clickable(actionRunCallback<WidgetTaskAction>(actionParametersOf(WidgetCommandKey to "COMPLETE",WidgetTaskKey to item.id))),colorFilter=ColorFilter.tint(ColorProvider(c.secondary)))
    }
}
@Composable private fun ColumnScope.ProgressSummary(items: List<Occurrence>,c: WidgetColors,compact: Boolean=false) {
    val done=items.count { it.state=="COMPLETED" };val total=items.size
    if(!compact) { WText("${items.count { it.state=="OPEN" }}",c,36,true,blue=true);WText(tr("项未完成"),c,12,secondary=true);Spacer(GlanceModifier.defaultWeight()) }
    WText(tr("已完成 {0} / {1} · {2}%" ,done,total,if(total==0) 0 else done*100/total),c,11,secondary=true);Spacer(GlanceModifier.height(7.dp));WProgress(done,total,c)
}
@Composable private fun ColumnScope.ProgressRing(items: List<Occurrence>,c: WidgetColors) {
    val done=items.count { it.state=="COMPLETED" };val total=items.size;val percent=if(total==0) 0 else done*100/total
    val diameter=(LocalSize.current.height-100.dp).coerceIn(44.dp,110.dp)
    val bitmap=Bitmap.createBitmap(180,180,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap);val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    paint.style=Paint.Style.STROKE;paint.strokeWidth=14f;paint.strokeCap=Paint.Cap.ROUND;paint.color=c.band.toArgbCompat();canvas.drawCircle(90f,90f,77f,paint)
    paint.color=c.blue.toArgbCompat();canvas.drawArc(13f,13f,167f,167f,-90f,percent*3.6f,false,paint)
    Box(GlanceModifier.fillMaxWidth().defaultWeight(),contentAlignment=Alignment.Center) {
        Image(ImageProvider(bitmap),null,GlanceModifier.size(diameter));WText("$percent%",c,if(diameter<65.dp) 16 else 22,true,blue=true)
    }
    WText(tr("完成 {0} / {1} · 余 {2} 项" ,done,total,items.count { it.state=="OPEN" }),c,11,secondary=true)
}
@Composable private fun WProgress(done: Int,total: Int,c: WidgetColors) {
    val bitmap=Bitmap.createBitmap(300,10,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap);val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color=c.band.toArgbCompat();canvas.drawRoundRect(0f,0f,300f,10f,5f,5f,paint);paint.color=c.blue.toArgbCompat();canvas.drawRoundRect(0f,0f,if(total==0) 0f else (300f*done/total).coerceIn(0f,300f),10f,5f,5f,paint)
    Image(ImageProvider(bitmap),tr("已完成 {0} / {1}" ,done,total),GlanceModifier.fillMaxWidth().height(5.dp),contentScale=ContentScale.FillBounds)
}
private fun Color.toArgbCompat()=(alpha*255).toInt().shl(24) or (red*255).toInt().shl(16) or (green*255).toInt().shl(8) or (blue*255).toInt()
@Composable private fun WWeek(days: List<Pair<LocalDate,Int>>,today: LocalDate,c: WidgetColors,chart: Boolean=false) {
    Row(GlanceModifier.fillMaxWidth().padding(vertical=6.dp)) { days.forEach { (date,count) ->
        Column(GlanceModifier.defaultWeight().padding(2.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            WText(cn.local.todo.i18n.weekdayLabel(date.dayOfWeek),c,10,secondary=true)
            if(chart) { Spacer(GlanceModifier.height((35-(count*5).coerceAtMost(35)).dp));Box(GlanceModifier.width(12.dp).height((count*5).coerceIn(2,35).dp).background(ColorProvider(c.blue)).cornerRadius(4.dp)) {} }
            else WText("${date.dayOfMonth}",c,12,date==today,blue=date==today)
            WText("$count",c,10,true,blue=true)
        }
    } }
}
@Composable private fun WMonth(context: Context,data: WidgetSnapshot,config: WidgetConfig,c: WidgetColors,large: Boolean) {
    val month=YearMonth.from(data.today);WText("${month.year}–${month.monthValue.toString().padStart(2,'0')}",c,20,true)
    val calendar=actionStartActivity(WidgetRoute("MONTH",config.category).intent(context))
    Column(GlanceModifier.fillMaxWidth().clickable(calendar)) {
        Row(GlanceModifier.fillMaxWidth()) { DayOfWeek.entries.forEach { WText(cn.local.todo.i18n.weekdayLabel(it),c,10,secondary=true,modifier=GlanceModifier.defaultWeight().padding(3.dp)) } }
        val offset=month.atDay(1).dayOfWeek.value-1;val count=(offset+month.lengthOfMonth()+6)/7
        val cellHeight=((LocalSize.current.height.value-(if(large) 280 else if(LocalSize.current.height.value<380) 210 else 250))/count).coerceIn(if(large) 24f else 20f,30f).dp
        repeat(count) { row -> Row(GlanceModifier.fillMaxWidth()) { repeat(7) { col -> val day=row*7+col-offset+1;val valid=day in 1..month.lengthOfMonth();val date=if(valid) month.atDay(day) else null
            val hasEvent=data.open(config).any { it.date==date?.toString() }
            WText(if(!valid) " " else "$day${if(hasEvent) "·" else ""}",c,if(large) 11 else 12,date==data.today,blue=date==data.today,modifier=GlanceModifier.defaultWeight().height(cellHeight).padding(2.dp))
        } } }
    }
}

class WidgetTaskAction: ActionCallback {
    override suspend fun onAction(context: Context,glanceId: GlanceId,parameters: ActionParameters) {
        if(!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        val id=GlanceAppWidgetManager(context).getAppWidgetId(glanceId);val store=WidgetStore(context)
        // Hidden widgets do not expose data-changing controls, including stale host views.
        if(store.get(id).hidden) return
        val repo=context.app.repository
        when(parameters[WidgetCommandKey]) {
            "COMPLETE"->{ val task=parameters[WidgetTaskKey]?:return;val receipt=repo.batchState(setOf(task),TaskState.COMPLETED)
                receipt.entries.singleOrNull()?.let { store.saveUndo(id,WidgetUndo(it.before,it.appliedVersion,System.currentTimeMillis()+15000)) }
                refreshWidgets(context);WidgetRefresh.expireUndo(context,id)
            }
            "UNDO"->{ store.undo(id)?.let { repo.undoBatch(BatchReceipt(TaskState.COMPLETED,listOf(BatchEntry(it.before,it.appliedVersion)))) };store.saveUndo(id,null);refreshWidgets(context) }
            "CHECK"->{ val task=parameters[WidgetTaskKey]?:return;val check=parameters[WidgetCheckKey]?:return
                repo.dao.occurrence(task)?.takeIf { it.state!="DELETED" }?.let { repo.checklist(task,check) }
            }
        }
    }
}
suspend fun refreshWidgets(context: Context) {
    WidgetCatalog.all.forEach { spec -> runCatching { DesktopWidget(spec.code).updateAll(context) }.onFailure { android.util.Log.e("TodoWidget",spec.code,it) } }
    WidgetRefresh.schedule(context)
}
suspend fun renameWidgetGroup(context: Context,old: String,next: String?) {
    val store=WidgetStore(context)
    WidgetCatalog.all.forEach { spec -> WidgetRefresh.ids(context,spec.code).forEach { id ->
        val config=store.get(id)
        store.save(id,config.copy(category=if(config.category==old && next!=null) next else config.category,
            groups=config.groups.mapNotNull { if(it==old) next else it }.distinct()))
    } }
}
object WidgetRefresh {
    fun ids(context: Context,code: String)=AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context,"cn.local.todo.widget.${code}Receiver"))
    fun schedule(context: Context) {
        val work=WorkManager.getInstance(context)
        if(WidgetCatalog.all.any { ids(context,it.code).isNotEmpty() }) work.enqueueUniquePeriodicWork("desktop-widgets",ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<DesktopWidgetWorker>(15,TimeUnit.MINUTES).build())
        else work.cancelUniqueWork("desktop-widgets")
        if(ids(context,"M03").isNotEmpty()) work.enqueueUniqueWork("widget-countdown",ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<WidgetCountdownWorker>().setInitialDelay(1,TimeUnit.MINUTES).build())
        else work.cancelUniqueWork("widget-countdown")
    }
    fun expireUndo(context: Context,id: Int) { WorkManager.getInstance(context).enqueueUniqueWork("widget-undo-$id",ExistingWorkPolicy.REPLACE,OneTimeWorkRequestBuilder<DesktopWidgetWorker>().setInitialDelay(15,TimeUnit.SECONDS).build()) }
}
class DesktopWidgetWorker(context: Context,params: WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result=try { refreshWidgets(applicationContext);Result.success() } catch(e: Exception) { Result.retry() }
}
class WidgetCountdownWorker(context: Context,params: WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result=try {
        val c=applicationContext;val store=WidgetStore(c);val repo=c.app.repository
        val data=WidgetSnapshot(repo.dao.occurrences(),emptyList(),emptyList())
        val active=WidgetRefresh.ids(c,"M03").filter { id -> data.next(store.get(id))?.let { it.state=="OPEN" && it.due!=null && it.due>data.now }==true }
        WidgetRefresh.ids(c,"M03").forEach { DesktopWidget("M03").update(c,GlanceAppWidgetManager(c).getGlanceIdBy(it)) }
        if(active.isNotEmpty()) WorkManager.getInstance(c).enqueueUniqueWork("widget-countdown",ExistingWorkPolicy.APPEND_OR_REPLACE,OneTimeWorkRequestBuilder<WidgetCountdownWorker>().setInitialDelay(1,TimeUnit.MINUTES).build())
        Result.success()
    } catch(e: Exception) { Result.retry() }
}

suspend fun forgetWidgetUndo(context: Context,ids: Set<String>) {
    WidgetStore(context).forgetUndo(ids)
}
