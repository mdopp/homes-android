package cloud.dopp.homes.hoeren.musik

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.HoerenDienst
import cloud.dopp.homes.hoeren.player.Schlafuhr
import cloud.dopp.homes.hoeren.player.Stelle
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.hoeren.player.Teil
import cloud.dopp.homes.hoeren.player.Wiedergabe
import cloud.dopp.homes.hoeren.player.Wissen
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Songs in a row in the real service: laid on, put next, shuffled behind the one that plays, kept for later. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReiheTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val sammlung get() = Sammlung.von(app)
    private lateinit var dienst: ServiceController<HoerenDienst>
    private lateinit var c: MediaController

    @Before
    fun an() {
        Ablage.vergessen(app)
        Sammlung.vergessen(app)
        val lieder = (1..9).joinToString(",") { """{"id":"l$it","titel":"Lied $it","von":"Band","band":"Band","album":"A","album_id":"a","nr":$it,"dauer":200,"db":${if (it == 9) -20 else 3}}""" }
        sammlung.vonHomes("""{"lieder":[$lieder],"playlists":[]}""".byteInputStream(), "x")
        dienst = Robolectric.buildService(HoerenDienst::class.java).create()
        val session = HoerenDienst::class.java.getDeclaredField("session").run {
            isAccessible = true
            get(dienst.get()) as MediaSession
        }
        val f = MediaController.Builder(app, session.token).buildAsync()
        bis { f.isDone }
        c = f.get()
    }

    @After
    fun aus() {
        c.release()
        dienst.destroy()
    }

    private fun bis(da: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (da()) return
            Thread.sleep(10)
        }
        assertTrue("did not happen", da())
    }

    private fun lied(i: Int) = MediaItem.Builder().setMediaId(Stueck.musikId("l$i")).build()

    private fun reihe() = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId.removePrefix("musik:l").toInt() }

    @Test
    fun aTappedSongPlaysAndTheRestFollows() {
        c.setMediaItems((1..9).map(::lied), 2, 0)
        bis { sammlung.schlange?.index == 2 }
        assertEquals((1..9).toList(), reihe())
        assertEquals("Lied 3", c.mediaMetadata.title.toString())
        assertEquals("musik:l3", Ablage.von(app).zuletzt)
        c.addMediaItem(3, lied(9))
        bis { sammlung.schlange?.lieder?.size == 10 }
        assertEquals(9, reihe()[3])
        c.addMediaItem(MediaItem.Builder().setMediaId("fremd").setUri("https://x.example/a.mp3").build())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(10, sammlung.schlange!!.lieder.size)
    }

    /** The list's end is not the music's: what goes with the last song comes behind it (owner 2026-12-26). */
    @Test
    fun behindTheLastSongComesWhatGoesWithIt() {
        val server = MockWebServer().apply { enqueue(MockResponse().setBody("""{"lieder":["l2","l5","fremd","l1","l7"]}""")) }
        TokenStore.backend = app.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(app, "homes_device_T")
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        try {
            c.setMediaItems(listOf(lied(1), lied(2)), 1, 0)
            bis { c.mediaItemCount == 4 }
            assertEquals(listOf(1, 2, 5, 7), reihe())
            assertEquals("/napi/hoeren/musik/mix/l2", server.takeRequest().path)
        } finally {
            server.shutdown()
            TokenStore.clear(app)
            ServerStore.clear(app)
        }
    }

    /** A loud song is brought down to the others; none is made louder than its file. */
    @Test
    fun songsAreEquallyLoud() {
        c.setMediaItems(listOf(lied(9), lied(1)), 0, 0)
        bis { c.volume < 0.5f }
        assertEquals(0.1f, c.volume, 0.001f)
        c.seekToNext()
        bis { c.volume == 1f }
    }

    @Test
    fun shuffleChangesOnlyWhatComes() {
        c.setMediaItems((1..9).map(::lied), 1, 0)
        bis { c.mediaItemCount == 9 }
        c.sendCustomCommand(HoerenDienst.MISCHEN, Bundle.EMPTY)
        bis { reihe() != (1..9).toList() }
        assertEquals(listOf(1, 2), reihe().take(2))
        assertEquals((1..9).toSet(), reihe().toSet())
    }

    /** „Als Nächstes“: from the song that plays on, moved, taken out, repeated. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun theSheetOfWhatComes() {
        c.setMediaItems((1..6).map(::lied), 1, 0)
        bis { c.mediaItemCount == 6 }
        val a = Robolectric.buildActivity(MusikActivity::class.java, MusikActivity.intent(ApplicationProvider.getApplicationContext(), MOrt(Art.LIEBLINGE))).create().get()
        val w = Wiedergabe(a) {}
        Wiedergabe::class.java.getDeclaredField("player").run {
            isAccessible = true
            set(w, c)
        }
        bis { w.reihe != null }
        val b = ReiheBlatt(a, w) {}
        val liste = b.dialog.findViewById<RecyclerView>(R.id.reihe_liste)!!
        fun zeilen() = (liste.adapter as Ansicht).currentList.map { it as MZeile.Reihe }
        bis { zeilen().size == 5 }
        assertEquals(listOf(true, false), zeilen().take(2).map { it.spielt })
        b.geschoben(zeilen()[1], 4)
        b.zeigen()
        assertEquals(listOf(1, 2, 4, 5, 3, 6), reihe())
        bis { zeilen()[1].lied.id == "l4" }
        b.raus(zeilen()[1])
        assertEquals(listOf(1, 2, 5, 3, 6), reihe())
        val nochmal = b.dialog.findViewById<View>(R.id.reihe_wiederholen)!!
        nochmal.performClick()
        assertTrue(nochmal.isSelected)
        bis { zeilen().size == 4 }
        MusikPreviewTest.malen(b.dialog.window!!.decorView, "reihe")
        b.spielen(emptyList(), 3)
        assertEquals(3, c.currentMediaItemIndex)
    }

    @Test
    fun theHeartIsTheSongsThatPlays() {
        c.setMediaItems((1..3).map(::lied), 1, 0)
        bis { c.mediaItemCount == 3 }
        c.sendCustomCommand(HoerenDienst.HERZ, Bundle.EMPTY)
        bis { sammlung.herz("l2") }
        c.sendCustomCommand(HoerenDienst.HERZ, Bundle.EMPTY)
        bis { !sammlung.herz("l2") }
    }

    @Test
    fun aPodcastsPlaceStaysWhenMusicPlaysAndSongsKeepNone() {
        val a = Ablage.von(app)
        val wal = Stueck(Stueck.buchId("b"), "Der Wal", "", 900.0, 0, listOf(Teil("b/1", "/napi/1", 900.0, 1)))
        a.buecherVonHomes(Wissen(emptyList(), listOf(wal), mapOf(wal.id to Stelle(300.0, 900.0, false, 1))))
        c.setMediaItems(listOf(lied(1)), 0, 0)
        bis { a.zuletzt == "musik:l1" }
        assertEquals(300.0, a.stelle(wal.id)!!.sekunden, 0.1)
        assertNull(a.stelle("musik:l1"))
    }

    @Test
    fun theSleepTimerStopsAtTheEndOfTheSongOrNotAtAll() {
        fun stellen(m: Int) = c.sendCustomCommand(HoerenDienst.SCHLAF, Bundle().apply { putInt(HoerenDienst.MINUTEN, m) })
        c.setMediaItems(listOf(lied(1), lied(2)), 0, 0)
        c.repeatMode = Player.REPEAT_MODE_ALL
        stellen(Schlafuhr.NACH_DIESEM)
        bis { Schlafuhr.bis == Schlafuhr.NACH_DIESEM.toLong() }
        stellen(Schlafuhr.AUS)
        bis { Schlafuhr.bis == Schlafuhr.AUS.toLong() }
        stellen(15)
        bis { Schlafuhr.bis > 0 }
        c.sendCustomCommand(HoerenDienst.SCHLAF, Bundle().apply { putInt(HoerenDienst.MINUTEN, Schlafuhr.NACH_DIESEM); putDouble(HoerenDienst.STELLE, 50.0) })
        bis { Schlafuhr.bis == Schlafuhr.NACH_DIESEM.toLong() }
        c.seekTo(0, 90_000)
        bis {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
            Schlafuhr.bis == Schlafuhr.AUS.toLong()
        }
    }
}
