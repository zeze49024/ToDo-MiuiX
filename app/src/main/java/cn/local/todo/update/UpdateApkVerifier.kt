package cn.local.todo.update

import cn.local.todo.i18n.tr

import android.content.Context
import android.content.pm.PackageManager
import java.io.File

object UpdateApkVerifier {
    @Suppress("DEPRECATION")
    fun verify(context: Context, file: File, release: UpdateRelease) {
        UpdatePolicy.validate(release)
        file.inputStream().use { UpdatePolicy.copyVerified(it, object: java.io.OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }, release) }
        val pm = context.packageManager
        // Some Android 10 package parsers only populate archive signatures with GET_SIGNATURES.
        // Request both representations, and still require a nonempty, exactly matching signer set.
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
        val current = pm.getPackageInfo(context.packageName, flags)
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: error(tr("无法读取安装包"))
        require(archive.packageName == current.packageName && archive.packageName == release.packageName) { tr("安装包的应用标识不符") }
        require(archive.longVersionCode == release.versionCode && archive.longVersionCode > current.longVersionCode) { tr("安装包版本不符或不是更新版本") }
        require(archive.versionName == release.versionName) { tr("安装包版本信息不符") }
        require(archive.applicationInfo?.minSdkVersion == release.minSdk) { tr("安装包系统要求不符") }
        val old = (current.signingInfo?.apkContentsSigners ?: current.signatures)?.map { it.toCharsString() }?.toSet()
        val next = (archive.signingInfo?.apkContentsSigners ?: archive.signatures)?.map { it.toCharsString() }?.toSet()
        require(!old.isNullOrEmpty() && old == next) { tr("安装包签名不符，已停止安装") }
    }
}
