package cloud.dopp.homes.hoeren.player

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Schlange
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import java.util.concurrent.CopyOnWriteArrayList

/** The phone steers an episode on a speaker, against a fake Homes (owner 2026-12-24: „Cast: lässt mich nicht das Gerät Steuern“). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WiedergabeTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val feed = "https://f.example/rss"
    private val id = Stueck.folgeId(feed, "1")
    private val folge = Stueck(id, "Eins", "Lage", 3600.0, 1, listOf(Teil(id, "https://cdn.example/1.mp3", 3600.0, 0)), feed)
    private val kueche = Box("media_player.kueche", "Küche")
    private val gesagt: MutableList<JSONObject> = CopyOnWriteArrayList()

    @Volatile private var dort = """{"da":true,"spielt":true,"springt":true,"sekunden":600,"laut":0.3}"""

    @Volatile private var sprung = "ja"

    @Volatile private var radio = """{"sender":[{"url":"http://n.example/a","name":"Radio Nord","strom":"https://n.example/a","text":"Pop · Bremen"},{"url":"http://alt.example/b","name":"Welle Alt"}]}"""
    private val server = MockWebServer().also {
        it.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/napi/hoeren/lautsprecher" -> MockResponse().setBody("""{"sprung":"$sprung"}""")
                "/napi/hoeren/radio" -> {
                    if (request.method == "POST") gesagt += JSONObject(request.body.readUtf8())
                    if (radio.isEmpty()) MockResponse().setResponseCode(404) else MockResponse().setBody(if (request.method == "GET") radio else """{"satz":"„Radio Nord“ ist in eurer Liste."}""")
                }
                "/napi/hoeren/radio/suche?q=radio+n%C3%B6rd" -> MockResponse().setBody("""{"sender":[{"url":"http://n.example/a","name":"Radio Nord","bild":"https://n.example/a.png","text":"Pop · Bremen","da":true}]}""")
                "/napi/hoeren/radio/weg" -> {
                    gesagt += JSONObject(request.body.readUtf8())
                    MockResponse().setBody("""{"ok":true}""")
                }
                "/napi/hoeren/lautsprecher/steuern" -> {
                    gesagt += JSONObject(request.body.readUtf8())
                    MockResponse().setBody(dort)
                }
                "/napi/hoeren/musik/lautsprecher", "/napi/hoeren/musik/lautsprecher/steuern" -> {
                    gesagt += JSONObject(request.body.readUtf8())
                    MockResponse().setBody(dort)
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
    }
    private val w by lazy { Wiedergabe(app) {} }

    @Before
    fun setUp() {
        TokenStore.backend = app.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(app, "homes_device_T")
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        Wiedergabe.abmelden()
        Ablage.von(app).run {
            podcastsVonHomes(Wissen(listOf(Podcast(feed, "Lage", emptyList())), emptyList(), emptyMap()))
            folgen(Podcast(feed, "", listOf(folge)))
            merken(id, Stelle(600.0, 3600.0, false, 1))
        }
    }

    @After
    fun tearDown() {
        w.ende()
        Wiedergabe.abmelden()
        server.shutdown()
        TokenStore.clear(app)
        ServerStore.clear(app)
    }

    /** Lets Homes answer until [so]. */
    private fun bis(was: String, so: () -> Boolean) {
        val ende = System.nanoTime() + 5_000_000_000
        while (!so()) {
            assertTrue(was, System.nanoTime() < ende)
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun client() = HoerenClient(server.url("/").toString().trimEnd('/'), "homes_device_T")

    @Test
    fun theHousesStationsComeFromHomes() {
        val a = Ablage.von(app)
        Abgleich.radio(a, client())
        val (nord, alt) = a.sender!!
        assertEquals("http://n.example/a" to "https://n.example/a", nord.radio to nord.teile.single().uri)
        assertEquals(listOf(false, true), listOf(nord.nurBox, alt.nurBox))
        assertNull("no book", nord.buch)
        assertEquals("kept for the next start", a.sender, Ablage(Ablage.ordner(app)).sender)
        a.merken(nord.id, Stelle(90.0, 0.0, false, 5))
        assertNull("live has no place", a.stelle(nord.id))
        val (gefunden, da) = (client().senderSuchen("radio nörd") as cloud.dopp.homes.auftraege.AuftraegeClient.Antwort.Ok).wert.single()
        assertTrue(da)
        client().senderDazu(gefunden)
        client().senderWeg(gefunden)
        assertEquals(listOf("Radio Nord", ""), gesagt.map { it.optString("name") })
        assertEquals(listOf("http://n.example/a", "http://n.example/a"), gesagt.map { it.getString("url") })
        assertEquals("what it plays goes along", listOf("Pop · Bremen", ""), gesagt.map { it.optString("text") })
        assertEquals(listOf("Pop · Bremen", ""), listOf(nord.sagtRadio, alt.sagtRadio))
        radio = ""
        Abgleich.radio(a, client())
        assertNull("an older Homes: no part „Radio“", a.sender)
    }

    @Test
    fun aStationOnASpeakerAndOneOnlyThere() {
        val a = Ablage.von(app)
        Abgleich.radio(a, client())
        val (nord, alt) = a.sender!!
        w.spielen(alt)
        assertEquals(app.getString(R.string.radio_nur_box_satz), w.stand(alt).satz)
        sprung = "nein"
        w.auf(nord, kueche)
        bis("on the speaker") { w.laufendes() == nord.id }
        assertEquals("nothing about where it began", "Läuft auf „Küche“.", w.stand(nord).satz)
        assertFalse(w.stand(nord).springt)
        assertNull(a.gewuenscht(nord.id))
    }

    /** Songs in a row on a speaker: the bar follows the one that plays there, and here it goes on from there. */
    @Test
    fun songsInARowOnASpeaker() {
        val s = Sammlung.von(app)
        s.vonHomes("""{"lieder":[${(1..3).joinToString(",") { """{"id":"l$it","titel":"Lied $it","dauer":200}""" }}],"playlists":[]}""".byteInputStream(), "x")
        s.mitSchlange(Schlange(listOf("l1", "l2", "l3"), 1, 30_000))
        val zwei = Lieder.finden(app, Stueck.musikId("l2"))!!
        dort = """{"da":true,"spielt":true,"springt":true,"sekunden":30,"laut":0.3,"titel":"Lied 2"}"""
        w.auf(zwei, kueche)
        bis("on the speaker") { w.laufendes() == zwei.id }
        gesagt.first().run {
            assertEquals("""["l2","l3"]""", getJSONArray("lieder").toString())
            assertEquals(30.0, getDouble("sekunden"), 0.0)
        }
        assertFalse("its row there stays", w.dazu(listOf("l1"), true))
        dort = """{"da":true,"spielt":true,"springt":true,"sekunden":1,"laut":0.3,"titel":"Lied 3"}"""
        w.lied(vor = true)
        bis("the next one") { w.laufendes() == Stueck.musikId("l3") }
        assertEquals("vor", gesagt.last().getString("was"))
        assertEquals(2, s.schlange!!.index)
        w.hierWeiter(Lieder.finden(app, Stueck.musikId("l3"))!!)
        bis("here again") { w.laufendes() == null }
        assertEquals("pause", gesagt.last().getString("was"))
        assertNull(Ablage.von(app).auf)
    }

    private fun auf() {
        w.auf(folge, kueche, 600.0)
        bis("on the speaker") { w.laufendes() == id }
    }

    /** The box fetches a book itself: named by its id, its files are not asked for (owner 2026-12-25). */
    @Test
    fun aBookOnASpeaker() {
        val wal = Stueck(Stueck.buchId("b1"), "Wal", "Autor", 7200.0, 0, emptyList())
        w.auf(wal, kueche, 700.0)
        bis("on the speaker") { w.laufendes() == wal.id }
        assertEquals("buch:b1", wal.adresse)
    }

    @Test
    fun aTapShowsAtOnceAndTheSpeakersWordStands() {
        auf()
        assertEquals(id to kueche, Ablage.von(app).auf)
        dort = """{"da":true,"spielt":false,"springt":true,"sekunden":612,"laut":0.3}"""
        w.pause(folge)
        assertFalse("at once", w.stand(folge).spielt)
        bis("read back") { w.stand(folge).laut == 0.3 }
        assertEquals(612.0, w.stand(folge).wo, 0.0)
        assertEquals("kept as heard here", 612.0, Ablage.von(app).beginn(id), 0.0)
        dort = """{"da":true,"spielt":true,"springt":true,"sekunden":642,"laut":0.3}"""
        w.springen(folge, true)
        bis("jumped") { gesagt.any { it.getString("was") == "springen" } }
        gesagt.first { it.getString("was") == "springen" }.run {
            assertEquals(642.0, getDouble("wert"), 0.0)
            assertEquals("https://cdn.example/1.mp3", getString("url"))
            assertEquals("media_player.kueche", getString("entity_id"))
        }
    }

    /** Stop in the list „Weiter“: the speaker is told, and the bar goes at once. */
    @Test
    fun stoppedItEndsOnTheSpeakerToo() {
        auf()
        w.aufhoeren(folge)
        assertNull(w.laufendes())
        assertNull(Ablage.von(app).auf)
        bis("told") { gesagt.any { it.getString("was") == "pause" } }
    }

    @Test
    fun whenSomethingElsePlaysThereItIsOver() {
        auf()
        dort = """{"da":false,"spielt":false,"springt":false}"""
        w.pause(folge)
        bis("over") { w.laufendes() == null }
        assertNull(Ablage.von(app).auf)
        assertEquals("Auf „Küche“ läuft es nicht mehr.", w.stand(folge).satz)
    }

    @Test
    fun oneThatBeganAnewLosesNoPlace() {
        sprung = "nein"
        dort = """{"da":true,"spielt":false,"springt":false,"sekunden":5}"""
        auf()
        w.pause(folge)
        bis("read") { w.stand(folge).wo == 5.0 }
        assertFalse(w.stand(folge).springt)
        assertEquals(600.0, Ablage.von(app).beginn(id), 0.0)
    }

    @Test
    fun theAppWasClosedMeanwhile() {
        Ablage.von(app).aufBox(id to kueche)
        assertEquals(id, w.laufendes())
        assertEquals("Küche", w.stand(folge).box?.name)
    }
}
