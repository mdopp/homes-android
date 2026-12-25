package cloud.dopp.homes.hoeren.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The service starts and ends, and a book of many files is one piece with one bar. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HoerenDienstTest {
    private companion object {
        const val ALLE = 4000
    }

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun theServiceStartsAndEnds() {
        val d = Robolectric.buildService(HoerenDienst::class.java).create()
        assertNotNull(d.get())
        d.destroy()
    }

    /** A stream as stations send it: sound, and after each [ALLE] bytes of it the song on air. */
    @Test
    fun whatIsOnAirStandsUnderTheStation() {
        val stumm = ByteArray(417).also { byteArrayOf(-1, -5, -112, 0).copyInto(it) } // one empty MP3 frame
        val ton = ByteArray(ALLE * 12) { stumm[it % stumm.size] }
        val strom = okio.Buffer()
        ton.toList().chunked(ALLE).forEachIndexed { i, b ->
            val wort = if (i % 4 != 0) ByteArray(0) else "StreamTitle='Seeband - Lied';".toByteArray().let { it.copyOf((it.size + 15) / 16 * 16) }
            strom.write(b.toByteArray()).writeByte(wort.size / 16).write(wort)
        }
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setHeader("Content-Type", "audio/mpeg").setHeader("icy-metaint", ALLE).setBody(strom))
        val url = server.url("/live").toString()
        val nord = Stueck.radio(url, "Radio Nord", null, url, "Pop")
        val p = androidx.media3.exoplayer.ExoPlayer.Builder(app).setMediaSourceFactory(StueckQuelle(Speicher.von(app), { nord }) { false }).build()
        p.addListener(Sendung(p) { nord })
        p.setMediaItem(HoerenDienst.stueckAlsItem(nord))
        p.prepare()
        p.play()
        val ende = System.nanoTime() + 10_000_000_000
        while (p.currentMediaItem!!.mediaMetadata.artist.toString() == "Pop" && System.nanoTime() < ende) {
            Thread.sleep(10)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        }
        assertEquals("1", server.takeRequest().getHeader("Icy-MetaData"))
        assertEquals("Radio Nord" to "Seeband - Lied", p.mediaMetadata.run { title.toString() to artist.toString() })
        p.release()
        server.shutdown()
    }

    @Test
    fun aBookOfManyFilesIsOnePiece() {
        val a = Ablage.von(app)
        val wal = Stueck(Stueck.buchId("b"), "Der Wal", "", 900.0, 0, listOf(Teil("b/1", "/napi/1", 600.0, 1), Teil("b/2", "/napi/2", 300.0, 1)))
        a.buecherVonHomes(Wissen(emptyList(), listOf(wal), emptyMap()))
        a.buch(wal)
        val quelle = StueckQuelle(Speicher.von(app), a::stueck) { false }.createMediaSource(HoerenDienst.stueckAlsItem(wal))
        assertEquals(wal.id, quelle.mediaItem.mediaId)
        val t = quelle.initialTimeline!!
        assertEquals(1, t.windowCount)
        assertEquals(900_000L, t.getWindow(0, Timeline.Window()).durationMs)
        val eine = StueckQuelle(Speicher.von(app), a::stueck) { false }.createMediaSource(MediaItem.Builder().setMediaId("fremd").setUri("https://x.example/a.mp3").build())
        assertEquals("fremd", eine.mediaItem.mediaId)
    }
}
