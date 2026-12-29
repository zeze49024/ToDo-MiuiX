package cn.local.todo.sync

import cn.local.todo.i18n.tr

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import cn.local.todo.domain.Codec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.*
import java.math.BigInteger
import java.net.*
import java.security.*
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal

@Serializable data class Invitation(val protocol: Int=2,val addresses: List<String>,val port: Int,val identity: String,val token: String) {
    fun text()="todo-lan:"+Codec.encodeToString(this)
    fun validate() {
        require(protocol==2) { tr("请将双方应用升级到 V1.1.0-beta2 或更高版本后重新扫码") }
        require(port in 1024..65535 && identity.matches(Regex("[0-9a-f]{64}")) && token.length in 32..128)
        require(addresses.isNotEmpty() && addresses.size<=12 && addresses.all(::privateAddress)) { tr("二维码必须指向局域网设备") }
    }
    companion object { fun parse(text: String): Invitation { require(text.startsWith("todo-lan:") && text.length<4096) { tr("不是本应用的配对二维码") };return Codec.decodeFromString<Invitation>(text.removePrefix("todo-lan:")).also { it.validate() } } }
}
fun privateAddress(host: String): Boolean {
    // Literal IPs only: a QR code cannot make the app resolve an arbitrary remote hostname.
    if(!(host.matches(Regex("[0-9.]+")) || (host.contains(':') && host.matches(Regex("[0-9a-fA-F:.%]+"))))) return false
    return runCatching { val a=InetAddress.getByName(host);a.isSiteLocalAddress || a.isLinkLocalAddress || a.isLoopbackAddress || (a is Inet6Address && (a.address[0].toInt() and 0xfe)==0xfc) }.getOrDefault(false)
}
fun lanLiteral(address: InetAddress): String = if(address is Inet6Address && address.isLinkLocalAddress && address.scopeId>0)
    address.hostAddress!!.substringBefore('%')+"%${address.scopeId}" else address.hostAddress!!.substringBefore('%')
