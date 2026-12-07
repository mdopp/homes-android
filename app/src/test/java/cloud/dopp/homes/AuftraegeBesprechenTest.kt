package cloud.dopp.homes

import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * „Mit der Box besprechen“ from Laib's Inbox (laib#1429): the link names an Inbox entry, not a card; the app asks Homes
 * for the entry's card and opens it — saying so in place while it asks, and in Homes' words (or ours for too slow)
 * when it could not. Idle, running, done, failed, timed out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuftraegeBesprechenTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var server: MockWebServer

    /** What Homes answers POST /napi/auftraege/besprechen; the rest of /napi says 404. */
    @Volatile private var antwort: MockResponse = MockResponse().setBody("""{"id":"t_9"}""")
    private val bodies = mutableListOf<String>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/napi/auftraege/besprechen" -> {
                    synchronized(bodies) { bodies += request.body.readUtf8() }
                    antwort
                }
                else -> MockResponse().setResponseCode(404).setBody("""{"fehler":"nicht hier"}""")
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun client() = OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build().let {
        AuftraegeClient(server.url("/").toString().trimEnd('/'), "tok", it, it)
    }

    private fun bildschirm(): ActivityController<AuftraegeActivity> {
        val c = Robolectric.buildActivity(AuftraegeActivity::class.java, Intent(ctx, AuftraegeActivity::class.java)).setup()
        c.get().client = client()
        return c
    }

    private fun tippe(c: ActivityController<AuftraegeActivity>, link: String) =
        c.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link)))

    private fun warte(bis: () -> Boolean) {
        repeat(150) {
            shadowOf(Looper.getMainLooper()).idle()
            if (bis()) return
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun status(a: AuftraegeActivity): String? =
        a.findViewById<TextView>(R.id.auftraege_liste_status).takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    @Test
    fun derLinkNenntEinenEintragKeineKarte() {
        assertEquals(12, AuftraegeActivity.inboxAus(Uri.parse("https://www.example.org/auftraege/besprechen/12")))
        assertEquals(12, AuftraegeActivity.inboxAus(Uri.parse("cloud.dopp.homes://auftrag/besprechen/12")))
        for (kein in listOf("https://www.example.org/auftraege/besprechen/0", "https://www.example.org/auftraege/besprechen/x",
            "https://www.example.org/auftraege/besprechen/12/x", "https://www.example.org/auftraege/t_1", "cloud.dopp.homes://auftrag/t_1",
            "cloud.dopp.homes://pair/besprechen/12", "https://www.example.org/auftraege/besprechen/1234567890")) {
            assertNull(kein, AuftraegeActivity.inboxAus(Uri.parse(kein)))
        }
        assertNull("not a card called besprechen", AuftraegeActivity.idAus(Uri.parse("cloud.dopp.homes://auftrag/besprechen/12")))
        assertNull(AuftraegeActivity.idAus(Uri.parse("https://www.example.org/auftraege/besprechen/12")))
        assertNull(AuftraegeActivity.inboxAus(null))
    }

    @Test
    fun derClientSchicktDieNummerUndBekommtDieKarte() {
        assertEquals(Antwort.Ok("t_9"), client().besprechen(12))
        assertEquals(12, JSONObject(bodies.single()).getInt("inbox"))
        antwort = MockResponse().setResponseCode(404).setBody("""{"fehler":"Diese Entscheidung gibt es in Laibs Inbox nicht (mehr). Sieh in der Inbox nach."}""")
        assertEquals("Diese Entscheidung gibt es in Laibs Inbox nicht (mehr). Sieh in der Inbox nach.", AuftraegeActivity.satz(ctx, client().besprechen(13)))
    }

    @Test
    fun laeuftDannOffen() {
        antwort = MockResponse().setBody("""{"id":"t_9"}""").setHeadersDelay(400, TimeUnit.MILLISECONDS)
        val c = bildschirm()
        val a = c.get()
        assertNull("idle: nothing said", status(a)?.takeIf { it.contains("Vorschlag") })
        tippe(c, "https://www.example.org/auftraege/besprechen/12")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("running: said at once, in place", "Öffnet das Gespräch über Vorschlag #12 …", status(a))
        warte { a.offen == "t_9" }
        assertEquals("done: the card is open", "t_9", a.offen)
        assertTrue("done: the running line is gone", status(a)?.contains("Vorschlag #12") != true)
    }

    @Test
    fun gescheitertInHomesWorten() {
        antwort = MockResponse().setResponseCode(502).setBody("""{"fehler":"Laib antwortet gerade nicht, darum kann Homes die Entscheidung nicht lesen. Versuch es gleich noch einmal."}""")
        val c = bildschirm()
        tippe(c, "cloud.dopp.homes://auftrag/besprechen/12")
        val a = c.get()
        warte { status(a)?.startsWith("Laib antwortet") == true }
        assertEquals("Laib antwortet gerade nicht, darum kann Homes die Entscheidung nicht lesen. Versuch es gleich noch einmal.", status(a))
        assertNull("failed: no card opened", a.offen)
    }

    @Test
    fun einAeltererHomesKannNochNichtBesprechen() {
        antwort = MockResponse().setResponseCode(404).setBody("""{"ok":false,"reason":"not_found"}""")
        val c = bildschirm()
        tippe(c, "https://www.example.org/auftraege/besprechen/12")
        val a = c.get()
        warte { status(a)?.startsWith("Homes auf der Box") == true }
        assertEquals("Homes auf der Box kann Vorschläge noch nicht besprechen – das kommt mit dem nächsten Homes-Update.", status(a))
        assertNull(a.offen)
    }

    @Test
    fun zuLangsamIstEinSatz() {
        antwort = MockResponse().setBody("""{"id":"t_9"}""").setHeadersDelay(3, TimeUnit.SECONDS)
        val c = bildschirm()
        tippe(c, "https://www.example.org/auftraege/besprechen/12")
        val a = c.get()
        warte { status(a)?.contains("nicht rechtzeitig") == true }
        assertTrue(status(a).orEmpty(), status(a).orEmpty().contains("nicht rechtzeitig"))
        assertNull(a.offen)
    }
}
