package cn.local.todo

import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.Bundle
import android.view.*
import android.widget.TextView
import androidx.glance.appwidget.AppWidgetId
import androidx.glance.action.*
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.widget.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class) class WidgetTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val repo=c.app.repository
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val manager=AppWidgetManager.getInstance(c)
    private lateinit var host: AppWidgetHost
    private val allocated=mutableListOf<Int>();private val records=mutableListOf<String>()
    private lateinit var task: Occurrence
    @Before fun setup()=runBlocking {
        repo.initialize();val content=TaskContent("整理项目资料并核对附件",date=LocalDate.now().toString(),time="23:30",category="组件测试",checklist=listOf(CheckItem(text="确认人员"),CheckItem(text="准备资料")),repeat=RepeatRule(RepeatKind.DAILY))
        val def=Definition(newId(),Codec.encodeToString(content),active=false);repo.dao.put(def);task=Occurrence.create(def,content,content.date!!);repo.dao.put(task);records+=task.id
        val done=task.copy(id=newId(),definitionId=newId(),occurrenceKey="done",state="COMPLETED",ended=System.currentTimeMillis());repo.dao.put(done);records+=done.id
        repo.dao.put(ReminderEvent(newId(),task.id,task.version,System.currentTimeMillis()+600000,"NOTIFICATION"))
        instrumentation.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
        instrumentation.runOnMainSync { host=AppWidgetHost(c,7312);host.deleteHost();host.startListening() }
    }
    @After fun cleanup()=runBlocking {
        allocated.forEach { host.deleteAppWidgetId(it);WidgetStore(c).remove(it) };host.stopListening();instrumentation.uiAutomation.dropShellPermissionIdentity()
        records.forEach { repo.state(it,TaskState.DELETED) }
    }
    private fun bind(spec: WidgetSpec): Int {
        val id=host.allocateAppWidgetId();allocated+=id
        assertTrue(spec.code,manager.bindAppWidgetIdIfAllowed(id,ComponentName(c,"cn.local.todo.widget.${spec.code}Receiver")))
        WidgetStore(c).save(id,WidgetConfig(category="组件测试",groups=listOf("组件测试","生活"),taskId=if(spec.needsTask || spec.code=="M03") task.id else "",theme="LIGHT"))
        return id
    }
    private suspend fun render(spec: WidgetSpec,id: Int,width: Int,height: Int,theme: String="LIGHT",hidden: Boolean=false): AppWidgetHostView {
        val store=WidgetStore(c);store.save(id,store.get(id).copy(theme=theme,hidden=hidden))
        val options=Bundle().apply { putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,width);putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,width);putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,height);putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,height) }
        manager.updateAppWidgetOptions(id,options)
        DesktopWidget(spec.code).update(c,AppWidgetId(id))
        lateinit var view: AppWidgetHostView
        instrumentation.runOnMainSync { view=host.createView(c,id,manager.getAppWidgetInfo(id)) }
        // An existing provider can briefly return the preceding RemoteViews.
        // Wait for the requested theme too, otherwise DARK captures may still
        // show the previously rendered LIGHT widget and miss a real regression.
        val expectedText=if(theme=="DARK") 0xFFF0F6FF.toInt() else 0xFF17273D.toInt()
        withTimeout(20000) { while(true) { var ready=false;instrumentation.runOnMainSync { ready=collectText(view).any { it.text.isNotBlank() && !it.text.contains("正在读取") && it.currentTextColor==expectedText } };if(ready) break;delay(100) } }
        val density=c.resources.displayMetrics.density
        instrumentation.runOnMainSync { view.setPadding(0,0,0,0);view.measure(View.MeasureSpec.makeMeasureSpec((width*density).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((height*density).toInt(),View.MeasureSpec.EXACTLY));view.layout(0,0,view.measuredWidth,view.measuredHeight) }
        return view
    }
    private fun capture(view: View,name: String) {
        instrumentation.runOnMainSync {
            val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888);view.draw(Canvas(bitmap));val dir=File(c.getExternalFilesDir(null),"beta1025").apply { mkdirs() }
            File(dir,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            File(dir,"$name.txt").writeText(collectText(view).joinToString("\n") { "${it.text} | ${it.width}x${it.height} | visible=${it.visibility}" })
        }
    }
    @Test fun twentyProvidersRenderRealDataAndPickerPreviewsInBothThemes()=runBlocking {
        val providers=manager.installedProviders.filter { it.provider.packageName==c.packageName }
        assertEquals(20,providers.size);assertFalse(providers.any { it.provider.className.endsWith("TodoWidgetReceiver") || it.provider.className.endsWith("OverviewWidgetReceiver") })
        WidgetCatalog.all.forEach { spec ->
            val id=bind(spec);val info=manager.getAppWidgetInfo(id);assertNotNull(info.configure);assertTrue(info.previewImage!=0);assertEquals(AppWidgetProviderInfo.RESIZE_NONE,info.resizeMode)
            val width=if(spec.columns==2) 180 else 380;val height=when(spec.rows) { 1->88;2->210;else->440 }
            for(theme in listOf("LIGHT","DARK")) { val view=render(spec,id,width,height,theme);var texts=emptyList<String>();instrumentation.runOnMainSync { texts=collectText(view).map { it.text.toString() } };assertFalse(spec.code,texts.any { it.contains("无法加载") || it.contains("Problem loading") });if(spec.code in setOf("L01","W04")) {
                    val weekdayLabels=java.time.DayOfWeek.entries.map {cn.local.todo.i18n.weekdayLabel(it)}
                    assertTrue("${spec.code} must contain seven complete locale-aware weekday labels",texts.containsAll(weekdayLabels))
                };capture(view,"${spec.code}-$theme") }
        }
    }
    @Test fun largeFontTwentyProvidersKeepReadablePrimaryContent()=runBlocking {
        val device=androidx.test.uiautomator.UiDevice.getInstance(instrumentation)
        val old=device.executeShellCommand("settings get system font_scale").trim()
        try {
            device.executeShellCommand("settings put system font_scale 2");delay(1000)
            WidgetCatalog.all.forEach { spec ->
                val id=bind(spec)
                val view=render(spec,id,if(spec.columns==2) 180 else 380,when(spec.rows) { 1->88;2->210;else->440 })
                var readable=false
                instrumentation.runOnMainSync {
                    readable=collectText(view).any { it.visibility==View.VISIBLE && it.text.isNotBlank() && it.width>0 && it.height>0 }
                }
                assertTrue(spec.code,readable);capture(view,"${spec.code}-large")
            }
        } finally { device.executeShellCommand(if(old=="null") "settings delete system font_scale" else "settings put system font_scale $old") }
    }
    @Test fun hiddenPerInstanceConfigurationDoesNotLeakTitles()=runBlocking {
        val spec=WidgetCatalog.get("L04");val a=bind(spec);val b=bind(spec)
        val view=render(spec,a,380,440,hidden=true)
        var texts=emptyList<String>();instrumentation.runOnMainSync { texts=collectText(view).map { it.text.toString() } }
        assertTrue(texts.contains("内容已隐藏"));assertFalse(texts.any { it.contains(task.task().title) || it.contains("确认人员") })
        assertFalse(WidgetStore(c).get(b).hidden);capture(view,"L04-hidden")
    }
    @Test fun completeAndUndoUpdateOnlySelectedOccurrenceAndPreservePin()=runBlocking {
        val spec=WidgetCatalog.get("W01");val id=bind(spec);repo.pin(setOf(task.id),true)
        val callback=WidgetTaskAction();callback.onAction(c,AppWidgetId(id),actionParametersOf(WidgetCommandKey to "COMPLETE",WidgetTaskKey to task.id))
        assertEquals("COMPLETED",repo.dao.occurrence(task.id)!!.state);assertTrue(repo.dao.occurrence(task.id)!!.pinned);assertNotNull(WidgetStore(c).undo(id))
        callback.onAction(c,AppWidgetId(id),actionParametersOf(WidgetCommandKey to "UNDO"));assertEquals("OPEN",repo.dao.occurrence(task.id)!!.state);assertTrue(repo.dao.occurrence(task.id)!!.pinned)
    }
    @Test fun checklistControlsNeverCompleteWholeTask()=runBlocking {
        val id=bind(WidgetCatalog.get("L04"));WidgetTaskAction().onAction(c,AppWidgetId(id),actionParametersOf(WidgetCommandKey to "CHECK",WidgetTaskKey to task.id,WidgetCheckKey to task.task().checklist[0].id))
        val updated=repo.dao.occurrence(task.id)!!;assertTrue(updated.task().checklist[0].done);assertEquals("OPEN",updated.state)
    }
    @Test fun pinDoesNotChangeReminderVersionOrOtherRepeats()=runBlocking {
        val other=task.copy(id=newId(),occurrenceKey=LocalDate.now().plusDays(1).toString());records+=other.id;repo.dao.put(other)
        val before=repo.dao.eventsForOccurrence(task.id)
        assertEquals(1,repo.pin(setOf(task.id),true));val pinned=repo.dao.occurrence(task.id)!!;assertTrue(pinned.pinned);assertEquals(task.version,pinned.version)
        assertEquals(before,repo.dao.eventsForOccurrence(task.id));assertFalse(repo.dao.occurrence(other.id)!!.pinned)
    }
    @Test fun tabletLayoutsRemainUsable()=runBlocking {
        for(code in listOf("M01","M04","W01","L01","L03","L04","L05")) {
            val spec=WidgetCatalog.get(code);val id=bind(spec)
            val view=render(spec,id,if(spec.columns==2) 190 else 500,if(spec.rows==2) 260 else 500);capture(view,"$code-tablet")
        }
    }
    @Test fun largeFontAllTwentyWidgetsKeepTextWithinHostBounds()=runBlocking {
        val automation=instrumentation.uiAutomation
        fun shell(command: String) { automation.executeShellCommand(command).use { descriptor -> java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() } } }
        val original=android.provider.Settings.System.getFloat(c.contentResolver,"font_scale",1f)
        val errors=mutableListOf<String>()
        try {
            shell("settings put system font_scale 1.5");delay(1200)
            assertTrue(c.resources.configuration.fontScale>1.4f)
            for(spec in WidgetCatalog.all) {
                println("WIDGET_CLICK_CHECK " + spec.code)
                val id=bind(spec);val width=if(spec.columns==2) 170 else 360;val height=when(spec.rows) { 1->90;2->180;else->360 }
                val view=render(spec,id,width,height);capture(view,"${spec.code}-large")
                instrumentation.runOnMainSync { collectText(view).filter { it.visibility==View.VISIBLE && it.width>0 && it.text.isNotBlank() }.forEach { text ->
                    val rect=Rect(0,0,text.width,text.height);view.offsetDescendantRectToMyCoords(text,rect)
                    if(rect.bottom>view.height+2 || rect.right>view.width+2 || text.height==0) errors+="${spec.code} ${text.text}: $rect / ${view.height}"
                } }
            }
            assertTrue(errors.joinToString("\n"),errors.isEmpty())
        } finally { shell("settings put system font_scale $original") }
    }
    @Test fun configurationActivityPersistsPrivacyAndRefreshesOnlyItsInstance()=runBlocking {
        val spec=WidgetCatalog.get("M02");val id=bind(spec);val other=bind(spec)
        val device=androidx.test.uiautomator.UiDevice.getInstance(instrumentation);device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        val intent=Intent(c,WidgetConfigurationActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val scenario=androidx.test.core.app.ActivityScenario.launch<WidgetConfigurationActivity>(intent)
        try {
            device.takeScreenshot(File(c.getExternalFilesDir(null),"beta1025-config.png"))
            val toggle=device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.res("widget-hide-content")),15000)?:error("配置开关未显示")
            toggle.click()
            repeat(3) { if(device.findObject(androidx.test.uiautomator.By.res("widget-config-save"))?.visibleBounds?.height()?:0 < 80) device.swipe(device.displayWidth/2,device.displayHeight*3/4,device.displayWidth/2,device.displayHeight/3,18) }
            val button=device.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.res("widget-config-save")),10000)?:error("配置保存按钮未显示")
            button.click();withTimeout(10000) { while(!WidgetStore(c).get(id).hidden) delay(100) }
            assertFalse(WidgetStore(c).get(other).hidden)
        } finally { scenario.close() }
    }
    @Test fun actualHostBodyAndSettingsClicksOpenDistinctDestinationsForAllTwenty()=runBlocking {
        c.app.settings.update { it.copy(featureGuideVersion=cn.local.todo.ui.FEATURE_GUIDE_VERSION) }
        val scenario=androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        try {
            for(spec in WidgetCatalog.all) {
                println("WIDGET_CLICK_CHECK " + spec.code)
                val id=bind(spec)
                val view=render(spec,id,if(spec.columns==2) 180 else 380,when(spec.rows) { 1->88;2->210;else->440 })
                scenario.onActivity { activity -> activity.setContentView(view) }
                instrumentation.waitForIdleSync()
                val settingsMonitor=instrumentation.addMonitor(WidgetConfigurationActivity::class.java.name,null,false)
                try {
                    instrumentation.runOnMainSync {
                        val body=collectViews(view).first { it.isClickable && it.contentDescription?.toString()?.startsWith("设置")!=true }
                        assertTrue("Body click: " + spec.code,body.performClick())
                    }
                    delay(350);instrumentation.waitForIdleSync()
                    assertEquals("Body must not open settings: " + spec.code,0,settingsMonitor.hits)
                    scenario.onActivity { activity ->
                        val route=WidgetRoute.from(activity.intent)!!
                        val kind=when(spec.code) {
                            "S01"->"ADD";"S02","M02","M03","M04","M05","W02","L04"->"DETAIL"
                            "S04","W03"->"OVERDUE";"S05","W05","L03"->"GROUP"
                            "L01"->"MONTH";"W04"->"WEEK";"L05"->"HISTORY";else->"TODAY"
                        }
                        assertEquals(spec.code,kind,route.kind)
                        if(kind=="DETAIL") assertEquals(task.id,route.taskId)
                    }
                    instrumentation.runOnMainSync {
                        val settings=collectViews(view).first { it.contentDescription?.toString()=="设置"+spec.name }
                        var target: View=settings
                        while(!target.isClickable && target.parent is View) target=target.parent as View
                        assertTrue("Settings control: " + spec.code,target.performClick())
                    }
                    val settings=instrumentation.waitForMonitorWithTimeout(settingsMonitor,5000)
                    assertNotNull("Settings click: " + spec.code,settings)
                    assertEquals(id,settings.intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,-1))
                    instrumentation.runOnMainSync { settings.finish() }
                    delay(150)
                } finally { instrumentation.removeMonitor(settingsMonitor);host.deleteAppWidgetId(id);WidgetStore(c).remove(id);allocated.remove(id) }
            }
        } catch(e: Throwable) { e.printStackTrace();throw e } finally { runCatching { scenario.close() } }
    }
    @Test fun differentTaskIntentsCannotOverwriteEachOthersPendingIntent() {
        val first=WidgetRoute("DETAIL",taskId="first").intent(c)
        val second=WidgetRoute("DETAIL",taskId="second").intent(c)
        assertFalse(first.filterEquals(second))
        val one=android.app.PendingIntent.getActivity(c,0,first,android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val two=android.app.PendingIntent.getActivity(c,0,second,android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        assertNotEquals(one,two);one.cancel();two.cancel()
    }
    private fun collectViews(view: View): List<View> = listOf(view) + if(view is ViewGroup) (0 until view.childCount).flatMap { collectViews(view.getChildAt(it)) } else emptyList()
    private fun collectText(view: View): List<TextView> = if(view is TextView) listOf(view) else if(view is ViewGroup) (0 until view.childCount).flatMap { collectText(view.getChildAt(it)) } else emptyList()
}
