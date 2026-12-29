package cn.local.todo.widget

import cn.local.todo.i18n.tr

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import cn.local.todo.app
import cn.local.todo.data.*
import cn.local.todo.domain.RepeatKind
import cn.local.todo.domain.Codec
import cn.local.todo.ui.*
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.*

/** Required initial configuration, also reachable from each widget's 48dp settings target. */
class WidgetConfigurationActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);enableEdgeToEdge();setResult(RESULT_CANCELED)
        val id=intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID)
        val provider=AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider
        val code=provider?.className?.substringAfterLast('.')?.removeSuffix("Receiver")
        val spec=WidgetCatalog.all.firstOrNull { it.code==code }
        if(id==AppWidgetManager.INVALID_APPWIDGET_ID || provider?.packageName!=packageName || spec==null) { finish();return }
        setContent { val appSettings by app.settings.flow.collectAsState(initial=cn.local.todo.data.AppSettings());TodoTheme("SYSTEM",appSettings.material,appSettings.os4,appSettings.blur,appSettings.smooth) {
            val store=remember { WidgetStore(this) }
            val saver=remember { Saver<WidgetConfig,String>(save={ Codec.encodeToString(it) },restore={ Codec.decodeFromString<WidgetConfig>(it) }) }
            var config by rememberSaveable(stateSaver=saver) { mutableStateOf(store.get(id)) }
            var data by remember { mutableStateOf<WidgetSnapshot?>(null) };var error by remember { mutableStateOf("") };var saving by remember { mutableStateOf(false) }
            val scope=rememberCoroutineScope()
            LaunchedEffect(Unit) { try { data=withContext(Dispatchers.IO) { WidgetSnapshot(app.repository.dao.occurrences(),app.repository.dao.events(),app.settings.get().categories) } } catch(e: Exception) { error=tr("无法读取待办，请重新打开配置页") } }
            FullPage("${spec.name} · ${spec.columns}×${spec.rows}",{ finish() },navigation=PageNavigation.Cancel,closeLabel=tr("取消配置")) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=pageTopSpace(),start=20.dp,end=20.dp,bottom=32.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Text(tr("组件设置"),style=AppType.sheetTitle)
                    Text(tr("每个桌面组件独立保存设置。"),style=AppType.caption)
                    data?.let { snapshot ->
                        val categories=(snapshot.categories+snapshot.items.filter { it.state!="DELETED" }.map { it.category }.filter { it.isNotBlank() }).distinct()
                        FormCard {
                            FormChoice("外观",listOf(tr("跟随系统"),"浅色","深色"),when(config.theme) { "LIGHT"->"浅色";"DARK"->"深色";else->tr("跟随系统") }) { config=config.copy(theme=when(it) { "浅色"->"LIGHT";"深色"->"DARK";else->"SYSTEM" }) }
                            Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Text(tr("隐藏具体内容"),Modifier.weight(1f));AppSwitch(config.hidden,{ config=config.copy(hidden=it) },Modifier.semantics { testTagsAsResourceId=true }.testTag("widget-hide-content")) }
                            if(spec.code=="W05") {
                                Text(tr("选择最多 3 个常用分组"),style=AppType.body)
                                categories.forEach { group -> Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(group in config.groups,{ on -> config=config.copy(groups=if(on) (config.groups+group).distinct().take(3) else config.groups-group) },enabled=group in config.groups || config.groups.size<3);Text(group,Modifier.weight(1f))
                                } }
                            } else if(!spec.needsTask) {
                                FormChoice(if(spec.needsGroup) tr("固定分组") else tr("统计／默认分组"),(if(!spec.needsGroup) listOf("全部分组") else emptyList())+categories,config.category.ifBlank { if(spec.needsGroup) tr("请选择分组") else "全部分组" },displayValue={if(it=="全部分组") tr(it) else it}) { config=config.copy(category=if(it=="全部分组") "" else it) }
                            }
                            if(spec.code=="S03") Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Text(tr("余量包含逾期事项"),Modifier.weight(1f));AppSwitch(config.includeOverdue,{ config=config.copy(includeOverdue=it) }) }
                            if(spec.code=="S01") FormChoice(tr("新建时提醒方式"),listOf(tr("跟随应用默认"),"普通通知","强提醒"),when(config.strong) { true->"强提醒";false->"普通通知";else->tr("跟随应用默认") }) { config=config.copy(strong=when(it) { "强提醒"->true;"普通通知"->false;else->null }) }
                            if(spec.code=="M03") FormChoice(tr("倒计时内容"),listOf("最近到期待办",tr("固定一条待办")),if(config.taskId.isBlank()) "最近到期待办" else tr("固定一条待办")) { config=config.copy(taskId=if(it=="最近到期待办") "" else snapshot.open(config).firstOrNull { it.due!=null }?.id?:"choose") }
                        }
                        if(spec.needsTask || (spec.code=="M03" && config.taskId.isNotBlank())) {
                            val choices=snapshot.items.filter { it.state!="DELETED" && when(spec.code) { "M04","L04"->it.task().checklist.isNotEmpty();"M05"->it.task().repeat.kind!=RepeatKind.NONE;"M03"->it.due!=null;else->true } }.sortedWith(compareByDescending<Occurrence> { it.pinned }.thenBy { it.state!="OPEN" }.thenBy { it.due })
                            Text(tr("选择固定待办"),style=AppType.sectionLabel)
                            if(choices.isEmpty()) Text(tr("暂无符合条件的待办，请先在应用中添加。"),style=AppType.body)
                            Column(Modifier.heightIn(max=300.dp).verticalScroll(rememberScrollState())) { choices.forEach { item -> Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                                RadioButton(config.taskId==item.id,{ config=config.copy(taskId=item.id) });Column(Modifier.weight(1f)) { Text(item.task().title,style=AppType.body,maxLines=2);Text("${item.category.ifBlank { "未分类" }} · ${item.date?:"未安排"}${if(item.state=="COMPLETED") tr(" · 已完成") else ""}",style=AppType.caption) }
                            } } }
                        }
                        if(spec.code=="M03") Text(tr("倒计时为估算值，刷新受系统后台调度影响；截止时间始终保留，提醒仍按应用设置触发。"),style=AppType.caption)
                    } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
                    AppButton({
                        val snapshot=data?:return@AppButton
                        val taskRequired=spec.needsTask || (spec.code=="M03" && config.taskId.isNotBlank())
                        if(taskRequired && snapshot.fixed(config)==null) { error=tr("请选择有效的待办");return@AppButton }
                        if(spec.needsGroup && (if(spec.code=="W05") config.groups.isEmpty() else config.category.isBlank())) { error=tr("请选择分组");return@AppButton }
                        saving=true;error=""
                        scope.launch { try {
                            withContext(Dispatchers.IO) { store.save(id,config);store.saveUndo(id,null);DesktopWidget(spec.code).update(this@WidgetConfigurationActivity,GlanceAppWidgetManager(this@WidgetConfigurationActivity).getGlanceIdBy(id));WidgetRefresh.schedule(this@WidgetConfigurationActivity) }
                            setResult(RESULT_OK,Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id));finish()
                        } catch(e: Exception) { error=tr("保存失败，请重试");saving=false } }
                    },Modifier.fillMaxWidth().heightIn(min=52.dp).semantics { testTagsAsResourceId=true }.testTag("widget-config-save"),enabled=data!=null && !saving) { Text(if(saving) tr("正在保存…") else tr("保存并应用")) }
                }
            }
        } }
    }
}
