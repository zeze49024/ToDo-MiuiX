package cn.local.todo.i18n

import java.util.Locale

enum class AppLanguage(val tag: String,val nativeName: String) {
    SYSTEM("","跟随系统"),SIMPLIFIED("zh-Hans","简体中文"),TRADITIONAL("zh-Hant","繁體中文"),ENGLISH("en","English"),JAPANESE("ja","日本語");
    companion object {
        fun fromTag(tag: String)=if(tag.isBlank()) SYSTEM else entries.firstOrNull {it.tag.equals(tag,true)}?:match(Locale.forLanguageTag(tag.substringBefore(',')))?:SYSTEM
        fun match(locale: Locale): AppLanguage?=when(locale.language) {
            "zh" -> when {
                locale.script.equals("Hant",true) -> TRADITIONAL
                locale.script.equals("Hans",true) -> SIMPLIFIED
                locale.country.uppercase(Locale.ROOT) in setOf("TW","HK","MO") -> TRADITIONAL
                else -> SIMPLIFIED
            }
            "en" -> ENGLISH
            "ja" -> JAPANESE
            else -> null
        }
        fun resolve(choice: AppLanguage,system: List<Locale>): AppLanguage = if(choice!=SYSTEM) choice
            else system.firstNotNullOfOrNull(::match)?:SIMPLIFIED
    }
}

/** Indexed placeholders cannot interpret user text as a format string. */
private val textArguments=Regex("\\{(\\d+)\\}")
internal fun fillText(template: String,args: Array<out Any?>): String {
    if(args.isEmpty()) return template
    return textArguments.replace(template) {m ->
        args.getOrNull(m.groupValues[1].toInt())?.toString()?:if(m.groupValues[1].toInt()<args.size) "" else m.value
    }
}
