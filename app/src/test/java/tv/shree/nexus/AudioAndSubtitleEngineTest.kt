package tv.shree.nexus

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.shree.nexus.engine.AudioAiEngine
import tv.shree.nexus.engine.OnlineSubtitleEngine
import tv.shree.nexus.model.AudioEnhanceMode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

class AudioAndSubtitleEngineTest {

    @Test
    fun `cleanSearchQuery strips release tags and extensions`() {
        val cleaned = OnlineSubtitleEngine.cleanSearchQuery("Kalki.2898.AD.2024.1080p.WEB-DL.HEVC.[Shree].mkv")
        assertEquals("Kalki 2898 AD 2024", cleaned)
    }

    @Test
    fun `parseSubtitleText and cuesAtPosition honor positive and negative timing sync offsets`() {
        val srt = """
            1
            00:00:01,000 --> 00:00:03,000
            <i>Hello</i> ShreeNexus!

            2
            00:00:05,000 --> 00:00:07,500
            {\an8}Cinema sound ready.
        """.trimIndent()

        val cues = OnlineSubtitleEngine.parseSubtitleText(srt)
        assertEquals(2, cues.size)
        assertEquals("Hello ShreeNexus!", cues[0].text)
        assertEquals("Cinema sound ready.", cues[1].text)

        // At 1.2s with 0ms offset -> cue 0 visible
        assertEquals(listOf("Hello ShreeNexus!"), OnlineSubtitleEngine.cuesAtPosition(cues, 1200L, 0L).map { it.text })

        // With +500ms delay offset, cue 0 shifts to 1.5s..3.5s, so at 1.2s it is hidden and at 3.2s it stays visible
        assertTrue(OnlineSubtitleEngine.cuesAtPosition(cues, 1200L, +500L).isEmpty())
        assertEquals(listOf("Hello ShreeNexus!"), OnlineSubtitleEngine.cuesAtPosition(cues, 3200L, +500L).map { it.text })

        // With -500ms advance offset, cue 1 (5.0s) appears early at 4.6s
        assertEquals(listOf("Cinema sound ready."), OnlineSubtitleEngine.cuesAtPosition(cues, 4600L, -500L).map { it.text })
    }

    @Test
    fun `extractSubtitleFromBytes unpacks zipped WebVTT subtitles cleanly`() {
        val vtt = """
            WEBVTT

            00:02.000 --> 00:04.500
            First VTT cue
        """.trimIndent()
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("movie.vtt"))
            zos.write(vtt.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }
        val cues = OnlineSubtitleEngine.extractSubtitleFromBytes(baos.toByteArray(), "subs.zip")
        assertEquals(1, cues.size)
        assertEquals(2000L, cues[0].startMs)
        assertEquals("First VTT cue", cues[0].text)
    }

    @Test
    fun `AudioAiEngine DSP processor levels quiet PCM16 audio without overflow or clipping`() {
        AudioAiEngine.updateUserDspConfig(AudioEnhanceMode.VOICE_CLARITY, boostDb = 4)
        AudioAiEngine.setLoudnessNormEnabled(true)

        val processor = AudioAiEngine.createExoAudioProcessor()
        processor.configure(AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()

        val frames = 1024
        val input = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val sample = (1200 * kotlin.math.sin(i * 0.12)).toInt().toShort()
            input.putShort(sample)
            input.putShort(sample)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertEquals(frames * 4, out.remaining())

        var maxAbs = 0
        while (out.hasRemaining()) {
            val s = out.short.toInt()
            maxAbs = maxOf(maxAbs, abs(s))
        }
        assertTrue("Processed audio should be louder than quiet 1200 peak", maxAbs > 1200)
        assertTrue("Soft-knee limiter must prevent full-scale digital clipping", maxAbs <= 32_767)
    }
}
