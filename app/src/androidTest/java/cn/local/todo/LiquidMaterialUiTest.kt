package cn.local.todo

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File
import kotlin.math.abs

class LiquidMaterialUiTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private var scenario: ActivityScenario<MainActivity>?=null
    private lateinit var original: AppSettings
    private var oldIdle=0L
    @Before fun setup() {
        original=runBlocking {context.app.settings.get()}
        oldIdle=Configurator.getInstance().waitForIdleTimeout;Configurator.getInstance().waitForIdleTimeout=0
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard")
        // Keep software-GPU emulator fixtures at a phone-sized pixel budget.
        // The test below independently exercises tablet and large-text layouts.
        device.executeShellCommand("wm size 390x1000");device.executeShellCommand("wm density 160");Thread.sleep(800)
        scenario=ActivityScenario.launch(MainActivity::class.java)
    }
    @After fun cleanup() {
        scenario?.close();device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        runBlocking {context.app.settings.set(original)}
        Configurator.getInstance().waitForIdleTimeout=oldIdle
    }
    private fun find(tag: String): UiObject2 {
        repeat(100) {
            if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
            device.findObject(By.res(tag))?.let {return it};Thread.sleep(100)
        }
        throw AssertionError("Missing $tag")
    }
    private fun shot(name: String) {Thread.sleep(500);assertTrue(device.takeScreenshot(File(context.getExternalFilesDir(null),"liquid200-$name.png")))}
    private fun awaitValue(message: String,condition: ()->Boolean) {repeat(100) {if(condition()) return;Thread.sleep(100)};assertTrue(message,condition())}
    private fun show(tag: String): UiObject2 {
        repeat(18) {i ->
            if(Build.VERSION.SDK_INT>=34) inst.uiAutomation.clearCache()
            device.findObject(By.res(tag))?.takeIf {it.visibleBounds.height()>25 && it.visibleBounds.centerY() in 150..(device.displayHeight-90)}?.let {return it}
            val h=device.displayHeight
            if(i<9) device.swipe(device.displayWidth/2,h*3/4,device.displayWidth/2,h/3,25)
            else device.swipe(device.displayWidth/2,h/3,device.displayWidth/2,h*3/4,25)
            Thread.sleep(180)
        }
        return find(tag)
    }
    private fun picker() {
        scenario!!.onActivity {a-> val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {
            val settings by context.app.settings.flow.collectAsState(initial=AppSettings())
            TodoTheme(settings.theme,settings.material) {SettingsSheet(vm,section="材质主题",onClose={})}
        }}
    }

    @Test fun settingsSelectionIsImmediatePersistentAndUnavailableOnOldAndroid() {
        runBlocking {context.app.settings.update {it.copy(material=GlassMaterial.LIQUID)}}
        scenario!!.onActivity {a-> val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {
            val settings by context.app.settings.flow.collectAsState(initial=AppSettings())
            TodoTheme(settings.theme,settings.material) {SettingsSheet(vm,section="材质主题",onClose={})}
        }}
        if(Build.VERSION.SDK_INT<33) {
            // Explicit old navigation requests return to settings; no hidden picker can reopen.
            for(width in listOf(390,1200)) {
                device.executeShellCommand("wm size ${width}x1000");Thread.sleep(700);picker()
                assertTrue(device.wait(Until.hasObject(By.text("外观")),5000))
                assertFalse(device.hasObject(By.text("材质主题")))
                assertFalse(device.hasObject(By.res("material-LIQUID")))
                assertFalse(settingsSections.contains("材质主题"))
                shot("stable200-settings-old-$width")
            }
            assertEquals(GlassMaterial.FROSTED,runBlocking {context.app.settings.get().material})
            val saved=runBlocking {context.app.settings.get()}
            runBlocking {context.app.settings.set(saved.copy(material=GlassMaterial.LIQUID).forBackupRestore());context.app.settings.reconcileMaterial()}
            assertEquals(GlassMaterial.FROSTED,runBlocking {SettingsStore(context).get().material})
            assertEquals(saved.theme,runBlocking {context.app.settings.get().theme})
        } else {
            find("material-LIQUID");shot("stable200-picker")
            // Header/scene are no longer material-selection targets.
            show("material-FROSTED").click();Thread.sleep(200)
            assertEquals(GlassMaterial.LIQUID,runBlocking {context.app.settings.get().material})
            show("material-use-FROSTED").click()
            repeat(50) {if(runBlocking {context.app.settings.get().material}!=GlassMaterial.FROSTED) Thread.sleep(100)}
            assertEquals(GlassMaterial.FROSTED,runBlocking {context.app.settings.get().material})
            scenario!!.recreate();Thread.sleep(400)
            assertEquals(GlassMaterial.FROSTED,runBlocking {SettingsStore(context).get().material})
            scenario!!.onActivity {a-> val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {
                val settings by context.app.settings.flow.collectAsState(initial=AppSettings())
                TodoTheme(settings.theme,settings.material) {SettingsSheet(vm,section="材质主题",onClose={})}
            }}
            val use=show("material-use-LIQUID")
            awaitValue("Theme selection must be enabled after recreation") {use.isEnabled}
            use.click()
            awaitValue("Liquid choice must be saved") {runBlocking {context.app.settings.get().material}==GlassMaterial.LIQUID}
            assertEquals(GlassMaterial.LIQUID,runBlocking {context.app.settings.get().material})
        }
    }

    @Test fun flowingBackgroundNeverAutoselectsAndRealControlsStaySandboxed() {
        Assume.assumeTrue(Build.VERSION.SDK_INT>=33)
        runBlocking {context.app.settings.update {it.copy(material=GlassMaterial.LIQUID)}};picker()
        show("material-LIQUID-tab-1").click()
        awaitValue("Preview click selects only its demo tab") {find("material-LIQUID-tab-1").isSelected}
        // Observe only exposed background pixels above the production group labels.
        fun background(): IntArray {
            val rect=find("material-preview-LIQUID").visibleBounds
            val file=File(context.getExternalFilesDir(null),"beta6-flow-frame.png")
            assertTrue(device.takeScreenshot(file));val bitmap=BitmapFactory.decodeFile(file.absolutePath)
            return try {IntArray(12) {i ->bitmap.getPixel(rect.left+10+(rect.width()-20)*i/12,rect.top+8)}} finally {bitmap.recycle()}
        }
        Thread.sleep(700);val before=background();Thread.sleep(1800);val after=background()
        fun change(a: IntArray,b: IntArray)=a.indices.sumOf {i ->abs(android.graphics.Color.red(a[i])-android.graphics.Color.red(b[i]))+abs(android.graphics.Color.green(a[i])-android.graphics.Color.green(b[i]))+abs(android.graphics.Color.blue(a[i])-android.graphics.Color.blue(b[i]))}
        assertTrue("Flowing background must visibly change",change(before,after)>18)
        Thread.sleep(4500)
        assertTrue("No automatic selection after idle",find("material-LIQUID-tab-1").isSelected)
        assertFalse(device.hasObject(By.res("material-demo-LIQUID")))
        show("material-LIQUID-tab-0").click()
        val first=find("material-LIQUID-tab-0").visibleBounds;val last=find("material-LIQUID-tab-3").visibleBounds
        device.swipe(first.centerX(),first.centerY(),last.centerX(),last.centerY(),35)
        awaitValue("Real preview drag commits at release") {find("material-LIQUID-tab-3").isSelected}
        val label=show("material-LIQUID-filter-1");println("FILTER bounds ${label.visibleBounds}");shot("beta6-filter-before");label.click();Thread.sleep(500);shot("beta6-filter-after")
        // Non-tab selectable controls expose selection as checked to Android accessibility.
        awaitValue("Real group label switches checked state") {find("material-LIQUID-filter-1").isChecked}
        val card=show("task-card-material-preview-LIQUID").visibleBounds
        device.swipe(card.left+card.width()/6,card.centerY(),card.right-16,card.centerY(),35)
        assertTrue(device.wait(Until.hasObject(By.textContains("示例已完成")),5000))
        assertNull(runBlocking {context.app.database.dao().occurrence("material-preview-LIQUID")})
        show("material-LIQUID-add").click()
        assertTrue(device.wait(Until.hasObject(By.textContains("不会创建真实待办")),3000))
        assertEquals(GlassMaterial.LIQUID,runBlocking {context.app.settings.get().material})
        scenario!!.moveToState(Lifecycle.State.CREATED);Thread.sleep(1000);scenario!!.moveToState(Lifecycle.State.RESUMED)
        assertTrue("Lifecycle never changes manual selection",find("material-LIQUID-tab-3").isSelected)
        val scale=device.executeShellCommand("settings get global animator_duration_scale").trim()
        try {
            device.executeShellCommand("settings put global animator_duration_scale 0")
            scenario!!.moveToState(Lifecycle.State.STARTED);scenario!!.moveToState(Lifecycle.State.RESUMED);Thread.sleep(1000)
            val still=background();Thread.sleep(1500)
            assertEquals("System-disabled animation freezes background",0,change(still,background()))
        } finally {device.executeShellCommand("settings put global animator_duration_scale ${if(scale=="null") "1.0" else scale}")}
        shot("beta6-interactive-preview")
    }

    @Test fun previewLayoutsSupportTabletAndDarkLargeText() {
        Assume.assumeTrue(Build.VERSION.SDK_INT>=33)
        for((width,scale) in listOf(1200 to 1f,390 to 2f)) {
            device.executeShellCommand("wm size ${width}x1000");Thread.sleep(700)
            scenario!!.onActivity {a ->val vm=ViewModelProvider(a)[TodoViewModel::class.java];a.setContent {
                TodoTheme(if(scale>1) "DARK" else "LIGHT",GlassMaterial.LIQUID) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {SettingsSheet(vm,section="材质主题",onClose={})}
                }
            }}
            show("material-preview-LIQUID");shot("beta6-picker-$width-$scale")
            assertTrue(show("material-use-LIQUID").visibleBounds.width()>100)
            show("material-FROSTED-tab-2").click()
            awaitValue("Frosted preview tab is interactive") {find("material-FROSTED-tab-2").isSelected}
            assertTrue(show("material-use-FROSTED").visibleBounds.width()>100)
        }
    }

    @Test fun bottomTabsKeepNewButtonSeparateAndSupportClickDragTabletAndLargeText() {
        for((width,scale) in listOf(390 to 1f,1200 to 1f,390 to 2f)) {
            device.executeShellCommand("wm size ${width}x1000");device.executeShellCommand("wm density 160");Thread.sleep(1200)
            var selected by mutableIntStateOf(0);var added=0
            scenario!!.onActivity {a->a.setContent {TodoTheme(if(scale>1f) "DARK" else "LIGHT",GlassMaterial.LIQUID) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                    val source=rememberGlassState()
                    Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {
                        GlassSource(source,Modifier.fillMaxSize()) {Text("背景内容",Modifier.padding(100.dp))}
                        // Isolate component gestures from the API 37 launcher monitor: wm
                        // size/density overrides leave its mandatory region at native pixel sizes.
                        Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=96.dp).widthIn(max=560.dp).fillMaxWidth().padding(20.dp),horizontalArrangement=Arrangement.spacedBy(16.dp),verticalAlignment=Alignment.CenterVertically) {
                            FloatingNavigation(source,selected,{selected=it},Modifier.weight(1f).testTag("qa-nav"))
                            CompositionLocalProvider(LocalGlassState provides source) {GlassButton(Icons.Outlined.Add,"独立新建",{added++},Modifier.testTag("qa-add"),size=56.dp,tone=GlassTone.Blue)}
                        }
                    }
                }
            }}}
            val nav=find("qa-nav").visibleBounds;val add=find("qa-add").visibleBounds
            println("NAV bounds $width/$scale $nav add=$add")
            shot("nav-before-$width-$scale")
            assertTrue("New button must stay to the right",add.left>nav.right)
            assertTrue("Independent button must fit",add.right<=width)
            device.findObject(By.desc("日历"))!!.click();awaitValue("Calendar click must switch tabs") {selected==1}
            val groups=device.findObject(By.desc("分组"))!!.visibleBounds
            device.swipe(nav.left+nav.width()/2,nav.centerY(),groups.centerX(),groups.centerY(),20)
            awaitValue("Drag must select the fourth (groups) tab on release") {selected==3}
            find("qa-add").click();awaitValue("Independent add button") {added==1}
            shot("nav-$width-$scale")
        }
    }

    @Test fun moreMenuUsesGroupedRowsAndKeepsEveryAction() {
        for((material,scale,width) in listOf(Triple(GlassMaterial.LIQUID,1f,390),Triple(GlassMaterial.FROSTED,2f,390),Triple(GlassMaterial.LIQUID,1f,1200))) {
            device.executeShellCommand("wm size ${width}x1000");Thread.sleep(700)
            var opened by mutableStateOf(true);var history by mutableStateOf(false);var filters by mutableStateOf(true)
            val actions=mutableListOf<String>()
            scenario!!.onActivity {a->a.setContent {TodoTheme(if(scale>1) "DARK" else "LIGHT",material) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                    val source=rememberGlassState()
                    Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {
                        GlassSource(source,Modifier.fillMaxSize()) {Box(Modifier.fillMaxSize().background(Color(0xFF8CAFD7)))}
                        Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(20.dp)) {
                            CompositionLocalProvider(LocalGlassState provides source) {GlassButton(Icons.Outlined.Add,"菜单测试",{opened=true},Modifier.testTag("qa-more-open"))}
                            MoreActionsMenu(opened,{opened=false},source,history,filters,
                                onMy={actions+="my";opened=false},onFilter={actions+="filter";opened=false},
                                onHistory={actions+="history";opened=false},onGroups={actions+="groups";opened=false},onSettings={actions+="settings";opened=false})
                        }
                    }
                }
            }}}
            val mine=find("more-my").visibleBounds;val menu=find("more-glass-menu").visibleBounds
            assertTrue(menu.left>=0 && menu.right<=width)
            assertTrue(mine.top<find("more-history").visibleBounds.top)
            assertNotNull(device.findObject(By.text("待办工具")))
            shot("beta6-menu-${material.name}-$scale-$width")
            for(id in listOf("my","filter","history","groups","settings")) {
                find("more-$id").click();awaitValue("Menu callback $id") {actions.lastOrNull()==id}
                find("qa-more-open").click();find("more-glass-menu")
            }
            device.pressBack();Thread.sleep(300);assertFalse(device.hasObject(By.res("more-glass-menu")))
            scenario!!.onActivity {history=true;filters=false;opened=true}
            find("more-history");assertNotNull(device.findObject(By.text("返回待办")))
            assertFalse(device.hasObject(By.res("more-filter")))
            device.pressBack()
        }
    }

    @Test fun realBackdropAndPopupRenderInBothMaterialsAndDisplayModes() {
        for(material in GlassMaterial.entries) for(mode in listOf("LIGHT","DARK")) {
            var density=1f
            scenario!!.onActivity {a->a.setContent {TodoTheme(mode,material) {
                density=LocalDensity.current.density
                val source=rememberGlassState()
                Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {
                    GlassSource(source,Modifier.fillMaxSize()) { Canvas(Modifier.fillMaxSize()) {
                        val stripe=64.dp.toPx()
                        for(i in 0..(size.width/stripe).toInt()) drawRect(if(i%2==0) Color.Black else Color.Cyan,Offset(i*stripe,0f),Size(stripe,size.height))
                    }}
                    Glass(source,AppShape.card,Modifier.padding(start=20.dp,end=20.dp,top=110.dp).fillMaxWidth().height(72.dp).testTag("qa-surface")) {}
                    Popup(alignment=Alignment.TopCenter,offset=IntOffset(0,(220*density).toInt()),properties=PopupProperties(focusable=true)) {
                        Glass(source,AppShape.card,Modifier.width(300.dp).height(92.dp).semantics {testTagsAsResourceId=true}.testTag("qa-popup")) {Text("跨窗口菜单",Modifier.padding(20.dp))}
                    }
                }
            }}}
            find("qa-popup");Thread.sleep(800)
            val file=File(context.getExternalFilesDir(null),"liquid200-backdrop-${material.name}-$mode.png")
            assertTrue(device.takeScreenshot(file));val bitmap=BitmapFactory.decodeFile(file.absolutePath)
            try {
                for(tag in listOf("qa-surface","qa-popup")) {
                    // Focusable Popup intentionally hides the underlying activity from
                    // accessibility; its still-rendered source surface has fixed bounds.
                    val bounds=if(tag=="qa-surface") android.graphics.Rect((20*density).toInt(),(110*density).toInt(),bitmap.width-(20*density).toInt(),(182*density).toInt()) else find(tag).visibleBounds
                    val y=bounds.bottom-(16*density).toInt()
                    fun r(x: Float)=android.graphics.Color.green(bitmap.getPixel((x*density).toInt(),y))
                    val variation=abs(r(96f)-r(160f))
                    println("$material $mode $tag backdrop variation=$variation")
                    if(Build.VERSION.SDK_INT<33) assertTrue("Old systems must be opaque",variation<=1)
                    else assertTrue("Background must remain visible: $material $mode $tag ($variation)",variation>12)
                }
            } finally {bitmap.recycle()}
            device.pressBack();Thread.sleep(100)
        }
    }
}
