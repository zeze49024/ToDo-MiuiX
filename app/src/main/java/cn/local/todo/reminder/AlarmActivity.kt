package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import cn.local.todo.app
import cn.local.todo.MainActivity
import cn.local.todo.data.Occurrence
import cn.local.todo.ui.*
import kotlinx.coroutines.*

class AlarmActivity: ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);setShowWhenLocked(true);setTurnScreenOn(true);enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { var style by remember { mutableStateOf(cn.local.todo.data.AppSettings()) }
            LaunchedEffect(Unit) { if(BootMirror.unlocked(this@AlarmActivity)) style=app.settings.get() }
            TodoTheme(style.theme,style.material,style.os4,style.blur,style.smooth) { AlarmScreen { finish() } }
        }
    }
}
@Composable private fun AlarmScreen(onEmpty: ()->Unit) {
    val c=LocalContext.current;val scope=rememberCoroutineScope()
    var ids by remember { mutableStateOf(emptyList<String>()) };var items by remember { mutableStateOf(emptyList<Occurrence>()) }
    var index by remember { mutableIntStateOf(0) };var snooze by remember { mutableStateOf(false) };var more by remember { mutableStateOf(false) }
    var minutes by remember { mutableIntStateOf(BootMirror.snooze(c)) };var loaded by remember { mutableStateOf(false) }
    val unlocked=BootMirror.unlocked(c)
    LaunchedEffect(Unit) { while(true) {
        ids=BootMirror.ringing(c).toList()
        if(unlocked) { items=withContext(Dispatchers.IO) { ids.mapNotNull { c.app.repository.dao.occurrence(it) } };minutes=c.app.settings.get().snooze }
        loaded=true;if(ids.isEmpty()) { onEmpty();break };delay(500)
    } }
    val id=ids.getOrNull(index.coerceAtMost((ids.size-1).coerceAtLeast(0)))
    val item=items.firstOrNull { it.id==id }
    fun action(action: String,m: Int?=null,at: Long?=null) {
        fun execute() { if(id!=null) scope.launch {
            if(unlocked) withContext(Dispatchers.IO) { applyAction(c,id,action,m,at) }
            else { c.sendBroadcast(Intent(c,ActionReceiver::class.java).putExtra("id",id).putExtra("action",action)) }
        } }
        val keyguard=c.getSystemService(android.app.KeyguardManager::class.java)
        if(action in listOf("COMPLETE","SKIP") && keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(c as android.app.Activity,object: android.app.KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() { execute() } })
        else execute()
    }
    @Composable fun info() {
            Box(Modifier.size(96.dp).border(1.dp,MaterialTheme.colorScheme.primary.copy(alpha=.16f),CircleShape).padding(8.dp).background(MaterialTheme.colorScheme.primaryContainer,CircleShape),contentAlignment=Alignment.Center) { Icon(Icons.Outlined.Alarm,null,Modifier.size(36.dp),tint=MaterialTheme.colorScheme.primary) }
            Text(tr("待办提醒"),style=AppType.sectionTitle,color=LocalExtra.current.secondary)
            Text(item?.task()?.title?:if(loaded) tr("有待办事项需要处理") else tr("正在读取提醒…"),style=AppType.alarmTitle,maxLines=3,textAlign=TextAlign.Center)
            Text(item?.task()?.let(::taskTime)?:tr("请解锁查看待办"),style=AppType.alarmTime,color=LocalExtra.current.secondary,textAlign=TextAlign.Center)
            if(ids.size>1) Row(verticalAlignment=Alignment.CenterVertically) { cn.local.todo.ui.AppIconButton({ index=(index-1+ids.size)%ids.size }) { Icon(Icons.Outlined.ChevronLeft,tr("上一项")) };Text(tr("{0}/{1} 项提醒" ,index+1,ids.size),style=AppType.body);cn.local.todo.ui.AppIconButton({ index=(index+1)%ids.size }) { Icon(Icons.Outlined.ChevronRight,tr("下一项")) } }
    }
    @Composable fun buttons() {
            if(unlocked) Button({ action("COMPLETE") },Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text(tr("完成"),style=AppType.alarmButtonLabel) }
            Surface(color=MaterialTheme.colorScheme.primaryContainer,shape=ButtonDefaults.shape,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp).combinedClickable(onClick={ action("SNOOZE",minutes) },onLongClick={ if(unlocked) snooze=true })) {
                Box(Modifier.padding(16.dp),contentAlignment=Alignment.Center) { Text(tr("稍后 {0} 分钟" ,minutes),style=AppType.alarmButtonLabel,color=MaterialTheme.colorScheme.onPrimaryContainer) }
            }
            OutlinedButton({ action("STOP") },Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text(tr("停止响铃"),style=AppType.alarmButtonLabel) }
            if(unlocked) Box { TextButton({ more=true }) { Text(tr("更多")) };DropdownMenu(more,{ more=false }) {
                DropdownMenuItem({ Text(tr("待办详情")) },{ more=false;c.startActivity(Intent(c,MainActivity::class.java).putExtra("id",id));onEmpty() })
                DropdownMenuItem({ Text(tr("选择延后时间")) },{ more=false;snooze=true })
                DropdownMenuItem({ Text(tr("停止本期后续提醒")) },{ more=false;action("PAUSE") })
                if(item?.task()?.repeat?.kind!=cn.local.todo.domain.RepeatKind.NONE) DropdownMenuItem({ Text(tr("跳过本期")) },{ more=false;action("SKIP") })
            } }    }
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val compact=maxHeight<500.dp
            val breathingSpace=if(compact) 0.dp else (maxHeight*.12f).coerceAtMost(100.dp)
            if(compact && maxWidth>=600.dp) Row(Modifier.fillMaxSize().padding(20.dp),horizontalArrangement=Arrangement.spacedBy(24.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) { info() }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) { buttons() }
            } else Column(Modifier.widthIn(max=600.dp).fillMaxSize().verticalScroll(rememberScrollState()).align(Alignment.Center).padding(horizontal=28.dp,vertical=if(compact) 12.dp else 28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(compact) 12.dp else 20.dp)) {
                Spacer(Modifier.height(breathingSpace));info();Spacer(Modifier.height(breathingSpace));buttons()
            }
        }
    }
    if(snooze) SnoozeDialog({ snooze=false }) { minutes,at -> snooze=false;action("SNOOZE",minutes,at) }
}
