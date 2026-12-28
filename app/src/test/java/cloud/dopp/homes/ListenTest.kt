package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.einkauf.ListenActivity
import cloud.dopp.homes.einkauf.RezepteActivity
import cloud.dopp.homes.hoeren.WuenscheActivity
import cloud.dopp.homes.hoeren.WunschActivity
import cloud.dopp.homes.widget.HomesPages
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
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

/** „Listen verwalten“ and one music wish against Homes' answers (homes `internal/pages/einkauf_app.go`); demo data only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class ListenTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var antwort = LISTEN

    @Volatile private var code = 200
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"$NEIN"}""")
                return MockResponse().setBody(if (request.method == "POST") JSONObject(NACHHER).put("satz", "Gemacht.").toString().also { antwort = NACHHER } else antwort)
            }
        }
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        Vorrat.leeren(ctx())
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt")
    }

    private fun wurzel(a: Activity): View = a.findViewById(R.id.blatt_root)

    private fun <T : Activity> auf(k: Class<T>, i: Intent, wort: String): T =
        Robolectric.buildActivity(k, i).setup().visible().get().also { a -> bis("drawn") { wort in worte(wurzel(a)) } }

    private fun listen() = auf(ListenActivity::class.java, Intent(ctx(), ListenActivity::class.java), "Baumarkt")

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }

    private fun worte(v: View) = texte(v).map { it.text.toString() }

    /** A tap on [wort], or on what holds it. */
    private fun tippen(v: View, wort: String) {
        var ziel: View? = texte(v).last { it.text.toString() == wort } // a sheet's button stands below its title
        while (ziel != null && !ziel.hasOnClickListeners()) ziel = ziel.parent as? View
        ziel!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    @Test
    fun aListIsMadeForTheHouseholdOrForOneself() {
        val a = listen()
        malen(wurzel(a), "listen")
        tippen(wurzel(a), "Neue Liste")
        malen(blatt(), "listen-neu")
        tippen(blatt(), "Liste anlegen")
        assertFalse("without a name nothing goes out", gefragt.any { it.startsWith("POST") })
        fun feld() = views(blatt()).filterIsInstance<EditText>().single()
        feld().setText("Geschenke")
        tippen(blatt(), "Nur für mich")
        val dialog = ShadowDialog.getLatestDialog()
        tippen(blatt(), "Liste anlegen")
        bis("made") { !dialog.isShowing }
        assertEquals("""{"tun":"neu","name":"Geschenke","wert":"mich"}""", gefragt.single { it.startsWith("POST") }.substringAfter("/napi/listen "))
        code = 409
        tippen(wurzel(a), "Neue Liste")
        feld().setText("Baumarkt")
        tippen(blatt(), "Liste anlegen")
        bis("the button is there again") { "Liste anlegen" in worte(blatt()) }
        assertEquals("the name stays", "Baumarkt", feld().text.toString())
    }

    @Test
    fun deletingAsksFirst() {
        val a = listen()
        tippen(wurzel(a), "Baumarkt")
        tippen(blatt(), "Liste löschen")
        assertFalse("not yet", gefragt.any { it.startsWith("POST") })
        assertTrue(worte(blatt()).toString(), worte(blatt()).any { "30 Tage" in it })
        tippen(blatt(), "Liste löschen")
        bis("gone") { "Baumarkt" !in worte(wurzel(a)) }
        assertEquals("""{"tun":"loeschen","name":"liste-baumarkt"}""", gefragt.single { it.startsWith("POST") }.substringAfter("/napi/listen "))
    }

    @Test
    fun aWishShowsItsStepsAndWhereItIsToBeHad() {
        antwort = WUNSCH
        val a = auf(WunschActivity::class.java, WunschActivity.intent(ctx(), "w 1"), "Beispielband – Lied")
        malen(wurzel(a), "wunsch")
        assertTrue("$gefragt", gefragt.first().startsWith("GET /napi/wunsch?name=w+1"))
        tippen(wurzel(a), "Beispielband – Lied")
        malen(blatt(), "wunsch-blatt")
        tippen(blatt(), "Datei ist da")
        bis("sent") { gefragt.any { it == """POST /napi/wunsch {"tun":"datei","name":"w 1"}""" } }
    }

    /** A wish that is gone is said here, in Homes' words: not by opening Homes' page. */
    @Test
    fun aWishThatIsGoneIsSaid() {
        code = 410
        val a = auf(WunschActivity::class.java, WunschActivity.intent(ctx(), "w1"), NEIN)
        assertFalse(a.isFinishing)
    }

    /** What Signal and other apps link to opens here. */
    @Test
    fun homesLinksToThePagesOpenTheApp() {
        fun schirm(pfad: String) = HomesPages.eigener(ctx(), server.url(pfad).toString().toUri())?.component?.className
        assertEquals(EinkaufActivity::class.java.name, schirm("/einkauf"))
        assertEquals(EinkaufActivity::class.java.name, schirm("/einkauf?liste=liste-baumarkt"))
        assertEquals(WuenscheActivity::class.java.name, schirm("/einkauf?liste=liste-musik"))
        assertEquals(RezepteActivity::class.java.name, schirm("/rezepte"))
        assertEquals(RezepteActivity::class.java.name, schirm("/einkauf/rezepte"))
    }

    private fun malen(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b).apply { drawColor(ctx().getColor(R.color.gestaltung_bg)) })
        File("build/widget-preview").apply { mkdirs() }.resolve("einkauf-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val NEIN = "Das ging nicht, hier steht warum."
        const val LISTEN = """{"karten":[{"zeilen":[{"titel":"Einkauf","text":"Für den Haushalt · 4 offen"},{"titel":"Baumarkt","text":"Für den Haushalt · 2 offen","knoepfe":[{"wort":"Liste löschen","tun":"loeschen","name":"liste-baumarkt","frage":"„Baumarkt“ mit allen Zeilen löschen? 30 Tage lang kannst du sie zurückholen."}]}]},{"titel":"Gelöscht, noch 30 Tage zurückzuholen","zeilen":[{"titel":"Garten","text":"3 Zeilen · bis 20.01.","knoepfe":[{"wort":"Zurückholen","tun":"zurueckholen","name":"k1"}]}]}]}"""
        const val NACHHER = """{"karten":[{"zeilen":[{"titel":"Einkauf","text":"Für den Haushalt · 4 offen"}]}]}"""
        const val WUNSCH = """{"karten":[{"zeilen":[{"titel":"Beispielband – Lied","text":"Auf „Album“ (2024) · Label Beispiel\nBestellt am 20.12., Platte mit Download.","knoepfe":[{"wort":"Datei ist da","haupt":true,"tun":"datei","name":"w 1"},{"wort":"Platte ist da","tun":"platte","name":"w 1"},{"wort":"Neu suchen","tun":"suchen","name":"w 1"},{"wort":"Abhaken","tun":"haken","name":"w 1"}]}]},{"titel":"Hier gibt es das","zeilen":[{"titel":"Bandcamp","text":"Platte und Download, meist sofort","knoepfe":[{"wort":"Öffnen","link":"https://shop.example/"}]}]},{"titel":"Selbst suchen","zeilen":[{"titel":"Discogs","knoepfe":[{"wort":"Öffnen","link":"https://suche.example/"}]}]}]}"""
    }
}
