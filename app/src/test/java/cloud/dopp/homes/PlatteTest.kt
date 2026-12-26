package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.Bereiche.bereich
import cloud.dopp.homes.Bereiche.kann
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.hoeren.PlatteActivity
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.kann.KannStore
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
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
import org.robolectric.shadows.ShadowAlertDialog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections

/** Homes' answers for Platte erfassen, as homes `internal/napi/platte.go` gives them; demo records only. */
class PlattenHomes : Dispatcher() {
    val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile var verbunden = true

    @Volatile var suche = MockResponse().setBody(
        """{"gelesen":"Barcode 4006381333931","treffer":[
        {"release":11,"name":"Wanda – Amore","kuenstler":"Wanda","titel":"Amore","text":"2014 · Germany · Vinyl, LP, Album · Problembär PB 011","grund":"Barcode stimmt"},
        {"release":12,"name":"Wanda – Amore","kuenstler":"Wanda","titel":"Amore","text":"2015 · Austria · Vinyl, LP, Repress · Problembär PB 011","grund":"Barcode stimmt"}]}""",
    )

    private fun stand() = if (verbunden) """"verbunden":true,"name":"plattenanna","seit":"2026-10-26T10:00:00Z"""" else """"verbunden":false"""

    override fun dispatch(request: RecordedRequest): MockResponse {
        val body = request.body.readUtf8()
        val was = "${request.method} ${request.path}"
        gefragt += "$was $body".trim()
        return when (was) {
            "GET /napi/discogs" -> MockResponse().setBody("{${stand()}}")
            "POST /napi/discogs" -> if (JSONObject(body).getString("tun") == "trennen") {
                verbunden = false
                MockResponse().setBody("""{"verbunden":false,"satz":"Getrennt: Homes nutzt dein Discogs-Konto nicht mehr."}""")
            } else {
                MockResponse().setBody("""{"verbunden":false,"weiter":"https://discogs.example/oauth/authorize?oauth_token=rt"}""")
            }
            "POST /napi/platte" -> suche
            "POST /napi/platte/dazu" -> MockResponse().setBody("""{"satz":"„Wanda – Amore“ ist in deiner Discogs-Sammlung."}""")
            "GET /napi/platte/bild?r=11", "GET /napi/platte/bild?r=12" -> MockResponse().setBody(Buffer().write(huelle()))
            else -> MockResponse().setResponseCode(404).setBody("{}")
        }
    }

    private fun huelle(): ByteArray {
        val b = Bitmap.createBitmap(150, 150, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(170, 60, 50)) }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}

