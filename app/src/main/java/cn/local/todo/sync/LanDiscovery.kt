package cn.local.todo.sync

import cn.local.todo.i18n.tr

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.NetworkInterface

data class LanDevice(val name: String,val invitation: Invitation)
fun lanAddresses(): List<String> = NetworkInterface.getNetworkInterfaces().toList()
    .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") && !it.name.startsWith("ppp") }
    .flatMap { it.inetAddresses.toList() }.filter { !it.isLoopbackAddress && privateAddress(lanLiteral(it)) }
    .sortedBy { if(it is java.net.Inet4Address) 0 else 1 }.map(::lanLiteral).distinct().take(12)

@Suppress("DEPRECATION")
class LanDiscovery(context: Context,val found: (LanDevice)->Unit,val lost: (String)->Unit) {
    private val nsd=context.getSystemService(NsdManager::class.java)
    private var registration: NsdManager.RegistrationListener?=null
    private var discovery: NsdManager.DiscoveryListener?=null
    private val queue=java.util.concurrent.ConcurrentLinkedQueue<NsdServiceInfo>()
    private val resolving=java.util.concurrent.atomic.AtomicBoolean(false)
    private var stopped=false
    fun start(name: String,invite: Invitation) {
        stopped=false
        val info=NsdServiceInfo().apply { serviceName=tr("待办 · {0}" ,name.take(24));serviceType="_todo-sync._tcp.";port=invite.port;setAttribute("id",invite.identity);setAttribute("v","2") }
        registration=object: NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo,error: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo,error: Int) {}
        }.also { nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,it) }
        discovery=object: NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onServiceFound(info: NsdServiceInfo) { if(!stopped && info.serviceType=="_todo-sync._tcp.") { queue.add(info);resolveNext(invite.identity) } }
            override fun onServiceLost(info: NsdServiceInfo) { lost(info.serviceName) }
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String,error: Int) {}
            override fun onStopDiscoveryFailed(type: String,error: Int) {}
        }.also { nsd.discoverServices("_todo-sync._tcp.",NsdManager.PROTOCOL_DNS_SD,it) }
    }
    private fun resolveNext(own: String) {
        if(stopped || !resolving.compareAndSet(false,true)) return
        val item=queue.poll()?:run { resolving.set(false);return }
        nsd.resolveService(item,object: NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo,error: Int) { resolving.set(false);resolveNext(own) }
            override fun onServiceResolved(info: NsdServiceInfo) {
                val id=info.attributes["id"]?.toString(Charsets.UTF_8)
                val host=info.host?.let(::lanLiteral)
                if(!stopped && info.attributes["v"]?.toString(Charsets.UTF_8)=="2" && id!=own && id?.matches(Regex("[0-9a-f]{64}"))==true && host!=null && privateAddress(host)) {
                    found(LanDevice(info.serviceName,Invitation(addresses=listOf(host),port=info.port,identity=id,token="0".repeat(32))))
                }
                resolving.set(false);resolveNext(own)
            }
        })
    }
    fun close() { stopped=true;queue.clear();registration?.let { runCatching { nsd.unregisterService(it) } };discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } };registration=null;discovery=null }
}
