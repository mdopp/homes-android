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
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertEquals(Antwort.Ok(Erwiderung("**Erledigt.** Das Licht ist an.", listOf("Auch die Küche", "Nein danke"), null)), c.sagen("Licht an"))
        val s = server.takeRequest()
        assertEquals("POST /napi/sprechen HTTP/1.1", s.requestLine)
        assertEquals("""{"text":"Licht an"}""", s.body.readUtf8())

        server.enqueue(MockResponse().setBody("""{"antwort":"Das Licht","hinweis":"Homes ist mit der Antwort nicht fertig geworden; hier bricht sie ab."}"""))
        assertEquals("Homes ist mit der Antwort nicht fertig geworden; hier bricht sie ab.", (c.sagen("x") as Antwort.Ok).wert.hinweis)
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
        assertEquals(Antwort.Ok(Erwiderung("Licht ausgeschaltet", emptyList(), null, erledigt = true)), c.sagen("Schalte das Bürolicht aus."))
        server.enqueue(MockResponse().setBody("""{"antwort":"OK\n\n[Response transformed after streaming]\nLicht ausgeschaltet"}"""))
        assertEquals(Erwiderung("Licht ausgeschaltet", emptyList(), null), (c.sagen("x") as Antwort.Ok).wert)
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

    private companion object {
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
