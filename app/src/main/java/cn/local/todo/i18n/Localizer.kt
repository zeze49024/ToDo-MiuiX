package cn.local.todo.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.*
import java.time.format.*
import java.util.Locale

/** Device preference; deliberately separate from synced/backup task settings. */
object Localizer {
    private var app: Context?=null
    private var revision by mutableIntStateOf(0)
    private var chosen by mutableStateOf(AppLanguage.SYSTEM)
    private var effective by mutableStateOf(Locale.SIMPLIFIED_CHINESE)
    val changes=MutableStateFlow(0)
    private val contexts=java.util.concurrent.ConcurrentHashMap<String,Context>()
    val choice: AppLanguage get() {revision;return chosen}
    private fun preferences(c: Context)=c.createDeviceProtectedStorageContext().getSharedPreferences("app-language",Context.MODE_PRIVATE)
    fun initialize(context: Context) {app=context.applicationContext;refresh()}
    fun refresh() {
        val c=app?:return
        val tag=if(Build.VERSION.SDK_INT>=33) c.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
            else preferences(c).getString("language","").orEmpty()
        applyChoice(AppLanguage.fromTag(tag),c)
    }
    fun select(language: AppLanguage) {
        val c=checkNotNull(app)
        check(preferences(c).edit().putString("language",language.tag).commit())
        if(Build.VERSION.SDK_INT>=33) c.getSystemService(LocaleManager::class.java).applicationLocales=LocaleList.forLanguageTags(language.tag)
        applyChoice(language,c)
    }
    private fun applyChoice(language: AppLanguage,c: Context) {
        // Resolve platform preferences once, rather than making a Binder call for
        // every translated label on an animation frame.
        val system=if(Build.VERSION.SDK_INT>=33) c.getSystemService(LocaleManager::class.java).systemLocales else Resources.getSystem().configuration.locales
        chosen=language;effective=Locale.forLanguageTag(AppLanguage.resolve(language,(0 until system.size()).map {system[it]}).tag)
        contexts.clear();revision++;changes.value=revision
    }
    val locale: Locale get() {revision;return effective}
    fun context(base: Context): Context {
        val tag=locale.toLanguageTag();val config=Configuration(base.resources.configuration)
        config.setLocales(LocaleList.forLanguageTags(tag))
        // Keep the Activity in the ContextWrapper chain: existing startActivity,
        // picker and owner lookups must continue to work without NEW_TASK flags.
        return android.view.ContextThemeWrapper(base,base.theme).apply {applyOverrideConfiguration(config)}
    }
    fun text(source: String,vararg args: Any?): String {
        val c=app
        val value=if(c==null) source else {
            val tag=locale.toLanguageTag()
            val localized=contexts.getOrPut(tag) {context(c)}
            val id=TextResources.ids[source]
            if(id==null) source else localized.getString(id)
        }
        return fillText(value,args)
    }
}

/** For authored copy only; never call on a user's title, group, note or file name. */
fun tr(source: String,vararg args: Any?)=Localizer.text(source,*args)

@Composable fun LanguageEnvironment(content: @Composable ()->Unit) {
    val base=LocalContext.current;val configuration=LocalConfiguration.current
    val locale=Localizer.locale
    val localized=remember(base,configuration,locale) {Localizer.context(base)}
    CompositionLocalProvider(LocalContext provides localized,LocalConfiguration provides localized.resources.configuration,content=content)
}

fun localizedDate(date: LocalDate,weekday: Boolean=false): String = date.format(DateTimeFormatter.ofLocalizedDate(if(weekday) FormatStyle.FULL else FormatStyle.MEDIUM).withLocale(Localizer.locale))
fun weekdayLabel(day: DayOfWeek,short: Boolean=true)=day.getDisplayName(if(short) TextStyle.SHORT else TextStyle.FULL,Localizer.locale)
fun monthLabel(month: Month)=month.getDisplayName(TextStyle.FULL_STANDALONE,Localizer.locale)

/** Calendar patterns are code, never translated as prose. */
fun appDateFormatter(pattern: String): DateTimeFormatter {
    val locale=Localizer.locale
    val english=locale.language=="en"
    val normalized=if(!english) pattern else when {
        pattern.contains("HH:mm:ss") -> "MMM d, yyyy HH:mm:ss"
        pattern.contains("yyyy") && pattern.contains("HH:mm") -> "MMM d, yyyy HH:mm"
        pattern.contains("HH:mm") && pattern.contains("月") -> "MMM d HH:mm"
        pattern.contains("yyyy") && pattern.contains("EEEE") -> "EEEE, MMM d, yyyy"
        pattern.contains("EEEE") && pattern.contains("月") -> "EEEE, MMM d"
        pattern.contains("yyyy") && pattern.contains("日") -> "MMM d, yyyy"
        pattern.contains("月") && pattern.contains("日") -> "MMM d"
        else -> pattern
    }
    return DateTimeFormatter.ofPattern(normalized,locale)
}
