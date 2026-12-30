package cn.local.todo.update

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

class UpdatePolicyTest {
    private fun release(code: Long = 19, channel: String = "stable", data: ByteArray = "apk".toByteArray()) = UpdateRelease(
        code, "1.0.2", channel, "2026-10-12", listOf("修复提醒与优化界面"),
        "${UpdatePolicy.REPOSITORY}/releases/download/v1.0.2/todo-1.0.2.apk", data.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })
    private fun rejected(block: () -> Unit) { try { block(); fail("Expected rejection") } catch(_: IllegalArgumentException) {} }
    @Test fun stableDefaultDoesNotOfferBeta() {
        val index = UpdateIndex(stable = release(), beta = release(20, "beta"))
        assertEquals(19L, UpdatePolicy.choose(index, 18, 37, false)?.versionCode)
        assertEquals(20L, UpdatePolicy.choose(index, 18, 37, true)?.versionCode)
    }
    @Test fun rePrereleaseRequiresOptInAndUsesVersionCodeRatherThanNameOrder() {
        val re=release(28,"beta").copy(versionName="1.0.2-re1",apkUrl="${UpdatePolicy.REPOSITORY}/releases/download/v1.0.2-re1/todo-1.0.2-re1.apk")
        val index=UpdatePolicy.parse(UpdatePolicy.json.encodeToString(UpdateIndex(stable=release(18),beta=re)))
        assertNull(UpdatePolicy.choose(index,27,37,false))
        assertEquals("1.0.2-re1",UpdatePolicy.choose(index,27,29,true)?.versionName)
        assertNull(UpdatePolicy.choose(index,28,37,true))
    }
    @Test fun betaOptInAlsoReceivesNewerStable() {
        assertEquals("stable", UpdatePolicy.choose(UpdateIndex(stable = release(21), beta = release(20, "beta")), 18, 37, true)?.channel)
    }
    @Test fun neverOffersDowngradeOrSameVersion() {
        assertNull(UpdatePolicy.choose(UpdateIndex(stable = release(18)), 18, 37, false))
        assertNull(UpdatePolicy.choose(UpdateIndex(stable = release(19)), 20, 37, false))
    }
    @Test fun requiresCompatibleSdk() {
        assertNull(UpdatePolicy.choose(UpdateIndex(stable = release().copy(minSdk = 36)), 18, 29, false))
    }
    @Test fun ignoreOnlySuppressesExactVersionAutomaticPrompt() {
        assertFalse(UpdatePolicy.shouldPrompt(release(19), false, setOf(19)))
        assertTrue(UpdatePolicy.shouldPrompt(release(19), true, setOf(19)))
        assertTrue(UpdatePolicy.shouldPrompt(release(20), false, setOf(19)))
    }
    @Test fun rejectsUnsupportedSchemaAndMismatchedChannels() {
        rejected { UpdatePolicy.parse(UpdatePolicy.json.encodeToString(UpdateIndex(2, release()))) }
        rejected { UpdatePolicy.parse(UpdatePolicy.json.encodeToString(UpdateIndex(stable = release(channel = "beta")))) }
    }
    @Test fun rejectsUntrustedUrlsAndOtherPackages() {
        for(url in listOf("https://github.com/zeze49024/todo-releases/releases/download/v/a.apk",
            "http://github.com/zeze49024/ToDo-MiuiX/releases/download/v/a.apk",
            "https://github.com.evil.test/zeze49024/ToDo-MiuiX/releases/download/v/a.apk",
            "https://github.com/other/ToDo-MiuiX/releases/download/v/a.apk",
            "https://github.com/zeze49024/ToDo-MiuiX/releases/download/../a.apk",
            "https://github.com/zeze49024/ToDo-MiuiX/releases/download/%2e%2e/a.apk")) {
            rejected { UpdatePolicy.validate(release().copy(apkUrl = url)) }
        }
        rejected { UpdatePolicy.validate(release().copy(packageName = "evil.app")) }
    }
    @Test fun rejectsInvalidSizeAndDigest() {
        rejected { UpdatePolicy.validate(release().copy(sizeBytes = UpdatePolicy.MAX_APK + 1)) }
        rejected { UpdatePolicy.validate(release().copy(sha256 = "bad")) }
    }
    @Test fun verifiesExactContent() {
        val bytes = "signed apk bytes".toByteArray(); val output = ByteArrayOutputStream()
        UpdatePolicy.copyVerified(ByteArrayInputStream(bytes), output, release(data = bytes))
        assertArrayEquals(bytes, output.toByteArray())
    }
    @Test fun rejectsTruncatedExtraAndCorruptedBytes() {
        val bytes = "apk".toByteArray(); val r = release(data = bytes)
        for(bad in listOf("ap".toByteArray(), "apkk".toByteArray(), "bad".toByteArray())) {
            rejected { UpdatePolicy.copyVerified(ByteArrayInputStream(bad), ByteArrayOutputStream(), r) }
        }
    }
    @Test fun emptyChannelIndexIsValidBeforeFirstRelease() {
        val index = UpdatePolicy.parse("{\"schemaVersion\":1,\"stable\":null,\"beta\":null}")
        assertNull(UpdatePolicy.choose(index, 18, 29, true))
    }
    @Test fun rejectsOversizedManifestAndRetainsReadableNotes() {
        rejected { UpdatePolicy.parse(" ".repeat(UpdatePolicy.MAX_MANIFEST + 1)) }
        val r = release().copy(notes = listOf("第一项\n第二行", "右滑完成优化"))
        assertEquals(r, UpdatePolicy.parse(UpdatePolicy.json.encodeToString(UpdateIndex(stable = r))).stable)
    }
}
