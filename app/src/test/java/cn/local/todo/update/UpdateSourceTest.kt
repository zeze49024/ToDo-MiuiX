package cn.local.todo.update

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class UpdateSourceTest {
    private val text = "{\"schemaVersion\":1,\"stable\":null,\"beta\":null}"
    private fun release() = UpdateRelease(26, "1.0.2-beta6", "beta", "2026-10-13", listOf("测试"),
        UpdatePolicy.REPOSITORY + "/releases/download/v1.0.2-beta6/todo-1.0.2-beta6.apk", 10, "a".repeat(64))
    @Test fun defaultOnlyChecksGithubWithoutCredentials() = runBlocking<Unit> {
        val urls = mutableListOf<String>()
        val result = UpdateClient.fetch { url, limit -> urls += url; assertEquals(UpdatePolicy.MAX_MANIFEST, limit); text }
        assertEquals(listOf(UpdatePolicy.INDEX_URL), urls)
        assertEquals(UpdateSource.GITHUB, result.source); assertFalse(result.fallback)
    }
    @Test fun staleGiteePreferenceCannotContactDisabledSource() = runBlocking<Unit> {
        val urls = mutableListOf<String>()
        val result = UpdateClient.fetch(UpdateSource.GITEE) { url, _ -> urls += url; text }
        assertEquals(listOf(UpdatePolicy.INDEX_URL), urls); assertEquals(UpdateSource.GITHUB, result.source)
        assertFalse(UpdateSource.GITEE.enabled); assertTrue(UpdateSource.GITHUB.enabled)
    }
    @Test fun failedGithubNeverFallsBackToGitee() = runBlocking<Unit> {
        for(bad in listOf("<html>login</html>", "{}", "{\"message\":\"Forbidden\"}")) {
            val urls = mutableListOf<String>()
            try { UpdateClient.fetch { url, _ -> urls += url; bad }; fail() }
            catch(e: IllegalStateException) { assertTrue(e.message!!.contains("GitHub")) }
            assertEquals(listOf(UpdatePolicy.INDEX_URL), urls)
        }
    }
    @Test fun timeoutAndCancellationDoNotContactOtherHosts() = runBlocking<Unit> {
        var count = 0
        try { UpdateClient.fetch { _, _ -> count++; error("timeout") }; fail() }
        catch(e: IllegalStateException) { assertTrue(e.message!!.contains("GitHub")) }
        assertEquals(1, count)
        try { UpdateClient.fetch { _, _ -> count++; throw CancellationException("cancel") }; fail() }
        catch(_: CancellationException) { assertEquals(2, count) }
    }
    @Test fun legacyGiteeApkMetadataNormalizesToGithubOnly() {
        val r=release(); val old=r.copy(apkUrl=r.apkUrl.replace("github.com", "gitee.com"))
        for(source in UpdateSource.entries) {
            assertEquals(listOf(r.apkUrl), UpdatePolicy.downloadUrls(r, source))
            assertEquals(listOf(r.apkUrl), UpdatePolicy.downloadUrls(old, source))
        }
        for(url in listOf(old.apkUrl.replace("zeze49024", "other"),old.apkUrl+"?token=secret",
            old.apkUrl.replace("gitee.com", "evil.test"),old.apkUrl.replace("https:", "http:"),
            old.apkUrl.replace("v1.0.2-beta6", "%2e%2e"))) {
            try { UpdatePolicy.downloadUrls(old.copy(apkUrl=url), UpdateSource.GITHUB); fail() }
            catch(_: IllegalArgumentException) {}
        }
    }
    @Test fun indexCannotRedirectToGiteeOrUntrustedHost() {
        for(original in listOf(UpdatePolicy.INDEX_URL, UpdatePolicy.GITEE_INDEX_URL)) {
            try { UpdatePolicy.manifestRedirect(original, URI(original), UpdatePolicy.GITEE_INDEX_URL); fail() }
            catch(_: IllegalStateException) {}
        }
    }
}
