package cloud.dopp.homes

import android.app.Dialog
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.anzeige.AnzeigenActivity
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
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.CopyOnWriteArrayList

/** A display's room is chosen: the phone asks for its plug by itself, the room's own first, and says what speaks against one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class AnzeigenDoseTest {
    private val gebeten = CopyOnWriteArrayList<JSONObject>()

    @Volatile private var dose: String? = null

    @Volatile private var stimmeIn = "Bad"

    @Volatile private var leute = ""

    @Volatile private var gehoert = ""

    private fun seite(mehr: String = "") = MockResponse().setBody(
        """{"anzeigen":[{"id":"a","raum":"Küche"${dose?.let { ""","dose":"$it"""" } ?: ""","fragen":true"""}$gehoert}],"raeume":["Bad","Küche"],
        "dosen":[{"id":"switch.bad","name":"Badlüfter (Bad)","raum":"Bad"},{"id":"switch.kaffee","name":"Kaffee (Küche)","raum":"Küche"},{"id":"switch.schrank","name":"Schranklicht (Küche)","raum":"Küche"}],
        "stimmen":[{"id":"timer_list.v","name":"Flora","raum":"$stimmeIn"}]$leute$mehr}""",
    )

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return seite()
                val o = JSONObject(request.body.readUtf8()).also(gebeten::add)
                if (o.getString("tun") == "stimme") stimmeIn = "Küche"
                if (o.getString("tun") == "gehoert") gehoert = ""","gehoert":"${o.getString("name")}","wem":"${o.getString("name").removePrefix("ohne:")}"""".takeIf { o.getString("name").isNotEmpty() }.orEmpty()
                if (o.getString("tun") == "dose") dose = o.getString("name")
                return seite(if (o.getString("tun") == "pruefen" && o.getString("name") == "switch.schrank") ""","vorsicht":"Daran hängt wohl eine Lampe."""" else if (o.getString("tun") == "neu") ""","zahl":"482913","seite":"https://www.example.org/gast/display#GEHEIM"""" else "")
            }
        }
    }

    @After fun zu() = server.shutdown()

    @Test
    fun theRoomsPlugsComeFirstAndALampIsSaid() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx)
        val a = Robolectric.buildActivity(AnzeigenActivity::class.java).setup().get()

        val frage = bis { it.contains("An welcher Steckdose lädt es?") }
        assertEquals(listOf("Kaffee (Küche)", "Schranklicht (Küche)", "Badlüfter (Bad)", "Keine"), worte(frage).filter { it != "An welcher Steckdose lädt es?" })
        tippe(frage, "Schranklicht (Küche)")
        val warnung = bis { "Daran hängt wohl eine Lampe." in it }
        assertEquals("nothing is chosen yet", listOf("pruefen"), gebeten.map { it.getString("tun") })
        tippe(warnung, "Trotzdem nehmen")
        warte { dose == "switch.schrank" }
        assertTrue(a.window.decorView.isShown)
    }

    /** The room pairs them: what moving the device means is said before (owner 2026-12-29). */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun aVoiceDeviceIsPaired() {
        dose = "switch.kaffee"
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx)
        val a = Robolectric.buildActivity(AnzeigenActivity::class.java).setup().get()
        fun zeile() = alle(a.window.decorView).filterIsInstance<TextView>().firstOrNull { it.text.toString() == "Küche" }
        warte { zeile() != null }
        var v: View? = zeile()
        while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
        v!!.performClick()
        val menue = bis { "Sprachgerät" in it }
        bild(menue, "anzeigen-menue")
        tippe(menue, "Sprachgerät")
        tippe(bis { "Flora · steht in: Bad" in it }, "Flora · steht in: Bad")
        val ja = bis { "Koppeln" in it }
        assertTrue(worte(ja).any { "Raum Küche" in it })
        bild(ja, "anzeigen-koppeln")
        assertTrue("nothing moves before the yes", gebeten.isEmpty())
        tippe(ja, "Koppeln")
        warte { alle(a.window.decorView).any { it is TextView && "Flora hört mit" in it.text } }
        assertEquals("a", gebeten.single().getString("id"))
        assertEquals("timer_list.v", gebeten.single().getString("name"))
    }

    /** Whose it is comes before the plug (owner 2026-12-29): a child has no account, only a name, and a parent fills its player right away. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun whoseItIsIsAskedFirst() {
        leute = ""","leute":[{"id":"anna","text":"Anna"}]"""
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx)
        val a = Robolectric.buildActivity(AnzeigenActivity::class.java).setup().get()
        val kind = "Jemand ohne Konto, zum Beispiel ein Kind"
        val frage = bis { "Wem gehört dieses Display?" in it }
        assertEquals(listOf("Allen", "Anna", kind), worte(frage).filter { it != "Wem gehört dieses Display?" })
        bild(frage, "anzeigen-wem")
        tippe(frage, kind)
        val name = bis { "Fertig" in it }
        alle(name.window!!.decorView).filterIsInstance<android.widget.EditText>().first { it.isShown }.setText("Emil")
        tippe(name, "Fertig")
        warte { gebeten.isNotEmpty() && shadowOf(a).peekNextStartedActivity() != null }
        assertEquals("gehoert ohne:Emil", gebeten.first().run { getString("tun") + " " + getString("name") })
        bis { "An welcher Steckdose lädt es?" in it }
        warte { alle(a.window.decorView).any { it is TextView && "Gehört: Emil" in it.text } }
    }

    private fun bild(d: Dialog, name: String) {
        val v = d.window!!.decorView
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        java.io.File("build/widget-preview").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The address below the code, for a tablet whose camera reads none (owner 2026-12-28). */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun theAddressStandsBelowTheCode() {
        dose = "switch.kaffee"
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        val a = Robolectric.buildActivity(AnzeigenActivity::class.java).setup().get()
        warte { alle(a.window.decorView).any { it is TextView && it.text.toString() == "Neues Display" } }
        alle(a.window.decorView).last { it is TextView && it.text.toString() == "Neues Display" }.performClick()
        val d = bis { "www.example.org/gast/display" in it }
        assertTrue("six digits for a display without a camera", worte(d).any { "482\u00a0913" in it })
        assertTrue("the code itself is never shown to be typed", worte(d).none { "GEHEIM" in it })
        bild(d, "anzeigen-code")
    }

    private fun bis(da: (List<String>) -> Boolean): Dialog {
        warte { ShadowDialog.getLatestDialog()?.let { it.isShowing && da(worte(it)) } == true }
        return ShadowDialog.getLatestDialog()
    }

    private fun warte(was: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (was()) return
            Thread.sleep(20)
        }
        throw AssertionError("not in time: $gebeten ${ShadowDialog.getLatestDialog()?.let(::worte)}")
    }

    private fun worte(d: Dialog) = alle(d.window!!.decorView).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun tippe(d: Dialog, wort: String) {
        var v: View? = alle(d.window!!.decorView).filterIsInstance<TextView>().first { it.text.toString() == wort }
        while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
        v!!.performClick()
    }

    private fun alle(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { alle(g.getChildAt(it)) } } ?: emptyList())
}
