package cn.local.todo.i18n

import org.junit.Test
import org.junit.Assert.*
import java.util.Locale
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LanguagePolicyTest {
    @Test fun englishLabelsUseTitleCaseWhileDescriptionsAndArgumentsStayIntact() {
        val nodes=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values-en/localized_copy.xml")).getElementsByTagName("string")
        val values=(0 until nodes.length).associate {val n=nodes.item(it);n.attributes.getNamedItem("name").nodeValue to n.textContent.removeSurrounding("\"")}
        fun text(source: String): String {
            val hash=java.security.MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8)).joinToString("") {"%02x".format(it)}.take(12)
            return values.getValue("copy_$hash")
        }
        assertEquals("App Language",text("应用语言"));assertEquals("Check for Updates",text("检查更新"))
        assertEquals("Reminder Defaults",text("提醒默认值"));assertEquals("Snooze",text("稍后提醒"))
        assertEquals("Changes take effect immediately. Focus timers and LAN sync keep running.",text("切换后立即生效，专注计时和局域网同步不会中断。"))
        assertEquals("2 min",fillText(text("{0} 分"),arrayOf(2)))
        assertEquals("check for updates",fillText("{0}",arrayOf("check for updates")))
    }
    @Test fun matchesScriptsAndRegionsAndFallsBackWithoutChangingChoice() {
        for(tag in listOf("zh-Hant","zh-TW","zh-HK","zh-MO")) assertEquals(AppLanguage.TRADITIONAL,AppLanguage.match(Locale.forLanguageTag(tag)))
        for(tag in listOf("zh-Hans","zh-CN","zh-SG")) assertEquals(AppLanguage.SIMPLIFIED,AppLanguage.match(Locale.forLanguageTag(tag)))
        assertEquals(AppLanguage.SIMPLIFIED,AppLanguage.match(Locale.forLanguageTag("zh-Hans-TW")))
        assertEquals(AppLanguage.TRADITIONAL,AppLanguage.match(Locale.forLanguageTag("zh-Hant-CN")))
        assertEquals(AppLanguage.ENGLISH,AppLanguage.match(Locale.UK));assertEquals(AppLanguage.JAPANESE,AppLanguage.match(Locale.JAPAN))
        assertEquals(AppLanguage.SIMPLIFIED,AppLanguage.resolve(AppLanguage.SYSTEM,listOf(Locale.FRENCH)))
        assertEquals(AppLanguage.JAPANESE,AppLanguage.resolve(AppLanguage.SYSTEM,listOf(Locale.FRENCH,Locale.JAPAN)))
        assertEquals(AppLanguage.ENGLISH,AppLanguage.resolve(AppLanguage.ENGLISH,listOf(Locale.JAPAN)))
    }
    @Test fun supportedTagsAndNativeNamesAreStable() {
        assertEquals(5,AppLanguage.entries.size)
        assertEquals(AppLanguage.SYSTEM,AppLanguage.fromTag(""))
        assertEquals(AppLanguage.TRADITIONAL,AppLanguage.fromTag("zh-Hant-TW"))
        assertEquals(AppLanguage.JAPANESE,AppLanguage.fromTag("ja-JP"))
        assertEquals(AppLanguage.SYSTEM,AppLanguage.fromTag("fr"))
    }
    @Test fun indexedArgumentsCanReorderWithoutTranslatingUserDataOrReinterpretingIt() {
        assertEquals("关闭 / 待办{1}",fillText("{1} / {0}",arrayOf("待办{1}","关闭")))
        assertEquals("$5 \\ backup",fillText("{0}",arrayOf("$5 \\ backup")))
        assertEquals("{2}",fillText("{2}",arrayOf("first")))
    }
    @Test fun everyLanguageHasAllAuthoredStringsAndTheSameArguments() {
        fun strings(folder: String): Map<String,String> {
            val file=File("src/main/res/$folder/localized_copy.xml")
            val doc=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes=doc.getElementsByTagName("string")
            return (0 until nodes.length).associate {val n=nodes.item(it);n.attributes.getNamedItem("name").nodeValue to n.textContent}
        }
        val source=strings("values");assertTrue(source.size>1400)
        for(folder in listOf("values-en","values-ja","values-b+zh+Hant")) {
            val translated=strings(folder);assertEquals(folder,source.keys,translated.keys)
            for((key,text) in source) {
                assertTrue("$folder / $key",translated.getValue(key).isNotBlank())
                assertEquals("$folder / $key",Regex("\\{\\d+\\}").findAll(text).map {it.value}.sorted().toList(),
                    Regex("\\{\\d+\\}").findAll(translated.getValue(key)).map {it.value}.sorted().toList())
            }
        }
    }
    @Test fun everyWidgetHasNamesAndDescriptionsInEveryLanguage() {
        fun names(file: File): Set<String> {
            val nodes=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            return (0 until nodes.length).map {nodes.item(it).attributes.getNamedItem("name").nodeValue}.toSet()
        }
        val expected=names(File("src/main/res/values/widget_catalog.xml"))
        assertEquals(40,expected.size)
        for(folder in listOf("values-en","values-ja","values-b+zh+Hant")) assertTrue(folder,names(File("src/main/res/$folder/names.xml")).containsAll(expected))
    }
}
