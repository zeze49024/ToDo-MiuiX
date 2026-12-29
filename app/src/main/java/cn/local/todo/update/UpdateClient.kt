package cn.local.todo.update

import cn.local.todo.i18n.tr

import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

data class UpdateFetch(val index: UpdateIndex, val source: UpdateSource, val fallback: Boolean)

/** Public metadata only. Never sends credentials, cookies, or task data. */
object UpdateClient {
    suspend fun fetch(preferred: UpdateSource = UpdateSource.GITHUB,
        read: suspend (String, Int) -> String = { url, limit -> readText(url, limit) }): UpdateFetch = withContext(Dispatchers.IO) {
        ensureActive()
        try {
            val index = UpdatePolicy.parse(read(UpdatePolicy.INDEX_URL, UpdatePolicy.MAX_MANIFEST).removePrefix("\uFEFF"))
            UpdateFetch(index, UpdateSource.GITHUB, false)
        } catch(e: CancellationException) { throw e }
        catch(_: Exception) { error(tr("GitHub 更新源无法访问，或版本清单无效；请检查网络或手动下载安装包")) }
    }

    private fun readText(url: String, limit: Int): String {
        var current=URI(url)
        repeat(4) { hop ->
        val connection = current.toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000; connection.readTimeout = 10_000
        connection.instanceFollowRedirects = false; connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "Todo-Android-Updater")
        connection.setRequestProperty("Cache-Control", "no-cache")
        try {
            if(connection.responseCode in listOf(301,302,303,307,308)) {
                require(hop < 3) { tr("更新源重定向次数过多") }
                current=UpdatePolicy.manifestRedirect(url,current,connection.getHeaderField("Location") ?: error(tr("更新源跳转地址缺失")))
                return@repeat
            }
            require(connection.responseCode == 200) { tr("更新源暂不可用") }
            require(connection.contentLengthLong <= limit) { tr("版本信息过大") }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while(true) {
                    val n = input.read(buffer); if(n == -1) break
                    require(output.size() + n <= limit) { tr("版本信息过大") }
                    output.write(buffer, 0, n)
                }
            }
            return output.toString("UTF-8")
        } finally { connection.disconnect() }
        }
        error(tr("更新源暂不可用"))
    }
}
