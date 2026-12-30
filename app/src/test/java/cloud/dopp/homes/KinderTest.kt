package cloud.dopp.homes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.anzeige.KinderActivity
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.TimeUnit

/** A display as a child's player: first the speaker, the room's own on top; then ticks, and none of two quick ones is lost. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class KinderTest {
    @Volatile private var kinder: JSONObject? = null

    @Volatile private var gesucht = ""

    private fun seite(auswahl: Boolean): String = JSONObject(SEITE).apply {
        kinder?.let { getJSONArray("anzeigen").getJSONObject(0).put("kinder", it) }
        if (auswahl) put("auswahl", JSONObject(AUSWAHL).apply { if (gesucht == "Stern") getJSONArray("dinge").put(JSONObject("""{"art":"podcast","id":"https://example.org/s.xml","titel":"Sternenfunk","unter":"Radio Nord · 5 Folgen","gruppe":"suche"}""")) })
    }.toString()

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return MockResponse().setBody(seite(false))
                val o = JSONObject(request.body.readUtf8())
                if (o.getString("tun") == "kinder") kinder = o.optJSONObject("kinder")
                gesucht = o.optString("name")
                return MockResponse().setBody(seite(o.getString("tun") == "auswahl")).setBodyDelay(150, TimeUnit.MILLISECONDS)
            }
        }
    }

    @After fun zu() = server.shutdown()

    @Test
    fun aParentChoosesWhatIsHeard() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx)
        val a = Robolectric.buildActivity(KinderActivity::class.java, KinderActivity.fuer(ctx, "k")).setup().get()
        val wurzel = a.window.decorView

        warte { "Noch keiner gewählt" in worte(wurzel) }
        assertTrue("nothing to tick without a speaker", "Podcasts" !in worte(wurzel))
        tippe(wurzel, "Lautsprecher")
        val blatt = ShadowDialog.getLatestDialog().window!!.decorView
        assertEquals(listOf("Bär", "Küche"), worte(blatt).filter { it != "Lautsprecher" })
        tippe(blatt, "Bär")
        warte { kinder?.optString("box") == "media_player.baer" && haken(wurzel, "Waldfunk") != null }
        assertEquals("quiet until a parent says otherwise", 40, kinder!!.getInt("laut"))

        haken(wurzel, "Waldfunk")!!.performClick()
        haken(wurzel, "Der kleine Drache")!!.performClick()
        warte { kinder!!.getJSONArray("dinge").length() == 2 }
        warte { listOf("Waldfunk", "Der kleine Drache").all { haken(wurzel, it)?.isChecked == true } }
        bild(wurzel)
        haken(wurzel, "Waldfunk")!!.performClick()
        warte { kinder!!.getJSONArray("dinge").run { length() == 1 && getJSONObject(0).getString("id") == "b1" } }

        // a whole series is one tick; its volumes show only when asked for
        assertTrue("a volume by itself", haken(wurzel, "Waldbande 1") == null)
        warte { haken(wurzel, "Waldbande")?.performClick() != null }
        warte { gewaehlt() == setOf("b1", "r1") }
        tippe(wurzel, "Nur einzelne Folgen")
        tippe(ShadowDialog.getLatestDialog().window!!.decorView, "Waldbande")
        warte { haken(wurzel, "Waldbande 1") != null }

        // a free one, and one that is searched for
        haken(wurzel, "Die Maus zum Hören")!!.performClick()
        warte { gewaehlt() == setOf("b1", "r1", "https://example.org/maus.xml") }
        tippe(wurzel, "Podcast suchen")
        ShadowDialog.getLatestDialog().window!!.decorView.let { d ->
            alle(d).filterIsInstance<android.widget.EditText>().first().setText("Stern")
            tippe(d, "Suchen")
        }
        warte { gesucht == "Stern" }
        haken(wurzel, "Waldfunk")!!.performClick() // while it searches
        warte { haken(wurzel, "Sternenfunk") != null }
        assertTrue("Gefunden zu „Stern“" in worte(wurzel))
        warte { !wurzel.findViewById<View>(R.id.leiste).isShown } // with the answer it says no longer that it searches
        bild(wurzel, "kinder-gesucht")
        haken(wurzel, "Sternenfunk")!!.performClick()
        warte { "https://example.org/s.xml" in gewaehlt() }
        assertTrue("the tick of meanwhile is lost: ${gewaehlt()}", gewaehlt().size == 5)
    }

    private fun gewaehlt() = kinder!!.getJSONArray("dinge").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") }.toSet() }

    private fun bild(v: View, name: String = "kinder-nacht") {
        repeat(30) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/widget-preview").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun warte(was: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idle()
            if (was()) return
            Thread.sleep(20)
        }
        throw AssertionError("not in time: $kinder")
    }

    private fun haken(v: View, wort: String) = alle(v).filterIsInstance<CompoundButton>().firstOrNull { it.text.lines().first() == wort }

    private fun worte(v: View) = alle(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun tippe(wo: View, wort: String) {
        var v: View? = alle(wo).filterIsInstance<TextView>().first { it.text.toString() == wort }
        while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
        v!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun alle(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { alle(g.getChildAt(it)) } } ?: emptyList())

    private companion object {
        const val SEITE = """{"anzeigen":[{"id":"k","raum":"Kinderzimmer"}],"raeume":["Kinderzimmer","Küche"],"dosen":[]}"""
        const val AUSWAHL = """{"dinge":[{"art":"podcast","id":"https://example.org/a.xml","titel":"Waldfunk"},{"art":"podcast","id":"https://example.org/b.xml","titel":"Warum denn das?"},{"art":"buch","id":"b1","titel":"Der kleine Drache"},{"art":"buch","id":"b2","titel":"Piraten im Nebel"},
            {"art":"podcast","id":"https://example.org/maus.xml","titel":"Die Maus zum Hören","unter":"WDR · Lach- und Sachgeschichten","gruppe":"vorschlag"},{"art":"podcast","id":"https://example.org/t.xml","titel":"Anna und die wilden Tiere","unter":"BR · Tiere","gruppe":"vorschlag"},
            {"art":"reihe","id":"r1","titel":"Waldbande","unter":"12 Hörbücher, neue kommen von selbst dazu"},{"art":"reihe","id":"r2","titel":"Drachenfreunde","unter":"8 Hörbücher, neue kommen von selbst dazu"},{"art":"buch","id":"w1","titel":"Waldbande 1","reihe":"r1"},{"art":"buch","id":"w2","titel":"Waldbande 2","reihe":"r1"}],
            "boxen":[{"id":"media_player.kueche","name":"Küche","raum":"Küche"},{"id":"media_player.baer","name":"Bär","raum":"Kinderzimmer"}]}"""
    }
}
