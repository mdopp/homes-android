package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.ui.FuerDichActivity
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
import java.util.Collections

/** „Für dich“ as the app's screen against Homes' answer (homes `internal/pages/fuer_dich_app.go`); demo data only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class FuerDichTest {
    private val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile private var antwort = VOLL

    @Volatile private var code = 200
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"$NEIN"}""")
                return MockResponse().setBody(if (request.method == "POST") JSONObject(NACHHER).put("satz", "Kommt in vier Wochen wieder.").toString().also { antwort = NACHHER } else antwort)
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

    private fun seite(): Activity = Robolectric.buildActivity(FuerDichActivity::class.java).setup().visible().get().also { a -> bis("drawn") { TITEL in worte(a.findViewById(R.id.blatt_root)) || "Gerade ist nichts für dich zu tun." in worte(a.findViewById(R.id.blatt_root)) } }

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
    fun aTapBringsTheAnswersAndTheOneChosenGoesToHomes() {
        val a = seite()
        malen(a.findViewById(R.id.blatt_root), "seite")
        tippen(a.findViewById(R.id.blatt_root), TITEL)
        assertTrue(worte(blatt()).toString(), worte(blatt()).containsAll(listOf(TITEL, "Erledigt", "Später", "Nicht nötig")))
        malen(blatt(), "blatt")
        tippen(blatt(), "Später")
        bis("said") { "Kommt in vier Wochen wieder." in worte(a.findViewById(R.id.blatt_root)) }
        val post = gefragt.single { it.startsWith("POST") }.substringAfter("fuer-dich ")
        assertEquals("""{"tun":"spaeter","id":7,"name":"box-7"}""", post)
        assertFalse("gone from its part", TITEL in worte(a.findViewById(R.id.blatt_root)))
        tippen(a.findViewById(R.id.blatt_root), "Weggelegt · 1")
        assertTrue("folded until tapped", TITEL in worte(a.findViewById(R.id.blatt_root)))
    }

    @Test
    fun whatCannotBeUndoneIsAskedFirstAndARefusalIsSaid() {
        val a = seite()
        val root = a.findViewById<View>(R.id.blatt_root)
        tippen(root, TITEL)
        tippen(blatt(), "Nicht nötig")
        assertTrue("the question", worte(blatt()).any { "Die Aufgabe kommt für niemanden wieder." in it })
        assertTrue("nothing sent yet", gefragt.none { it.startsWith("POST") })
        code = 409
        tippen(blatt(), "Nicht nötig")
        bis("refused") { NEIN in worte(root) }
        assertTrue("still there", TITEL in worte(root))
    }

    @Test
    fun anAuftragOpensOnItsOwnScreen() {
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        assertEquals(AuftraegeActivity::class.java.name, HomesPages.eigener(ctx(), "https://homes.example/auftraege/t_12".toUri())?.component?.className)
        assertEquals(FuerDichActivity::class.java.name, HomesPages.eigener(ctx(), "https://homes.example/fuer-dich".toUri())?.component?.className)
        for (fremd in listOf("https://laib.example/auftraege/t_12", "https://homes.example/fuer-dich#aufgabe-3", "https://homes.example/meine-daten")) {
            assertEquals(fremd, null, HomesPages.eigener(ctx(), fremd.toUri()))
        }
    }

    @Test
    fun aRowWithOneWayGoesThereAtOnce() {
        val a = seite()
        tippen(a.findViewById(R.id.blatt_root), "Neue Fassung für die Notizen")
        assertEquals(null, ShadowDialog.getLatestDialog())
        assertEquals("https://laib.example/inbox#12", shadowOf(a).nextStartedActivity?.dataString)
    }

    @Test
    fun nothingToDoIsOneSentence() {
        antwort = """{"karten":[{"zeilen":[{"text":"Gerade ist nichts für dich zu tun."}]}]}"""
        val a = seite()
        assertFalse("no answers to nothing", views(a.findViewById(R.id.blatt_root)).any { it.id == R.id.zeile_weiter && it.isShown })
        malen(a.findViewById(R.id.blatt_root), "leer")
    }

    private fun malen(v: View, name: String) {
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(v.context.getColor(R.color.gestaltung_bg)) }.let(v::draw)
        File("build/widget-preview").apply { mkdirs() }.resolve("fuer-dich-app-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val TITEL = "Zweite Festplatte einbauen"
        const val NEIN = "Diese Aufgabe gibt es nicht mehr. Lade die Seite neu."
        const val FRAGT = """{"titel":"Entscheiden","zeilen":[{"titel":"Neue Fassung für die Notizen","text":"Laib fragt, bevor es die Box ändert.","knoepfe":[{"wort":"Entscheiden","haupt":true,"link":"https://laib.example/inbox#12"}]},
            {"titel":"Regenrinne vergleichen","text":"Der Auftrag fragt dich etwas.","mehr":"Kupfer oder Zink? Zink hält kürzer, kostet aber die Hälfte.","knoepfe":[{"wort":"Antworten","haupt":true,"link":"https://homes.example/auftraege/t_12"}]}]}"""
        const val VOLL = """{"karten":[$FRAGT,{"titel":"Wenn du mal Zeit hast","zeilen":[
            {"titel":"$TITEL","text":"Dann ist alles doppelt da, falls eine kaputtgeht.","knoepfe":[{"wort":"Erledigt","haupt":true,"laeuft":"Hakt ab …","tun":"erledigt","id":7,"name":"box-7"},{"wort":"Später","laeuft":"Stellt zurück …","tun":"spaeter","id":7,"name":"box-7"},{"wort":"Nicht nötig","laeuft":"Legt weg …","frage":"„$TITEL“ ablehnen? Die Aufgabe kommt für niemanden wieder.","tun":"nicht","id":7,"name":"box-7"}]},
            {"titel":"Fotos vom Handy sichern","text":"Einmal einrichten, dann läuft es von selbst.","knoepfe":[{"wort":"Einrichten","haupt":true,"link":"https://homes.example/einrichten/fotos"},{"wort":"Später","tun":"spaeter","name":"fotos"},{"wort":"Nicht nötig","tun":"nicht","name":"fotos"}]}]}]}"""
        const val NACHHER = """{"karten":[$FRAGT,{"titel":"Weggelegt","zu":true,"zeilen":[{"titel":"$TITEL","knoepfe":[{"wort":"Zurückholen","tun":"zurueck","id":7,"name":"box-7"}]}]}]}"""
    }
}
