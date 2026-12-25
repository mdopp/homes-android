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
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun theServiceStartsAndEnds() {
        val d = Robolectric.buildService(HoerenDienst::class.java).create()
        assertNotNull(d.get())
        d.destroy()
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
