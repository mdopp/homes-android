package cloud.dopp.homes

import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Anleitungen
import cloud.dopp.homes.auftraege.Ansicht
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.AuftragTeilenActivity
import cloud.dopp.homes.auftraege.Diktat
import cloud.dopp.homes.auftraege.Karte
import cloud.dopp.homes.auftraege.SkillMarke
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.kann.Teilen
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Aufträge (laib ADR 0038 §4): the board's answers read as Homes passes them through, what the app sends (the
 * message or the choice, the file as multipart, the WAV), each failure as a sentence (Homes' own, too slow, no
 * network), the links that open a card, the share target only on an admin's phone, the dictation's WAV header.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuftraegeTest {

    private lateinit var server: MockWebServer
    private lateinit var c: AuftraegeClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        c = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
    }

    @After
    fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private val liste = """{"karten":[
        {"id":"t_1","titel":"Drucker im Flur","stand":"rueckfrage","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-04T10:00:00Z",
         "kontext":{"benutzt":12000,"fenster":32000,"verdichtet_um":null},"modell":"qwen3.8-27b","modell_name":"Qwen 3.8 27B",
         "skills":{"gegeben":["Schreiben für Menschen"],"geoeffnet":["Geräte im Haus finden",""]}},
        {"id":"t_2","titel":"Update Immich","stand":"laeuft","art":"auftrag","arbeiter":null,"aktualisiert":"2026-12-04T09:00:00+01:00","kontext":null,
         "jetzt":{"text":"liest die Logs von immich","seit":"2026-12-04T09:06:00Z","schritte":6,"lauf_seit":"2026-12-04T09:00:00Z"}},
        {"id":"t_3","titel":"Neuer Dienst","stand":"pruefung","aktualisiert":"x","kontext":null,"jetzt":{"text":"  ","schritte":1}},
        {"titel":"ohne id"}]}"""

    @Test
    fun dieListeWieDasBrettSieSagt() {
        json(200, liste)
        val r = c.liste() as Antwort.Ok
        assertEquals(listOf("t_1", "t_2", "t_3"), r.wert.map { it.id })
        val k = r.wert[0]
        assertEquals("qwen", k.arbeiter)
        assertEquals(12000L, k.kontext?.benutzt)
        assertNull(k.kontext?.verdichtetUm)
        assertNull(r.wert[1].arbeiter)
        assertEquals(Anleitungen(listOf("Schreiben für Menschen"), listOf("Geräte im Haus finden")), k.anleitungen)
        assertNull("an older Homes, or nothing recorded", r.wert[1].anleitungen)
        assertEquals("qwen3.8-27b", k.modell)
        assertEquals("Qwen 3.8 27B", k.modellName)
        assertNull("a card before its first run names no model", r.wert[1].modell)
        assertEquals("no art: a card of the board's", "auftrag", r.wert[2].art)
        assertEquals(cloud.dopp.homes.auftraege.Jetzt("liest die Logs von immich", "2026-12-04T09:06:00Z", 6, "2026-12-04T09:00:00Z"), r.wert[1].jetzt)
        assertNull("no line: a card that does not run", k.jetzt)
        assertNull("a line without its text is none", r.wert[2].jetzt)
        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/napi/auftraege", req.path)
        assertEquals("Bearer tok", req.getHeader("Authorization"))
    }

    @Test
    fun eineKarteMitIhremVerlauf() {
        json(
            200,
            """{"id":"t_1","titel":"Drucker","stand":"rueckfrage","art":"auftrag","arbeiter":"claude","aktualisiert":"2026-12-04T10:00:00Z",
            "kontext":{"benutzt":5,"fenster":10,"verdichtet_um":"2026-12-04T09:00:00Z"},"verlauf":[
            {"von":"du","name":"Michael","zeit":"2026-12-04T09:00:00Z","text":"Der Drucker druckt nicht.","anhaenge":[{"id":"a1","name":"foto.jpg","typ":"image/jpeg","groesse":2048}],"wahl":null},
            {"von":"arbeiter","name":"Claude","zeit":"2026-12-04T09:05:00Z","text":"Welcher?","anhaenge":[],"wahl":["Flur","Büro"]}]}""",
        )
        val v = (c.zeige("t_1") as Antwort.Ok).wert
        assertEquals("/napi/auftraege/t_1", server.takeRequest().path)
        assertEquals(2, v.eintraege.size)
        assertEquals("a1", v.eintraege[0].anhaenge.single().id)
        assertNull(v.eintraege[0].wahl)
        assertEquals(listOf("Flur", "Büro"), v.eintraege[1].wahl)
        assertEquals("2026-12-04T09:00:00Z", v.karte.kontext?.verdichtetUm)
    }

    @Test
    fun nachrichtOderWahlNieBeides() {
        json(200, """{"ok":true}""")
        json(200, """{"ok":true}""")
        assertTrue(c.nachricht("t_1", "Hallo", null) is Antwort.Ok)
        assertTrue(c.nachricht("t_1", null, "Flur") is Antwort.Ok)
        val a = server.takeRequest()
        assertEquals("/napi/auftraege/t_1/nachricht", a.path)
        assertEquals(JSONObject().put("text", "Hallo").toString(), JSONObject(a.body.readUtf8()).toString())
        val b = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("Flur", b.getString("wahl"))
        assertFalse(b.has("text"))
    }

    @Test
    fun neuGibtDieIdUndModellDieWirkung() {
        json(200, """{"id":"t_9"}""")
        json(200, """{"id":"t_9","modell":"claude","modell_name":"Claude","arbeiter":"claude","message":"Claude: die Aufgabe verlässt das Haus."}""")
        assertEquals("t_9", (c.neu("Titel", "Text") as Antwort.Ok).wert)
        assertEquals("Claude: die Aufgabe verlässt das Haus.", (c.modell("t_9", "claude") as Antwort.Ok).wert)
        assertEquals("""{"titel":"Titel","text":"Text"}""", server.takeRequest().body.readUtf8())
        val r = server.takeRequest()
        assertEquals("/napi/auftraege/t_9/modell", r.path)
        assertEquals("""{"modell":"claude"}""", r.body.readUtf8())
    }

    @Test
    fun dieModelleSindDieDerBox() {
        json(
            200,
            """{"modelle":[{"id":"qwen3.6-35b-a3b","name":"Qwen 3.6","label":"Qwen 3.6 35B-A3B","zeile":"131k Kontext · das Hausmodell, teilt die Grafikkarte mit der Sprache","fenster":131072,"box":true},
            {"id":"qwen3.8-27b","name":"Qwen 3.8 27B","label":"Qwen 3.8 27B","zeile":"82k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer","fenster":81920,"box":true},
            {"name":"ohne id"},
            {"id":"claude","name":"Claude","label":"Claude Code","zeile":"Claude Code — die Aufgabe verlässt das Haus","fenster":null,"box":false}],"hinweis":null}""",
        )
        json(200, """{"modelle":[{"id":"claude","name":"Claude","label":"Claude Code","zeile":"x","fenster":null,"box":false}],"hinweis":"Die Modelle der Box sind gerade nicht zu sehen."}""")
        val m = (c.modelle() as Antwort.Ok).wert
        assertEquals("/napi/auftraege/modelle", server.takeRequest().path)
        assertEquals(listOf("qwen3.6-35b-a3b", "qwen3.8-27b", "claude"), m.wahl.map { it.id })
        assertEquals(81920L, m.wahl[1].fenster)
        assertNull(m.wahl[2].fenster)
        assertFalse(m.wahl[2].box)
        assertNull(m.hinweis)
        assertEquals("Die Modelle der Box sind gerade nicht zu sehen.", (c.modelle() as Antwort.Ok).wert.hinweis)
    }

    /** The Besprechung (owner 2026-12-05): its state, its brief, the household model writing, its lines on the left. */
    @Test
    fun dieBesprechungMitBriefUndHausmodell() {
        json(
            200,
            """{"id":"t_5","titel":"Urlaubsfotos-Seite","stand":"besprechung","art":"auftrag","arbeiter":"qwen","aktualisiert":"2026-12-05T10:00:00Z",
            "kontext":null,"modell":null,"modell_name":null,"antwortet":true,
            "brief":{"was":"Eine Seite mit den Urlaubsfotos 2026","fertig_wenn":"","grenzen":"Nur das Album Urlaub"},"verlauf":[
            {"von":"du","name":"Du","zeit":"2026-12-05T09:59:00Z","text":"Bau eine Seite mit unseren Urlaubsfotos","anhaenge":[],"wahl":null},
            {"von":"hausmodell","name":"Homes","zeit":"2026-12-05T10:00:00Z","text":"Welches Album?","anhaenge":[],"wahl":null}]}""",
        )
        json(200, """{"karten":[{"id":"t_6","titel":"x","stand":"bereit","art":"auftrag","brief":{"was":"  ","fertig_wenn":"a"}}]}""")
        val v = (c.zeige("t_5") as Antwort.Ok).wert
        assertEquals("besprechung", v.karte.stand)
        assertTrue(v.karte.antwortet)
        assertEquals(cloud.dopp.homes.auftraege.Brief("Eine Seite mit den Urlaubsfotos 2026", "", "Nur das Album Urlaub"), v.karte.brief)
        assertEquals("Homes", Ansicht.hausmodell(v))
        val ohne = (c.liste() as Antwort.Ok).wert.single()
        assertNull("a brief without its was is none", ohne.brief)
        assertFalse("no antwortet: not writing", ohne.antwortet)
    }

    @Test
    fun losAnhaltenUndBriefGehenAnIhreKarte() {
        repeat(4) { json(200, """{"id":"t_5"}""") }
        assertTrue(c.los("t_5") is Antwort.Ok)
        assertTrue(c.anhalten("t_5") is Antwort.Ok)
        assertTrue(c.brief("t_5", cloud.dopp.homes.auftraege.Brief("Seite", "läuft auf dem Telefon", "")) is Antwort.Ok)
        assertTrue(c.neu("Spiel", "Bau ein Spiel", sofort = true) is Antwort.Ok)
        val los = server.takeRequest()
        assertEquals("POST", los.method)
        assertEquals("/napi/auftraege/t_5/los", los.path)
        assertEquals("{}", los.body.readUtf8())
        assertEquals("/napi/auftraege/t_5/anhalten", server.takeRequest().path)
        val b = server.takeRequest()
        assertEquals("/napi/auftraege/t_5/brief", b.path)
        val brief = JSONObject(b.body.readUtf8())
        assertEquals("Seite", brief.getString("was"))
        assertEquals("läuft auf dem Telefon", brief.getString("fertig_wenn"))
        assertEquals("", brief.getString("grenzen"))
        assertEquals("""{"titel":"Spiel","text":"Bau ein Spiel","sofort":true}""", server.takeRequest().body.readUtf8())
        json(409, """{"fehler":"Dieser Auftrag ist nicht in der Besprechung."}""")
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("Dieser Auftrag ist nicht in der Besprechung.", AuftraegeActivity.satz(ctx, c.los("t_5")))
    }

    @Test
    fun einAnhangAlsMultipartUndSeineBytesZurueck() {
        json(200, """{"id":"a2"}""")
        server.enqueue(MockResponse().setHeader("Content-Type", "image/svg+xml").setBody(Buffer().writeUtf8("<svg/>")))
        assertTrue(c.anhaengen("t_1", "skizze.png", "image/png", byteArrayOf(1, 2, 3)) is Antwort.Ok)
        val d = (c.anhang("t_1", "a2") as Antwort.Ok).wert
        val up = server.takeRequest()
        assertEquals("/napi/auftraege/t_1/anhang", up.path)
        val body = up.body.readUtf8()
        assertTrue(body, body.contains("""name="datei"; filename="skizze.png"""") && body.contains("Content-Type: image/png"))
        assertEquals("/napi/auftraege/t_1/anhang/a2", server.takeRequest().path)
        assertEquals("<svg/>", String(d.bytes))
        assertTrue(d.typ.startsWith("image/svg+xml"))
    }

    @Test
    fun dasDiktatGehtAlsWav() {
        json(200, """{"text":"Bitte den Drucker prüfen"}""")
        val wav = Diktat.wav(ByteArray(3200), Diktat.RATE)
        assertEquals("Bitte den Drucker prüfen", (c.diktat(wav) as Antwort.Ok).wert)
        val r = server.takeRequest()
        assertEquals("/napi/auftraege/diktat", r.path)
        assertEquals("audio/wav", r.getHeader("Content-Type"))
        assertArrayEquals(wav, r.body.readByteArray())
    }

    @Test
    fun einAeltererHomesSagtDasUpdateNichtDieZahl() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        json(404, NICHT_DA)
        json(404, "<html>404 page not found</html>")
        json(404, """{"fehler":"Diesen Auftrag gibt es nicht mehr."}""")
        json(503, NICHT_DA)
        assertEquals("Homes' own 404 of a path it lacks", "Diese Funktion kommt mit dem nächsten Homes-Update.", AuftraegeActivity.satz(ctx, c.liste()))
        assertEquals("a 404 without a JSON body too", "Diese Funktion kommt mit dem nächsten Homes-Update.", AuftraegeActivity.satz(ctx, c.liste()))
        assertEquals("a handler's 404 says its sentence", "Diesen Auftrag gibt es nicht mehr.", AuftraegeActivity.satz(ctx, c.zeige("t_1")))
        assertEquals("another code without a sentence stays the code", "Homes hat abgelehnt (503). Versuch es später noch einmal.", AuftraegeActivity.satz(ctx, c.liste()))
    }

    @Test
    fun jedesScheiternIstEinSatz() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        json(403, """{"fehler":"Aufträge gibt es nur für die Admins der Box."}""")
        json(503, "kaputt")
        val nein = c.liste()
        assertEquals("Aufträge gibt es nur für die Admins der Box.", AuftraegeActivity.satz(ctx, nein))
        val roh = c.liste()
        assertEquals("Homes hat abgelehnt (503). Versuch es später noch einmal.", AuftraegeActivity.satz(ctx, roh))
        server.enqueue(MockResponse().setBody("{}").setHeadersDelay(3, TimeUnit.SECONDS))
        val zeit = c.liste()
        assertEquals(Antwort.Zeit, zeit)
        assertTrue(AuftraegeActivity.satz(ctx, zeit).contains("nicht rechtzeitig"))
        server.shutdown()
        assertEquals(Antwort.Offline, c.liste())
        assertTrue(AuftraegeActivity.satz(ctx, Antwort.Offline).contains("nicht erreichbar"))
        server = MockWebServer().also { it.start() } // for tearDown
    }

    @Test
    fun dieLinksOeffnenEineKarte() {
        assertEquals("t_1", AuftraegeActivity.idAus(Uri.parse("cloud.dopp.homes://auftrag/t_1")))
        assertEquals("t_1", AuftraegeActivity.idAus(Uri.parse("https://www.example.org/auftraege/t_1")))
        assertNull(AuftraegeActivity.idAus(Uri.parse("cloud.dopp.homes://pair/t_1")))
        assertNull(AuftraegeActivity.idAus(Uri.parse("https://www.example.org/auftraege/")))
        assertNull(AuftraegeActivity.idAus(Uri.parse("https://www.example.org/auftraege/t_1/x")))
        assertNull(AuftraegeActivity.idAus(Uri.parse("cloud.dopp.homes://auftrag/%3Cscript%3E")))
        assertNull(AuftraegeActivity.idAus(null))
    }

    @Test
    fun geteiltWirdNurAnOffeneAuftraege() {
        fun k(id: String, stand: String, art: String = "auftrag", titel: String = id) = Karte(id, titel, stand, art, null, "", null)
        val z = AuftragTeilenActivity.ziele(listOf(k("a", "laeuft"), k("b", "rueckfrage"), k("c", "fertig"), k("d", "archiviert"), k("e", "bereit", "andere")))
        assertEquals(listOf("b", "a"), z.map { it.id })
        // the box's own cards are not his (field report 2026-12-08), nor a skill's trial
        val box = listOf(
            k("w", "blockiert", titel = "Wissen"),
            k("p", "blockiert", titel = "Laib-Prüfung: Release v2.60.0"),
            k("m", "blockiert", titel = "Modelltest: offen/muell (3) · qwen4-q3"),
            k("s", "bereit").copy(skill = SkillMarke("x", "X", probe = true)),
            k("e", "blockiert", titel = "Wissen über Wallboxen sammeln"),
        )
        assertEquals(listOf("e"), AuftragTeilenActivity.ziele(box).map { it.id })
    }

    /** „An die Werkstatt“: off in the manifest, on only when Homes names the Aufträge in this phone's mehr. */
    @Test
    fun dasTeilenNurAufDemTelefonEinesAdmins() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val cn = ComponentName(ctx, AuftragTeilenActivity::class.java)
        assertFalse(Teilen.an(ctx, "auftraege"))
        Teilen.schalten(ctx, null)
        assertFalse("unknown: not offered", Teilen.an(ctx, "auftraege"))
        Teilen.schalten(ctx, Kann(emptyList(), mapOf(Liste.MEHR to setOf("ausloeser"))))
        assertFalse("another person's phone", Teilen.an(ctx, "auftraege"))
        Teilen.schalten(ctx, Kann(emptyList(), emptyMap()))
        assertFalse("mehr not sent: no", Teilen.an(ctx, "auftraege"))
        Teilen.schalten(ctx, Kann(emptyList(), mapOf(Liste.MEHR to setOf("auftraege"))))
        assertTrue("an admin's phone", Teilen.an(ctx, "auftraege"))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, ctx.packageManager.getComponentEnabledSetting(cn))
    }

    @Test
    fun dieWorteUndDieZeit() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("Fragt dich", Ansicht.stand(ctx, "rueckfrage"))
        assertEquals("Besprechung", Ansicht.stand(ctx, "besprechung"))
        assertEquals("neu-erfunden", Ansicht.stand(ctx, "neu-erfunden"))
        assertEquals("12k", Ansicht.tausend(12_345))
        assertEquals("999", Ansicht.tausend(999))
        assertEquals(1_764_842_400_000L, Ansicht.ms("2025-12-04T10:00:00Z"))
        assertEquals(1_764_842_400_000L, Ansicht.ms("2025-12-04T11:00:00+01:00"))
        assertEquals(1_764_842_400_000L, Ansicht.ms("2025-12-04T10:00:00.123Z"))
        assertNull(Ansicht.ms("gestern"))
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("10:00", Ansicht.zeit(1_764_842_400_000L, 1_764_842_400_000L + 3_600_000L, utc))
        assertEquals("4.12. 10:00", Ansicht.zeit(1_764_842_400_000L, 1_764_842_400_000L + 86_400_000L, utc))
        assertTrue(Ansicht.bewegt("laeuft"))
        assertFalse(Ansicht.bewegt("rueckfrage"))
    }

    @Test
    fun dieAufnahmeIstEinWav() {
        val pcm = ByteArray(32) { it.toByte() }
        val w = Diktat.wav(pcm, 16000)
        assertEquals(44 + 32, w.size)
        assertEquals("RIFF", String(w, 0, 4))
        assertEquals("WAVE", String(w, 8, 4))
        assertEquals("data", String(w, 36, 4))
        assertEquals(16000, (w[24].toInt() and 0xff) or ((w[25].toInt() and 0xff) shl 8))
        assertArrayEquals(pcm, w.copyOfRange(44, w.size))
    }

    private companion object {
        /** What a Homes answers for a /napi path it does not serve (homes `noSuchPath`). */
        const val NICHT_DA = """{"ok":false,"reason":"not_found"}"""
    }
}
