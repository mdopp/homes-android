package cloud.dopp.homes.hoeren.player

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestWorkerBuilder
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** The download against a fake Homes and a fake publisher: a book's files, a broken line, what waits for Wi-Fi, what Homes is told. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LadenTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val ton = ByteArray(600_000) { (it % 251).toByte() }

    /** The next answer breaks off in the middle. */
    @Volatile private var bricht = false
    private val anfragen = CopyOnWriteArrayList<RecordedRequest>()
    private val server = MockWebServer().also {
        it.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                anfragen += request
                return antwort(request)
            }
        }
    }

    private fun antwort(r: RecordedRequest): MockResponse = when (r.path) {
        "/napi/hoeren/buecher/b1" -> MockResponse().setBody(
            """{"id":"b1","titel":"Der Wal","autor":"H. M.","dauer":900.0,"groesse":1200000,"dateien":[{"id":"d1","dauer":600.0,"groesse":600000},{"id":"d2","dauer":300.0,"groesse":600000}]}""",
        )
        "/napi/hoeren/buecher/b1/datei/d1", "/napi/hoeren/buecher/b1/datei/d2", "/folge.mp3" -> datei(r)
        "/napi/hoeren/stelle" -> MockResponse().setBody("""{"stelle":{"buch":"b1","sekunden":700.0,"dauer":900.0,"fertig":false,"am_ms":99}}""")
        else -> MockResponse().setResponseCode(404)
    }

    private fun datei(r: RecordedRequest): MockResponse {
        val ab = r.getHeader("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        val rest = Buffer().write(ton, ab, ton.size - ab)
        val a = MockResponse().setBody(rest)
        if (ab > 0) a.setResponseCode(206).setHeader("Content-Range", "bytes $ab-${ton.size - 1}/${ton.size}")
        // in chunks: Java's own client, unlike Android's, takes a cut body of a known length for a whole one
        if (bricht) a.setChunkedBody(Buffer().write(ton), 8192).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        bricht = false
        return a
    }

    private val buch = Stueck(Stueck.buchId("b1"), "Der Wal", "H. M.", 900.0, 0, emptyList())

    @Before
    fun setUp() {
        TokenStore.backend = app.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(app, "homes_device_T")
        // the fake speaks http, which ServerStore itself refuses: written past it
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        Laden.fehler.clear()
        Ablage.von(app).buecherVonHomes(Wissen(emptyList(), listOf(buch), emptyMap()))
    }

    @After
    fun tearDown() {
        server.shutdown()
        TokenStore.clear(app)
        ServerStore.clear(app)
    }

    private fun lauf(): ListenableWorker.Result = TestWorkerBuilder.from(app, LadeWorker::class.java, Executors.newSingleThreadExecutor()).build().doWork()

    @Test
    fun aBookComesWholeWithThePhonesTokenAndGoesOnWhereItBroke() {
        Ablage.von(app).wuenschen(buch.id, Wunsch.JETZT)
        bricht = true
        lauf()
        lauf()
        val s = Ablage.von(app).stueck(buch.id)!!
        assertEquals(2, s.teile.size)
        assertTrue(Speicher.von(app).ganz(s))
        assertNull(Laden.fehler[buch.id])
        assertTrue(anfragen.all { it.getHeader("Authorization") == "Bearer homes_device_T" })
        val weiter = anfragen.filter { it.path == "/napi/hoeren/buecher/b1/datei/d1" }.mapNotNull { it.getHeader("Range") }
        assertTrue("it went on, not from the start: $weiter", weiter.any { it.removePrefix("bytes=").substringBefore('-').toInt() > 0 })
    }

    @Test
    fun theTokenNeverGoesToAPublisher() {
        val url = server.url("/folge.mp3").toString()
        val feed = "https://f.example/rss"
        val id = Stueck.folgeId(feed, "1")
        val folge = Stueck(id, "Eins", "Lage", 60.0, 1, listOf(Teil(id, url, 60.0, 0)), feed)
        Ablage.von(app).podcastsVonHomes(Wissen(listOf(Podcast(feed, "Lage", emptyList())), emptyList(), emptyMap()))
        Ablage.von(app).folgen(Podcast(feed, "", listOf(folge)))
        Ablage.von(app).wuenschen(id, Wunsch.JETZT)
        assertEquals(ListenableWorker.Result.success(), lauf())
        assertTrue(Speicher.von(app).ganz(folge))
        val r = anfragen.single()
        assertNull(r.getHeader("Authorization"))
        assertEquals("nor the phone's model", "Homes", r.getHeader("User-Agent"))
        // heard to the end: it deletes itself
        Ablage.von(app).merken(id, Stelle(60.0, 60.0, true, 5))
        Laden.aufraeumen(app)
        assertFalse(Speicher.von(app).ganz(folge))
    }

    /** Owner's phone, 2026-12-24: a podcast stood at 0 % until it was all there. */
    @Test
    fun howFarItIsMovesWhileOneFileLoads() {
        val id = Stueck.folgeId("https://f.example/rss", "1")
        val s = Stueck(id, "Eins", "Lage", 60.0, 1, listOf(Teil(id, server.url("/folge.mp3").toString(), 60.0, 0)), "https://f.example/rss")
        val wie = ArrayList<Int?>()
        Speicher.von(app).laden(s, s.teile.single()) { wie.add(it) }
        assertTrue("in between: $wie", wie.filterNotNull().filter { it in 1..98 }.distinct().size > 1)
        assertEquals("it only grows", wie.map { it ?: -1 }.sorted(), wie.map { it ?: -1 })
        // of a book's second file: the first counts
        val b = buch.copy(teile = listOf(Teil(id, s.teile[0].uri, 600.0, 600_000), Teil("b1/d2", server.url("/napi/hoeren/buecher/b1/datei/d2").toString(), 300.0, 600_000)))
        wie.clear()
        Speicher.von(app).laden(b, b.teile[1]) { wie.add(it) }
        assertTrue("$wie", wie.all { it!! in 50..99 })
    }

    @Test
    fun whatComesByItselfWaitsForWifi() {
        val netz = app.getSystemService(ConnectivityManager::class.java)
        shadowOf(netz).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, ConnectivityManager.TYPE_MOBILE, 0, true, NetworkInfo.State.CONNECTED))
        Ablage.von(app).wuenschen(buch.id, Wunsch.WLAN)
        assertTrue("mobile data is metered", netz.isActiveNetworkMetered)
        assertEquals(ListenableWorker.Result.success(), lauf())
        assertTrue(anfragen.isEmpty())
    }

    @Test
    fun whatIsGoneIsSaidAndNotTriedForever() {
        val weg = Stueck(Stueck.buchId("weg"), "Weg", "", 9.0, 0, listOf(Teil("buch:weg/1", "/napi/hoeren/buecher/weg/datei/1", 9.0, 9)))
        Ablage.von(app).buecherVonHomes(Wissen(emptyList(), listOf(weg), emptyMap()))
        Ablage.von(app).buch(weg)
        Ablage.von(app).wuenschen(weg.id, Wunsch.JETZT)
        assertEquals(ListenableWorker.Result.success(), lauf())
        assertEquals(app.getString(R.string.hoeren_gibt_es_nicht), Laden.fehler[weg.id])
    }

    /** Homes is told where the book stands, and a later place of another phone is taken over. */
    @Test
    fun homesHearsWhereAndMayKnowBetter() {
        val ablage = Ablage.von(app)
        ablage.merken(buch.id, Stelle(120.0, 900.0, false, 50, offen = true))
        Abgleich.senden(app, buch.id)
        val gesagt = JSONObject(anfragen.single().body.readUtf8())
        assertEquals("b1", gesagt.getString("buch"))
        assertFalse(gesagt.has("feed"))
        assertEquals(120.0, gesagt.getDouble("sekunden"), 0.0)
        assertEquals(700.0, ablage.beginn(buch.id), 0.0)
        assertTrue(ablage.offen().isEmpty())
    }
}
