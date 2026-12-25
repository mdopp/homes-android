package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.Bereiche.bereich
import cloud.dopp.homes.Bereiche.kacheln
import cloud.dopp.homes.Bereiche.kann
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.hoeren.GesehenActivity
import cloud.dopp.homes.hoeren.HoerenActivity
import cloud.dopp.homes.hoeren.player.PlayerListeActivity
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.ui.HomeActivity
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
import java.io.File
import java.util.Collections

/** Homes' answers for Musik and Gesehen, as homes `internal/napi/musik.go` and `gesehen.go` give them; demo data only. */
class HoerenHomes : Dispatcher() {
    val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile var musik = """{"dazu":["Am Handy: Teile Lieder oder ein Album als ZIP mit Homes.","Am Computer zu Hause: in „musik-eingang“ auf dem Netzlaufwerk."],
        "zeilen":[{"stand":"wartet","name":"Sommer 2019.zip","text":"wird einsortiert …"},
        {"stand":"nicht","name":"kassette.rar","text":"nicht übernommen · heute 17:20: RAR kann die Box nicht auspacken","lauf":"2026-12-24_17-20-00","loeschen":true},
        {"stand":"nicht","name":"Hörspiel.zip","text":"nicht übernommen · gestern 09:02 · von ben: keine Musikdatei (12 Dateien)","lauf":"2026-12-23_09-02-00"},
        {"stand":"fertig","name":"Album.zip","text":"fertig: 2 Alben, 24 Titel in der Musik · heute 15:00"}],
        "links":[{"art":"platte","titel":"Platte erfassen","pfad":"/platte"},{"art":"wunschliste","titel":"Wunschliste · 3","pfad":"/einkauf?liste=musik"}],
        "wuensche":{"arten":["Musik","Film","Serie","Buch"],"zeilen":[{"id":"w1","liste":"liste-musik","titel":"Wanda – Amore","text":"Musik · von anna","pfad":"/einkauf?liste=liste-musik"},
        {"id":"w2","liste":"liste-filme-buecher","titel":"Arrival","text":"Film · von ben"}]}}"""

    @Volatile var gesehen = """{"karten":[{"titel":"Geschaut","zeilen":[{"titel":"Dune","text":"Film · 2021 · gestern"},{"titel":"Dark","text":"Serie · S2E3 · vor 3 Tagen"}]},
        {"titel":"Gehört","zeilen":[{"titel":"Krabat","text":"Hörbuch · 40 % · heute"}]}]}"""

    /** Not 0: every answer is this code, with a sentence. */
    @Volatile var code = 0

    override fun dispatch(request: RecordedRequest): MockResponse {
        val was = "${request.method} ${request.path}"
        val body = request.body.readUtf8()
        gefragt += "$was $body".trim()
        if (code != 0) return MockResponse().setResponseCode(code).setBody(if (code == 403) """{"fehler":"Löschen kann das nur, wer es hochgeladen hat, oder ein Admin."}""" else "{}")
        return when (was) {
            "GET /napi/musik" -> MockResponse().setBody(musik)
            "POST /napi/musik/datei" -> {
                val tun = JSONObject(body).getString("tun")
                val satz = if (tun == "loeschen") """"„kassette.rar“ ist gelöscht.","zurueck":"k1"""" else """"„kassette.rar“ ist wieder da.""""
                MockResponse().setBody("""{"dazu":[],"zeilen":[],"satz":$satz}""")
            }
            "GET /napi/gesehen" -> MockResponse().setBody(gesehen)
            "POST /napi/wuensche" -> {
                val o = JSONObject(body)
                val w = JSONObject(musik).getJSONObject("wuensche")
                val zeilen = w.getJSONArray("zeilen")
                val satz = when (o.getString("tun")) {
                    "haken" -> null.also { (0 until zeilen.length()).first { zeilen.getJSONObject(it).getString("id") == o.getString("id") }.let(zeilen::remove) }
                    "offen" -> null.also { zeilen.put(JSONObject("""{"id":"w2","liste":"liste-filme-buecher","titel":"Arrival","text":"Film · von ben"}""")) }
                    else -> "Auf der Wunschliste: „Momo“.".also { zeilen.put(JSONObject().put("id", "w3").put("liste", "x").put("titel", o.getString("titel")).put("text", o.getString("art"))) }
                }
                musik = JSONObject(musik).put("wuensche", w).toString()
                MockResponse().setBody(JSONObject().putOpt("satz", satz).put("wuensche", w).toString())
            }
            else -> MockResponse().setResponseCode(404).setBody("{}")
        }
    }
}

