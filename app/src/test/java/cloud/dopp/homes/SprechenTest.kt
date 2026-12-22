package cloud.dopp.homes

import android.Manifest
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.sprechen.Erwiderung
import cloud.dopp.homes.sprechen.Sprechen
import cloud.dopp.homes.sprechen.SprechenBlatt
import cloud.dopp.homes.sprechen.SprechenClient
import cloud.dopp.homes.sprechen.Zug
import cloud.dopp.homes.sprechen.ZugMerker
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.TimeUnit

/**
 * The start screen's mic (owner 2026-12-07: the „Sprechen“ tile gone, a mic in the head like Google search's): it
 * listens in place, its recording becomes words through Homes, the words go to the assistant, and the reply shows in a
 * sheet — Markdown, its choices as chips — with every state said: idle, listening, recognising, thinking with the
 * seconds, done, failed (an older Homes' 404 too), timed out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SprechenTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var server: MockWebServer
    private lateinit var c: SprechenClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        c = SprechenClient(server.url("/").toString().trimEnd('/'), "tok", OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build())
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun hoerenUndSagenWieHomesAntwortet() {
        server.enqueue(MockResponse().setBody("""{"text":"Mach das Licht im Flur an"}"""))
        assertEquals(Antwort.Ok("Mach das Licht im Flur an"), c.hoeren(byteArrayOf(1, 2, 3)))
        val r = server.takeRequest()
        assertEquals("POST /napi/sprechen/hoeren HTTP/1.1", r.requestLine)
        assertEquals("audio/wav", r.getHeader("Content-Type"))
        assertArrayEquals(byteArrayOf(1, 2, 3), r.body.readByteArray())

        server.enqueue(MockResponse().setBody("""{"antwort":"**Erledigt.** Das Licht ist an.","wahl":["Auch die Küche","Nein danke"]}"""))
        assertEquals(Erwiderung("**Erledigt.** Das Licht ist an.", listOf("Auch die Küche", "Nein danke"), null), ende(c.sagen("Licht an")))
        val s = server.takeRequest()
        assertEquals("POST /napi/sprechen HTTP/1.1", s.requestLine)
        assertEquals("""{"text":"Licht an","verfolgen":true}""", s.body.readUtf8())

        server.enqueue(MockResponse().setBody("""{"antwort":"Das Licht","hinweis":"Homes ist mit der Antwort nicht fertig geworden; hier bricht sie ab."}"""))
        assertEquals("Homes ist mit der Antwort nicht fertig geworden; hier bricht sie ab.", ende(c.sagen("x"))?.hinweis)
    }

    @Test
    fun einNeinIstEinSatz() {
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"fehler":"Nichts verstanden. Sprich etwas näher am Telefon und versuch es noch einmal."}"""))
        assertEquals(Antwort.Nein(422, "Nichts verstanden. Sprich etwas näher am Telefon und versuch es noch einmal."), c.hoeren(byteArrayOf(0)))
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"fehler":"Homes antwortet gerade nicht. Versuch es gleich noch einmal."}"""))
        assertEquals(Antwort.Nein(503, "Homes antwortet gerade nicht. Versuch es gleich noch einmal."), c.sagen("Hallo"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":false,"reason":"not_found"}"""))
        assertEquals("an older Homes without /napi/sprechen", "Diese Funktion kommt mit dem nächsten Homes-Update.", AuftraegeActivity.satz(ctx, c.sagen("Hallo")))
        server.enqueue(MockResponse().setBody("{}").setBodyDelay(3, TimeUnit.SECONDS))
        assertEquals("too slow", Antwort.Zeit, c.sagen("Hallo"))
        server.enqueue(MockResponse().setBody("""{"antwort":""}"""))
        assertTrue("an empty reply is no reply", c.sagen("Hallo") is Antwort.Nein)
    }

    private fun texte(v: View): List<String> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is TextView -> listOf(v.text.toString())
        v is ViewGroup -> (0 until v.childCount).flatMap { texte(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun warte(bis: () -> Boolean) {
        repeat(WARTEN) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return
            Thread.sleep(SCHRITT_MS)
        }
        fail("never came")
    }

    private fun farbe(id: Int) = ContextCompat.getColor(ctx, id)

    /** The head's mic (owner 2026-12-07): idle, listening, nothing heard — each said on the mic and its line at once. */
    @Test
    fun dasMikroSagtJedenSchritt() {
        val ctl = Robolectric.buildActivity(AuftraegeActivity::class.java).create()
        val a = ctl.get()
        val sprechen = Sprechen(a) { null }
        ctl.start().resume() // the permission's answer reaches a started screen only
        val knopf = ImageButton(a)
        val zeile = TextView(a)
        sprechen.binden(knopf, zeile)
        sprechen.anbieten(true)
        assertEquals("idle: the mic, no line", View.GONE, zeile.visibility)
        assertTrue(knopf.isVisible && knopf.isEnabled && !knopf.isActivated)
        assertEquals("Sprechen", knopf.contentDescription)

        ShadowAudioRecord.setSource(stille)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        knopf.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Sprechen.Stand.HOERT, sprechen.stand)
        assertTrue("listening, at once: ${zeile.text}", zeile.isVisible && zeile.text.startsWith("Hört zu … 0:00 · zum Senden aufs Mikrofon tippen"))
        assertEquals(farbe(R.color.gestaltung_accent), zeile.currentTextColor)
        assertTrue("the mic wears it", knopf.isActivated && knopf.isEnabled)
        assertEquals("Aufnahme beenden und senden", knopf.contentDescription)

        knopf.performClick() // silence only: nothing heard
        assertEquals(Sprechen.Stand.BEREIT, sprechen.stand)
        assertEquals("Nichts gehört. Tippe aufs Mikrofon, sprich, und tippe dann noch einmal.", zeile.text.toString())
        assertEquals("failed: red", farbe(R.color.gestaltung_bad), zeile.currentTextColor)
        assertTrue("free again", knopf.isEnabled && !knopf.isActivated)

        sprechen.anbieten(false)
        assertFalse("Homes offers no Sprechen: no mic, no line", knopf.isVisible || zeile.isVisible)
    }

    /** After the recording: „Erkennt …“ at once, the mic not tappable; then the sheet with the reply. */
    @Test
    fun erkenntDannAntwortetDasBlatt() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { c }
        val knopf = ImageButton(a)
        val zeile = TextView(a)
        sprechen.binden(knopf, zeile)
        server.enqueue(MockResponse().setBody("""{"text":"Wie warm ist es draußen?"}"""))
        server.enqueue(MockResponse().setBody("""{"antwort":"**Draußen** sind 4 Grad.","wahl":["Und morgen?"]}"""))
        sprechen.gehoert(byteArrayOf(1, 2, 3))
        assertEquals(Sprechen.Stand.ERKENNT, sprechen.stand)
        assertEquals("Erkennt …", zeile.text.toString())
        assertFalse("no second tap while the words are made", knopf.isEnabled)
        warte { sprechen.stand == Sprechen.Stand.BEREIT }
        assertFalse("done: the line is the sheet's now", zeile.isVisible)
        assertTrue(knopf.isEnabled)
        val sicht = ShadowDialog.getLatestDialog().window!!.decorView
        warte { texte(sicht).contains("Draußen sind 4 Grad.") }
        assertTrue(texte(sicht).toString(), texte(sicht).containsAll(listOf("Wie warm ist es draußen?", "Und morgen?")))
    }

    /** An older Homes without /napi/sprechen/hoeren (PR #342), and one too slow: said on the line, in red, the mic free. */
    @Test
    fun einAelteresHomesUndZuLangsam() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { c }
        val knopf = ImageButton(a)
        val zeile = TextView(a)
        sprechen.binden(knopf, zeile)
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":false,"reason":"not_found"}"""))
        sprechen.gehoert(byteArrayOf(1, 2, 3))
        warte { sprechen.stand == Sprechen.Stand.BEREIT }
        assertEquals("Diese Funktion kommt mit dem nächsten Homes-Update.", zeile.text.toString())
        assertEquals(farbe(R.color.gestaltung_bad), zeile.currentTextColor)
        assertTrue(knopf.isEnabled)

        server.enqueue(MockResponse().setBody("{}").setBodyDelay(3, TimeUnit.SECONDS))
        sprechen.gehoert(byteArrayOf(1, 2, 3))
        warte { sprechen.stand == Sprechen.Stand.BEREIT }
        assertEquals("timed out", a.getString(R.string.auftraege_zeit), zeile.text.toString())
    }

    /** The sheet: thinking with the seconds → reply (Markdown, chips) or why not with „Nochmal senden“. */
    @Test
    fun dasBlatt() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { null }
        val blatt = SprechenBlatt(a, sprechen)
        blatt.fragt("Wie warm ist es draußen?")
        val wurzel = blatt.dialog
        assertTrue(wurzel.isShowing)
        val sicht = wurzel.window!!.decorView
        assertTrue(texte(sicht).toString(), texte(sicht).containsAll(listOf("Wie warm ist es draußen?", "Homes denkt nach …")))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        assertTrue("the seconds count", texte(sicht).any { it.startsWith("Homes denkt nach … ") && it.endsWith(" s") })
        blatt.antwort(Erwiderung("**Draußen** sind 4 Grad.\n- Wind: schwach", listOf("Und morgen?"), null))
        val t = texte(sicht)
        assertTrue(t.toString(), t.contains("Draußen sind 4 Grad.\n• Wind: schwach") && t.contains("Und morgen?"))
        assertFalse("thinking is over", t.any { it.startsWith("Homes denkt nach") })
        blatt.nein("Wie warm ist es draußen?", "Homes hat nicht rechtzeitig geantwortet. Versuch es gleich noch einmal.")
        val n = texte(sicht)
        assertTrue(n.toString(), n.contains("Homes hat nicht rechtzeitig geantwortet. Versuch es gleich noch einmal.") && n.contains("Nochmal senden"))
        assertNull("no client: nothing to the network", SprechenClient.fuer(ctx))
    }

    /**
     * Field report 2026-12-07: „Schalte das Bürolicht aus.“ switched at once and the sheet thought on. Homes' HA answer
     * (erledigt) is „✓ Erledigt: …“ at once, nothing thinks on, and the sheet closes by itself; an
     * older Homes' „OK [Response transformed after streaming] Licht ausgeschaltet“ is the rewrite alone.
     */
    @Test
    fun erledigtSofortUndOhneHermesHinweis() {
        server.enqueue(MockResponse().setBody("""{"antwort":"Licht ausgeschaltet","erledigt":true}"""))
        assertEquals(Erwiderung("Licht ausgeschaltet", emptyList(), null, erledigt = true), ende(c.sagen("Schalte das Bürolicht aus.")))
        server.enqueue(MockResponse().setBody("""{"antwort":"OK\n\n[Response transformed after streaming]\nLicht ausgeschaltet"}"""))
        assertEquals(Erwiderung("Licht ausgeschaltet", emptyList(), null), ende(c.sagen("x")))
        assertEquals("Bürolicht ist aus.", SprechenClient.ohneUmschreibung("OK\n\n[Antwort nach dem Streaming transformiert]\nBürolicht ist aus."))
        assertEquals("a bracket of the reply's own stays", "Siehe\n\n[1]\nmehr", SprechenClient.ohneUmschreibung("Siehe\n\n[1]\nmehr"))

        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val blatt = SprechenBlatt(a, Sprechen(a) { null })
        blatt.fragt("Schalte das Bürolicht aus.")
        val sicht = blatt.dialog.window!!.decorView
        blatt.antwort(Erwiderung("Licht ausgeschaltet", emptyList(), null, erledigt = true))
        val t = texte(sicht)
        assertTrue(t.toString(), t.contains("✓ Erledigt: Licht ausgeschaltet"))
        assertFalse("nothing thinks on", t.any { it.contains("denkt nach") })
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(5))
        assertFalse("it closed by itself", blatt.dialog.isShowing)

        blatt.fragt("Wie warm ist es?")
        blatt.antwort(Erwiderung("21 Grad.", emptyList(), null))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(5))
        assertTrue("a reply that is no switch stays", blatt.dialog.isShowing)
    }

    /**
     * Away from home the assistant answers and switches nothing (homes ADR 0009, owner 2026-12-22): Homes' 409 is its
     * sentence as a reply, and it or a reply with `seite` offers „Im Browser schalten“; an ordinary reply does not.
     */
    @Test
    fun unterwegsGehtSchaltenImBrowser() {
        val satz = "Unterwegs geht Schalten nur mit VPN oder im Browser, mit dem zweiten Faktor."
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"ok":false,"grund":"draussen","error":"$satz","fehler":"$satz","seite":"/raeume/light.flur"}"""))
        val nein = ende(c.sagen("Mach das Flurlicht aus"))
        assertEquals(Erwiderung(satz, emptyList(), null, seite = "/raeume/light.flur"), nein)
        server.enqueue(MockResponse().setBody("""{"zug":"z1","stand":"fertig","sekunden":3,"schritt":0,"antwort":"$satz","grund":"draussen","seite":"/raeume"}"""))
        assertEquals("a followed turn's end", "/raeume", (c.zug("z1") as Antwort.Ok).wert.ende?.seite)
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"fehler":"Etwas anderes."}"""))
        assertEquals("another conflict stays a refusal", Antwort.Nein(409, "Etwas anderes."), c.sagen("x"))

        cloud.dopp.homes.data.ServerStore.setBaseUrl(ctx, "https://homes.example")
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val blatt = SprechenBlatt(a, Sprechen(a) { null })
        blatt.fragt("Mach das Flurlicht aus")
        val sicht = blatt.dialog.window!!.decorView
        blatt.antwort(nein!!)
        assertTrue(texte(sicht).toString(), texte(sicht).containsAll(listOf(satz, "Im Browser schalten")))
        assertFalse("sending it again would not help", texte(sicht).contains("Nochmal senden"))
        val app = shadowOf(ctx as android.app.Application)
        while (app.nextStartedActivity != null) Unit
        knopf(sicht, "Im Browser schalten").performClick()
        assertEquals("https://homes.example/raeume/light.flur", app.nextStartedActivity.dataString)
        blatt.fragt("Was ist morgen?")
        blatt.antwort(Erwiderung("Elternabend.", emptyList(), null))
        assertFalse("an answer offers no switch", texte(sicht).contains("Im Browser schalten"))
        cloud.dopp.homes.data.ServerStore.clear(ctx)
    }

    private fun knopf(v: View, wort: String): View = alle(v).first { it is TextView && it.text.toString() == wort }

    private fun alle(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { alle(v.getChildAt(it)) } else emptyList()

    /** Home Assistant's reply at once: a turn without id, ended. */
    private fun ende(r: Antwort<Zug>): Erwiderung? {
        val z = (r as Antwort.Ok).wert
        assertNull("no turn to follow", z.id)
        return z.ende
    }

    // --- a followed turn (owner 2026-12-07, 23:40: „Aber auch eine gewisse Transparenz zum User hilft.“) ---------------

    /** What Homes answers for turn z1 now, and which requests came. */
    private var zugAntwort = MockResponse().setBody(LAEUFT)

    private fun folgeServer() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/napi/sprechen" -> MockResponse().setResponseCode(202).setBody("""{"zug":"z1","stand":"laeuft"}""")
                "/napi/sprechen/zug/z1" -> zugAntwort
                else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"Diese Frage kennt Homes nicht mehr. Stell sie bitte noch einmal."}""")
            }
        }
    }

    /** The main looper's clock moved on in half seconds, while the network answers for real, until [bis]. */
    private fun warteUhr(bis: () -> Boolean) {
        repeat(UHR_SCHRITTE) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(HALB_MS))
            if (bis()) return
            Thread.sleep(SCHRITT_MS / 2)
        }
        fail("never came")
    }

    @Test
    fun einGefolgterZugWieHomesIhnSagt() {
        folgeServer()
        assertEquals(Antwort.Ok(Zug("z1", "laeuft")), c.sagen("Recherchier mal"))
        assertEquals("""{"text":"Recherchier mal","verfolgen":true}""", server.takeRequest().body.readUtf8())
        val z = (c.zug("z1") as Antwort.Ok).wert
        assertEquals("GET /napi/sprechen/zug/z1 HTTP/1.1", server.takeRequest().requestLine)
        assertEquals(Zug("z1", "laeuft", 41, 3, "Sucht im Netz: „Wetter Kiel“", listOf("Schaut in Home Assistant nach", "Liest eine Seite"), LANG), z)
        zugAntwort = MockResponse().setBody("""{"zug":"z1","stand":"fertig","sekunden":95,"schritt":6,"antwort":"Morgen **Regen**.","wahl":["Und übermorgen?"]}""")
        assertEquals(Erwiderung("Morgen **Regen**.", listOf("Und übermorgen?"), null), (c.zug("z1") as Antwort.Ok).wert.ende)
        zugAntwort = MockResponse().setBody("""{"zug":"z1","stand":"fehler","sekunden":600,"schritt":9,"fehler":"Homes hat zehn Minuten daran gearbeitet und ist nicht fertig geworden."}""")
        assertEquals("Homes hat zehn Minuten daran gearbeitet und ist nicht fertig geworden.", (c.zug("z1") as Antwort.Ok).wert.fehler)
        assertEquals(Antwort.Nein(404, "Diese Frage kennt Homes nicht mehr. Stell sie bitte noch einmal."), c.zug("z2"))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(429).setBody("""{"fehler":"Es laufen schon drei Fragen von dir. Warte, bis eine fertig ist."}""")
        }
        assertEquals(Antwort.Nein(429, "Es laufen schon drei Fragen von dir. Warte, bis eine fertig ist."), c.sagen("Noch eine"))
    }

    /** Running with steps: the seconds, the step now with its count, the last steps behind a tap, the „lang“ sentence. */
    @Test
    fun dasBlattZeigtDieSchritte() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val blatt = SprechenBlatt(a, Sprechen(a) { null })
        blatt.fragt("Wie wird das Wetter morgen in Kiel?")
        val sicht = blatt.dialog.window!!.decorView
        blatt.laeuft(Zug("z1", "laeuft", 15, 0, "Wartet auf das Sprachmodell …"))
        var t = texte(sicht)
        assertTrue(t.toString(), t.containsAll(listOf("Homes denkt nach … 15 s", "Wartet auf das Sprachmodell …")))
        assertFalse("no steps yet, nothing to open", t.any { it.startsWith("Letzte Schritte") })

        blatt.laeuft(Zug("z1", "laeuft", 41, 3, "Sucht im Netz: „Wetter Kiel“", listOf("Schaut in Home Assistant nach", "Liest eine Seite"), LANG))
        t = texte(sicht)
        assertTrue(t.toString(), t.containsAll(listOf("Homes denkt nach … 41 s", "Sucht im Netz: „Wetter Kiel“ · Schritt 3", "Letzte Schritte ▸", LANG)))
        assertFalse("collapsed", t.any { it.contains("· Liest eine Seite") })
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assertTrue("the seconds tick on between looks: ${texte(sicht)}", texte(sicht).contains("Homes denkt nach … 43 s"))

        val knopf = sichtbar(sicht).first { it is TextView && it.text.startsWith("Letzte Schritte") }
        knopf.performClick()
        t = texte(sicht)
        assertTrue("opened at once: $t", t.containsAll(listOf("Letzte Schritte ▾", "· Schaut in Home Assistant nach\n· Liest eine Seite")))
        blatt.laeuft(Zug("z1", "laeuft", 44, 4, "Schreibt die Antwort", listOf("Schaut in Home Assistant nach", "Liest eine Seite", "Sucht im Netz: „Wetter Kiel“"), LANG))
        assertTrue("stays open with the next look", texte(sicht).contains("· Schaut in Home Assistant nach\n· Liest eine Seite\n· Sucht im Netz: „Wetter Kiel“"))

        blatt.antwort(Erwiderung("Morgen **Regen**.", emptyList(), null))
        t = texte(sicht)
        assertTrue(t.toString(), t.contains("Morgen Regen."))
        assertFalse("done: no step, no seconds, no sentence: $t", t.any { it.contains("Schritt") || it.contains("denkt nach") || it == LANG })
    }

    /** Sent, followed once a second, done: the reply shown, the turn forgotten; asked again, nothing opens twice. */
    @Test
    fun gefolgtBisZurAntwort() {
        folgeServer()
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { c }
        sprechen.weiter("Wie wird das Wetter morgen in Kiel?", SprechenBlatt(a, sprechen))
        val sicht = ShadowDialog.getLatestDialog().window!!.decorView
        warteUhr { texte(sicht).contains("Sucht im Netz: „Wetter Kiel“ · Schritt 3") }
        assertEquals("kept for the way back", ZugMerker.Gemerkt("z1", "Wie wird das Wetter morgen in Kiel?"), ZugMerker.gemerkt(ctx))
        zugAntwort = MockResponse().setBody("""{"zug":"z1","stand":"fertig","sekunden":95,"schritt":6,"antwort":"Morgen **Regen**.","wahl":["Und übermorgen?"]}""")
        warteUhr { texte(sicht).contains("Morgen Regen.") }
        assertTrue(texte(sicht).contains("Und übermorgen?"))
        assertNull("shown once, then forgotten", ZugMerker.gemerkt(ctx))
        val gefragt = server.requestCount
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        Thread.sleep(SCHRITT_MS)
        assertEquals("no look after the end", gefragt, server.requestCount)
    }

    /** Failed: Homes' sentence and „Nochmal senden“, the turn forgotten. */
    @Test
    fun gefolgtBisZumFehler() {
        folgeServer()
        zugAntwort = MockResponse().setBody("""{"zug":"z1","stand":"fehler","sekunden":150,"schritt":0,"fehler":"Homes antwortet gerade nicht. Versuch es gleich noch einmal."}""")
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { c }
        sprechen.weiter("Recherchier mal", SprechenBlatt(a, sprechen))
        val sicht = ShadowDialog.getLatestDialog().window!!.decorView
        warteUhr { texte(sicht).contains("Homes antwortet gerade nicht. Versuch es gleich noch einmal.") }
        assertTrue(texte(sicht).contains("Nochmal senden"))
        assertNull(ZugMerker.gemerkt(ctx))
    }

    /**
     * Timed out: Homes not reached for half a minute is said honestly, never an endless spinner; the turn stays kept,
     * and „Nachsehen“ looks again — here at its answer.
     */
    @Test
    fun gefolgtUndNichtErreicht() {
        folgeServer()
        zugAntwort = MockResponse().setResponseCode(503).setBody("""{"ok":false}""")
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { c }
        sprechen.weiter("Recherchier mal", SprechenBlatt(a, sprechen))
        val sicht = ShadowDialog.getLatestDialog().window!!.decorView
        val stockt = a.getString(R.string.sprechen_stockt)
        warteUhr { texte(sicht).contains(stockt) }
        assertTrue(texte(sicht).toString(), texte(sicht).contains("Nachsehen"))
        assertFalse("no spinner on", texte(sicht).any { it.contains("denkt nach") })
        assertEquals("kept", "z1", ZugMerker.gemerkt(ctx)?.id)

        zugAntwort = MockResponse().setBody("""{"zug":"z1","stand":"fertig","sekunden":95,"schritt":2,"antwort":"Morgen Regen."}""")
        sichtbar(sicht).first { it is TextView && it.text == "Nachsehen" }.performClick()
        assertTrue("the tap answers at once", texte(sicht).any { it.startsWith("Homes denkt nach") })
        warteUhr { texte(sicht).contains("Morgen Regen.") }
    }

    /** Back on the start screen: the kept turn's sheet opens with its question and shows its answer once. */
    @Test
    fun zurueckZeigtDieAntwortEinmal() {
        folgeServer()
        zugAntwort = MockResponse().setBody("""{"zug":"z1","stand":"fertig","sekunden":200,"schritt":5,"antwort":"Morgen Regen."}""")
        ZugMerker.merken(ctx, "z1", "Wie wird das Wetter morgen in Kiel?")
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { c }
        sprechen.fortsetzen()
        val dialog = ShadowDialog.getLatestDialog()
        val sicht = dialog.window!!.decorView
        assertTrue("at once: the question, thinking", texte(sicht).containsAll(listOf("Wie wird das Wetter morgen in Kiel?", "Homes denkt nach …")))
        warteUhr { texte(sicht).contains("Morgen Regen.") }
        dialog.dismiss()
        sprechen.fortsetzen()
        assertSame("once: no second sheet", dialog, ShadowDialog.getLatestDialog())

        ZugMerker.merken(ctx, "z9", "Alt", jetzt = System.currentTimeMillis() - 61 * 60 * 1000L)
        assertNull("an hour on, forgotten", ZugMerker.gemerkt(ctx))
    }

    private fun sichtbar(v: View): List<View> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is ViewGroup -> listOf(v) + (0 until v.childCount).flatMap { sichtbar(v.getChildAt(it)) }
        else -> listOf(v)
    }

    private companion object {
        const val LANG = "Das ist eine längere Recherche – du kannst die App verlassen, die Antwort kommt als Nachricht."
        const val LAEUFT = """{"zug":"z1","stand":"laeuft","sekunden":41,"schritt":3,"jetzt":"Sucht im Netz: „Wetter Kiel“",""" +
            """"zuletzt":["Schaut in Home Assistant nach","Liest eine Seite"],"lang":"$LANG"}"""
        const val UHR_SCHRITTE = 400
        const val HALB_MS = 500L
        const val WARTEN = 100
        const val SCHRITT_MS = 50L

        /** A microphone that hears nothing: each read waits a little and gives no byte. */
        val stille = object : ShadowAudioRecord.AudioRecordSource {
            override fun readInByteArray(audioData: ByteArray, offsetInBytes: Int, sizeInBytes: Int, isBlocking: Boolean): Int {
                Thread.sleep(SCHRITT_MS)
                return 0
            }
        }
    }
}
