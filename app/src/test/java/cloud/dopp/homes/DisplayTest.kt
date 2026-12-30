package cloud.dopp.homes

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.anzeige.Ausblick
import cloud.dopp.homes.anzeige.Display
import cloud.dopp.homes.anzeige.KinderBild
import cloud.dopp.homes.anzeige.Holt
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

    /** The network is back while a request still waits on a dead connection: the page is there at once, not after its time ran out (owner 2026-12-30). */
    @Test
    @Config(sdk = [34])
    fun itWakesUpAtOnce() {
        val tot = java.util.concurrent.atomic.AtomicBoolean(true)
        val gefragt = java.util.concurrent.atomic.AtomicInteger()
        val s = MockWebServer().apply {
            dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                    if ("warten" !in request.path.orEmpty()) gefragt.incrementAndGet()
                    if (tot.get() || "warten" in request.path.orEmpty()) return MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE)
                    return MockResponse().setBody(SEITE)
                }
            }
            start()
        }
        Tresor.schreiben(ctx, "anzeige_server", s.url("/").toString().trimEnd('/'))
        Tresor.schreiben(ctx, "anzeige_key", "homes_display_x")
        val c = Robolectric.buildActivity(KuecheActivity::class.java).setup()
        fun warte(was: () -> Boolean) {
            val ende = System.nanoTime() + 8_000_000_000 // a request on the dead connection takes 15 s
            while (!was()) {
                assertTrue("not in time, asked $gefragt times", System.nanoTime() < ende)
                shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(20)
            }
        }
        warte { gefragt.get() > 0 }
        tot.set(false)
        val netze = shadowOf(ctx.getSystemService(android.net.ConnectivityManager::class.java)).networkCallbacks
        assertEquals(1, netze.size)
        netze.forEach { it.onAvailable(org.robolectric.shadows.ShadowNetwork.newInstance(1)) }
        warte { c.get().window.decorView.alle().any { it is TextView && it.text.toString() == "Milch" } }
        c.pause().stop()
        assertTrue("asleep it listens to no network", shadowOf(ctx.getSystemService(android.net.ConnectivityManager::class.java)).networkCallbacks.isEmpty())
        c.destroy()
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

    private inner class Tafel(ctx: android.content.Context) {
        val getan = ArrayList<List<Any?>>()
        val geholt = ArrayList<Holt>()
        val b: KuecheBild
        var abgemeldet = 0

        init {
            Tresor.schreiben(ctx, "anzeige_key", "homes_display_x")
            b = KuecheBild(Robolectric.buildActivity(KuecheActivity::class.java).create().get(), { t, id, name, s -> getan += listOf(t, id, name, s) }, { abgemeldet++ }, { geholt += it })
        }

        fun lage(o: JSONObject = JSONObject(SEITE)) = Lage(o, 0).also { b.zeichnen(it, it.timer(0), Licht.HELL) }
        fun spielt(laeuft: String?) = lage(JSONObject(SEITE).apply { if (laeuft == null) remove("laeuft") else put("laeuft", JSONObject(laeuft)) })
        fun da(wort: String) = b.wurzel.alle().any { it is TextView && it.isShownHere() && it.text.toString() == wort }
        fun tippe(wort: String) = b.wurzel.alle().last { it is TextView && it.isShownHere() && it.text.toString() == wort && it.hasOnClickListeners() }.performClick()
        fun knopf(id: Int): android.view.View? = b.wurzel.findViewById<android.view.View>(id)?.takeIf { it.isShownHere() }
    }

    /** The display's own battery stands beside the weather once it is known, and warns when it is low (owner 2026-12-30). */
    @Test
    fun itsOwnBattery() = Tafel(ctx).run {
        lage()
        assertNull("nobody knows it yet", knopf(R.id.kueche_akku))
        b.akku(21)
        assertTrue(da("21 %"))
        b.akku(20)
        assertTrue(da("20 %"))
        assertEquals(b.wurzel.context.getColor(R.color.gestaltung_warn), (knopf(R.id.kueche_akku) as TextView).currentTextColor)
    }

    /** Behind „Menü“ (owner 2026-12-28): what is there, where back leads, and that Homes' silence is not „no recipes“. */
    @Test
    fun theMenu() = Tafel(ctx).run {
        lage()
        assertTrue("the day is open", da("Zahnarzt") || da("Der Kalender antwortet gerade nicht."))
        tippe("≡")
        assertTrue(listOf("Medien", "Termine", "Raum", "≡", "Rezepte", "Timer", "Schrift").all(::da))
        tippe("Rezepte")
        assertTrue(da("Holt die Rezepte …"))
        b.menue.rezepte(null)
        val stumm = "Die Rezepte antworten gerade nicht. Tippe hier, um es noch einmal zu versuchen."
        assertTrue(da(stumm))
        tippe(stumm)
        assertEquals(listOf(Holt.REZEPTE, Holt.REZEPTE), geholt)
        b.menue.rezepte(cloud.dopp.homes.anzeige.Rezept.alle(JSONObject("""{"rezepte":[{"titel":"Waffeln","portionen":4,"zutaten":["500 g Mehl"],"schritte":["1,5 Stunden ruhen.","3 bis 4 Minuten backen, 1 Stunde kühlen."]}]}""")))
        tippe("Waffeln")
        assertTrue(listOf("‹ Waffeln", "Für 4 Portionen", "500 g Mehl", "1. 1,5 Stunden ruhen.").all(::da))
        b.menue.rezepte(null)
        spielt("""{"raum":"Küche","titel":"Mondlied","spielt":true,"hier":true}""")
        assertTrue("read on without a net, and when music begins", da("500 g Mehl"))
        tippe("3 Min.")
        tippe("60 Min.")
        b.zurueck()
        assertTrue("kept from before", da("Waffeln"))
        b.zurueck()
        tippe("Timer")
        assertTrue("those that run stand first", listOf("Nudeln", "+1 Min.", "Weiter").all(::da))
        tippe("Tee")
        tippe("4 Min.")
        tippe("4 Min.")
        tippe("‹ Timer")
        assertTrue(da("Schrift"))
        assertEquals(listOf(listOf("timer", null, "Waffeln", 180), listOf("timer", null, "Waffeln", 3600), listOf("timer", null, "Tee", 240), listOf("timer", null, null, 240)), getan)
        tippe("Schrift")
        tippe("Sehr groß")
        assertEquals("kept, and read by the next page", cloud.dopp.homes.anzeige.Schrift.SEHR_GROSS, cloud.dopp.homes.anzeige.Schrift.lesen(ctx))
        assertEquals(1.5f, Robolectric.buildActivity(KuecheActivity::class.java).create().get().resources.configuration.fontScale)
    }

    /** „Medien“ (owner 2026-12-29): what plays in this room is steered here with the stations below it, another room's only said behind the menu; silence is not „none there“. */
    @Test
    fun whatTheRoomHears() = Tafel(ctx).run {
        val knoepfe = listOf(R.id.hoeren_leiser, R.id.hoeren_zurueck, R.id.hoeren_pause, R.id.hoeren_vor, R.id.hoeren_lauter)
        spielt("""{"raum":"Küche","titel":"Mondlied","spielt":true,"hier":true,"vor":true,"laut":true}""")
        tippe("Medien")
        knoepfe.forEach { knopf(it)!!.performClick() } // with a timer at the bottom pause stands here
        assertTrue(da("Schaut, welche Sender es gibt …"))
        assertEquals("unknown is not silent", null, knopf(R.id.hoeren_stufe))
        spielt("""{"raum":"Küche","titel":"Mondlied","von":"Die Laternen","sender":"Welle Nord","box":"Soundbar","stufe":35,"spielt":true,"hier":true,"laut":true}""")
        assertTrue("at the bottom, also here, and the song does not hide the station", da("Mondlied · Die Laternen · Welle Nord"))
        assertEquals(35, (knopf(R.id.hoeren_stufe) as android.widget.ProgressBar).progress)
        spielt("""{"raum":"Küche","titel":"Welle Nord","spielt":false,"hier":true}""")
        assertEquals("a station has no next one", listOf(R.id.hoeren_pause), knoepfe.filter { knopf(it) != null })
        knopf(R.id.hoeren_pause)!!.performClick()
        spielt("""{"raum":"Küche","titel":"Hafenradio","von":"Startet …","spielt":true,"hier":true,"wartet":true}""")
        assertTrue(da("Hafenradio · Startet …") && knoepfe.none { knopf(it) != null })

        spielt("""{"raum":"Bad","titel":"Nordwind","spielt":true}""")
        assertTrue("nobody stops the bathroom's", knoepfe.none { knopf(it) != null })
        tippe("≡")
        assertTrue(da("Läuft: Bad · Nordwind"))
        tippe("Medien")
        assertTrue(da("Schaut, welche Sender es gibt …"))
        b.menue.hoeren(null)
        val stumm = "Die Radiosender antworten gerade nicht. Tippe hier, um es noch einmal zu versuchen."
        tippe(stumm)
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Küche","sender":[],"stumm":["sender"]}""")))
        assertTrue("silent is not empty", da(stumm))
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"","sender":[]}""")))
        assertTrue(da("In diesem Raum steht kein Lautsprecher."))
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Küche","sender":[]}""")))
        assertTrue(da("Noch kein Sender da. Füge einen in Homes am Handy hinzu."))
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Küche","sender":[{"id":"sender:1","text":"Welle Nord"}]}""")))
        assertTrue("one speaker needs no word", b.wurzel.alle().none { it is TextView && it.text.startsWith("Spielt auf") })
        tippe("Welle Nord")
        assertEquals(listOf("leiser", "zurueck", "pause", "vor", "lauter", "weiter").map { listOf("musik", null, it, null) } + listOf(listOf("spielen", "sender:1", null, null)), getan)
    }

    /** A book's chapters or a playlist's songs above what plays; something else is one tap away, and the tab leads back (owner 2026-12-29). */
    @Test
    fun whatPlaysInParts() = Tafel(ctx).run {
        val buch = """{"raum":"Küche","titel":"Der Leuchtturm","spielt":true,"hier":true,"folge":true,"vor":true}"""
        spielt(buch)
        tippe("Medien")
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Küche","sender":[{"id":"sender:1","text":"Welle Nord"}]}""")))
        assertTrue(Holt.FOLGE in geholt && da("Welle Nord"))
        val kapitel = JSONObject("""{"art":"kapitel","an":1,"zeilen":[{"id":"k0","text":"Ankunft","lang":600},{"id":"k1","text":"Nebel","lang":61},{"id":"k2","text":"Licht"}]}""")
        b.menue.folge(cloud.dopp.homes.anzeige.Folge(kapitel))
        assertTrue(listOf("Kapitel", "Ankunft", "10 min", "2 min", "Radiosender auswählen ▸").all(::da) && !da("Welle Nord"))
        b.menue.folge(null)
        assertTrue("silent is not „none“", da("Ankunft"))
        fun zeile(wort: String) = b.wurzel.alle().first { it is TextView && it.text.toString() == wort }.parent as View
        assertTrue(zeile("Nebel").isActivated && !zeile("Nebel").hasOnClickListeners())
        zeile("Licht").performClick()
        tippe("Radiosender auswählen ▸")
        assertTrue(da("Welle Nord") && !da("Ankunft") && !da("Radiosender auswählen ▸"))
        spielt(buch)
        assertTrue("news do not take the choice away", da("Welle Nord"))
        tippe("Medien")
        assertTrue(da("Ankunft"))
        spielt("""{"raum":"Küche","titel":"Welle Nord","spielt":true,"hier":true}""")
        assertFalse("a station has none", da("Ankunft"))
        assertEquals(listOf(listOf<Any?>("springen", "k2", null, null)), getan)
    }

    /** The weather: small in the head, a finger or a question to the voice device opens all of it (owner 2026-12-29). */
    @Test
    fun theWeather() = Tafel(ctx).run {
        val o = JSONObject(SEITE).put("drinnen", 20).put("wetter", JSONObject("""{"grad":-3,"art":"snowy","wort":"Schnee"}"""))
        lage(o)
        assertEquals(listOf("innen 20°", "−3°"), listOf(R.id.kueche_innen, R.id.kueche_aussen).map { wort(it) })
        val aus = Ausblick(JSONObject("""{"heute":[{"wann":"15","art":"rainy","grad":"7°","regen":"2 mm"}],"morgen":[],"tage":[{"name":"Freitag","art":"sunny","von":-2,"bis":4},{"name":"Samstag","art":"cloudy","von":1,"bis":1}]}"""))
        knopf(R.id.kueche_wetter)!!.performClick()
        assertTrue(da("Holt die Vorhersage …"))
        b.menue.wetter(null)
        assertTrue("silent is not empty", da("Die Vorhersage antwortet gerade nicht. Tippe hier, um es noch einmal zu versuchen."))
        b.menue.wetter(aus)
        assertTrue(listOf("15 Uhr", "7°", "2 mm", "Freitag", "−2°", "4°").all(::da) && !da("Morgen"))

        tippe("Einkaufen · 1")
        b.menue.zeigen(15_000)
        assertTrue("for the one who asked", da("Freitag"))
        assertEquals("not closed because nobody touched it", Long.MAX_VALUE, b.menue.bleibt)
        b.menue.zeigen(15_400)
        b.menue.gezeigt(14_999)
        assertTrue(da("Freitag"))
        b.menue.gezeigt(15_000)
        assertTrue("the page from before again", !da("Freitag") && da("Milch"))
        b.menue.zeigen(15_300)
        assertFalse("the same question does not bring it back", da("Freitag"))
        b.menue.zeigen(40_000)
        tippe("Termine")
        b.menue.gezeigt(40_000)
        assertFalse("whoever went on stays there", da("Milch") && da("Freitag"))
        assertEquals(0L, lage().wetterBis)
        assertEquals(9_000L, lage(JSONObject(SEITE).put("zeigen", JSONObject("""{"was":"wetter","rest":9000}"""))).wetterBis)
    }

    private fun Tafel.mitTimer(timer: String, laeuft: String? = null) = lage(JSONObject(SEITE).put("timer", org.json.JSONArray(timer)).put("wetter", JSONObject("""{"grad":-3,"art":"snowy","wort":"Schnee"}""")).apply { if (laeuft != null) put("laeuft", JSONObject(laeuft)) })
    private fun Tafel.wort(id: Int) = (knopf(id) as? TextView)?.text?.toString()

    /** The bottom says the one thing that counts now: the next timer, else what plays (owner 2026-12-29). */
    @Test
    fun whatCountsNow() = Tafel(ctx).run {
        val lied = """{"raum":"Küche","titel":"Mondlied","von":"Die Laternen","spielt":true,"hier":true}"""
        mitTimer("[]")
        assertEquals("the weather stands in the head", null, knopf(R.id.kueche_jetzt))
        assertEquals("−3°", wort(R.id.kueche_aussen))
        mitTimer("[]", lied.replace("}", ""","sender":"Welle Nord"}"""))
        assertEquals("Die Laternen · Welle Nord", wort(R.id.jetzt_klein))
        mitTimer("[]", lied)
        assertEquals(listOf("Mondlied", "Die Laternen", null), listOf(R.id.jetzt_gross, R.id.jetzt_klein, R.id.jetzt_duenn).map { wort(it) })
        knopf(R.id.jetzt_tun)!!.performClick()
        tippe("Medien")
        assertEquals("on its own page too, with the one button there", listOf("Mondlied", null), listOf(wort(R.id.jetzt_gross), knopf(R.id.hoeren_pause)))
        mitTimer("[]", lied.replace("true,\"hier", "false,\"hier").replace(""","von":"Die Laternen"""", ""))
        assertEquals("paused it stays there", "Pause", wort(R.id.jetzt_klein))
        b.menue.zu()
        mitTimer("""[{"id":"k","name":"Kuchen","rest":600000},{"id":"s","name":"Sirup","rest":1000,"steht":true},{"id":"n","name":"Nudeln","rest":61000}]""", lied)
        assertEquals("the next one, whatever Homes' order", listOf("1:01", "Nudeln · danach: Kuchen, 10:00", "Mondlied · Die Laternen"), listOf(R.id.jetzt_gross, R.id.jetzt_klein, R.id.jetzt_duenn).map { wort(it) })
        assertFalse("what plays has no button beside a timer", knopf(R.id.jetzt_duenn)!!.hasOnClickListeners())
        knopf(R.id.jetzt_tun)!!.performClick()
        assertTrue(da("‹ Nudeln verlängern"))
        tippe("+5 Min.")
        assertTrue("the day again", da("Termine") && !da("+5 Min."))
        knopf(R.id.jetzt_worte)!!.performClick()
        assertTrue("all of them", listOf("Nudeln", "Kuchen", "Sirup", "10:00").all(::da))
        mitTimer("""[{"id":"n","name":"Nudeln","rest":-1,"stimme":true}]""")
        assertEquals(listOf("Nudeln!", "Und sag „Stop“"), listOf(R.id.jetzt_gross, R.id.jetzt_klein).map { wort(it) })
        assertTrue("one that is gone is gone from the list", !da("10:00") && knopf(R.id.jetzt_tun) == null)
        mitTimer("""[{"id":"n","rest":-1,"stimme":true,"stoppt":true}]""")
        assertEquals(listOf("Fertig!", null), listOf(R.id.jetzt_gross, R.id.jetzt_klein).map { wort(it) })
        knopf(R.id.jetzt_weg)!!.performClick()
        assertEquals(listOf(listOf("musik", null, "pause", null), listOf("mehr", "n", null, 300), listOf("weg", "n", null, null)), getan)
    }

    /** „geräte zu steuern die in DEM raum sind“ (owner 2026-12-29): a tap answers at once, and a refusal gives it back. */
    @Test
    fun theRoomsThings() = Tafel(ctx).run {
        val haus = JSONObject(SEITE).put("geraete", org.json.JSONArray("""[{"id":"light.herd","name":"Herdlicht","art":"light","wort":"an","an":true},{"id":"cover.f","name":"Rollo","art":"cover","wort":"zu","an":false}]"""))
        lage(haus)
        tippe("Raum")
        assertTrue(listOf("Herdlicht", "an", "Rollo", "zu").all(::da))
        fun kachel(name: String) = b.wurzel.alle().first { it is TextView && it.text.toString() == name }.parent as android.view.View
        assertTrue(kachel("Herdlicht").isActivated && !kachel("Rollo").isActivated)
        kachel("Rollo").performClick()
        assertTrue(da("schaltet …") && !kachel("Rollo").isEnabled)
        b.stand(false, "Das hat nicht geklappt.")
        assertTrue(da("zu") && kachel("Rollo").isEnabled)
        lage()
        assertTrue(da("In diesem Raum gibt es nichts zu schalten."))
        lage(JSONObject(SEITE).put("stumm", org.json.JSONArray(listOf("haus"))))
        assertTrue("silent is not empty", da("Das Zuhause antwortet gerade nicht."))
        assertEquals(listOf(listOf<Any?>("schalten", "cover.f", null, null)), getan)
    }

    private fun waehle(wort: String) =
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.alle().first { it is TextView && it.text.toString() == wort }.let { v ->
            generateSequence(v) { it.parent as? android.view.View }.first { it.hasOnClickListeners() }.performClick()
        }

    /** What plays goes along to the speaker that is chosen (owner 2026-12-30); the one it plays on is no choice. */
    @Test
    fun whatPlaysGoesAlong() = Tafel(ctx).run {
        spielt("""{"raum":"Küche","titel":"Mondlied","spielt":true,"hier":true}""")
        tippe("Medien")
        val boxen = """[{"id":"m.tv","text":"Fernseher"},{"id":"m.w","text":"Wohnzimmer"}]"""
        fun hoeren(b: String, erste: String) = Lage.Hoeren(JSONObject("""{"box":"$erste","boxen":$b,"sender":[{"id":"sender:1","text":"Welle Nord"}]}"""))
        b.menue.hoeren(hoeren(boxen, "Fernseher"))
        tippe("Spielt auf: Fernseher ▾")
        waehle("Fernseher")
        assertTrue("it plays there already", getan.isEmpty())
        tippe("Spielt auf: Fernseher ▾")
        waehle("Wohnzimmer")
        assertEquals(listOf<List<Any?>>(listOf("umziehen", "m.w", null, null)), getan)
        assertTrue(da("Spielt auf: Wohnzimmer ▾"))
        b.menue.hoeren(hoeren("""[{"id":"m.w","text":"Wohnzimmer"},{"id":"m.tv","text":"Fernseher"}]""", "Wohnzimmer"))
        b.menue.hoeren(hoeren(boxen, "Fernseher"))
        assertTrue("moved back elsewhere, it says so", da("Spielt auf: Fernseher ▾"))
    }

    /** A person's display has their lists; a room with several speakers lets one choose for what is begun next (owner 2026-12-29). */
    @Test
    fun aPersonsDisplay() = Tafel(ctx).run {
        spielt(null)
        tippe("Medien")
        b.menue.hoeren(Lage.Hoeren(JSONObject("""{"box":"Fernseher","boxen":[{"id":"m.tv","text":"Fernseher"},{"id":"m.w","text":"Wohnzimmer"}],"sender":[{"id":"sender:1","text":"Welle Nord"}],"stumm":["podcasts"],
            "listen":[{"id":"playlists","text":"Playlists","dinge":[{"id":"playlists:1","text":"Sommerfest"}]},{"id":"sender","text":"Radio","dinge":[{"id":"sender:1","text":"Welle Nord"}]}]}""")))
        assertTrue("what did not answer hides nothing that did", da("Sommerfest") && !da("Welle Nord"))
        tippe("Radio")
        assertTrue(da("Welle Nord") && !da("Sommerfest"))
        tippe("Spielt auf: Fernseher ▾")
        waehle("Wohnzimmer")
        assertTrue(da("Spielt auf: Wohnzimmer ▾"))
        tippe("Welle Nord")
        assertEquals(listOf<List<Any?>>(listOf("spielen", "sender:1", "m.w", null)), getan)
        assertTrue("only for that one", da("Spielt auf: Fernseher ▾"))
        b.menue.zu()
        tippe("Medien")
        assertTrue("whoever comes next begins with the first", da("Sommerfest"))
        listOf(true, false).forEach { film ->
            spielt("""{"raum":"Küche","titel":"Der Nachbar","spielt":true,"hier":true,"film":$film}""")
            assertEquals("no radio beside a film", !film, da("Sommerfest"))
        }
    }

    /** What was bought before goes on the list by a tap: beside it where the display lies, behind „Hinzufügen“ where it stands. */
    @Test
    @Config(qualifiers = "w800dp-h1280dp-port")
    fun addingUpright() = Tafel(ctx).run {
        lage()
        tippe("Einkaufen · 1")
        assertTrue(da("Milch"))
        tippe("Hinzufügen")
        b.menue.vorrat(listOf("Brot", "Käse"))
        tippe("Brot")
        assertEquals(listOf(listOf("drauf", null, "Brot", null)), getan)
        assertTrue("once is enough", b.wurzel.alle().none { it is TextView && it.text.toString() == "Brot" && it.isEnabled })
        tippe("‹ Hinzufügen")
        assertTrue(da("Milch"))
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun addingLyingDown() = Tafel(ctx).run {
        lage()
        assertTrue("the list is always there", da("Milch"))
        tippe("Einkaufen · 1")
        b.menue.vorrat(null)
        assertTrue("silent is not empty", da("Das antwortet gerade nicht. Tippe hier, um es noch einmal zu versuchen."))
        b.menue.vorrat(listOf("Brot"))
        assertTrue(da("Milch") && da("Brot"))
        assertEquals("the list is not there twice", 1, b.wurzel.alle().count { it is TextView && it.isShownHere() && it.text.toString() == "Milch" })
        tippe("Milch")
        assertFalse("ticked off: gone at once", da("Milch"))
        assertEquals(listOf(listOf("haken", "1", null, null)), getan)
    }

    @Test
    fun whatIsTapped() = Tafel(ctx).run {
        lage()
        assertTrue("silent is not empty", da("Der Kalender antwortet gerade nicht."))
        b.menue.timer()
        b.wurzel.alle().first { it is TextView && it.isShownHere() && it.text.toString() == "+1 Min." }.performClick()
        tippe("Weiter")
        tippe("≡")
        tippe("Steht in: Küche · Ändern")
        tippe("Flur")
        assertEquals(listOf(listOf("mehr", "n", null, 60), listOf("weiter", "k", null, null), listOf("raum", null, "Flur", null)), getan)
        assertTrue("its page again", da("Rezepte"))
        tippe("Steht in: Küche · Ändern")
        tippe("≡")
        assertTrue("a tab leaves the rooms too", da("Rezepte") && !da("Flur"))
        lage(JSONObject(SEITE).put("raum", ""))
        tippe("Display abmelden")
        assertEquals(1, abgemeldet)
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

    private companion object {
        const val SEITE = """{"raum":"Küche","raeume":["Flur","Küche"],"heute":[],"morgen":[],"einkauf":[{"id":"1","text":"Milch"}],"an":[],
            "timer":[{"id":"n","name":"Nudeln","rest":60000,"steht":false},{"id":"k","rest":90000,"steht":true}],"stumm":["kalender"]}"""
    }
}

/** Shown as far as this page decides it, in a window or not. */
internal fun View.isShownHere(): Boolean = visibility == View.VISIBLE && (parent as? View)?.isShownHere() != false
internal fun View.alle(): List<View> = listOf(this) + ((this as? ViewGroup)?.children?.toList().orEmpty().flatMap { it.alle() })
