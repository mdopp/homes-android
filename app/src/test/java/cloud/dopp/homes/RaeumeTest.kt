package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.ui.RaeumeActivity
import cloud.dopp.homes.widget.HomesPages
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

/** „Alle Geräte“ as the app's screen against Homes' answer (homes `internal/napi/raeume.go`); demo data only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class RaeumeTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var antwort = VOLL

    @Volatile private var code = 200
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"$NEIN"}""")
                if (request.path!!.startsWith("/napi/geraet?")) return MockResponse().setBody(BAMBI)
                return MockResponse().setBody(if (request.method == "POST") """{"ok":true}""" else antwort)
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

    private fun seite(): Activity = Robolectric.buildActivity(RaeumeActivity::class.java).setup().visible().get().also { a -> bis("drawn") { a.findViewById<ViewGroup>(R.id.blatt_inhalt).childCount > 0 } }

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

    private fun root(a: Activity): View = a.findViewById(R.id.blatt_root)

    private fun gesendet() = gefragt.filter { it.startsWith("POST") }.map { it.substringAfter("geraete ") }

    @Test
    fun everyRoomWithItsDevicesAndAllLampsOffInOneTap() {
        val a = seite()
        assertTrue(worte(root(a)).toString(), worte(root(a)).containsAll(listOf("2 Lichter an", "Bad", "Küche", "Flur", "Kaffeemaschine")))
        malen(root(a), "seite")
        tippen(root(a), "Alle aus")
        bis("sent") { gesendet().isNotEmpty() }
        assertEquals(listOf("""{"tun":"licht_aus"}"""), gesendet())
    }

    @Test
    fun aWordFindsADeviceOrARoom() {
        val a = seite()
        val feld = a.findViewById<EditText>(R.id.raeume_feld)
        feld.setText("kuch")
        assertTrue("its room", "Tischlampe" in worte(root(a)))
        assertFalse("Kaffeemaschine" in worte(root(a)))
        malen(root(a), "suche")
        feld.setText("gibtsnicht")
        assertTrue(worte(root(a)).any { it.startsWith("Nichts gefunden") })
        feld.setText("")
        assertTrue("Kaffeemaschine" in worte(root(a)))
    }

    /** All that the browser's page of a lamp could (owner 2026-12-27: „Kommen diese Seiten auch in die App?“), opened from its widget. */
    @Test
    fun aLampsSheetSwitchesDimsAndColours() {
        val a = Robolectric.buildActivity(RaeumeActivity::class.java, RaeumeActivity.geraet(ctx(), "light.tisch")).setup().visible().get()
        bis("its sheet") { ShadowDialog.getLatestDialog()?.isShowing == true && "Einschalten" in worte(blatt()) }
        assertTrue(worte(blatt()).toString(), worte(blatt()).containsAll(listOf("Bambi", "Seit: heute 21:21", "Helligkeit", "25 %", "100 %", "Warmweiß", "Pink")))
        malen(blatt(), "geraet-lampe")
        val app = shadowOf(a.application)
        app.clearBroadcastIntents()
        fun dienste() = app.broadcastIntents.mapNotNull { it.getStringExtra(cloud.dopp.homes.widget.WidgetActionReceiver.EXTRA_SERVICE) }
        tippen(blatt(), "50 %")
        tippen(blatt(), "Rot")
        tippen(blatt(), "Einschalten")
        assertEquals(listOf("light.turn_on", "light.turn_on", "light.turn_on"), dienste())
        assertTrue("it answers at once", "schaltet …" in worte(blatt()))
    }

    private fun stern(a: Activity, id: String) = views(root(a)).first { it.tag == id }.findViewById<View>(R.id.row_stern)

    /** The star is the one way to a favourite, on the first day (gestaltung ADR 0003 §4) as ever; quick taps wait their turn, and nothing is switched. */
    @Test
    fun theStarPutsItOnTheStartScreenOrTakesItOff() {
        val a = Robolectric.buildActivity(RaeumeActivity::class.java, RaeumeActivity.aussuchen(ctx())).setup().visible().get()
        bis("drawn") { a.findViewById<ViewGroup>(R.id.blatt_inhalt).childCount > 0 }
        malen(root(a), "aussuchen")
        assertTrue("Tippe auf den Stern, dann steht das Gerät auf deiner Startseite." in worte(root(a)))
        assertEquals("Zu den Favoriten", stern(a, "switch.kaffee").contentDescription)
        stern(a, "switch.kaffee").performClick()
        assertEquals("said at once", "Aus den Favoriten nehmen", stern(a, "switch.kaffee").contentDescription)
        stern(a, "light.kueche").performClick()
        bis("sent") { gesendet().size == 2 }
        assertEquals(listOf("""{"tun":"stern","entity_id":"switch.kaffee","an":true}""", """{"tun":"stern","entity_id":"light.kueche","an":false}"""), gesendet())
        assertEquals("nothing switched", null, shadowOf(ctx() as android.app.Application).broadcastIntents.firstOrNull { it.component?.className?.contains("WidgetAction") == true })
        tippen(root(a), "Fertig")
        assertTrue(a.isFinishing)
    }

    /** Held: the favourite, the widget that already knows its device, everything about it. */
    @Test
    fun heldItOffersFavouriteAndWidget() {
        shadowOf(android.appwidget.AppWidgetManager.getInstance(ctx())).setRequestPinAppWidgetSupported(true)
        val a = seite()
        views(root(a)).first { it.tag == "switch.kaffee" }.performLongClick()
        shadowOf(Looper.getMainLooper()).idle()
        blatt().findViewById<View>(com.google.android.material.R.id.design_bottom_sheet).let { v ->
            v.measure(View.MeasureSpec.makeMeasureSpec(root(a).width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            malen(v, "blatt")
        }
        assertTrue(worte(blatt()).containsAll(listOf("Zu den Favoriten", "Als Widget auf den Startbildschirm", "Alles zu diesem Gerät")))
        tippen(blatt(), "Zu den Favoriten")
        bis("said") { "Favorit: steht jetzt auf deiner Startseite." in worte(root(a)) }
    }

    @Test
    fun aHomesWithoutTheAnswerOpensItsPageAndARefusalIsSaid() {
        val a = seite()
        code = 409
        tippen(root(a), "Alle aus")
        bis("refused") { NEIN in worte(root(a)) }
        ServerStore.setBaseUrl(ctx(), "https://homes.example")
        assertEquals(RaeumeActivity::class.java.name, HomesPages.eigener(ctx(), "https://homes.example/raeume".toUri())?.component?.className)
        assertEquals("a device's own page stays Homes'", null, HomesPages.eigener(ctx(), "https://homes.example/raeume/light.bad".toUri()))
    }

    private fun malen(v: View, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(v.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(v.height, View.MeasureSpec.EXACTLY))
        v.layout(v.left, v.top, v.right, v.bottom)
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(v.context.getColor(R.color.gestaltung_bg)) }.let(v::draw)
        File("build/widget-preview").apply { mkdirs() }.resolve("alle-geraete-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val NEIN = "Schalten geht nur von zu Hause."
        const val BAMBI = """{"card":{"entity_id":"light.tisch","name":"Bambi","domain":"light","state":"off","supported_color_modes":["color_temp","xy"],"page":"/raeume/light.tisch","text":"aus","wort":"aus"},"angaben":[{"titel":"Seit","text":"heute 21:21"}],"einstellungen":[],"automationen":[]}"""
        const val VOLL = """{"ok":true,"lichter":2,"raeume":[{"room":"Bad","cards":[{"entity_id":"light.bad","name":"Badlicht","domain":"light","state":"off","page":"/raeume/light.bad","stern":false,"text":"aus","wort":"aus"},{"entity_id":"climate.bad","name":"Heizung Bad","domain":"climate","state":"heat","page":"/raeume/climate.bad","stern":false,"text":"21,5 °C · Ziel 22 °C","wort":"heizt","temperature":22,"current_temperature":21.5}]},
            {"room":"Küche","cards":[{"entity_id":"light.kueche","name":"Küchenlicht","domain":"light","state":"on","page":"/raeume/light.kueche","stern":true,"text":"an · 60 %","wort":"an","brightness":153,"supported_color_modes":["brightness"]},{"entity_id":"light.tisch","name":"Tischlampe","domain":"light","state":"on","page":"/raeume/light.tisch","stern":false,"text":"an","wort":"an"},{"entity_id":"cover.kueche","name":"Rollladen Küche","domain":"cover","state":"open","page":"/raeume/cover.kueche","stern":false,"text":"offen · 60 %","wort":"offen","current_position":60,"supported_features":15,"device_class":"shutter"}]},
            {"room":"Flur","cards":[{"entity_id":"switch.kaffee","name":"Kaffeemaschine","domain":"switch","state":"off","page":"/raeume/switch.kaffee","stern":false,"text":"aus","wort":"aus"},{"entity_id":"lock.tuer","name":"Kellertür","domain":"lock","state":"locked","page":"/raeume/lock.tuer","stern":false,"text":"abgeschlossen","wort":"abgeschlossen"}]}]}"""
    }
}
