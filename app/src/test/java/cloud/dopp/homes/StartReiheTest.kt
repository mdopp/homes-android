package cloud.dopp.homes

import android.content.Context
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.KannClient
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.kann.KannLeser
import cloud.dopp.homes.kann.StartReihe
import cloud.dopp.homes.ui.HomeActivity
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Start's order from Homes (`GET /napi/start`, owner 2026-12-06: the order defined once in Homes, the app the
 * reference): kept and drawn by; an id the app does not know is left out, a section the list lacks keeps its place
 * after; a 404 from an older Homes or no answer leaves the app's own order, which is Homes' today.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartReiheTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private val server = MockWebServer()

    private fun client() = KannClient(server.url("/").toString().trimEnd('/'), "homes_device_T", OkHttpClient())

    @Before
    fun gekoppelt() {
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    @After
    fun zu() {
        server.shutdown()
        StartReihe.clear(ctx())
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
    }

    private fun antwort(vararg ids: String) =
        MockResponse().setBody("""{"abschnitte":[${ids.joinToString(",") { "\"$it\"" }}]}""")

    @Test
    fun withoutAnAnswerTheAppsOwnOrder() {
        assertEquals(listOf("jetzt", "geraete", "aufgaben", "bereiche", "spuren"), StartReihe.reihe(ctx()))
    }

    @Test
    fun homesOrderIsKeptUnknownIdsLeftOutMissingOnesAfter() {
        server.enqueue(antwort("bereiche", "zauberstab", "jetzt", "jetzt"))
        assertTrue("a new order changes the screen", KannLeser.abschnitte(ctx(), client()))
        assertEquals("/napi/start", server.takeRequest().path)
        assertEquals(listOf("bereiche", "jetzt", "geraete", "aufgaben", "spuren"), StartReihe.reihe(ctx()))
    }

    @Test
    fun theSameOrderAgainOrNoAnswerChangesNothing() {
        server.enqueue(antwort("jetzt", "geraete", "aufgaben", "bereiche", "spuren"))
        server.enqueue(MockResponse().setResponseCode(502))
        assertFalse("today's order is the app's own", KannLeser.abschnitte(ctx(), client()))
        assertFalse("no answer keeps the kept order", KannLeser.abschnitte(ctx(), client()))
    }

    @Test
    fun anOlderHomesAnswers404AndTheAppKeepsItsOwn() {
        server.enqueue(antwort("spuren", "jetzt"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":false,"reason":"not_found"}"""))
        KannLeser.abschnitte(ctx(), client())
        assertTrue("forgetting changes the screen", KannLeser.abschnitte(ctx(), client()))
        assertEquals(StartReihe.EIGENE, StartReihe.reihe(ctx()))
    }

    private fun reihe(a: HomeActivity): List<Int> {
        val g = a.findViewById<ViewGroup>(R.id.connected_section)
        assertEquals("paired: the start screen shows its sections", android.view.View.VISIBLE, g.visibility)
        val ids = listOf(R.id.jetzt_section, R.id.geraete_section, R.id.aufgaben_section, R.id.ueberblick_section, R.id.spuren_section)
        return (0 until g.childCount).map { g.getChildAt(it).id }.filter { it in ids }
    }

    @Test
    fun theStartScreenDrawsByIt() {
        val eigene = reihe(Robolectric.buildActivity(HomeActivity::class.java).setup().get())
        assertEquals(
            "the app's own order, as it was",
            listOf(R.id.jetzt_section, R.id.geraete_section, R.id.aufgaben_section, R.id.ueberblick_section, R.id.spuren_section),
            eigene,
        )
        StartReihe.neu(ctx(), listOf("aufgaben", "geraete"))
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        assertEquals(
            listOf(R.id.aufgaben_section, R.id.geraete_section, R.id.jetzt_section, R.id.ueberblick_section, R.id.spuren_section),
            reihe(a),
        )
        val g = a.findViewById<ViewGroup>(R.id.connected_section)
        assertTrue(
            "this phone's rows stay after the last section",
            g.indexOfChild(a.findViewById(R.id.telefon_zeile)) > g.indexOfChild(a.findViewById(R.id.spuren_section)),
        )
        assertEquals("the rows above stay first", 0, g.indexOfChild(a.findViewById(R.id.hochladen_zeile)))
    }
}
