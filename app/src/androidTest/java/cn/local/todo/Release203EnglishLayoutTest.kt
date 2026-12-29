package cn.local.todo

import android.content.*
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.test.core.app.*
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import cn.local.todo.data.*
import cn.local.todo.i18n.*
import cn.local.todo.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.io.File

class Release203EnglishLayoutTest {
    @Test fun longEnglishValuesWrapWithoutDisplacingChevronAndRemainSelectable()=runBlocking<Unit> {
        val inst=InstrumentationRegistry.getInstrumentation();val c=inst.targetContext;val device=UiDevice.getInstance(inst)
        val old=Localizer.choice;val settings=c.app.settings.get()
        c.app.settings.update {it.copy(featureGuideVersion=FEATURE_GUIDE_VERSION)}
        inst.runOnMainSync {Localizer.select(AppLanguage.ENGLISH)}
        device.wakeUp();device.executeShellCommand("wm dismiss-keyguard");device.executeShellCommand("wm size 320x1400");device.executeShellCommand("wm density 160")
        val scenario=ActivityScenario.launch<MainActivity>(Intent(c,MainActivity::class.java))
        fun fresh() {if(android.os.Build.VERSION.SDK_INT>=34)inst.uiAutomation.clearCache() else inst.uiAutomation.serviceInfo?.let {inst.uiAutomation.serviceInfo=it}}
        fun find(tag: String): UiObject2 {fresh();return device.wait(Until.findObject(By.res(tag)),10000)?:error("Missing $tag")}
        try {
            for(material in GlassMaterial.entries) for(scale in listOf(1f,2f)) {
                val raw="internationalizationSynchronizationWithoutWhitespaceAndWithoutChangingUserCapitalization"
                var selected by mutableStateOf(raw)
                scenario.onActivity {a->a.setContent {TodoTheme("LIGHT",material) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density,scale)) {
                        Box(Modifier.fillMaxSize().semantics {testTagsAsResourceId=true}) {
                            FullPage(tr("提醒默认值"),{},action={TextButton({},Modifier.testTag("english-header-action")) {Text("Synchronization Configuration")}}) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp).padding(top=pageTopSpace(),bottom=40.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                                    FormCard {FormChoice(tr("提醒方式"),listOf(raw,"普通通知"),selected) {selected=it}}
                                    FormCard {
                                        FormAction(tr("截止时间"),raw,{})
                                        Choice(tr("重复规则"),listOf("对应日期（月底截断）","每月最后一天"),"对应日期（月底截断）") {}
                                        SettingToggle(tr("到期提醒上岛"),true,{})
                                    }
                                    ContentHint(tr("切换后立即生效，专注计时和局域网同步不会中断。"))
                                }
                            }
                        }
                    }
                }}}
                Thread.sleep(800)
                val value=find("form-choice-value");val label=find("form-choice-label");val arrow=find("form-choice-chevron")
                assertEquals(raw,value.text)
                assertEquals(20,arrow.visibleBounds.width());assertEquals(20,arrow.visibleBounds.height())
                assertTrue(value.visibleBounds.right<=arrow.visibleBounds.left-8)
                assertTrue(label.visibleBounds.width()>100)
                assertTrue("Long values must wrap rather than pushing the indicator",value.visibleBounds.height()>25*scale)
                assertTrue(arrow.visibleBounds.right<=device.displayWidth-20)
                val header=find("english-header-action");assertTrue(header.visibleBounds.right<=device.displayWidth-16)
                assertTrue(label.visibleBounds.top>header.visibleBounds.bottom)
                device.takeScreenshot(File(c.getExternalFilesDir(null),"v203-english-${material.name}-$scale.png"))
                value.click();fresh()
                device.wait(Until.findObject(By.text(tr("普通通知"))),10000)!!.click();Thread.sleep(250)
                assertEquals("普通通知",selected);assertEquals(tr("普通通知"),find("form-choice-value").text)
            }
        } finally {
            scenario.onActivity {it.finish()};scenario.close();c.app.settings.set(settings)
            inst.runOnMainSync {Localizer.select(old)}
            device.executeShellCommand("wm size reset");device.executeShellCommand("wm density reset")
        }
    }
}
