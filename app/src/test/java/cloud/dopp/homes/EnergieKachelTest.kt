package cloud.dopp.homes

import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.widget.WidgetTypes
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The energy as a link (owner 2026-11-28: „Energie brauche ich auch nicht
 * als Widget sondern nur als Link zur Anzeige.“): no energy widget in the
 * picker, and the start screen's „Energie“ tile opens Homes' Energie page
 * with Homes' line; the phone reads no energy of its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EnergieKachelTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val anfragen = CopyOnWriteArrayList<String>()

    /** What `/napi/kann` answers: the app reads it again when it opens. */
    @Volatile
    private var kannAntwort: String? = null
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                anfragen += request.path.orEmpty()
                return when (request.path) {
                    "/napi/kann" -> kannAntwort?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
                    "/napi/einrichtung" -> einrichtungAntwort?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(404)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }
    @Volatile
    private var einrichtungAntwort: String? = null
    private val base get() = server.url("/").toString().trimEnd('/')

    @Before
    fun gekoppelt() {
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", base).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        @Suppress("DEPRECATION")
        shadowOf(ctx.getSystemService(PowerManager::class.java)).setIsInteractive(true)
    }

    @After
    fun zu() {
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
        ctx.getSharedPreferences("start_bereiche", Context.MODE_PRIVATE).edit().clear().commit()
        TokenStore.clear(ctx)
        KannStore.clear(ctx)
        EinrichtungStore.clear(ctx)
        runCatching { server.shutdown() }
    }

    @Test
    fun theEnergyWidgetIsNoLongerOffered() {
        assertEquals("only „Ein Gerät“", listOf("geraet"), WidgetTypes.ALL.map { it.key })
    }

    private fun start(): HomeActivity {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        return a
    }

    private fun kachel(a: HomeActivity, name: String): View? {
        val g = a.findViewById<ViewGroup>(R.id.ueberblick_group)
        return (0 until g.childCount).flatMap { r -> (g.getChildAt(r) as ViewGroup).let { z -> (0 until z.childCount).map { z.getChildAt(it) } } }
            .firstOrNull { it.findViewById<TextView>(R.id.bereich_name)?.text?.toString() == name }
    }

    /**
     * The tile back (owner 2026-12-06: „Die Energie Kachel gerne zurück.“): Homes lists the area `energie` for the
     * app whenever its energie module is on, with the web tile's line in `/napi/einrichtung` `bereiche`; a tap opens
     * the app's own Energie screen (owner 2026-12-26: „Alles auf dem Handy“), and the start page reads no energy of its own.
     */
    @Test
    fun homesListBringsTheTileWithTheWebsLine() {
        val body = """{"version":1,"module":[],"app":{"widgets":["geraet"],"mehr":[]},"bereiche":[""" +
            """{"id":"dokumente","name":"Dokumente","icon":"dokumente","pfad":"/dokumente","app":true,"nur_telefon":false},""" +
            """{"id":"energie","name":"Energie","icon":"energie","modul":"energie","ort":"kachel","pfad":"/energie","app":true,"nur_telefon":false}]}"""
        kannAntwort = body
        KannStore.neu(ctx, body, null)
        einrichtungAntwort = """{"version":1,"offen":0,"module":[],"bereiche":{"energie":{"stand":"Dach 3,4 kW · Haus 1,2 kW"}}}"""
        EinrichtungStore.neu(ctx, einrichtungAntwort!!)
        val a = start()
        val k = kachel(a, "Energie")!!
        assertEquals("Dach 3,4 kW · Haus 1,2 kW", k.findViewById<TextView>(R.id.bereich_stand).text.toString())
        k.performClick()
        assertEquals(cloud.dopp.homes.energie.EnergieActivity::class.java.name, shadowOf(a).nextStartedActivity?.component?.className)
        Thread.sleep(300)
        assertTrue("Homes says the line: no reading of its own", anfragen.none { it == "/napi/portal/energy" })
    }
}
