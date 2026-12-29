package cn.local.todo.data

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.settingsStore by preferencesDataStore("settings")
@Serializable enum class GlassMaterial { LIQUID, FROSTED;
    fun forSdk(sdk: Int)=if(sdk<33) FROSTED else this
}

@Serializable data class AppSettings(val theme: String = "SYSTEM", val snooze: Int = 10, val vibration: Boolean = true,
    val defaultStrong: Boolean = false, val allDayTime: String = "09:00", val ringtone: String = "",
    val calendarMonth: Boolean = true, val categories: List<String> = listOf("工作","生活","学习"),
    val tags: List<String> = emptyList(), val vendorConfirmed: Boolean = false,
    val logo: AppLogo = AppLogo.C, val permissionGuidesSeen: List<String> = emptyList(),
    val vendorConfirmationDevice: String = "", val featureGuideVersion: Int = 0,
    val liveUpdates: Boolean = true, val material: GlassMaterial = GlassMaterial.LIQUID,
    val os4:Boolean=true, val blur:Boolean=true, val smooth:Boolean=true,
    val focus: cn.local.todo.focus.FocusPreferences=cn.local.todo.focus.FocusPreferences()) {
    fun forSdk(sdk: Int)=if(material==material.forSdk(sdk)) this else copy(material=material.forSdk(sdk))
    fun forBackupRestore()=copy(vendorConfirmed=false,vendorConfirmationDevice="",permissionGuidesSeen=emptyList(),featureGuideVersion=0)
}
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsStore
    private val icons = LauncherIcons(context)
    private val key = stringPreferencesKey("settings_json")
    private fun decode(raw: String?)=(raw?.let {cn.local.todo.domain.Codec.decodeFromString<AppSettings>(it)}?:AppSettings()).forSdk(Build.VERSION.SDK_INT)
    val flow = store.data.map { decode(it[key]) }
    suspend fun get() = flow.first()
    suspend fun set(value: AppSettings) = update { value }
    suspend fun update(block: (AppSettings)->AppSettings) = withContext(Dispatchers.IO + NonCancellable) {
        logoChanges.withLock {
            var previous: AppLogo? = null
            try {
                store.edit { prefs ->
                    val old = decode(prefs[key])
                    val next = block(old).forSdk(Build.VERSION.SDK_INT)
                    val encoded = cn.local.todo.domain.Codec.encodeToString(next)
                    if(old.logo != next.logo) {
                        previous = old.logo
                        icons.apply(next.logo)
                    }
                    prefs[key] = encoded
                }
            } catch(error: Exception) {
                // Keep the old choice if either launcher switching or preference storage fails.
                previous?.let { old -> runCatching { icons.apply(old) }.onFailure { error.addSuppressed(it) } }
                throw error
            }
        }
    }
    // Persist compatibility normalization for existing installs, including a restored LIQUID choice.
    suspend fun reconcileMaterial() { if(Build.VERSION.SDK_INT<33) update {it} }
    suspend fun reconcileLogo() = withContext(Dispatchers.IO) {
        logoChanges.withLock { icons.apply(get().logo) }
    }
    private companion object { val logoChanges = Mutex() }
}
