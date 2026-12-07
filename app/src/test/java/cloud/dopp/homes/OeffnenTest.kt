package cloud.dopp.homes

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.Anhang
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Oeffnen
import cloud.dopp.homes.auftraege.Oeffnen.Stand
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A card's file that is no picture (the owner's field report 2026-12-07: „man kann nichts herunterladen“): fetched
 * with the device token, text opened in a viewer (its own type, else `text/plain`), any other file kept in Downloads
 * and opened, the share sheet offered where no app opens it — and the tapped line in each state: idle, running, done,
 * failed (404, Homes' refusal, no network, nothing written) and timed out. Homes is a MockWebServer, the phone a fake.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OeffnenTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var c: AuftraegeClient
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val http = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build()
        c = AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", http, http)
    }

    @After
    fun tearDown() = server.shutdown()

    /** The phone as a fake: which types an app opens, whether Downloads takes it, what was asked. */
    private inner class Fake(val oeffnet: Set<String>, val downloads: Boolean = true, val schreibt: Boolean = true) : Oeffnen.Ziel {
        val angesehen = mutableListOf<String>()
        val gespeichert = mutableListOf<String>()
        override fun ablegen(name: String, bytes: ByteArray): File? = if (schreibt) File(tmp.root, name).apply { writeBytes(bytes) } else null
        override fun ansehen(f: File, mime: String): Boolean = oeffnet.contains(mime).also { angesehen += mime }
        override fun speichern(f: File, mime: String): Boolean = downloads.also { gespeichert += f.name }
    }

    private fun anhang(name: String, typ: String) = Anhang("a7", name, typ, 2048)

    private fun datei(typ: String, body: String) = server.enqueue(MockResponse().setHeader("Content-Type", typ).setBody(body))

    private fun tippe(an: Anhang, z: Fake): Stand {
        val (x, fehler) = Oeffnen.ablegen({ c.anhang("t_1", an.id) }, an, z)
        return x?.let { Oeffnen.zeigen(it, z) } ?: fehler!!
    }

    @Test
    fun yamlOeffnetImBetrachterMitDemGeraeteToken() {
        datei("application/yaml", "dienst: immich\n")
        val z = Fake(setOf("application/yaml"))
        val an = anhang("box.yml", "application/yaml")
        val s = tippe(an, z)
        assertEquals(Stand.Offen(false), s)
        val r = server.takeRequest()
        assertEquals("/napi/auftraege/t_1/anhang/a7", r.path)
        assertEquals("Bearer tok", r.getHeader("Authorization"))
        assertEquals("dienst: immich\n", File(tmp.root, "box.yml").readText())
        assertTrue("text is not put in Downloads", z.gespeichert.isEmpty())
        assertTrue(Oeffnen.zeile(ctx, an, s).endsWith("Geöffnet"))
    }

    @Test
    fun textOhneEigenenBetrachterAlsTextPlain() {
        datei("application/x-yaml", "a: 1")
        val z = Fake(setOf("text/plain"))
        assertEquals(Stand.Offen(false), tippe(anhang("werte.yaml", "application/x-yaml"), z))
        assertEquals(listOf("application/x-yaml", "text/plain"), z.angesehen)
    }

    @Test
    fun keineAppFuerTextBietetTeilen() {
        datei("text/markdown; charset=utf-8", "# Bericht")
        val z = Fake(emptySet())
        val an = anhang("bericht.md", "text/markdown")
        val s = tippe(an, z)
        assertTrue(s is Stand.KeineApp)
        s as Stand.KeineApp
        assertEquals("text/markdown", s.mime)
        assertFalse(s.gespeichert)
        assertEquals(listOf("text/markdown", "text/plain"), z.angesehen)
        assertTrue(Oeffnen.zeile(ctx, an, s).contains("teilen"))
    }

    @Test
    fun eineAndereDateiInDownloadsUndGeoeffnet() {
        datei("application/pdf", "%PDF-1.7")
        val z = Fake(setOf("application/pdf"))
        val an = anhang("rechnung.pdf", "application/pdf")
        val s = tippe(an, z)
        assertEquals(Stand.Offen(true), s)
        assertEquals(listOf("rechnung.pdf"), z.gespeichert)
        assertTrue(Oeffnen.zeile(ctx, an, s).endsWith("In „Downloads“ gespeichert"))
    }

    @Test
    fun eineAndereDateiOhneAppWirdGeteiltAngeboten() {
        datei("application/octet-stream", "xx")
        val s = tippe(anhang("dump.bin", ""), Fake(emptySet(), downloads = false))
        assertEquals("application/octet-stream", (s as Stand.KeineApp).mime)
        assertFalse(s.gespeichert)
    }

    @Test
    fun eineTextEndungOhneTypIstText() {
        datei("application/octet-stream", "{}")
        val z = Fake(setOf("text/plain"))
        assertEquals(Stand.Offen(false), tippe(anhang("stand.json", ""), z))
        assertEquals(listOf("text/plain"), z.angesehen)
        assertTrue(Oeffnen.istText("text/x-log", "x"))
        assertTrue(Oeffnen.istText("", "NOTIZ.TXT"))
        assertFalse(Oeffnen.istText("image/png", "bild.png"))
    }

    @Test
    fun ruhtUndLaeuftSagtDieZeile() {
        val an = anhang("box.yml", "application/yaml")
        assertTrue(Oeffnen.zeile(ctx, an, Stand.Ruht), Oeffnen.zeile(ctx, an, Stand.Ruht).startsWith("box.yml · "))
        assertTrue(Oeffnen.zeile(ctx, an, Stand.Ruht).endsWith("Antippen zum Öffnen"))
        assertTrue(Oeffnen.zeile(ctx, an, Stand.Laeuft).endsWith("Lädt …"))
    }

    @Test
    fun einAnhangDerNichtMehrDaIst() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"fehler":"Diese Datei hat der Auftrag nicht. Öffne den Auftrag neu."}"""))
        val z = Fake(setOf("text/plain"))
        val an = anhang("box.yml", "application/yaml")
        val s = tippe(an, z)
        assertTrue(s is Stand.Fehler)
        assertTrue(Oeffnen.zeile(ctx, an, s).endsWith("Den Anhang gibt es nicht mehr. Öffne den Auftrag neu."))
        assertTrue("nothing opened", z.angesehen.isEmpty())
    }

    @Test
    fun jedesAndereScheiternIstEinSatz() {
        val an = anhang("box.yml", "application/yaml")
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"fehler":"Aufträge gibt es nur für die Admins der Box."}"""))
        assertTrue(Oeffnen.zeile(ctx, an, tippe(an, Fake(emptySet()))).endsWith("Aufträge gibt es nur für die Admins der Box."))
        datei("text/plain", "x")
        assertTrue(Oeffnen.zeile(ctx, an, tippe(an, Fake(emptySet(), schreibt = false))).contains("konnte die Datei nicht speichern"))
        server.enqueue(MockResponse().setBody("x").setHeadersDelay(3, TimeUnit.SECONDS))
        val zeit = tippe(an, Fake(emptySet()))
        assertEquals(Stand.Fehler(Antwort.Zeit), zeit)
        assertTrue(Oeffnen.zeile(ctx, an, zeit).contains("nicht rechtzeitig"))
        server.shutdown()
        val weg = tippe(an, Fake(emptySet()))
        assertEquals(Stand.Fehler(Antwort.Offline), weg)
        assertTrue(Oeffnen.zeile(ctx, an, weg).contains("nicht erreichbar"))
        server = MockWebServer().also { it.start() } // for tearDown
    }

    @Test
    fun einNameOhneOrdnerUndSteuerzeichen() {
        assertEquals("passwd", Oeffnen.dateiname("../../etc/passwd", "a7"))
        assertEquals("bericht.md", Oeffnen.dateiname("C:\\x\\bericht.md", "a7"))
        assertEquals("a7", Oeffnen.dateiname(" \n", "a7"))
        assertEquals("text/plain", Oeffnen.mime("", "a.yml"))
        assertEquals("application/json", Oeffnen.mime("application/json; charset=utf-8", "a"))
    }

    /** The phone's own side: the file lands in `cache/anhang/`, the viewer gets a content:// URI it may read. */
    @Test
    fun dasTelefonOeffnetUeberDenFileProvider() {
        val a = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val t = Oeffnen.Telefon(a)
        val f = t.ablegen("box.yml", "a: 1".toByteArray())!!
        assertEquals(File(a.cacheDir, "anhang"), f.parentFile)
        assertTrue(t.ansehen(f, "text/plain"))
        val i = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals("content", i.data?.scheme)
        assertEquals("text/plain", i.type)
        assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        t.teilen(f, "text/plain")
        val wahl = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, wahl.action)
    }
}
