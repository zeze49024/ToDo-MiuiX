package cn.local.todo.update

import cn.local.todo.i18n.tr

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.URI
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

@Serializable data class UpdateRelease(
    val versionCode: Long, val versionName: String, val channel: String,
    val publishedAt: String, val notes: List<String>, val apkUrl: String,
    val sizeBytes: Long, val sha256: String, val minSdk: Int = 29,
    val packageName: String = "cn.local.todo",
)
@Serializable data class UpdateIndex(val schemaVersion: Int = 1,
    val stable: UpdateRelease? = null, val beta: UpdateRelease? = null)

enum class UpdateSource(val label: String) {
    GITEE("Gitee"), GITHUB("GitHub");
    val enabled get() = this == GITHUB
}

object UpdatePolicy {
    const val REPOSITORY = "https://github.com/zeze49024/ToDo-MiuiX"
    const val INDEX_URL = "https://raw.githubusercontent.com/zeze49024/ToDo-MiuiX/main/updates.json"
    const val GITEE_REPOSITORY = "https://gitee.com/zeze49024/todo-releases"
    // This public repository uses master. The API may reject anonymous clients even when raw access works.
    const val GITEE_INDEX_URL = "https://gitee.com/zeze49024/todo-releases/raw/master/updates.json"
    const val GITEE_API_URL = "https://gitee.com/api/v5/repos/zeze49024/todo-releases/contents/updates.json"
    const val MAX_MANIFEST = 256 * 1024
    const val MAX_APK = 512L * 1024 * 1024
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun parse(text: String): UpdateIndex {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_MANIFEST) { tr("版本信息过大") }
        val root=json.parseToJsonElement(text).jsonObject
        require(root["schemaVersion"]?.jsonPrimitive?.intOrNull == 1 && root.containsKey("stable") && root.containsKey("beta")) { tr("版本清单格式无效") }
        return json.decodeFromString<UpdateIndex>(text).also { index ->
            require(index.schemaVersion == 1) { tr("暂不支持该版本信息格式") }
            index.stable?.let { validate(it); require(it.channel == "stable") }
            index.beta?.let { validate(it); require(it.channel == "beta") }
        }
    }

    fun validate(release: UpdateRelease) {
        require(release.versionCode > 0 && release.versionName.length in 1..80)
        require(release.channel in listOf("stable", "beta"))
        require(release.packageName == "cn.local.todo") { tr("更新包不属于此应用") }
        require(release.minSdk >= 29 && release.sizeBytes in 1..MAX_APK)
        require(release.sha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(release.notes.size <= 100 && release.notes.all { it.length <= 4000 })
        require(release.publishedAt.length in 1..50)
        val uri = URI(release.apkUrl)
        require(uri.scheme == "https" && uri.host in listOf("github.com", "gitee.com") && uri.port == -1 && uri.userInfo == null && uri.fragment == null && uri.query == null)
        require(uri.rawPath.startsWith("/zeze49024/ToDo-MiuiX/releases/download/") && uri.rawPath.endsWith(".apk")) { tr("更新下载地址无效") }
        require(uri.rawPath.matches(Regex("/zeze49024/ToDo-MiuiX/releases/download/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+\\.apk")))
        require(!uri.rawPath.contains(".."))
    }

    /** Normalize old Gitee metadata without making any request to the disabled source. */
    fun downloadUrls(release: UpdateRelease, source: UpdateSource): List<String> {
        validate(release)
        val path = URI(release.apkUrl).rawPath
        return listOf("https://github.com$path")
    }

    /** The active GitHub Pages endpoint must serve its index directly. Gitee is disabled. */
    fun manifestRedirect(original: String, current: URI, location: String): URI {
        error(tr("更新源重定向不受支持"))
    }

    fun choose(index: UpdateIndex, installed: Long, sdk: Int, includeBeta: Boolean): UpdateRelease? =
        listOfNotNull(index.stable, index.beta.takeIf { includeBeta })
            .filter { it.versionCode > installed && it.minSdk <= sdk }
            .maxWithOrNull(compareBy<UpdateRelease> { it.versionCode }.thenBy { if(it.channel == "stable") 1 else 0 })

    fun shouldPrompt(release: UpdateRelease, manual: Boolean, ignored: Set<Long>) = manual || release.versionCode !in ignored

    /** Bounds copied bytes as well as the final length: a server cannot fill the disk with a false size. */
    fun copyVerified(input: InputStream, output: OutputStream, release: UpdateRelease) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while(true) {
            val count = input.read(buffer)
            if(count == -1) break
            total += count
            require(total <= release.sizeBytes && total <= MAX_APK) { tr("安装包大小不符，请重新下载") }
            digest.update(buffer, 0, count); output.write(buffer, 0, count)
        }
        require(total == release.sizeBytes) { tr("安装包下载不完整，请重新下载") }
        require(digest.digest().joinToString("") { "%02x".format(it) }.equals(release.sha256, true)) { tr("安装包校验失败，请重新下载") }
    }
}