/** Platte erfassen with one's Discogs on one screen (owner 2026-12-24), against [PlattenHomes]; previews into `build/widget-preview/platte-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PlatteTest {
    private val homes = PlattenHomes()
    private val server = MockWebServer().apply { dispatcher = homes }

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
        KannStore.clear(ctx())
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked ${homes.gefragt}")
    }

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun worte(a: Activity) = views(a.findViewById(R.id.blatt_root)).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun knopf(a: Activity, wort: String) = views(a.findViewById(R.id.blatt_root)).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == wort }

    private fun leiste(a: Activity) = a.findViewById<TextView>(R.id.leiste_text).text.toString()

    private fun offen(stand: Bundle? = null): PlatteActivity {
        val a = Robolectric.buildActivity(PlatteActivity::class.java).let { if (stand == null) it.setup() else it.setup(stand) }.visible().get()
        bis("drawn") { "Wird geladen …" !in worte(a) }
        return a
    }

    private fun malen(a: Activity, name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val m = a.resources.displayMetrics
        val v = a.findViewById<View>(R.id.blatt_root)
        v.measure(View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(m.heightPixels, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, m.widthPixels, m.heightPixels)
        val bmp = Bitmap.createBitmap(m.widthPixels, m.heightPixels, Bitmap.Config.ARGB_8888).apply { eraseColor(a.getColor(R.color.gestaltung_bg)) }
        v.draw(Canvas(bmp))
        File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }.resolve("platte-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun suchen(a: Activity, nummer: String) {
        a.findViewById<EditText>(R.id.platte_feld).setText(nummer)
        a.findViewById<View>(R.id.platte_suchen).performClick()
    }

    private fun posts(pfad: String) = homes.gefragt.filter { it.startsWith("POST $pfad ") }

    /** Owner 2026-12-25: records are added under the plus of „Hören“; their account is on the same screen. */
    @Test
    fun recordsAreUnderThePlus() {
        KannStore.neu(ctx(), kann(listOf(bereich("hoeren", "Hören", pfad = "/hoeren-sehen"), bereich("musik-fuer-dich", "Musik für dich", "hoeren"), bereich("discogs", "Discogs", "hoeren"))), "\"k\"")
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().visible().get()
        a.findViewById<View>(R.id.hoeren_plus).performClick()
        val zeilen = org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById<android.view.ViewGroup>(R.id.musik_zeilen)
        assertEquals("only what this box can take", listOf("Schallplatte"), (0 until zeilen.childCount).map { zeilen.getChildAt(it).findViewById<TextView>(R.id.musik_titel).text.toString() })
        zeilen.getChildAt(0).performClick()
        assertEquals(PlatteActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    @Test
    fun aNumberFindsItAndOnlyTheYesAddsIt() {
        val a = offen()
        malen(a, "leer")
        suchen(a, "4 006381 333931")
        assertEquals("the button says it runs", "Sucht …", a.findViewById<TextView>(R.id.platte_suchen).text.toString())
        bis("found") { "Welche ist es?" in worte(a) }
        assertTrue("sent as a barcode", posts("/napi/platte").single().let { "name=\"barcode\"" in it && "4006381333931" in it })
        assertEquals("Suchen", a.findViewById<TextView>(R.id.platte_suchen).text.toString())
        bis("covers") { homes.gefragt.any { "bild?r=12" in it } }
        repeat(10) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        malen(a, "treffer")
        assertTrue("nothing is added before the yes", posts("/napi/platte/dazu").isEmpty())
        knopf(a, "Das ist sie").performClick()
        bis("added") { "„Wanda – Amore“ ist in deiner Discogs-Sammlung." in worte(a) }
        malen(a, "drin")
        val dazu = JSONObject(posts("/napi/platte/dazu").single().substringAfter("dazu "))
        assertEquals(listOf<Any>(11, "Wanda", "Amore"), listOf(dazu.getInt("release"), dazu.getString("kuenstler"), dazu.getString("titel")))
        assertFalse("the next one", "Welche ist es?" in worte(a))
        assertEquals("", a.findViewById<EditText>(R.id.platte_feld).text.toString())
    }

    @Test
    fun aCatalogueNumberIsNoBarcodeAndNothingFoundSaysWhatNext() {
        homes.suche = MockResponse().setBody("""{"gelesen":"Katalognummer PB 011","treffer":[]}""")
        val a = offen()
        suchen(a, "PB 011")
        bis("said") { "Nichts gefunden" in worte(a) }
        assertTrue("name=\"katalognummer\"" in posts("/napi/platte").single())
        assertTrue(worte(a).any { "mach ein Foto von der Rückseite" in it })
    }

    @Test
    fun aRefusalIsSaidAndWhatWasTypedStays() {
        homes.suche = MockResponse().setResponseCode(502).setBody("""{"fehler":"Discogs bremst gerade (zu viele Anfragen). In einer Minute noch einmal."}""")
        val a = offen()
        suchen(a, "PB 011")
        bis("said") { leiste(a).startsWith("Discogs bremst gerade") }
        assertEquals("Suchen", a.findViewById<TextView>(R.id.platte_suchen).text.toString())
        assertEquals("PB 011", a.findViewById<EditText>(R.id.platte_feld).text.toString())
    }

    @Test
    fun whatWasFoundOutlivesTheCameraInFront() {
        val c = Robolectric.buildActivity(PlatteActivity::class.java).setup().visible()
        bis("drawn") { "Wird geladen …" !in worte(c.get()) }
        suchen(c.get(), "4006381333931")
        bis("found") { "Welche ist es?" in worte(c.get()) }
        val stand = Bundle().also { c.saveInstanceState(it) }
        assertTrue("Welche ist es?" in worte(offen(stand)))
    }

    @Test
    fun withoutAnAccountOnlyTheWayToConnectIt() {
        homes.verbunden = false
        val a = offen()
        bis("said") { "Mit Discogs verbinden" in worte(a) }
        malen(a, "verbinden")
        assertFalse("Strichcode scannen" in worte(a))
        knopf(a, "Mit Discogs verbinden").performClick()
        var weg: Intent? = null
        bis("opened") { shadowOf(a).nextStartedActivity?.also { weg = it } != null }
        assertTrue("$weg", weg?.dataString == "https://discogs.example/oauth/authorize?oauth_token=rt")
    }

    @Test
    fun disconnectingAsksFirst() {
        val a = offen()
        bis("said") { "Discogs: verbunden mit „plattenanna“ · Trennen" in worte(a) }
        knopf(a, "Discogs: verbunden mit „plattenanna“ · Trennen").performClick()
        assertTrue("asked before", posts("/napi/discogs").isEmpty())
        ShadowAlertDialog.getLatestAlertDialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        bis("gone") { "Mit Discogs verbinden" in worte(a) }
        assertTrue(leiste(a).startsWith("Getrennt"))
    }
}