class LanIdentity(context: Context,private val alias: String="todo-lan-v1") {
    private val store=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    init {
        if(!store.containsAlias(alias)) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512).setCertificateSubject(X500Principal("CN=Todo LAN"))
                .setCertificateSerialNumber(BigInteger(120,SecureRandom())).setCertificateNotBefore(Date(System.currentTimeMillis()-86400000))
                .setCertificateNotAfter(Date(System.currentTimeMillis()+20L*366*86400000)).build())
        }.generateKeyPair()
    }
    val certificate get()=store.getCertificate(alias) as X509Certificate
    val id get()=digest(certificate.encoded)
    fun ssl(): SSLContext {
        val key=store.getKey(alias,null) as PrivateKey;val cert=certificate
        val manager=object: X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?,issuers: Array<out java.security.Principal>?)=arrayOf(alias)
            override fun chooseClientAlias(keyType: Array<out String>?,issuers: Array<out java.security.Principal>?,socket: Socket?)=alias
            override fun getServerAliases(keyType: String?,issuers: Array<out java.security.Principal>?)=if(keyType?.contains("EC")==true) arrayOf(alias) else null
            override fun chooseServerAlias(keyType: String?,issuers: Array<out java.security.Principal>?,socket: Socket?)=if(keyType?.contains("EC")==true) alias else null
            override fun getCertificateChain(a: String?)=arrayOf(cert)
            override fun getPrivateKey(a: String?)=key
        }
        // Self-signed first pairing is gated by QR fingerprint or an out-of-band human code.
        // The connected fingerprint is ALWAYS checked by the controller before any data offer.
        val trust=object: X509TrustManager {
            override fun getAcceptedIssuers()=emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain: Array<out X509Certificate>,authType: String) { require(chain.size==1);chain[0].checkValidity();require(chain[0].publicKey.algorithm=="EC") }
            override fun checkServerTrusted(chain: Array<out X509Certificate>,authType: String)=checkClientTrusted(chain,authType)
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(manager),arrayOf(trust),SecureRandom()) }
    }
}
@Serializable data class Frame(val type: String,val data: String)
class LanWire(val socket: SSLSocket) : Closeable {
    private val input=DataInputStream(BufferedInputStream(socket.inputStream,65536))
    private val output=DataOutputStream(BufferedOutputStream(socket.outputStream,65536))
    val peerId get()=digest(socket.session.peerCertificates.first().encoded)
    init { socket.soTimeout=10*60*1000 }
    inline fun <reified T> send(type: String,value: T) = write(Frame(type,Codec.encodeToString(value)))
    inline fun <reified T> receive(type: String): T { val f=read();require(f.type==type) { tr("同步协议步骤不一致") };return Codec.decodeFromString<T>(f.data) }
    fun write(frame: Frame) {
        val b=Codec.encodeToString(frame).toByteArray(Charsets.UTF_8)
        require(b.size<=16*1024*1024) { tr("本次内容过多，请分批同步") }
        output.writeInt(b.size)
        var offset=0
        while(offset<b.size) {
            val count=minOf(65536,b.size-offset)
            writeWithDeadline {output.write(b,offset,count);output.flush()}
            offset+=count
        }
    }
    fun read(): Frame { val size=input.readInt();require(size in 1..16*1024*1024) { tr("同步数据长度无效") };val b=ByteArray(size);input.readFully(b);return Codec.decodeFromString<Frame>(b.toString(Charsets.UTF_8)) }
    fun sendFile(file: File,size: Long,onProgress: (Long)->Unit) { require(file.isFile && file.length()==size);file.inputStream().use { source -> val b=ByteArray(65536);var total=0L;while(total<size) { val n=source.read(b,0,minOf(b.size.toLong(),size-total).toInt());require(n>0);writeWithDeadline {output.write(b,0,n);output.flush()};total+=n;onProgress(n.toLong()) } } }
    fun receiveFile(file: File,size: Long,expected: String,onProgress: (Long)->Unit) { require(size in 0..50L*1024*1024);val hash=MessageDigest.getInstance("SHA-256");file.outputStream().use { target -> val b=ByteArray(65536);var total=0L;while(total<size) { val n=input.read(b,0,minOf(b.size.toLong(),size-total).toInt());if(n<=0) throw EOFException(tr("附件传输中断，未收到完整文件"));target.write(b,0,n);hash.update(b,0,n);total+=n;onProgress(n.toLong()) } };require(hash.digest().joinToString("") { "%02x".format(it) }==expected) { tr("附件校验失败，尚未写入待办") } }
    override fun close() { socket.close() }
    /** SO_TIMEOUT applies to reads. A stalled TLS write needs a separate
     * watchdog which closes the socket from another thread. Reset per chunk,
     * so a large but steadily progressing transfer is never timed out. */
    private fun writeWithDeadline(block: ()->Unit) {
        val expired=java.util.concurrent.atomic.AtomicBoolean(false)
        val timeout=writeGuard.schedule({expired.set(true);runCatching {socket.close()}},30,java.util.concurrent.TimeUnit.SECONDS)
        try {block();if(expired.get())throw java.net.SocketTimeoutException(tr("发送数据超时，请检查对方连接"))}
        catch(e: IOException) {
            if(expired.get())throw java.net.SocketTimeoutException(tr("发送数据超时，请检查对方连接")).apply {initCause(e)}
            throw e
        } finally {timeout.cancel(false)}
    }
    companion object {
        private val writeGuard=java.util.concurrent.ScheduledThreadPoolExecutor(1) {r->Thread(r,"TodoLanWriteTimeout").apply {isDaemon=true}}.apply {removeOnCancelPolicy=true}
    }
}
fun pairingCode(clientId: String,serverId: String,clientNonce: String,serverNonce: String)=
    ((digest("$clientId:$serverId:$clientNonce:$serverNonce").take(12).toLong(16)%1000000)).toString().padStart(6,'0')
