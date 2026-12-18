package tv.shree.nexus

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.engine.LiveTvEngine
import tv.shree.nexus.engine.StreamDownloadManager
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveTvAndDownloadTest {

    @Test
    fun `parseM3uStream extracts EPG url pipe headers and deterministic channel IDs`() {
        val m3u = """
            #EXTM3U url-tvg="https://epg.example.com/guide.xml.gz"
            #EXTINF:-1 tvg-id="etv.in" group-title="Telugu",ETV HD
            https://cdn.example.com/etv/index.m3u8|User-Agent=ExoCustom/1.0&Referer=https://tv.example.com
            #EXTINF:-1 group-title="News",News 24
            https://cdn.example.com/news/live.ts
        """.trimIndent()

        val firstPass = LiveTvEngine.parseM3uStream(ByteArrayInputStream(m3u.toByteArray()), sourceId = "src1")
        val secondPass = LiveTvEngine.parseM3uStream(ByteArrayInputStream(m3u.toByteArray()), sourceId = "src1")

        assertEquals("https://epg.example.com/guide.xml.gz", firstPass.discoveredEpgUrl)
        assertEquals(2, firstPass.channels.size)

        val ch1 = firstPass.channels[0]
        assertEquals("ETV HD", ch1.name)
        assertEquals("Telugu", ch1.groupTitle)
        assertEquals("https://cdn.example.com/etv/index.m3u8", ch1.streamUrl)
        assertEquals("ExoCustom/1.0", ch1.headers["User-Agent"])
        assertEquals("https://tv.example.com", ch1.headers["Referer"])
        assertEquals(ch1.id, secondPass.channels[0].id)
    }

    @Test
    fun `StreamDownloadManager handles pause resume and cancel gracefully when idle or unknown`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = StreamDownloadManager(context, NexusStore(context))

        manager.pauseDownload("https://example.com/missing.mp4")
        manager.resumeDownload("https://example.com/missing.mp4")
        manager.cancelDownload("https://example.com/missing.mp4")

        assertNull(manager.activeTasks.value["https://example.com/missing.mp4"])
        manager.shutdown()
    }
}
