package cn.local.todo

import android.content.Context
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import cn.local.todo.sync.*
import cn.local.todo.ui.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Release201UiTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private var activity: ActivityScenario<MainActivity>?=null
    private lateinit var settings: AppSettings
    private lateinit var timer: FocusState
    private val ids=mutableSetOf<String>();private val recordIds=mutableSetOf<String>();private val historyIds=mutableSetOf<String>()
    private var idle=0L
    @Before fun setup()=runBlocking<Unit> {
        c.app.repository.initialize();settings=c.app.settings.get();timer=c.app.focus.current()
        c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,material=GlassMaterial.LIQUID)}
        idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("wm size 390x1200");device.executeShellCommand("wm density 160")
        cancelPointers()
        if(android.os.Build.VERSION.SDK_INT>=33)device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
        activity=ActivityScenario.launch(Intent(c,MainActivity::class.java))
    }
    @After fun cleanup()=runBlocking<Unit> {
        cancelPointers()
        activity?.onActivity {it.finish()};activity?.close()
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(timer)));c.app.settings.set(settings)
        recordIds.forEach {c.app.database.openHelper.writableDatabase.execSQL("DELETE FROM focus_records WHERE id=?",arrayOf(it))}
        historyIds.forEach {c.app.database.dao().deleteSyncHistory(it)}
        if(ids.isNotEmpty()) {c.app.repository.batchState(ids,TaskState.DELETED);c.app.repository.eraseTrash(ids)}
        c.app.focus.reconcile()
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset");Configurator.getInstance().waitForIdleTimeout=idle
    }
    private fun mount(width: Int=390,scale: Float=1f,dark: Boolean=false,body: @Composable (TodoViewModel)->Unit) {
        device.executeShellCommand("wm size ${width}x1200");Thread.sleep(350)
        activity!!.onActivity {a ->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme(if(dark) "DARK" else "LIGHT",GlassMaterial.LIQUID) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {body(vm)}}
        }}}
        inst.waitForIdleSync();Thread.sleep(700)
        refreshAccessibility()
    }
    private fun refreshAccessibility() {
        if(android.os.Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
        else inst.uiAutomation.serviceInfo?.let {inst.uiAutomation.serviceInfo=it}
    }
    private fun cancelPointers() {
        val now=android.os.SystemClock.uptimeMillis()
        val event=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_CANCEL,0f,0f,0)
        event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
        try {inst.uiAutomation.injectInputEvent(event,true)} finally {event.recycle()}
    }
    private fun find(tag: String): UiObject2 {
        device.wait(Until.findObject(By.res(tag)),15000)?.let {return it}
        device.takeScreenshot(File(c.getExternalFilesDir(null),"v201-missing-$tag.png"))
        device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"v201-missing-$tag.xml"))
        throw AssertionError("Missing $tag")
    }
    private fun show(tag: String): UiObject2 {
        repeat(15) {i->refreshAccessibility();device.findObject(By.res(tag))?.takeIf {it.visibleBounds.height()>15 && it.visibleBounds.centerY() in 150..(device.displayHeight-120)}?.let {return it};
            val h=device.displayHeight;val x=device.displayWidth/2;device.swipe(x,if(i<9) h*4/5 else h/3,x,if(i<9) h/3 else h*4/5,22);Thread.sleep(180)}
        return find(tag)
    }
    private fun shot(name: String) {device.takeScreenshot(File(c.getExternalFilesDir(null),"v201-$name.png"))}
    private fun accessibleNode(tag: String): android.view.accessibility.AccessibilityNodeInfo? {
        fun find(node: android.view.accessibility.AccessibilityNodeInfo?): android.view.accessibility.AccessibilityNodeInfo? {
            if(node==null)return null
            if(node.viewIdResourceName==tag)return node
            for(i in 0 until node.childCount)find(node.getChild(i))?.let {return it}
            return null
        }
        refreshAccessibility();return find(inst.uiAutomation.rootInActiveWindow)
    }
    @Test fun liquidSelectorRefractsPatternAndPressDoesNotChangeBarHeight() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=33)
        var selected by mutableIntStateOf(0)
        mount {
            val source=rememberGlassState()
            Box(Modifier.fillMaxSize()) {
                GlassSource(source,Modifier.fillMaxSize()) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val band=16.dp.toPx()
                        repeat((size.width/band).toInt()+1) {i->drawRect(if(i%2==0) androidx.compose.ui.graphics.Color(0xFFB3CFF4) else androidx.compose.ui.graphics.Color(0xFFF1F7FF),androidx.compose.ui.geometry.Offset(i*band,0f),androidx.compose.ui.geometry.Size(band,size.height))}
                    }
                }
                Row(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(horizontal=20.dp,vertical=220.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    FloatingNavigation(source,selected,{selected=it},Modifier.weight(1f).then(Modifier.semantics {testTag="v201-optics-nav"}))
                    CompositionLocalProvider(LocalGlassState provides source) {GlassButton(androidx.compose.material.icons.Icons.Outlined.Add,"独立新建",{},size=56.dp,tone=GlassTone.Blue)}
                }
            }
        }
        val nav=find("v201-optics-nav").visibleBounds;val height=nav.height();shot("selector-rest")
        val target=device.wait(Until.findObject(By.desc("日历")),5000)!!.visibleBounds
        println("Optics bar=$nav target=$target selected=$selected")
        val downTime=android.os.SystemClock.uptimeMillis()
        fun finger(action: Int) {
            val properties=android.view.MotionEvent.PointerProperties().apply {id=0;toolType=android.view.MotionEvent.TOOL_TYPE_FINGER}
            val coords=android.view.MotionEvent.PointerCoords().apply {x=target.centerX().toFloat();y=target.centerY().toFloat();pressure=if(action==android.view.MotionEvent.ACTION_UP) 0f else 1f;size=1f}
            val event=android.view.MotionEvent.obtain(downTime,android.os.SystemClock.uptimeMillis(),action,1,arrayOf(properties),arrayOf(coords),0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
            // Dispatch through the real Activity/Compose input pipeline. API 37's
            // emulator gesture monitor retains physical-display regions after wm
            // overrides and can accept an injected DOWN without delivering it.
            try {activity!!.onActivity {a ->
                val location=IntArray(2);a.window.decorView.getLocationOnScreen(location)
                event.offsetLocation(-location[0].toFloat(),-location[1].toFloat())
                val accepted=a.dispatchTouchEvent(event)
                if(action==android.view.MotionEvent.ACTION_DOWN)assertTrue("Activity must accept lens press",accepted)
            }} finally {event.recycle()}
        }
        finger(android.view.MotionEvent.ACTION_CANCEL)
        try {finger(android.view.MotionEvent.ACTION_DOWN);Thread.sleep(1200);shot("selector-pressed");assertEquals(height,find("v201-optics-nav").visibleBounds.height());assertEquals("Press must not commit selection",0,selected)}
        finally {finger(android.view.MotionEvent.ACTION_UP);finger(android.view.MotionEvent.ACTION_CANCEL)}
        val rest=android.graphics.BitmapFactory.decodeFile(File(c.getExternalFilesDir(null),"v201-selector-rest.png").path)
        val pressed=android.graphics.BitmapFactory.decodeFile(File(c.getExternalFilesDir(null),"v201-selector-pressed.png").path)
        var different=0
        for(y in (nav.top-16).coerceAtLeast(0) until (nav.bottom+16).coerceAtMost(rest.height))for(x in nav.left until nav.right)if(rest.getPixel(x,y)!=pressed.getPixel(x,y))different++
        rest.recycle();pressed.recycle();println("Optical pixels changed=$different selection after release=$selected");assertTrue("Press must visibly change the actual optical lens",different>20)
        device.wait(Until.findObject(By.desc("日历")),5000)!!.click()
        repeat(20) {if(selected==1)return;Thread.sleep(50)}
        assertEquals(1,selected)
    }
    @Test fun aboutMatchesApprovedDisclosureAndThanksAcrossLayouts() {
        mount {vm->SettingsSheet(vm,section="关于",onClose={})}
        find("about-check-update");shot("about-phone")
        show("about-current-release").click();Thread.sleep(300)
        assertFalse(device.hasObject(By.textContains("#B261019001")))
        show("about-current-release").click()
        show("about-thanks-rihang");shot("about-credits")
        show("about-credits").click();Thread.sleep(300)
        assertFalse(device.hasObject(By.text("用户 Rihang737")))
        for((width,scale) in listOf(1200 to 1f,390 to 2f)) {
            mount(width,scale,true) {vm->SettingsSheet(vm,section="关于",onClose={})}
            show("about-check-update");shot("about-$width-$scale")
            // Disclosure state is intentionally saveable across layout changes.
            show("about-update-settings")
            val disclosure=accessibleNode("about-update-settings")!!
            if(androidx.core.view.accessibility.AccessibilityNodeInfoCompat.wrap(disclosure).stateDescription?.toString()!="已展开") {
                assertTrue(disclosure.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
            }
            Thread.sleep(250)
            shot("about-update-open-$width-$scale")
            show("update-source-GITHUB");assertFalse(show("update-source-GITEE").isEnabled)
        }
    }
    @Test fun taskStatsSwitchSeriesAndKeepOngoingSeparate()=runBlocking<Unit> {
        val repo=c.app.repository
        val id=repo.create(TaskContent("专注统计验证",date=java.time.LocalDate.now().plusDays(1).toString(),repeat=RepeatRule(RepeatKind.DAILY,count=2),reminders=emptyList()))
        val item=repo.dao.occurrence(id)!!;val second=repo.dao.occurrencesForDefinition(item.definitionId).first {it.id!=id};ids+=repo.dao.occurrencesForDefinition(item.definitionId).map {it.id}
        val at=System.currentTimeMillis()-120000
        listOf(id to 60000L,second.id to 60000L).forEach {(task,ms)->val record=FocusRecord(newId(),at,at+ms,ms,task==id,task,"专注统计验证",listOf(FocusSpan(at,ms)),seriesId=item.definitionId);recordIds+=record.id;repo.dao.put(FocusRecordRow.from(record))}
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(FocusState(token=newId(),status=FocusStatus.PAUSED,phase=FocusPhase.WORK,goal=60000,remaining=50000,spans=listOf(FocusSpan(at,10000)),taskId=id,taskTitle="专注统计验证",seriesId=item.definitionId))))
        mount {vm->TaskDetails(vm,item,{},{},{},{})}
        assertEquals("1",show("task-focus-count").text)
        assertEquals("1 分钟",show("task-focus-duration").text)
        show("task-focus-series").click();Thread.sleep(400)
        assertEquals("2 分钟",show("task-focus-duration").text)
        assertTrue(show("task-focus-ongoing").text.contains("10 秒"));shot("task-stats")
    }
    @Test fun quickCompletionRequiresConfirmationCanUndoAndRetainsResult()=runBlocking<Unit> {
        val id=c.app.repository.create(TaskContent("快捷完成验证",kind=TimeKind.NONE,reminders=emptyList()));ids+=id
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(FocusState(token=newId(),status=FocusStatus.FINISHED,taskId=id,taskTitle="快捷完成验证",sessionId=newId(),plan=FocusPreferences(rounds=1),total=1,done=1,focused=60000))))
        mount {vm->FocusTimerPage(vm,{})}
        show("focus-complete-task").click();assertEquals("OPEN",c.app.database.dao().occurrence(id)!!.state)
        device.wait(Until.findObject(By.text("确认完成")),5000)!!.click()
        withTimeout(10000) {while(c.app.database.dao().occurrence(id)!!.state!="COMPLETED")delay(100)}
        show("focus-task-completed");show("focus-result-done");shot("quick-complete")
        show("focus-undo-task").click()
        withTimeout(10000) {while(c.app.database.dao().occurrence(id)!!.state!="OPEN")delay(100)}
        show("focus-complete-task");assertEquals(FocusStatus.FINISHED,c.app.focus.current().status)
    }
    @Test fun syncHistoryShowsAllStatusesDetailsAndConfirmsDeletion()=runBlocking<Unit> {
        val dao=c.app.database.dao()
        HistoryOutcome.entries.forEachIndexed {i,outcome ->
            val h=SyncHistory(newId(),System.currentTimeMillis()-i*1000,"测试平板$i","peer$i",SyncMode.BOTH,true,outcome=outcome,active=false,localCommitted=i==0,peerCommitted=i==0,message="测试同步结果")
            historyIds+=h.id;dao.put(h.row());dao.putHistoryChanges(listOf(SyncHistoryChange(h.id,0,"RECEIVE","TASK","新增","历史里的待办标题")))
        }
        mount {vm->SyncHistoryDialog(vm,{})}
        find("sync-history");shot("history-list")
        val link=device.wait(Until.findObject(By.text("查看变更明细")),5000)!!;link.click()
        show("sync-history-changes")
        shot("history-detail")
        device.wait(Until.findObject(By.text("删除")),5000)!!.click()
        device.wait(Until.findObject(By.text("取消")),5000)!!.click()
        assertTrue(dao.syncHistory().any {it.id in historyIds})
    }
}
