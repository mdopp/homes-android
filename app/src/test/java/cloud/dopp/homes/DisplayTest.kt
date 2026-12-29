package cloud.dopp.homes

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.anzeige.Display
import cloud.dopp.homes.anzeige.KinderBild
import cloud.dopp.homes.anzeige.KuecheActivity
import cloud.dopp.homes.anzeige.KuecheBild
import cloud.dopp.homes.anzeige.Lage
import cloud.dopp.homes.anzeige.Licht
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.ui.HomeActivity
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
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
import javax.crypto.KeyGenerator

/** A tablet as the household's display (homes#637): let in by a code, nobody's, and what one can do on it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1280dp-h800dp-land-mdpi")
class DisplayTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun key() {
        val k = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Tresor.schluessel = { k }
    }

    @Test
    fun onlyADisplaysCodeOverHttps() {
        assertEquals("the page that hands out the app", Display.Code("https://www.example.org", "AB-c"), Display.code("https://www.example.org/gast/display#AB-c"))
        val c = Display.code(" cloud.dopp.homes://display?server=https%3A%2F%2Fwww.example.org&code=ABC ")
        assertEquals(Display.Code("https://www.example.org", "ABC"), c)
        listOf(
            "cloud.dopp.homes://display?server=http%3A%2F%2Fwww.example.org&code=ABC", "cloud.dopp.homes://display?server=https%3A%2F%2Fwww.example.org",
            "cloud.dopp.homes://setup?server=https%3A%2F%2Fwww.example.org&code=ABC", "https://www.example.org/display?code=ABC", "", "display",
            "http://www.example.org/gast/display#ABC", "https://www.example.org/gast/display", "https://www.example.org/gast/andere#ABC",
        ).forEach { assertNull(it, Display.code(it)) }
    }

    @Test
    fun theCodeBecomesAKeyOfItsOwn() {
        val s = MockWebServer().apply { start() }
        s.enqueue(MockResponse().setResponseCode(410).setBody("""{"fehler":"Der Code gilt nicht mehr."}"""))
        s.enqueue(MockResponse().setBody("""{"token":"homes_display_x","id":"a"}"""))
        s.enqueue(MockResponse().setBody(SEITE))
        s.enqueue(MockResponse().setResponseCode(503))
        s.enqueue(MockResponse().setResponseCode(401).setBody("""{"fehler":"Dieses Display ist abgemeldet."}"""))
        val c = Display.Code(s.url("/").toString(), "ABC")
        assertEquals("Der Code gilt nicht mehr.", Display.koppeln(ctx, c))
        assertFalse(Display.da(ctx))
        assertNull(Display.koppeln(ctx, c))
        assertTrue(Display.da(ctx))
        assertNull("never where a person's phone has its token", TokenStore.get(ctx))
        val start = ComponentName(ctx.packageName, "cloud.dopp.homes.anzeige.Start")
        assertEquals("the tablet's start screen from now on", PackageManager.COMPONENT_ENABLED_STATE_ENABLED, ctx.packageManager.getComponentEnabledSetting(start))
        assertEquals("Küche", Display.tun(ctx, "timer", sekunden = 300).seite?.optString("raum"))
        Display.lesen(ctx).run { assertNull(seite); assertFalse("a silent Homes sends nobody away", weg) }
        assertTrue(Display.lesen(ctx).weg)
        repeat(2) { s.takeRequest() }
        s.takeRequest().run {
            assertEquals("/napi/anzeige", path!!.replace("//", "/"))
            assertEquals("Bearer homes_display_x", getHeader("Authorization"))
            assertEquals("""{"tun":"timer","sekunden":300}""", body.readUtf8())
        }
        Display.vergessen(ctx)
        assertFalse(Display.da(ctx))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, ctx.packageManager.getComponentEnabledSetting(start))
        s.shutdown()
    }

    @Test
    fun aDisplayOpensItsPageAndAPhoneNever() {
        Tresor.schreiben(ctx, "anzeige_key", "homes_display_x")
        val a = Robolectric.buildActivity(HomeActivity::class.java).create().get()
        assertEquals(KuecheActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        assertTrue(a.isFinishing)
        Tresor.schreiben(ctx, "anzeige_key", null)
        val b = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        assertEquals(HomeActivity::class.java.name, shadowOf(b).nextStartedActivity.component?.className)
        assertTrue(b.isFinishing)
    }

    /** Owner 2026-12-28: „von einem User oder Gast zu einem Display“: an admin needs no code, and nobody is signed out before it is one. */
    @Test
    @Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun anAdminsDeviceBecomesADisplay() {
        val nein = java.util.concurrent.atomic.AtomicBoolean(true)
        val gefragt = java.util.concurrent.CopyOnWriteArrayList<String>()
        val s = MockWebServer().apply {
            dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                    val was = "${request.method} ${request.path} ${request.body.readUtf8()}"
                    gefragt += was
                    return when {
                        "\"neu\"" in was -> MockResponse().setBody("""{"anzeigen":[],"seite":"https://www.example.org/gast/display#ABC"}""")
                        "koppeln" in was && nein.get() -> MockResponse().setResponseCode(410).setBody("""{"fehler":"Der Code gilt nicht mehr."}""")
                        "koppeln" in was -> MockResponse().setBody("""{"token":"homes_display_x","id":"a"}""")
                        else -> MockResponse().setResponseCode(503)
                    }
                }
            }
            start()
        }
        ctx.getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", s.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx.getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx, "homes_device_TESTTOKEN123")
        cloud.dopp.homes.kann.KannStore.neu(ctx, """{"module":[],"mehr":["anzeigen"]}""", null)

        fun los(): HomeActivity {
            val a = Robolectric.buildActivity(HomeActivity::class.java, android.content.Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_DISPLAY, true)).setup().get()
            val d = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            assertTrue("it says what becomes of the account", d.alle().any { it is TextView && "Dein Konto wird dabei" in it.text })
            var v: View? = d.alle().last { it is TextView && it.text.toString() == "Einrichten" }
            while (!v!!.hasOnClickListeners()) v = v.parent as View
            v.performClick()
            return a
        }
        fun warte(was: () -> Boolean) {
            repeat(250) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                if (was()) return
                Thread.sleep(20)
            }
            throw AssertionError("not in time: $gefragt")
        }
        los()
        warte { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == "Der Code gilt nicht mehr." }
        assertEquals("refused: still theirs", "homes_device_TESTTOKEN123", TokenStore.get(ctx))
        nein.set(false)
        val a = los()
        warte { a.isFinishing }
        assertTrue(Display.da(ctx))
        assertNull("nobody's from now on", TokenStore.get(ctx))
        s.shutdown()
    }

    @Test
    fun theLightFollowsTheRoomAndTheHour() {
        fun l(stunde: Int, jemand: Boolean?, lampe: Boolean = false, wach: Boolean = false) = Licht.jetzt(stunde, jemand, lampe, wach)
        assertEquals(listOf(Licht.NACHT, Licht.HELL, Licht.HELL, Licht.ABEND, Licht.NACHT), listOf(5, 6, 19, 20, 22).map { l(it, null) })
        assertEquals("nobody there", Licht.NACHT, l(12, false))
        assertEquals("somebody at night: not blinded", Licht.ABEND, l(2, true))
        assertEquals("a lamp on, whether somebody moves or not", listOf(Licht.HELL, Licht.HELL, Licht.ABEND), listOf(12, 21, 23).map { l(it, false, lampe = true) })
        assertEquals("only motion", listOf(Licht.HELL, Licht.ABEND, Licht.ABEND), listOf(12, 21, 23).map { l(it, true) })
        assertEquals("a touch or a timer", Licht.HELL, l(2, false, wach = true))
    }

    @Test
    fun timersGoOnWithoutHomes() {
        val l = Lage(JSONObject(SEITE), 1_000)
        assertEquals(listOf(60_000L, 90_000L), l.timer(1_000).map { it.rest })
        assertEquals("one stands", listOf(-10_000L, 90_000L), l.timer(71_000).map { it.rest })
        assertEquals(listOf("0:00", "0:01", "1:00", "1:04:05"), listOf(0L, 400L, 60_000L, 3_845_000L).map(Lage::uhr))
    }

    /** Behind „Menü“ (owner 2026-12-28): what is there, where back leads, and that Homes' silence is not „no recipes“. */
    @Test
    fun theMenu() {
        Tresor.schreiben(ctx, "anzeige_key", "homes_display_x")
        val a = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        val getan = ArrayList<List<Any?>>()
        var geholt = 0
        val b = KuecheBild(a, { t, id, name, s -> getan += listOf(t, id, name, s) }, {}, { geholt++ }, {})
        val l = Lage(JSONObject(SEITE), 0)
        b.zeichnen(l, l.timer(0), Licht.HELL)
        fun da(wort: String) = b.wurzel.alle().any { it is TextView && it.isShownHere() && it.text.toString() == wort }
        fun tippe(wort: String) = b.wurzel.alle().last { it is TextView && it.isShownHere() && it.text.toString() == wort && it.hasOnClickListeners() }.performClick()
        tippe("Menü")
        assertTrue(listOf("‹ Menü", "Rezepte", "Einkaufen", "Timer", "Schrift").all(::da))
        assertFalse("the start page is behind it", da("5 Min."))
        assertTrue("a running timer stays", da("+1 Min."))
        tippe("Rezepte")
        assertTrue(da("Holt die Rezepte …"))
        b.menue.rezepte(null)
        val stumm = "Die Rezepte antworten gerade nicht. Tippe hier, um es noch einmal zu versuchen."
        assertTrue(da(stumm))
        tippe(stumm)
        assertEquals(2, geholt)
        b.menue.rezepte(cloud.dopp.homes.anzeige.Rezept.alle(JSONObject("""{"rezepte":[{"titel":"Waffeln","portionen":4,"zutaten":["500 g Mehl"],"schritte":["1,5 Stunden ruhen.","3 bis 4 Minuten backen, 1 Stunde kühlen."]}]}""")))
        tippe("Waffeln")
        assertTrue(listOf("‹ Waffeln", "Für 4 Portionen", "500 g Mehl", "1. 1,5 Stunden ruhen.").all(::da))
        b.menue.rezepte(null)
        assertTrue("read on without a net", da("500 g Mehl"))
        tippe("3 Min.")
        tippe("60 Min.")
        b.zurueck()
        assertTrue("kept from before", da("Waffeln"))
        b.zurueck()
        tippe("Timer")
        tippe("Tee")
        tippe("4 Min.")
        tippe("4 Min.")
        b.zurueck()
        tippe("Einkaufen")
        tippe("Milch")
        assertFalse(da("Milch"))
        b.zurueck()
        b.zurueck()
        assertTrue("the start page again", da("5 Min."))
        assertEquals(
            listOf(listOf("timer", null, "Waffeln", 180), listOf("timer", null, "Waffeln", 3600), listOf("timer", null, "Tee", 240), listOf("timer", null, null, 240), listOf("haken", "1", null, null)),
            getan,
        )
        b.menue.auf()
        tippe("Schrift")
        tippe("Sehr groß")
        assertEquals("kept, and read by the next page", cloud.dopp.homes.anzeige.Schrift.SEHR_GROSS, cloud.dopp.homes.anzeige.Schrift.lesen(ctx))
        assertEquals(1.5f, Robolectric.buildActivity(KuecheActivity::class.java).create().get().resources.configuration.fontScale)
    }

    /** „Hören“ (owner 2026-12-29): what plays in this room is steered here, another room's only said; with nothing on one chooses, and silence is not „nothing there“. */
    @Test
    fun whatTheRoomHears() {
        Tresor.schreiben(ctx, "anzeige_key", "homes_display_x")
        val a = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        val getan = ArrayList<List<Any?>>()
        var geholt = 0
        val b = KuecheBild(a, { t, id, name, s -> getan += listOf(t, id, name, s) }, {}, {}, { geholt++ })
        fun lage(laeuft: String?) = Lage(JSONObject(SEITE).apply { if (laeuft == null) remove("laeuft") else put("laeuft", JSONObject(laeuft)) }, 0).also { b.zeichnen(it, emptyList(), Licht.HELL) }
        fun da(wort: String) = b.wurzel.alle().any { it is TextView && it.isShownHere() && it.text.toString() == wort }
        fun tippe(wort: String) = b.wurzel.alle().last { it is TextView && it.isShownHere() && it.text.toString() == wort && it.hasOnClickListeners() }.performClick()
        fun knopf(id: Int) = b.wurzel.findViewById<android.view.View>(id)
        val knoepfe = listOf(R.id.hoeren_leiser, R.id.hoeren_zurueck, R.id.hoeren_pause, R.id.hoeren_vor, R.id.hoeren_lauter)

        lage(null)
        assertTrue("always there", listOf("Hören", "Playlists", "Hörbücher", "Radio").all(::da))
        lage("""{"raum":"Bad","titel":"Nordwind","spielt":true}""")
        assertTrue(da("Nordwind") && da("Hier hören"))
        assertTrue("nobody stops the bathroom's", knoepfe.none { knopf(it).isShownHere() })

        lage("""{"raum":"Küche","titel":"Mondlied","spielt":true,"hier":true,"vor":true,"laut":true}""")
        assertTrue(knoepfe.all { knopf(it).isShownHere() })
        knoepfe.forEach { knopf(it).performClick() }
        lage("""{"raum":"Küche","titel":"Welle Nord","spielt":false,"hier":true}""")
        assertEquals("a station has no next one", listOf(R.id.hoeren_pause), knoepfe.filter { knopf(it).isShownHere() })
        knopf(R.id.hoeren_pause).performClick()
        lage("""{"raum":"Küche","titel":"Sommerfest","von":"Startet …","spielt":true,"hier":true,"wartet":true}""")
        assertTrue(da("Startet …") && knoepfe.none { knopf(it).isShownHere() })

        tippe("Anderes")
        assertTrue(da("Schaut, was es zu hören gibt …"))
        b.menue.hoeren(null)
        tippe("Das antwortet gerade nicht. Tippe hier, um es noch einmal zu versuchen.")
        assertEquals(2, geholt)
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Küche","playlists":[{"id":"playlists:1","text":"Beim Kochen"}],"buecher":[],"sender":[],"stumm":["buecher"]}""")))
        assertTrue(da("Beim Kochen") && da("Spielt auf: Küche"))
        tippe("Radio")
        assertTrue(da("Noch kein Sender da. Füge einen in Homes am Handy hinzu."))
        tippe("Hörbücher")
        assertTrue("silent is not empty", da("Das antwortet gerade nicht. Tippe hier, um es noch einmal zu versuchen."))
        tippe("Playlists")
        tippe("Beim Kochen")
        assertFalse("back on the start page", da("Beim Kochen"))
        b.menue.hoeren()
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"","playlists":[],"buecher":[],"sender":[]}""")))
        assertTrue(da("In diesem Raum steht kein Lautsprecher."))
        assertEquals(listOf("leiser", "zurueck", "pause", "vor", "lauter", "weiter").map { listOf("musik", null, it, null) } + listOf(listOf("spielen", "playlists:1", null, null)), getan)
    }

    @Test
    fun whatIsTapped() {
        Tresor.schreiben(ctx, "anzeige_key", "homes_display_x")
        val a = Robolectric.buildActivity(KuecheActivity::class.java).create().get()
        val getan = ArrayList<List<Any?>>()
        val b = KuecheBild(a, { t, id, name, s -> getan += listOf(t, id, name, s) }, { getan += listOf("abmelden") }, {}, {})
        val l = Lage(JSONObject(SEITE), 0)
        fun zeichnen() = b.zeichnen(l, l.timer(0), Licht.HELL)
        zeichnen()
        fun tippe(wort: String) = b.wurzel.alle().last { it is TextView && it.text.toString() == wort && it.hasOnClickListeners() }.performClick()
        tippe("Milch")
        tippe("5 Min.")
        tippe("andere …")
        tippe("45 Min.")
        tippe("+1 Min.")
        tippe("Weiter")
        tippe("Küche")
        tippe("Flur")
        assertEquals(
            listOf(listOf("haken", "1", null, null), listOf("timer", null, null, 300), listOf("timer", null, null, 2700), listOf("mehr", "k", null, 60), listOf("weiter", "k", null, null), listOf("raum", null, "Flur", null)),
            getan,
        )
        assertTrue("ticked off: gone at once", b.wurzel.alle().none { it is TextView && it.isShownHere() && it.text.toString() == "Milch" })
        assertTrue("silent is not empty", b.wurzel.alle().any { it is TextView && it.text.toString() == "Der Kalender antwortet gerade nicht." })
    }

    /** Owner 2026-12-29: a tablet copes with a child's player as the Kobo does: the same picture, and Homes hears where on it a finger was. */
    @Test
    fun aTabletIsAChildsPlayerToo() {
        val png = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(600, 800, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val s = MockWebServer().apply { start() }
        s.enqueue(MockResponse().setBody("""{"token":"homes_display_x","id":"a"}"""))
        s.enqueue(MockResponse().setBody(SEITE.replaceFirst("{", """{"bild":true,""")))
        s.enqueue(MockResponse().setBody(okio.Buffer().write(png)))
        s.enqueue(MockResponse().setBody(okio.Buffer().write(png)))
        s.enqueue(MockResponse().setResponseCode(503))
        Display.koppeln(ctx, Display.Code(s.url("/").toString(), "ABC"))
        assertTrue(Display.lesen(ctx).kinder)
        val bild = Display.bild(ctx)!!
        assertEquals(600 to 800, bild.width to bild.height)
        Display.bild(ctx, 30 to 40)
        assertNull("no picture is not an empty one", Display.bild(ctx))
        repeat(3) { s.takeRequest() }
        s.takeRequest().run {
            assertEquals("/napi/anzeige/tipp", path)
            assertEquals("""{"x":30,"y":40}""", body.readUtf8())
        }
        val v = android.widget.ImageView(ctx).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
        val k = KinderBild(v) { _, _ -> }
        k.zeigen(true, bild.apply { density = android.graphics.Bitmap.DENSITY_NONE })
        v.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1280, 800)
        assertEquals("the picture stands in the middle", 10 to 20, k.wo(350f, 20f))
        assertNull("beside it is nothing", k.wo(100f, 20f))
        k.zeigen(true, null)
        assertTrue("without a new one the last stays", v.visibility == View.VISIBLE)
        k.zeigen(false, null)
        assertFalse("a room's page again", v.visibility == View.VISIBLE)
        s.shutdown()
    }

    private fun View.isShownHere(): Boolean = visibility == View.VISIBLE && (parent as? View)?.isShownHere() != false
    private fun View.alle(): List<View> = listOf(this) + ((this as? ViewGroup)?.children?.toList().orEmpty().flatMap { it.alle() })

    private companion object {
        const val SEITE = """{"raum":"Küche","raeume":["Flur","Küche"],"heute":[],"morgen":[],"einkauf":[{"id":"1","text":"Milch"}],"an":[],
            "timer":[{"id":"n","name":"Nudeln","rest":60000,"steht":false},{"id":"k","rest":90000,"steht":true}],"stumm":["kalender"]}"""
    }
}
