package cloud.dopp.homes.hoeren.musik

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestWorkerBuilder
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.hoeren.player.Ordnung
import cloud.dopp.homes.hoeren.player.Speicher
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** The music on the phone, against a fake Homes: what comes, in which order, how much, and what is seen without a net. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VorratTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val gefragt = CopyOnWriteArrayList<String>()
    private val ueber = CopyOnWriteArrayList<String>()
    private val server = MockWebServer().also {
        it.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path!!.contains("/welle/")) return MockResponse().setBody("""{"welle":[5,100]}""")
                if (request.path!!.contains("/ueber?")) return MockResponse().setResponseCode(503).also { ueber += request.path!! }
                gefragt += request.path!!.removePrefix("/napi/hoeren/musik/lied/")
                return if (request.path!!.contains("weg")) MockResponse().setResponseCode(404) else MockResponse().setBody("x".repeat(if (request.path!!.contains("klein")) 100 else 1000))
            }
        }
    }
    private val s get() = Sammlung.von(app)

    @Before
    fun setUp() {
        TokenStore.backend = app.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(app, "homes_device_T")
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        Sammlung.vergessen(app)
        Dazu.vergessen(app)
        Speicher.von(app).liederWeg(emptySet())
        val lang = 2 * Vorrat.GB / 40_000
        fun lied(id: String, mehr: String = "") = """{"id":"$id","titel":"T$id","band":"B$id","band_id":"b$id","album":"A$id","album_id":"a$id","dauer":100$mehr}"""
        s.vonHomes(
            """{"lieder":[${lied("mix")},${lied("herz", ""","herz":true""")},${lied("alt", ""","zuletzt_ms":5""")},${lied("fest")},${lied("nie", ""","dazu_ms":9""")},
                {"id":"dick","titel":"Dick","album_id":"d","dauer":$lang,"herz":true}],"playlists":[{"id":"p","name":"Homes: Dein Mix","lieder":["mix"],"eigen":true}],"mix":"p","herz_alben":["bnie"]}""".byteInputStream(),
            "x",
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        TokenStore.clear(app)
        ServerStore.clear(app)
    }

    private fun lauf() = TestWorkerBuilder.from(app, VorratWorker::class.java, Executors.newSingleThreadExecutor()).build().doWork()

    private fun netz(art: Int) = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        .setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, art, 0, true, NetworkInfo.State.CONNECTED))

    @Test
    fun whatIsWantedComesInItsOrderAndNeverMoreThanTheRoom() {
        s.mitGrenze(1)
        s.mitFest(MOrt(Art.ALBUM, "afest"), true)
        assertEquals("two GB do not fit in one", listOf("fest", "mix", "herz", "alt"), Vorrat.gewollt(s).map { it.id })
        assertFalse(Vorrat.passt(s, MOrt(Art.LIED, "dick")))
        netz(ConnectivityManager.TYPE_WIFI)
        assertEquals(ListenableWorker.Result.success(), lauf())
        assertEquals(listOf("fest", "mix", "herz", "alt"), gefragt.toList())
        assertEquals(mapOf("fest" to 1000L, "mix" to 1000L, "herz" to 1000L, "alt" to 1000L), Speicher.von(app).lieder())
        lauf()
        assertEquals("nothing twice", 4, gefragt.size)
        val wellen = server.requestCount
        assertEquals("its wave came with it", listOf(5, 100), Dazu.welle(app, "mix"))
        assertEquals(wellen, server.requestCount)
        s.mitGrenze(0)
        Vorrat.aufraeumen(app)
        assertTrue(Speicher.von(app).lieder().isEmpty())
        assertEquals("kept over the app's end", 0 to listOf(MOrt(Art.ALBUM, "afest")), Sammlung(cloud.dopp.homes.hoeren.player.Ablage.ordner(app)).let { it.grenze to it.fest })
    }

    @Test
    fun onMobileDataOnlyWhatWasTappedAndSmall() {
        netz(ConnectivityManager.TYPE_MOBILE)
        s.mitFest(MOrt(Art.LIED, "fest"), true)
        lauf()
        assertEquals(listOf("fest?klein=1"), gefragt.toList())
        assertEquals("who the band is comes with it", listOf("/napi/hoeren/ueber?band=Bfest"), ueber.toList())
        assertEquals(setOf("fest"), Speicher.von(app).lieder().keys)
    }

    @Test
    fun withoutANetOnlyWhatPlays() {
        s.mitGrenze(1)
        netz(ConnectivityManager.TYPE_WIFI)
        lauf()
        val seiten = Seiten(app, s, null, Speicher.von(app).lieder(), ohneNetz = true)
        val start = seiten.zeilen(MOrt(Art.START))
        assertEquals("Kein Netz. Du siehst, was auf dem Handy ist.", (start[0] as MZeile.Satz).text)
        assertTrue(start.none { it is MZeile.Punkt && it.ort == null })
        assertEquals(setOf("Balt", "Bherz", "Bmix"), seiten.zeilen(MOrt(Art.SAMMLUNG, Teilung.BAENDER.name)).filterIsInstance<MZeile.Eintrag>().map { it.titel }.toSet())
        assertTrue("no heading over nothing", seiten.suchen("Tnie").none { it is MZeile.Kopf })
        assertEquals("the song's place among what is here", listOf(0), seiten.zeilen(MOrt(Art.LIEBLINGE)).filterIsInstance<MZeile.Reihe>().map { it.index })
    }

    @Test
    fun bandsHaveAHeartAndStandInAnotherOrder() {
        val seiten = Seiten(app, s, null)
        fun baender() = seiten.zeilen(MOrt(Art.SAMMLUNG, Teilung.BAENDER.name)).filterIsInstance<MZeile.Eintrag>().map { it.titel }
        assertTrue((seiten.zeilen(MOrt(Art.BAND, "Bnie"))[0] as MZeile.Gross).herz)
        assertTrue(seiten.zeilen(MOrt(Art.LIEBLINGE)).any { it is MZeile.Eintrag && it.titel == "Bnie" })
        assertEquals("Balt", baender().first())
        s.mitOrdnung(Ordnung.DAZU)
        assertEquals("Bnie", baender().first())
    }

    @Test
    fun aSongThatIsGoneDoesNotStopTheRest() {
        s.vonHomes("""{"lieder":[{"id":"weg","titel":"W","herz":true},{"id":"da","titel":"D","herz":true}],"playlists":[]}""".byteInputStream(), "y")
        netz(ConnectivityManager.TYPE_WIFI)
        assertEquals(ListenableWorker.Result.retry(), lauf())
        assertEquals(setOf("da"), Speicher.von(app).lieder().keys)
    }
}