/** Hören & Sehen with its Musik and Gesehen & Gehört (owner 2026-12-24), against [HoerenHomes]; the previews into `build/widget-preview/hoeren-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class HoerenTest {

    private val homes = HoerenHomes()
    private val server = MockWebServer().apply { dispatcher = homes }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        koppeln(server.url("/").toString().trimEnd('/'))
        Vorrat.leeren(ctx())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        Vorrat.leeren(ctx())
        KannStore.clear(ctx())
        EinrichtungStore.clear(ctx())
    }

    private fun koppeln(base: String) {
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", base).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked ${homes.gefragt}")
    }

    private fun <T : Activity> auf(c: Class<T>): T = Robolectric.buildActivity(c).setup().visible().get()

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    /** Every word a person sees. */
    private fun worte(a: Activity): List<String> =
        views(a.findViewById(R.id.blatt_root)).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun knoepfe(a: Activity, id: Int) = views(a.findViewById(R.id.blatt_root)).filter { it.id == id && it.isShown }

    private fun leiste(a: Activity) = a.findViewById<TextView>(R.id.leiste_text).text.toString()

    private val reihen = listOf(
        bereich("hoeren", "Hören & Sehen", pfad = "/hoeren-sehen"), bereich("musik", "Musik", "hoeren"),
        bereich("podcasts", "Podcasts, Bücher, Radio", "hoeren"), bereich("gesehen", "Gesehen & Gehört", "hoeren"),
    )

    /** Owner, 2026-12-25: „die Musik richtig auf den Homescreen bekommen“: the page, the mix, or the player itself. */
    @Test
    fun musikHeldOffersThePageTheMixAndThePlayer() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val manager = ctx.getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        shadowOf(android.appwidget.AppWidgetManager.getInstance(ctx)).setRequestPinAppWidgetSupported(true)
        KannStore.neu(ctx, kann(listOf(bereich("musik-fuer-dich", "Musik für dich", "hoeren"))), "\"m\"")
        val a = Robolectric.buildActivity(HoerenActivity::class.java).setup().get()
        fun alle(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { alle(g.getChildAt(it)) } }.orEmpty())
        fun waehlen(n: Int) {
            assertTrue(alle(a.window.decorView).first { v -> v.isLongClickable && alle(v).any { (it as? TextView)?.text?.toString() == "Musik" } }.performLongClick())
            val d = shadowOf(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog())
            assertEquals(listOf("Musik", "Dein Mix", "Player mit Knöpfen"), d.items.map { it.toString() })
            d.clickOnItem(n)
        }
        (0..2).forEach(::waehlen)
        assertEquals(setOf("Musik", "Dein Mix"), manager.pinnedShortcuts.map { it.shortLabel.toString() }.toSet())
    }

    @Test
    fun theTileOpensItsRowsAndOnlyOneRowAtOnce() {
        koppeln("https://homes.example") // the start screen asks more than HoerenHomes answers; the list is the kept one
        KannStore.neu(ctx(), kann(reihen), "\"k\"")
        fun tippen(): String? {
            val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
            shadowOf(Looper.getMainLooper()).idle()
            kacheln(a).single().performClick()
            return shadowOf(a).nextStartedActivity?.component?.className
        }
        assertEquals(HoerenActivity::class.java.name, tippen())
        val a = auf(HoerenActivity::class.java)
        assertEquals("no row „Musik“: what it was stands here", listOf("Hören & Sehen", "Podcasts, Bücher, Radio", "Gesehen & Gehört", "Hinzufügen", "Podcast"), worte(a).filterNot { it.startsWith("Homes ist gerade nicht") }.take(5))
        fun reihe(name: String) {
            views(a.findViewById(R.id.blatt_root)).first { it.isClickable && views(it).any { t -> (t as? TextView)?.text?.toString() == name } }.performClick()
        }
        reihe("Podcast")
        assertEquals("the question for the link", PlayerListeActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        reihe("Gesehen & Gehört")
        assertEquals(GesehenActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
        reihe("Podcasts, Bücher, Radio")
        assertEquals("the app's own player", PlayerListeActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)

        KannStore.neu(ctx(), kann(reihen.take(2)), "\"k2\"")
        assertEquals("a box with music only", HoerenActivity::class.java.name, tippen())
    }

    @Test
    fun musicStandsThereWithoutANetAsItWas() {
        KannStore.neu(ctx(), kann(reihen), "\"k\"")
        val a = auf(HoerenActivity::class.java)
        bis("drawn") { "kassette.rar" in worte(a) }
        malen(a, "seite")
        assertTrue("records are Homes' own row, not here again", "Platte erfassen" !in worte(a))
        server.shutdown()
        val b = auf(HoerenActivity::class.java)
        assertTrue("at once, before any answer", "kassette.rar" in worte(b))
        bis("said") { "Homes ist gerade nicht erreichbar – so war es zuletzt" in worte(b) }
        assertTrue("kassette.rar" in worte(b))
    }

    @Test
    fun oneDeletesOnlyWhatHomesLetsAndCanTakeItBack() {
        KannStore.neu(ctx(), kann(reihen), "\"k\"")
        val a = auf(HoerenActivity::class.java)
        bis("drawn") { "kassette.rar" in worte(a) }
        assertEquals("both not taken can go again", 2, knoepfe(a, R.id.zeile_nochmal).size)
        val weg = knoepfe(a, R.id.zeile_loeschen)
        assertEquals("Homes says which this person may delete", 1, weg.size)
        weg.single().performClick()
        assertEquals("it answers at once", "Löscht …", (weg.single() as TextView).text.toString())
        bis("deleted") { leiste(a) == "„kassette.rar“ ist gelöscht." }
        a.findViewById<View>(R.id.leiste_zurueck).performClick()
        bis("back") { leiste(a) == "„kassette.rar“ ist wieder da." }
        val getan = homes.gefragt.filter { it.startsWith("POST") }.map { JSONObject(it.substringAfter("datei ")) }
        assertEquals("kassette.rar" to "2026-12-24_17-20-00", getan[0].getString("name") to getan[0].getString("lauf"))
        assertEquals("zurueckholen" to "k1", getan[1].getString("tun") to getan[1].getString("id"))
    }

    @Test
    fun aRefusalIsSaidAndTheButtonIsBack() {
        KannStore.neu(ctx(), kann(reihen), "\"k\"")
        val a = auf(HoerenActivity::class.java)
        bis("drawn") { "kassette.rar" in worte(a) }
        homes.code = 403
        knoepfe(a, R.id.zeile_loeschen).single().performClick()
        bis("said") { leiste(a) == "Löschen kann das nur, wer es hochgeladen hat, oder ein Admin." }
        assertEquals("Löschen", (knoepfe(a, R.id.zeile_loeschen).single() as TextView).text.toString())
    }

    /** A box without music has no such answer: the page stands all the same. */
    @Test
    fun withoutMusicThePageStands() {
        homes.code = 404
        KannStore.neu(ctx(), kann(reihen.filter { "musik" !in it }), "\"o\"")
        val a = auf(HoerenActivity::class.java)
        bis("asked") { homes.gefragt.isNotEmpty() && "Wird geladen …" !in worte(a) }
        assertTrue(!a.isFinishing)
        assertTrue("Hinzufügen" in worte(a))
    }

    /** Owner, 2026-12-24: „jede Kachel kann zu einem Icon werden, indem man es lange drückt“: a row here too, by its short name. */
    @Test
    fun aRowHeldBecomesAnIcon() {
        KannStore.neu(ctx(), kann(reihen), "\"w\"")
        val manager = ctx().getSystemService(android.content.pm.ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        val a = auf(HoerenActivity::class.java)
        views(a.findViewById(R.id.blatt_root)).first { it.isLongClickable && views(it).any { t -> (t as? TextView)?.text?.toString() == "Podcasts, Bücher, Radio" } }.performLongClick()
        assertEquals("kachel:podcasts", manager.pinnedShortcuts.single().id)
        assertEquals("Hören", manager.pinnedShortcuts.single().shortLabel)
    }

    private fun hoeren(): HoerenActivity {
        KannStore.neu(ctx(), kann(reihen), "\"h\"")
        return auf(HoerenActivity::class.java).also { a -> bis("drawn") { "Arrival" in worte(a) } }
    }

    /** Owner, 2026-12-24: wishes are not shopping; music, films and books stand on one list here. */
    @Test
    fun aWishIsSentAndTheListShowsIt() {
        val a = hoeren()
        assertTrue("one list, not a second way to it", "Wanda – Amore" in worte(a) && "Wunschliste · 3" !in worte(a))
        a.findViewById<View>(R.id.wunsch_los).performClick()
        assertEquals("Welchen Titel wünschst du dir?", leiste(a))
        a.findViewById<EditText>(R.id.wunsch_feld).setText("Momo")
        a.findViewById<ViewGroup>(R.id.wunsch_arten).getChildAt(3).performClick()
        a.findViewById<View>(R.id.wunsch_los).performClick()
        bis("on the list") { "Momo" in worte(a) }
        assertEquals("", a.findViewById<EditText>(R.id.wunsch_feld).text.toString())
        assertEquals("Auf der Wunschliste: „Momo“.", leiste(a))
        val wunsch = JSONObject(homes.gefragt.single { it.startsWith("POST") }.substringAfter("wuensche "))
        assertEquals("Momo" to "Buch", wunsch.getString("titel") to wunsch.getString("art"))
    }

    @Test
    fun aTapTicksAWishOffAndItCanComeBack() {
        val a = hoeren()
        views(a.findViewById(R.id.blatt_unten)).first { it.isClickable && views(it).any { t -> (t as? TextView)?.text?.toString() == "Arrival" } }.performClick()
        bis("gone") { "Arrival" !in worte(a) }
        assertEquals("„Arrival“ abgehakt", leiste(a))
        a.findViewById<View>(R.id.leiste_zurueck).performClick()
        bis("back") { "Arrival" in worte(a) }
    }

    @Test
    fun aRefusedWishStaysInTheField() {
        val a = hoeren()
        homes.code = 503
        a.findViewById<EditText>(R.id.wunsch_feld).setText("Momo")
        a.findViewById<View>(R.id.wunsch_los).performClick()
        bis("said") { leiste(a) == "Homes hat nicht geantwortet. Schau gleich noch einmal nach." }
        assertEquals("Momo", a.findViewById<EditText>(R.id.wunsch_feld).text.toString())
        assertTrue("the list stays", "Arrival" in worte(a))
    }

    @Test
    fun aSilentServiceKeepsItsEntries() {
        val a = auf(GesehenActivity::class.java)
        bis("drawn") { "Dune" in worte(a) }
        homes.gesehen = """{"karten":[{"titel":"Geschaut","zeilen":[],"satz":"Jellyfin antwortet gerade nicht.","stumm":true},{"titel":"Gehört","zeilen":[],"satz":"Noch kein Hörbuch angefangen."}]}"""
        val b = auf(GesehenActivity::class.java)
        bis("said") { "Antwortet gerade nicht – so war es zuletzt" in worte(b) }
        assertTrue("Dune" in worte(b))
        assertTrue("an answer that is empty is empty", "Krabat" !in worte(b) && "Noch kein Hörbuch angefangen." in worte(b))
    }

    /** What one person watched is not shown to the next one who pairs this phone with the same Homes. */
    @Test
    fun anotherPersonsPhoneShowsNothingKept() {
        val a = auf(GesehenActivity::class.java)
        bis("drawn") { "Dune" in worte(a) }
        assertEquals(Pairing.Outcome.PAIRED, Pairing.store(ctx(), server.url("/").toString().trimEnd('/'), "homes_device_ANDERSWER456"))
        server.shutdown()
        val b = auf(GesehenActivity::class.java)
        bis("said") { worte(b).any { it.startsWith("Homes antwortet gerade nicht. Sobald") } }
        assertFalse("Dune" in worte(b))
    }

    private fun malen(a: Activity, name: String) {
        val d = a.resources.displayMetrics.density
        val w = (a.resources.configuration.screenWidthDp * d).toInt()
        val h = (a.resources.configuration.screenHeightDp * d).toInt()
        val v = a.findViewById<View>(R.id.blatt_root)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg).takeIf { it != 0 } ?: Color.BLACK)
        v.draw(Canvas(bmp))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "hoeren-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
