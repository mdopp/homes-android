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

    private fun seite(mehr: String = "") = MockResponse().setBody(
        """{"anzeigen":[{"id":"a","raum":"Küche"${dose?.let { ""","dose":"$it"""" } ?: ""","fragen":true"""}}],"raeume":["Bad","Küche"],
        "dosen":[{"id":"switch.bad","name":"Badlüfter (Bad)","raum":"Bad"},{"id":"switch.kaffee","name":"Kaffee (Küche)","raum":"Küche"},{"id":"switch.schrank","name":"Schranklicht (Küche)","raum":"Küche"}]$mehr}""",
    )

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method == "GET") return seite()
                val o = JSONObject(request.body.readUtf8()).also(gebeten::add)
                if (o.getString("tun") == "dose") dose = o.getString("name")
                return seite(if (o.getString("tun") == "pruefen" && o.getString("name") == "switch.schrank") ""","vorsicht":"Daran hängt wohl eine Lampe."""" else "")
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
