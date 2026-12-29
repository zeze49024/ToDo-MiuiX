package cn.local.todo

import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.local.todo.update.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import androidx.test.core.app.ApplicationProvider
import android.content.Context

/** Deliberate real-network publication check using the production Android HTTP client. */
@RunWith(AndroidJUnit4::class)
class GiteeFetchTest {
    @Test fun productionClientReadsPublishedRawThroughGiteeCdnAndFindsUpdateForBeta2()=runBlocking<Unit> {
        val result=withTimeout(60_000) { UpdateClient.fetch(UpdateSource.GITEE) }
        assertEquals(UpdateSource.GITEE,result.source);assertFalse(result.fallback)
        val next=UpdatePolicy.choose(result.index,20,android.os.Build.VERSION.SDK_INT,true)
        assertNotNull(next);assertTrue(next!!.versionCode>=21)
        UpdatePolicy.validate(next)
        assertNull(UpdatePolicy.choose(result.index,next.versionCode,android.os.Build.VERSION.SDK_INT,true))
        val c=ApplicationProvider.getApplicationContext<Context>()
        File(c.getExternalFilesDir(null),"gitee-real-fetch.txt").writeText("source=${result.source} fallback=${result.fallback} version=${next.versionName} code=${next.versionCode}")
    }
}
