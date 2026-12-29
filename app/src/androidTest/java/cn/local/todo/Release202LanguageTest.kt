package cn.local.todo

import android.content.*
import android.app.NotificationManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.domain.*
import cn.local.todo.focus.*
import cn.local.todo.i18n.*
import cn.local.todo.reminder.*
import cn.local.todo.ui.*
import cn.local.todo.widget.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.time.LocalDate

class Release202LanguageTest {
    private val c=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var before: AppSettings
    private lateinit var timer: FocusState
    private var original=AppLanguage.SIMPLIFIED
    private var id=""
    @Before fun prepare()=runBlocking<Unit> {
        c.app.repository.initialize();before=c.app.settings.get();timer=c.app.focus.current();original=Localizer.choice
        c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION,material=GlassMaterial.LIQUID)}
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(FocusState())))
        id=c.app.repository.create(TaskContent("取消",note="关闭",date=LocalDate.now().plusDays(1).toString(),reminders=emptyList()))
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("wm size 390x1200");device.executeShellCommand("wm density 160")
        if(android.os.Build.VERSION.SDK_INT>=33)device.executeShellCommand("pm grant ${c.packageName} android.permission.POST_NOTIFICATIONS")
        scenario=ActivityScenario.launch(Intent(c,MainActivity::class.java))
        Thread.sleep(600)
    }
    @After fun restore()=runBlocking<Unit> {
        scenario.onActivity {it.finish()};scenario.close()
        Notifications.dismiss(c,id)
        c.app.focus.stop();c.app.focus.acknowledge()
        c.app.database.openHelper.writableDatabase.execSQL("DELETE FROM focus_records WHERE taskId=?",arrayOf(id))
        c.app.database.dao().put(FocusTimerRow(payload=Codec.encodeToString(timer)));c.app.settings.set(before)
        c.app.repository.batchState(setOf(id),TaskState.DELETED);c.app.repository.eraseTrash(setOf(id));c.app.focus.reconcile()
        inst.runOnMainSync {Localizer.select(original)}
        device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
    }
    private fun mount(width: Int=390,scale: Float=1f,body: @Composable (TodoViewModel)->Unit) {
        device.executeShellCommand("wm size ${width}x1200")
        Thread.sleep(500)
        scenario.onActivity {a->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {TodoTheme("LIGHT",GlassMaterial.LIQUID) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(androidx.compose.ui.platform.LocalDensity.current.density,scale)) {
                Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {body(vm)}
            }
        }}}
        inst.waitForIdleSync();Thread.sleep(500);cache()
    }
    private fun cache() {if(android.os.Build.VERSION.SDK_INT>=34)inst.uiAutomation.clearCache() else inst.uiAutomation.serviceInfo?.let {inst.uiAutomation.serviceInfo=it}}
    private fun findText(text: String): UiObject2 {
        cache();device.wait(Until.findObject(By.text(text)),10000)?.let {return it}
        val name="missing-"+text.hashCode();shot(name);device.dumpWindowHierarchy(File(c.getExternalFilesDir(null),"v202-$name.xml"))
        throw AssertionError("Missing $text; language=${Localizer.choice}; locale=${Localizer.locale}")
    }
    private fun shot(name: String) {device.takeScreenshot(File(c.getExternalFilesDir(null),"v202-$name.png"))}
    private fun select(language: AppLanguage) {inst.runOnMainSync {Localizer.select(language)};Thread.sleep(650);cache()}

    @Test fun actualPickerSwitchesFourLanguagesWithoutRecreatingActivityOrResettingFocus()=runBlocking<Unit> {
        c.app.focus.start(id,FocusPreferences(work=2));c.app.focus.pause()
        val active=c.app.focus.current()
        mount {vm->SettingsSheet(vm,section="应用语言",onClose={})}
        var activity: MainActivity?=null;scenario.onActivity {activity=it}
        for(language in listOf(AppLanguage.TRADITIONAL,AppLanguage.ENGLISH,AppLanguage.JAPANESE,AppLanguage.SIMPLIFIED)) {
            findText(language.nativeName).click();Thread.sleep(800);cache()
            assertEquals(language,Localizer.choice);findText(tr("应用语言"))
            inst.runOnMainSync {Localizer.initialize(c)}
            assertEquals("Selection must survive reloading stored preferences",language,Localizer.choice)
            scenario.onActivity {assertSame(activity,it);assertFalse(it.isFinishing)}
            val current=c.app.focus.current();assertEquals(active.token,current.token);assertEquals(FocusStatus.PAUSED,current.status);assertEquals(active.remaining,current.remaining)
            assertEquals("取消",c.app.repository.dao.occurrence(id)!!.task().title)
            if(android.os.Build.VERSION.SDK_INT>=33)assertEquals(language.tag,c.getSystemService(android.app.LocaleManager::class.java).applicationLocales.toLanguageTags())
            assertNotEquals("",WidgetCatalog.get("S01").name)
            val localized=Localizer.context(c)
            assertEquals(tr("待办"),localized.getString(R.string.app_name))
            shot("picker-${language.tag}")
        }
        findText(tr("跟随系统")).click();Thread.sleep(600);assertEquals(AppLanguage.SYSTEM,Localizer.choice)
    }
    @Test fun settingsTaskDetailsCalendarAndLargeTextKeepUserContentAndRoutes()=runBlocking<Unit> {
        for(language in listOf(AppLanguage.ENGLISH,AppLanguage.JAPANESE,AppLanguage.TRADITIONAL)) {
            select(language)
            mount {vm->SettingsSheet(vm,onClose={})}
            findText(tr("应用语言")).click();findText(tr("应用语言"));shot("settings-${language.tag}")
            val row=c.app.repository.dao.occurrence(id)!!
            mount {vm->TaskDetails(vm,row,{},{},{},{})}
            findText("取消");findText("关闭");findText(tr("待办详情"));shot("details-${language.tag}")
            mount {vm->CalendarPage(emptyList(),true,{},{},{},LocalDate.now(),{},true,180.dp,0.dp,20.dp,{})}
            cache();assertNotNull(device.wait(Until.findObject(By.desc(tr("月"))),10000));assertNotNull(device.findObject(By.desc(tr("周"))));shot("calendar-${language.tag}")
            mount(390,2f) {vm->SettingsSheet(vm,section="应用语言",onClose={})}
            findText("English");shot("large-${language.tag}")
        }
        select(AppLanguage.ENGLISH);mount(1200) {vm->SettingsSheet(vm,section="关于",onClose={})};findText(tr("检查更新"));shot("about-tablet-en")
    }
    @Test fun notificationsAndAllWidgetNamesUseCurrentLanguageWithoutChangingTaskText()=runBlocking<Unit> {
        val task=c.app.repository.dao.occurrence(id)!!.task()
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.notify(Notifications.id(id),Notifications.build(c,id,task.title,taskTime(task),false))
        for(language in listOf(AppLanguage.ENGLISH,AppLanguage.JAPANESE,AppLanguage.TRADITIONAL,AppLanguage.SIMPLIFIED)) {
            select(language)
            Notifications.refreshLanguage(c)
            val n=manager.activeNotifications.first {it.id==Notifications.id(id)}.notification
            assertEquals("取消",n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
            assertEquals(tr("完成"),n.actions.first().title.toString())
            assertEquals(tr("有待办到期"),n.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
            val state=FocusState(status=FocusStatus.RUNNING,phase=FocusPhase.WORK,remaining=120000,goal=120000,taskTitle="取消")
            val focus=FocusNotifications.notification(c,state,c.app.focus.now(),false)
            assertEquals(tr("专注中"),focus.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
            assertEquals(tr("暂停"),focus.actions.first().title.toString())
            val resources=Localizer.context(c).resources
            for(spec in WidgetCatalog.all) {
                val res=resources.getIdentifier("widget_${spec.code.lowercase()}","string",c.packageName)
                assertTrue(res!=0);assertTrue(resources.getString(res).isNotBlank());assertTrue(spec.name.isNotBlank())
            }
        }
        Notifications.dismiss(c,id);Notifications.refreshLanguage(c)
        assertFalse(manager.activeNotifications.any {it.id==Notifications.id(id)})
    }
    @Test fun materialPreviewUpdatesLanguageWithoutResettingManualSelection() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=33)
        val idle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        try {
            select(AppLanguage.ENGLISH)
            mount {vm->Column(Modifier.fillMaxSize().padding(top=160.dp)) {MaterialThemePage(cn.local.todo.data.AppSettings(),true,{})}}
            val tab=device.wait(Until.findObject(By.res("material-LIQUID-tab-1")),10000)!!
            tab.click();Thread.sleep(400)
            select(AppLanguage.JAPANESE)
            val current=device.wait(Until.findObject(By.res("material-LIQUID-tab-1")),10000)!!
            shot("material-japanese")
            // The test tag is on the outer layout node; selectable semantics
            // may be a child node in the platform accessibility tree.
            val control=if(current.contentDescription==tr("日历")) current else current.findObject(By.desc(tr("日历")))
            assertNotNull(control);assertEquals(tr("日历"),control!!.contentDescription)
            fun previewState(node: android.view.accessibility.AccessibilityNodeInfo?): String? {
                if(node==null)return null
                if(node.viewIdResourceName=="material-preview-LIQUID")return node.stateDescription?.toString()
                for(i in 0 until node.childCount) previewState(node.getChild(i))?.let {return it}
                return null
            }
            assertEquals(tr("预览选中：{0}",tr("日历")),previewState(inst.uiAutomation.rootInActiveWindow))
        } finally {Configurator.getInstance().waitForIdleTimeout=idle}
    }
}
