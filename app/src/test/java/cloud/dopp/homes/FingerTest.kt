package cloud.dopp.homes

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.request
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.hoeren.player.Box
import cloud.dopp.homes.notizen.NotizActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.unterwegs.Finger
import cloud.dopp.homes.unterwegs.UnterwegsActivity
import cloud.dopp.homes.widget.LinkActivity
import cloud.dopp.homes.widget.WidgetActionActivity
import cloud.dopp.homes.widget.WidgetActionReceiver
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Switching from outside with the finger (homes ADR 0009 §8), its page behind the gear, and links that open the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class FingerTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val gefragt: MutableList<RecordedRequest> = CopyOnWriteArrayList()
    private val echter = Finger.tresor
    private var jedes = false
    private var daheim = true
    private var handys = "[]"

    /** A keystore without Android's: says whom it was asked for. */
    private inner class Probe(var da: Boolean = true, var ja: Boolean = true) : Finger.Tresor {
        val fragen: MutableList<String> = CopyOnWriteArrayList()
        override fun da() = da
        override fun neu(): Pair<ByteArray, ByteArray> {
            da = true
            return byteArrayOf(1) to byteArrayOf(2)
        }
        override fun weg() {
            da = false
        }
        override fun unterschreiben(alias: String, text: ByteArray, wer: Finger.Wer, a: () -> Activity?): ByteArray? {
            if (a() == null) return null
            fragen += alias + " " + wer.name
            return if (ja) text else null
        }
    }
    private val tresor = Probe()

    @Before
    fun an() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += request
                if (request.path == "/napi/unterwegs") {
                    if (request.method == "POST") handys = if ("\"aus\"" in request.body.clone().readUtf8()) "[]" else HANDYS
                    return MockResponse().setBody("""{"daheim":$daheim,"geraete":$handys}""")
                }
                if (request.path?.startsWith("/napi/portal/state") == true) return MockResponse().setResponseCode(503)
                if (request.getHeader("X-Homes-Unterschrift") != null) return MockResponse().setBody("""{"ok":true}""")
                return MockResponse().setResponseCode(409).setBody("""{"ok":false,"grund":"draussen","error":"Unterwegs."}""").setHeader("X-Homes-Aufgabe", "A1").apply { if (jedes) setHeader("X-Homes-Jedes", "1") }
            }
        }
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", base).commit()
        shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        Finger.tresor = tresor
    }

    @After
    fun aus() {
        Finger.tresor = echter
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
        TokenStore.clear(ctx)
        server.shutdown()
    }

    private val base get() = server.url("/").toString().trimEnd('/')

    private fun bis(was: String, da: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!da()) {
            assertTrue("never: $was", System.currentTimeMillis() < ende)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** Off the main thread, as every call is. */
    private fun <T> hinten(was: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(was) }.start()
        bis("the call") { r != null }
        return r!!.getOrThrow()
    }

    /** The very text Homes checks (homes `internal/napi/unterwegs.go`, `text`). */
    @Test
    fun theRequestIsSignedAndNoOther() {
        val r = Napi.HA_CALL.request("https://homes.example", "t", target = "/napi/ha/call?a=b%20c", body = JSONObject("{}").asBody())
        assertEquals("homes-unterwegs-1\nA1\nPOST\n/napi/ha/call?a=b%20c\n44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a", Finger.text(r, "A1"))
    }

    @Test
    fun aRefusedSwitchIsAskedAgainWithTheFinger() {
        Robolectric.buildActivity(Activity::class.java).setup()
        assertTrue(hinten { ApiClient(ctx).call("light.flur", "light.turn_on", wer = Finger.Wer("Flur")) })
        assertEquals(listOf("${Finger.KURZ} Flur"), tresor.fragen)
        val zweite = gefragt.last()
        assertEquals("A1", zweite.getHeader("X-Homes-Aufgabe"))
        assertTrue(String(Base64.decode(zweite.getHeader("X-Homes-Unterschrift"), Base64.NO_WRAP)).startsWith("homes-unterwegs-1\nA1\nPOST\n/napi/ha/call\n"))
        jedes = true
        assertTrue(hinten { ApiClient(ctx).call("lock.tuer", "lock.unlock", true, wer = Finger.Wer("Tür")) })
        assertEquals("a door wants it each time", "${Finger.JEDES} Tür", tresor.fragen.last())
    }

    /** What the phone reports by itself never asks for a finger; and a no is a no for the whole tap. */
    @Test
    fun onlyATapAsksAndANoIsKept() {
        Robolectric.buildActivity(Activity::class.java).setup()
        hinten { HomesHttp.client().newCall(Napi.AUSLOESER.request(base, "t", body = JSONObject().asBody())).execute().close() }
        assertEquals(1, gefragt.size)
        assertEquals(emptyList<String>(), tresor.fragen)
        tresor.ja = false
        repeat(2) { assertTrue(hinten { runCatching { ApiClient(ctx).call("light.flur", "light.turn_on") } }.exceptionOrNull() is ApiClient.UnterwegsException) }
        assertEquals(1, tresor.fragen.size)
        tresor.da = false
        assertTrue(hinten { runCatching { ApiClient(ctx).call("light.flur", "light.turn_on") } }.isFailure)
        assertEquals("a phone without keys", 1, tresor.fragen.size)
    }

    /** A widget has no screen: the app opens for a moment, asks, and does the very same. */
    @Test
    fun aWidgetsTapAsksOnAScreen() {
        WidgetActionReceiver().onReceive(ctx, WidgetActionReceiver.call(ctx, "light.flur", "Flur", "light.turn_on", mapOf("brightness_pct" to 40)))
        var start: Intent? = null
        bis("the screen") { shadowOf(ctx as Application).nextStartedActivity?.also { start = it } != null }
        assertEquals(emptyList<String>(), tresor.fragen)
        val a = Robolectric.buildActivity(WidgetActionActivity::class.java, start).setup().get()
        bis("done") { a.isFinishing }
        assertEquals(listOf("${Finger.KURZ} Flur"), tresor.fragen)
        assertEquals(40, JSONObject(gefragt.last { it.path == "/napi/ha/call" }.body.readUtf8()).getJSONObject("data").getInt("brightness_pct"))
    }

    private fun seite(): UnterwegsActivity {
        val a = Robolectric.buildActivity(UnterwegsActivity::class.java).setup().get()
        bis("the switch") { a.findViewById<View>(R.id.finger_an) != null }
        return a
    }

    private fun texte(v: View): List<String> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texte(v.getChildAt(it)) }
        is TextView -> if (v.isShown) listOf(v.text.toString()) else emptyList()
        else -> emptyList()
    }

    private fun wurzel(a: Activity) = a.findViewById<View>(android.R.id.content)

    private fun bild(a: Activity, name: String) {
        val v = wurzel(a)
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(a.getColor(R.color.gestaltung_bg)) }.let(v::draw)
        File("build/widget-preview").apply { mkdirs() }.resolve("$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun itIsSwitchedOnAtHomeAndLockedAnywhere() {
        tresor.da = false
        val a = seite()
        bild(a, "unterwegs-aus")
        val s = { a.findViewById<SwitchCompat>(R.id.finger_an) }
        assertFalse(s().isChecked)
        s().isChecked = true
        bis("on") { s().isChecked && s().isEnabled && "Dieses Handy" in texte(wurzel(a)).joinToString() }
        assertEquals("""{"kurz":"AQ==","jedes":"Ag=="}""", gefragt.last { it.method == "POST" }.body.readUtf8())
        assertTrue(tresor.da)
        bild(a, "unterwegs-an")
        a.findViewById<TextView>(R.id.zeile_wort).performClick()
        bis("locked") { !tresor.da && !s().isChecked }
        assertEquals("""{"aus":"d1"}""", gefragt.last { it.method == "POST" }.body.readUtf8())
    }

    @Test
    fun outsideItCannotBeSwitchedOn() {
        tresor.da = false
        daheim = false
        val a = seite()
        assertFalse(a.findViewById<View>(R.id.finger_an).isEnabled)
        assertTrue(ctx.getString(R.string.finger_nur_daheim) in texte(wurzel(a)))
    }

    /** A message's link: the app's screen for it, never the browser and never this screen again. */
    @Test
    fun aLinkOpensTheAppsScreen() {
        ServerStore.setBaseUrl(ctx, "https://homes.example")
        fun ziel(link: String): Intent {
            val a = Robolectric.buildActivity(LinkActivity::class.java, Intent(Intent.ACTION_VIEW, link.toUri())).create().get()
            assertTrue(a.isFinishing)
            return shadowOf(a).nextStartedActivity
        }
        assertEquals(EinkaufActivity::class.java.name, ziel("https://homes.example/einkauf").component?.className)
        assertEquals(EinkaufActivity::class.java.name, ziel("cloud.dopp.homes://seite/einkauf?liste=laden").component?.className)
        assertEquals(NotizActivity::class.java.name, ziel("cloud.dopp.homes://seite/notizen/n/plan.md").component?.className)
        for (kein in listOf("cloud.dopp.homes://seite/box", "cloud.dopp.homes://seite//fremd.example/einkauf", "cloud.dopp.homes://seite")) {
            assertEquals(kein, HomeActivity::class.java.name, ziel(kein).component?.className)
        }
        val manifest = File("src/main/AndroidManifest.xml").readText().substringAfter("widget.LinkActivity").substringBefore("</activity>")
        val zurueck = "hcauth://auth/prod?code=a%2Bb&state=c"
        val setup = ziel(zurueck) // a sign-in at Home Connect, begun in Homes Setup: whole, and behind the „#“
        assertEquals("https://homes.example/box/setup/", setup.dataString?.substringBefore("#"))
        assertEquals(zurueck, setup.data?.fragment)
        val pfade = Regex("android:path=\"([^\"]+)\"").findAll(manifest.substringAfter("autoVerify")).map { it.groupValues[1] }.toList()
        assertTrue(pfade.size > 15)
        pfade.forEach { assertTrue("$it has a screen here", ziel("https://homes.example$it").component?.className != HomeActivity::class.java.name) }
    }

    /** One list of speakers for songs, episodes, books and the radio (owner 2026-12-27: „Die sollten doch gleich aussehen.“). */
    @Test
    fun aSpeakerIsCalledTheSameEverywhere() {
        val o = JSONObject("""{"lautsprecher":[{"entity_id":"media_player.a","name":"Regal","raum":"Diele","google":false}]}""")
        assertEquals(listOf(Box("media_player.a", "Regal", false)), Box.alle(o))
        assertNull(Box.alle(JSONObject()))
        val quellen = File("src/main/java").walk().filter { it.extension == "kt" }.filter { "LautsprecherJson.NAME" in it.readText() }.map { it.name }.toList()
        assertEquals("read in one place", listOf("HoerenClient.kt"), quellen)
    }

    private companion object {
        const val HANDYS = """[{"id":"d1","name":"Handy von Anna","seit":1766840000,"dieses":true},{"id":"d2","name":"Altes Handy","seit":1766000000}]"""
    }
}
