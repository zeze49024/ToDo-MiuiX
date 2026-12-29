package cn.local.todo.reminder

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.net.toUri

/** A new alarm may take the foreground when our window is visible or the user
 * has granted Android's background-launch exception. Notifications remain the
 * system-controlled lock-screen path and the fallback if a launch is denied. */
object AlarmPresentation : Application.ActivityLifecycleCallbacks {
    fun isAlarmVisible(): Boolean = alarmVisible
    private val started=mutableSetOf<Activity>()
    @Volatile private var ownWindowVisible=false
    @Volatile private var alarmVisible=false

    fun install(application: Application) { application.registerActivityLifecycleCallbacks(this) }
    fun intent(c: Context)=Intent(c,AlarmActivity::class.java)
        .setData("todo://alarm/current".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

    fun request(c: Context) {
        Handler(Looper.getMainLooper()).post {
            // Presentation is requested only for a newly delivered alarm, not
            // service refreshes, configuration changes or sticky restarts.
            if(BootMirror.ringing(c).isEmpty() || alarmVisible) return@post
            if(!ownWindowVisible && !Settings.canDrawOverlays(c)) return@post
            runCatching { c.startActivity(intent(c)) }
                .onFailure { android.util.Log.w("Todo","Alarm foreground request rejected; notification remains available",it) }
        }
    }
    override fun onActivityStarted(activity: Activity) { started+=activity;updateVisibility() }
    override fun onActivityStopped(activity: Activity) { started-=activity;updateVisibility() }
    override fun onActivityDestroyed(activity: Activity) { started-=activity;updateVisibility() }
    private fun updateVisibility() {
        ownWindowVisible=started.isNotEmpty()
        alarmVisible=started.any { it is AlarmActivity }
    }
    override fun onActivityCreated(activity: Activity,state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity,state: Bundle) = Unit
}
