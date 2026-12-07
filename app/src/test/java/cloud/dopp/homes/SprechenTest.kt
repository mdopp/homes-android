package cloud.dopp.homes

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * The start screen's Sprechen tile (the owner's field test 2026-12-06: „zu komplex“): it listens in place, its
 * recording becomes words through Homes, the words go to the assistant, and the reply shows in a sheet — Markdown,
 * its choices as chips — with every state said: idle (the first time a one-line hint), thinking with the seconds,
 * done, failed, timed out.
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

    /** The tile's line: the hint the first time only; and the sheet: thinking → reply (Markdown, chips) or why not. */
    @Test
    fun dieKachelUndDasBlatt() {
        val a = Robolectric.buildActivity(AuftraegeActivity::class.java).create().get()
        val sprechen = Sprechen(a) { null }
        val zeile = TextView(a)
        sprechen.binden(zeile, "Sag Homes …")
        assertEquals("idle, the first time: how", "Tippen, sprechen, noch einmal tippen.", zeile.text.toString())
        assertEquals(Sprechen.Stand.BEREIT, sprechen.stand)
        Sprechen.gelernt(a)
        sprechen.binden(zeile, "Sag Homes …")
        assertEquals("then Homes' line again", "Sag Homes …", zeile.text.toString())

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
}
