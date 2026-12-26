package cloud.dopp.homes

import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.os.PowerManager
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.messen.Art
import cloud.dopp.homes.messen.Ergebnis
import cloud.dopp.homes.messen.Freigabe
import cloud.dopp.homes.messen.MessenClient
import cloud.dopp.homes.messen.Messung
import cloud.dopp.homes.messen.MessungActivity
import cloud.dopp.homes.messen.MessungFrage
import cloud.dopp.homes.messen.MessungFrage.Stand
import com.google.android.material.bottomsheet.BottomSheetDialog
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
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
import org.robolectric.shadows.ShadowDialog

/**
 * Homes ADR 0006 §5: nothing is measured before the person's yes on this phone; the question is the notification
 * when no screen of the app is in front; each state — measuring, done, refused, taken or expired, Homes away, too
 * many — ends in one German line; „Für 10 Minuten alle Messungen erlauben“ measures without asking and still says
 * what it found.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MessungFrageTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private val server = MockWebServer()
    private val posts = ArrayList<Pair<String, JSONObject>>()
    private var antwortCode = 200
    private var gemessen = 0

    private val messung = Messung(
        "m7", Art.TCP, "drucker.local", 631, false, false, "Ist drucker.local auf Port 631 erreichbar?", "claude:werkstatt",
        System.currentTimeMillis() + 600_000,
    )

    @Before
    fun homesMitEinerMessung() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    request.method == "GET" && path == "/napi/messen" -> MockResponse().setBody(
                        """{"messungen":[{"id":"m7","art":"tcp","ziel":"drucker.local","port":631,"tls":false,"kopf":false,""" +
                            """"beschreibung":"Ist drucker.local auf Port 631 erreichbar?","von":"claude:werkstatt","bis_ms":${messung.bisMs}}]}""",
                    )
                    request.method == "POST" && path.startsWith("/napi/messen/") -> {
                        synchronized(posts) { posts += path to JSONObject(request.body.readUtf8()) }
                        if (path.endsWith("/antwort") && antwortCode != 200) {
                            MockResponse().setResponseCode(antwortCode)
                                .setBody("""{"fehler":"Ein anderes Telefon hat schon geantwortet, oder die Anfrage ist abgelaufen."}""")
                        } else {
                            MockResponse().setBody("""{"ok":true}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_T1")
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(true)
        ctx().getSharedPreferences("messen", Context.MODE_PRIVATE).edit().clear().commit()
        MessungFrage.vergiss()
        MessungFrage.ausfuehren = { it.run() }
        MessungFrage.klient = { _, token -> MessenClient(server.url("/").toString().trimEnd('/'), token, OkHttpClient()) }
        MessungFrage.messen = { _, _ -> gemessen++; Ergebnis(true, "verbunden in 12 ms", 12) }
    }

    @After
    fun zu() {
        server.shutdown()
        MessungFrage.vergiss()
    }

    private fun benachrichtigungen() = shadowOf(ctx().getSystemService(NotificationManager::class.java)).allNotifications

    @Test
    fun ohneJaWirdNichtsGemessenDieFrageIstDieBenachrichtigung() {
        MessungFrage.holen(ctx())
        shadowOf(Looper.getMainLooper()).idle()
        val n = benachrichtigungen().single()
        assertEquals("messung", n.channelId)
        assertEquals(listOf("Erlauben", "Ablehnen"), n.actions.map { it.title.toString() })
        assertEquals(0, gemessen)
        assertTrue("nothing answered", posts.isEmpty())
        MessungFrage.holen(ctx())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("asked once", 1, benachrichtigungen().size)
    }

    @Test
    fun erlaubtMisstUndMeldet() {
        val schritte = ArrayList<Stand>()
        val s = MessungFrage.durchfuehren(ctx(), messung, erlaubt = true) { schritte += it }
        assertEquals(listOf<Stand>(Stand.Misst), schritte)
        assertTrue("$s", s is Stand.Gemessen && s.gesendet && s.e.ok && s.e.zusammenfassung == "verbunden in 12 ms")
        assertEquals("/napi/messen/m7/antwort", posts[0].first)
        assertEquals(true, posts[0].second.getBoolean("erlaubt"))
        assertEquals("/napi/messen/m7/ergebnis", posts[1].first)
        assertEquals("verbunden in 12 ms", posts[1].second.getString("zusammenfassung"))
        assertEquals("Gemessen: verbunden in 12 ms", MessungFrage.zeile(ctx(), s))
    }

    @Test
    fun abgelehntSagtNurNein() {
        val s = MessungFrage.durchfuehren(ctx(), messung, erlaubt = false) {}
        assertEquals(Stand.Abgelehnt, s)
        assertEquals(false, posts.single().second.getBoolean("erlaubt"))
        assertEquals(0, gemessen)
        assertEquals("Abgelehnt. Die Werkstatt erfährt, dass du Nein gesagt hast.", MessungFrage.zeile(ctx(), s))
    }

    @Test
    fun vergebenOderAbgelaufenInHomesWorten() {
        antwortCode = 409
        val s = MessungFrage.durchfuehren(ctx(), messung, erlaubt = true) {}
        assertEquals(0, gemessen)
        assertEquals("Ein anderes Telefon hat schon geantwortet, oder die Anfrage ist abgelaufen.", MessungFrage.zeile(ctx(), s))
    }

    @Test
    fun homesWegIstEinSatz() {
        MessungFrage.klient = { _, token -> MessenClient("http://127.0.0.1:1", token, OkHttpClient()) }
        val s = MessungFrage.durchfuehren(ctx(), messung, erlaubt = true) {}
        assertEquals(ctx().getString(R.string.messung_offline), MessungFrage.zeile(ctx(), s))
        assertEquals(0, gemessen)
    }

    @Test
    fun zehnMinutenOhneFragenAberMitErgebnis() {
        Freigabe.alleErlauben(ctx(), System.currentTimeMillis())
        MessungFrage.holen(ctx())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, gemessen)
        val n = benachrichtigungen().single()
        assertEquals("Gemessen: verbunden in 12 ms", n.extras.getCharSequence("android.text").toString())
        assertTrue("a result asks nothing", n.actions.isNullOrEmpty())
        assertTrue(!Freigabe.alleErlaubt(ctx(), System.currentTimeMillis() + Freigabe.FENSTER_MS))
    }

    @Test
    fun hoechstensDreissigInZehnMinuten() {
        val jetzt = System.currentTimeMillis()
        repeat(Freigabe.HOECHSTENS) { assertTrue(Freigabe.zaehlen(ctx(), jetzt)) }
        val s = MessungFrage.durchfuehren(ctx(), messung, erlaubt = true) {}
        assertEquals(Stand.ZuViele, s)
        assertEquals(0, gemessen)
        assertEquals(false, posts.last().second.getBoolean("ok"))
        assertEquals("Höchstens 30 Messungen in 10 Minuten. Bitte später noch einmal.", MessungFrage.zeile(ctx(), s))
    }

    @Test
    fun derBildschirmFragtMitDerBeschreibung() {
        val i = MessungActivity.intent(ctx(), messung)
        assertEquals(messung, MessungActivity.messungAus(i))
        Robolectric.buildActivity(MessungActivity::class.java, i).setup()
        val d = (ShadowDialog.getLatestDialog() as BottomSheetDialog)
        assertEquals("Die Werkstatt möchte vom Telefon aus prüfen:", d.findViewById<TextView>(R.id.ad_title)!!.text.toString())
        assertTrue(d.findViewById<TextView>(R.id.ad_message)!!.text.startsWith("Ist drucker.local auf Port 631 erreichbar?"))
        assertTrue("asking answers nothing", posts.isEmpty())
    }
}
