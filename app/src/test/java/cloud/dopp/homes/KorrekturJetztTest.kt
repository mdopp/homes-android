package cloud.dopp.homes

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.PowerManager
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.realtime.RealtimeProtocol
import cloud.dopp.homes.sicherung.Kontaktbuch
import cloud.dopp.homes.sicherung.KorrekturJetzt
import cloud.dopp.homes.sicherung.KorrekturJetzt.Anlass
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Zeile
import cloud.dopp.homes.ui.Jetzt
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Field bug 2026-11-29: a name the owner took on Homes for one of his own contacts never reached his
 * phone, because the corrections came down only in the backup run and he does not use Daten sichern.
 * [KorrekturJetzt] writes what waits independent of it: on the app's front, the stream's opening and
 * its `korrektur` frame, after a decision in the app. Without the permission it writes nothing,
 * reports nothing, and keeps the count for the start screen's one line.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KorrekturJetztTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private val server = MockWebServer()
    private val erledigt = ArrayList<Pair<String, String>>()
    private var abgerufen = 0
    private var laeufe = 0

    /** Anna's phone has Hilde; Homes has her last name taken. */
    private val buch = object : Kontaktbuch {
        val geschrieben = ArrayList<List<Schritt>>()
        override fun zeilen(uid: String, name: String) = if (uid != "lookup.1") null else listOf(
            Zeile(1, 10, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.GIVEN_NAME to "Hilde", StructuredName.FAMILY_NAME to "Oma")),
        )
        override fun neu(name: String): List<Zeile>? = null
        override fun schreiben(schritte: List<Schritt>) { geschrieben += schritte }
    }

    private var wartet = true

    @Before
    fun homesMitEinerKorrektur() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/napi/kontakte/korrekturen" -> {
                        synchronized(erledigt) { abgerufen++ }
                        MockResponse().setBody(
                            if (!wartet) """{"korrekturen":[]}""" else
                                """{"korrekturen":[{"id":"f1","uid":"lookup.1","name":"Hilde Oma","aenderungen":[{"nr":1,"art":"name","vorher":"Hilde Oma","nachher":"Hilde Oma-Beispiel",""" +
                                    """"vorher_teile":{"vorname":"Hilde","nachname":"Oma"},"nachher_teile":{"vorname":"Hilde","nachname":"Oma-Beispiel"}}]}]}""",
                        )
                    }
                    request.method == "POST" && path.startsWith("/napi/kontakte/korrekturen/") -> {
                        synchronized(erledigt) { erledigt += path.substringAfterLast('/') to request.body.readUtf8() }
                        wartet = false
                        MockResponse().setBody("""{"ok":true}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_T1")
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(true)
        KorrekturJetzt.vergiss()
        KorrekturJetzt.ausfuehren = { laeufe++; it.run() }
        KorrekturJetzt.buch = { buch }
        KorrekturJetzt.klient = { _, token -> SicherungClient(server.url("/").toString().trimEnd('/'), token, OkHttpClient()) }
    }

    @After
    fun zu() {
        server.shutdown()
        KorrekturJetzt.vergiss()
    }

    private fun erlauben(ja: Boolean) {
        val app = shadowOf(ctx() as Application)
        val rechte = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        if (ja) app.grantPermissions(*rechte) else app.denyPermissions(*rechte)
    }

    @Test
    fun wasWartetWirdGeschriebenUndGemeldet() {
        erlauben(true)
        KorrekturJetzt.anstossen(ctx(), Anlass.FRAME)
        assertEquals(1, buch.geschrieben.size)
        assertEquals("Oma-Beispiel", (buch.geschrieben[0].single() as Schritt.Aendern).werte[StructuredName.FAMILY_NAME]) // the name 1:1 (homes Namen-Entwurf 2026-11-30)
        assertEquals("f1" to "[1]", erledigt.single().first to JSONObject(erledigt.single().second).getJSONArray("geschrieben").toString())
        assertEquals(0, KorrekturJetzt.ohneErlaubnis(ctx()))
        assertNull(Jetzt.korrekturen(KorrekturJetzt.ohneErlaubnis(ctx()), "x"))
    }

    /** No permission: nothing written, nothing said written, one honest line whose tap asks; allowed, it runs. */
    @Test
    fun ohneErlaubnisNichtsVerlorenUndEineZeile() {
        erlauben(false)
        KorrekturJetzt.anstossen(ctx(), Anlass.FRAME)
        assertEquals(1, abgerufen)
        assertTrue(buch.geschrieben.isEmpty())
        assertTrue("reported without a write", erledigt.isEmpty())
        assertEquals(1, KorrekturJetzt.ohneErlaubnis(ctx()))
        val zeile = ctx().getString(R.string.korrektur_erlaubnis_zeile)
        assertEquals("Homes darf deine Kontakte noch nicht ändern – Antippen zum Erlauben", zeile)
        val h = Jetzt.korrekturen(KorrekturJetzt.ohneErlaubnis(ctx()), zeile)!!
        assertEquals(Jetzt.Ziel.KontakteErlauben, h.ziel)
        assertEquals("first among the hints", h, Jetzt.zeigen(listOf(h), emptyMap()).first())
        erlauben(true)
        assertEquals("allowed: the line goes", 0, KorrekturJetzt.ohneErlaubnis(ctx()))
        KorrekturJetzt.anstossen(ctx(), Anlass.ENTSCHIEDEN)
        assertEquals(1, buch.geschrieben.size)
        assertEquals("f1", erledigt.single().first)
    }

    /** The front and the stream ask at most every few minutes; a frame and a decision always; screen off or unpaired: no request. */
    @Test
    fun wannEsFragt() {
        erlauben(true)
        KorrekturJetzt.anstossen(ctx(), Anlass.VORNE)
        KorrekturJetzt.anstossen(ctx(), Anlass.VORNE)
        KorrekturJetzt.anstossen(ctx(), Anlass.STROM)
        assertEquals(1, laeufe)
        KorrekturJetzt.anstossen(ctx(), Anlass.FRAME)
        KorrekturJetzt.anstossen(ctx(), Anlass.ENTSCHIEDEN)
        assertEquals(3, laeufe)
        assertEquals(3, abgerufen)
        assertEquals("written once: the next found none waiting", 1, buch.geschrieben.size)
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(false)
        KorrekturJetzt.anstossen(ctx(), Anlass.FRAME)
        assertEquals("screen off: no request", 3, abgerufen)
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(true)
        TokenStore.clear(ctx())
        KorrekturJetzt.anstossen(ctx(), Anlass.FRAME)
        assertEquals("not paired: no request", 3, abgerufen)
    }

    /**
     * Owner 2026-12-01: the stream's `karte` frame — the person opened a contact's page on Homes — sends that one card as
     * the export has it now; a contact the phone does not have, nothing; the screen off or not paired, no request.
     */
    @Test
    fun eineKarteFrisch() {
        val karten = ArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "POST" && request.path == "/napi/kontakte/karte") synchronized(karten) { karten += request.body.readUtf8() }
                return MockResponse().setBody("""{"ok":true}""")
            }
        }
        KorrekturJetzt.karten = { { uid -> if (uid == "lookup.1") "BEGIN:VCARD\r\nUID:lookup.1\r\nEND:VCARD\r\n" else null } }
        KorrekturJetzt.karte(ctx(), "lookup.1")
        KorrekturJetzt.karte(ctx(), "nicht-da")
        assertEquals(1, karten.size)
        assertEquals("BEGIN:VCARD\r\nUID:lookup.1\r\nEND:VCARD\r\n", JSONObject(karten[0]).getString("karte"))
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(false)
        KorrekturJetzt.karte(ctx(), "lookup.1")
        assertEquals("the screen off: nothing", 1, karten.size)
        assertEquals(RealtimeProtocol.KarteEvent("k1"), RealtimeProtocol.frame("karte", """{"uid":"k1"}"""))
        assertNull(RealtimeProtocol.frame("karte", """{}"""))
        assertNull(RealtimeProtocol.frame("karte", "kaputt"))
    }

    /** The stream's frame: `korrektur` `{id}` is read, nothing else of it; a broken one is none. */
    @Test
    fun derRahmen() {
        assertEquals(RealtimeProtocol.KorrekturEvent("f1"), RealtimeProtocol.frame("korrektur", """{"id":"f1"}"""))
        assertNull(RealtimeProtocol.frame("korrektur", """{}"""))
        assertNull(RealtimeProtocol.frame("korrektur", "kaputt"))
    }
}
