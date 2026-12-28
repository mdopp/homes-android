package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.Bereiche
import cloud.dopp.homes.R
import cloud.dopp.homes.RepoFiles
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.kann.KannStore
import com.google.android.material.bottomsheet.BottomSheetDialog
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** „Wo soll es spielen?“ and the party below it (owner 2026-12-27); the previews into `build/widget-preview/boxen-*.png`, `party-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-w411dp-h891dp-night-xxhdpi")
class PartyTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var an = false

    @Volatile private var code = 200
    private val server = MockWebServer().also {
        it.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val was = "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                gefragt += was
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"Die Party antwortet gerade nicht."}""")
                return when (request.path) {
                    "/napi/hoeren/lautsprecher" -> MockResponse().setBody(if (request.method == "POST") """{"sprung":"ja"}""" else """{"lautsprecher":[{"entity_id":"media_player.kueche","name":"Küche"},{"entity_id":"media_player.flur","name":"Flur"}]}""")
                    "/napi/hoeren/lautsprecher/holen" -> MockResponse().setBody("""{"ok":true,"sekunden":700}""")
                    "/napi/hoeren/lautsprecher/steuern" -> MockResponse().setBody("""{"da":true,"spielt":true,"springt":true,"sekunden":700,"laut":0.3}""")
                    "/napi/hoeren/party" -> {
                        if (request.method == "POST") an = "true" in was
                        MockResponse().setBody(if (an) """{"an":true,"bis":${System.currentTimeMillis() / 1000 + 30 * 3600},"link":"https://musik.example/?join=AAAA"}""" else """{"an":false}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }
    private val folge = Stueck(Stueck.folgeId("https://f.example", "1"), "Die Zahlen", "Lage", 3600.0, 0, listOf(Teil("a", "https://f.example/1.mp3", 3600.0, 1)), feed = "https://f.example")
    private val kueche = Box("media_player.kueche", "Küche")
    private val hinten = Executors.newSingleThreadExecutor()
    private val a by lazy { Robolectric.buildActivity(HoerenActivity::class.java).create().get() }
    private val w by lazy { Wiedergabe(app) {} }

    @Before
    fun setUp() {
        TokenStore.backend = app.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(app, "homes_device_T")
        app.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        Wiedergabe.abmelden()
        Ablage.von(app).folgen(Podcast("https://f.example", "Lage", listOf(folge)))
    }

    @After
    fun tearDown() {
        w.ende()
        hinten.shutdown()
        Wiedergabe.abmelden()
        server.shutdown()
        KannStore.clear(app)
        TokenStore.clear(app)
    }

    private fun darf(party: Boolean) = KannStore.neu(app, Bereiche.kann(null, mehr = if (party) "\"party\"" else ""), "\"k$party\"")

    private fun bis(was: String, so: () -> Boolean) {
        repeat(250) {
            shadowOf(Looper.getMainLooper()).idle()
            if (so()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt; says ${worte()}")
    }

    private fun blatt() = ShadowDialog.getLatestDialog() as BottomSheetDialog
    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
    private fun inhalt(): View = blatt().findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet)!!.getChildAt(0)
    private fun worte() = views(inhalt()).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun tippen(wort: String) {
        var v: View = views(inhalt()).filterIsInstance<TextView>().first { it.text.toString() == wort }
        while (!v.hasOnClickListeners()) v = v.parent as View
        v.performClick()
    }

    private fun malen(name: String) {
        val v = inhalt()
        val b = a.resources.displayMetrics.widthPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(b, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        v.layout(0, 0, b, v.measuredHeight)
        val bmp = Bitmap.createBitmap(b, v.measuredHeight, Bitmap.Config.ARGB_8888).apply { eraseColor(blatt().context.getColor(R.color.gestaltung_panel)) }
        v.draw(Canvas(bmp))
        File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** As the player opens it. */
    private fun boxen() = BoxenBlatt(a, w, folge, w.stand(folge).box, hinten = hinten) { b -> if (b == null) w.hierWeiter(folge) else w.dorthin(folge, b) }

    @Test
    fun oneListSaysWhereItPlaysAndMovesItThere() {
        darf(party = false)
        boxen()
        assertEquals("the phone is there at once", listOf("Wo soll es spielen?", "Sucht eure Lautsprecher …", "Dieses Handy", "spielt hier"), worte())
        bis("the speakers") { "Flur" in worte() }
        assertFalse("not everybody's", "Party" in worte())
        tippen("Küche")
        bis("on it") { w.stand(folge).box == kueche }
        boxen()
        bis("the speakers") { "Flur" in worte() }
        assertEquals(listOf("Dieses Handy", "Küche", "spielt hier", "Flur"), worte().drop(2))
        malen("boxen-ohne-party")
        tippen("Küche")
        assertFalse("there already", gefragt.any { "holen" in it })
        boxen()
        bis("the speakers") { "Flur" in worte() }
        tippen("Flur")
        bis("moved") { w.stand(folge).box?.name == "Flur" }
        val holen = gefragt.indexOfFirst { "holen" in it && "kueche" in it }
        assertTrue("the first stopped before the second began", holen >= 0 && holen < gefragt.indexOfFirst { "media_player.flur" in it && it.startsWith("POST /napi/hoeren/lautsprecher {") })
        assertTrue("from where it was", gefragt.last { it.startsWith("POST /napi/hoeren/lautsprecher {") }.contains("700"))
    }

    @Test
    fun aSilentBoxStillLetsThePhoneTakeItBack() {
        darf(party = false)
        w.auf(folge, kueche, 0.0)
        bis("on it") { w.stand(folge).box == kueche }
        code = 502
        boxen()
        bis("why") { worte()[1] != "Sucht eure Lautsprecher …" }
        assertEquals(listOf("Dieses Handy", "Küche", "spielt hier"), worte().drop(2))
    }

    @Test
    fun anAdministratorStartsThePartyAndEndsIt() {
        darf(party = true)
        w.auf(folge, kueche, 0.0)
        bis("on it") { w.stand(folge).box == kueche }
        boxen()
        bis("the speakers") { "Flur" in worte() }
        assertEquals("below them", listOf("Party", "Gäste scannen einen Code und legen Lieder dazu."), worte().takeLast(2))
        malen("boxen-party")
        tippen("Party")
        bis("how it stands") { "Party starten" in worte() }
        assertFalse("a tap on the card opens nothing yet", an)
        malen("party-aus")
        tippen("Party starten")
        bis("it runs") { "Party beenden" in worte() }
        assertTrue(an && "Party · Küche" in worte() && worte().any { it.startsWith("Endet von selbst morgen um ") })
        assertEquals(View.VISIBLE, inhalt().findViewById<View>(R.id.party_qr).visibility)
        malen("party-an")
        code = 502
        tippen("Party beenden")
        bis("why not") { "Die Party antwortet gerade nicht." in worte() }
        assertTrue("still open, and it says what to do", an && "Noch einmal versuchen" in worte())
        code = 200
        tippen("Noch einmal versuchen")
        bis("it runs still") { "Party beenden" in worte() }
        tippen("Party beenden")
        bis("over") { "Party starten" in worte() }
        assertFalse(an)
    }

    @Test
    fun withoutASpeakerItSaysWhatIsMissing() {
        PartyBlatt(a, null, hinten)
        bis("how it stands") { "Party starten" in worte() }
        assertTrue(app.getString(R.string.party_ohne_box) in worte())
    }
}
