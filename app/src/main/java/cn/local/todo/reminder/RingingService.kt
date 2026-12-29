package cn.local.todo.reminder

import cn.local.todo.i18n.tr

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import cn.local.todo.app
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RingingService: Service() {
    private var player: MediaPlayer?=null
    private var vibrator: Vibrator?=null
    private var wake: PowerManager.WakeLock?=null
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val updates=Mutex()
    override fun onCreate() {
        super.onCreate();running=true
        wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"todo:ring").apply { acquire(10*60*1000L) }
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        val initial=BootMirror.ringing(this).firstOrNull()
        if(initial==null) { stopSelf();return START_NOT_STICKY }
        val present=intent?.action==PRESENT
        startForeground(Notifications.SERVICE_ID,Notifications.build(this,initial,tr("待办提醒"),tr("有待办事项需要处理"),true,true,present=false),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        scope.launch { updates.withLock { update(present) } }
        return START_STICKY
    }
    private suspend fun update(present: Boolean) {
        val unlocked=BootMirror.unlocked(this)
        val repo=if(unlocked) app.repository else null
        val ids=if(repo!=null) withContext(Dispatchers.IO) { repo.dao.ringing().map { it.occurrenceId }.toSet() } else BootMirror.ringing(this)
        BootMirror.ringing(this,ids)
        if(ids.isEmpty()) { stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return }
        val id=ids.first()
        val item=repo?.let { withContext(Dispatchers.IO) { it.dao.occurrence(id) } }
        val title=item?.task()?.title?:tr("待办提醒")
        val text=if(item!=null) taskTime(item.task())+if(ids.size>1) tr(" · 还有 {0} 项提醒" ,ids.size-1) else "" else tr("请解锁查看待办")
        getSystemService(NotificationManager::class.java).notify(Notifications.SERVICE_ID,Notifications.build(this,id,title,text,true,true,present=present))
        if(present) AlarmPresentation.request(this)
        if(player==null) {
            val settings=repo?.settings?.get()
            val chosen=settings?.ringtone?.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            runCatching {
                player=MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    setDataSource(this@RingingService,chosen);isLooping=true;prepare();start()
                }
            }.onFailure { player?.release();player=null;android.util.Log.e("Todo","Audio failed",it) }
            if(settings?.vibration!=false) {
                vibrator=if(Build.VERSION.SDK_INT>=31) getSystemService(VibratorManager::class.java).defaultVibrator
                    else { @Suppress("DEPRECATION") getSystemService(Vibrator::class.java) }
                vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0,700,400,700,1200),0))
            }
        }
    }
    override fun onDestroy() { scope.cancel();player?.stop();player?.release();vibrator?.cancel();if(wake?.isHeld==true) wake?.release();running=false;super.onDestroy() }
    override fun onBind(intent: Intent?) = null
    companion object {
        @Volatile private var running=false
        private const val PRESENT="cn.local.todo.PRESENT_ALARM"
        fun start(c: Context) { c.startForegroundService(Intent(c,RingingService::class.java).setAction(PRESENT)) }
        fun refresh(c: Context) { if(running) runCatching { c.startService(Intent(c,RingingService::class.java).setAction("REFRESH")) } }
    }
}
