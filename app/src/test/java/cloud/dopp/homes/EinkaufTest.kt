package cloud.dopp.homes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestWorkerBuilder
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einkauf.Aenderung
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.einkauf.EinkaufClient
import cloud.dopp.homes.einkauf.EinkaufStore
import cloud.dopp.homes.einkauf.EinkaufWorker
import cloud.dopp.homes.einkauf.Nachtrag
import cloud.dopp.homes.einkauf.RezepteActivity
import cloud.dopp.homes.einkauf.Was
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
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
import java.util.concurrent.Executors

/** A Homes with two lists, as homes `internal/napi/einkauf.go` answers: a change's id done once, however often it comes. */
class EinkaufHomes : Dispatcher() {
    class Z(val id: String, val text: String, val herkunft: String?, var erledigt: Boolean)

    val listen = linkedMapOf(
        "einkauf" to mutableListOf(Z("milch-0001", "Milch", null, false), Z("mehl-0002", "500 g Mehl", "Waffeln, Pizza", false), Z("salz-0003", "Salz", null, true)),
        "anna.geschenke" to mutableListOf<Z>(),
    )
    val rezepte = """{"rezepte":[{"titel":"Waffeln","portionen":4,"zutaten":["500 g Mehl","10 Eier"],"pfad":"/notizen/n/rezepte/waffeln.md"},
        {"titel":"Kürbissuppe","portionen":2,"zutaten":["1 Kürbis","2 Zwiebeln","200 ml Sahne"],"pfad":"/notizen/n/rezepte/suppe.md"},
        {"titel":"Omas Trick","zutaten":[],"pfad":"/notizen/n/rezepte/oma.md"}]}"""
    var gesagt: MockResponse = MockResponse().setBody("""{"zeilen":["2 l Hafermilch","milch","Hefe"]}""")
    private val getan = mutableSetOf<String>()
    val angewandt = mutableListOf<String>()

    /** What the next answers do: „weg“ does the work and drops the line, „503“ stops after the first change. */
    val naechste = ArrayDeque<String>()

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.path == "/napi/rezepte") return MockResponse().setBody(rezepte)
        if (request.path == "/napi/einkauf/gesagt?liste=einkauf") return gesagt
        if (request.path != "/napi/einkauf") return MockResponse().setResponseCode(404).setBody("{}")
        val aus = JSONObject()
        val art = if (request.method == "POST") naechste.removeFirstOrNull() else null
        if (request.method == "POST") {
            val l = JSONObject(request.body.readUtf8()).getJSONArray("aenderungen")
            val n = if (art == "503") 1 else l.length()
            for (i in 0 until n) tun(l.getJSONObject(i), aus)
        }
        if (art == "503") return MockResponse().setResponseCode(503).setBody(aus.put("fehler", "Gerade nicht.").toString())
        aus.put("listen", JSONArray(listen.map { (id, z) -> liste(id, z) })).put("rezepte", "/rezepte").put("gesagt", true)
        val r = MockResponse().setBody(aus.toString())
        return if (art == "weg") r.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else r
    }

    private fun liste(id: String, z: List<Z>) = JSONObject().put("id", id).put("name", if (id == "einkauf") "Einkauf" else "Geschenke").put("meine", id != "einkauf")
        .put("zeilen", JSONArray(z.sortedBy { it.erledigt }.map { JSONObject().put("id", it.id).put("text", it.text).putOpt("herkunft", it.herkunft).put("erledigt", it.erledigt) }))

    private fun tun(a: JSONObject, aus: JSONObject) {
        val id = a.getString("id")
        val l = listen[a.getString("liste")]
        if (l == null) {
            aus.accumulateIn("abgelehnt", JSONObject().put("id", id).put("fehler", "Diese Liste gibt es nicht mehr."))
            return
        }
        aus.accumulateIn("getan", id)
        if (!getan.add(id)) return
        val zeile = a.getString("zeile")
        angewandt += a.getString("was") + " " + (a.optString("text").ifEmpty { zeile })
        when (a.getString("was")) {
            "dazu" -> if (l.none { it.id == zeile }) l += Z(zeile, a.getString("text"), a.optString("herkunft").ifEmpty { null }, false)
            "haken" -> l.filter { it.id == zeile }.forEach { it.erledigt = true }
            "offen" -> l.filter { it.id == zeile }.forEach { it.erledigt = false }
            "weg" -> l.removeAll { it.id == zeile }
        }
    }

    private fun JSONObject.accumulateIn(key: String, v: Any) = put(key, (optJSONArray(key) ?: JSONArray()).put(v))
}

private fun ctx(): Context = ApplicationProvider.getApplicationContext()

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
    throw AssertionError("never: $was")
}

private fun offen(a: EinkaufActivity): ViewGroup = a.findViewById(R.id.einkauf_offen)
private fun erledigt(a: EinkaufActivity): ViewGroup = a.findViewById(R.id.einkauf_erledigt)
private fun texte(g: ViewGroup): List<String> = (0 until g.childCount).map { g.getChildAt(it).findViewById<TextView>(R.id.zeile_text).text.toString() }
private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())
private fun worte(v: View): List<String> = views(v).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE && it.text.isNotEmpty() }.map { it.text.toString() }
private fun stand(a: EinkaufActivity): String? = a.findViewById<TextView>(R.id.einkauf_stand).takeIf { it.visibility == View.VISIBLE }?.text?.toString()

/**
 * Einkauf (owner 2026-12-24): there without a net, each change shown at once and kept until Homes has it, in order,
 * none lost and none done twice — also when Homes' answer got lost, when it did only part, or the app was closed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EinkaufTest {

    private val homes = EinkaufHomes()
    private val server = MockWebServer().apply { dispatcher = homes }
    private val hier get() = server.url("/").toString().trimEnd('/')

    /** Another port nobody listens on: the queue belongs to the address, so the address stays and the server goes. */
    private fun netzWeg() = server.shutdown()

    @Before
    fun auf() {
        EinkaufStore.clear(ctx())
        server.start()
        koppeln(hier)
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        EinkaufStore.clear(ctx())
    }

    private fun dazu(text: String, zeile: String = Aenderung.kennung()) = Aenderung("einkauf", Was.DAZU, zeile, text)
    private fun zeilen() = EinkaufStore.einkauf(ctx())!!.zettel.first().zeilen

    private fun schirm(): EinkaufActivity = Robolectric.buildActivity(EinkaufActivity::class.java).setup().get()

    @Test
    fun aLostAnswerDoesNothingTwice() {
        assertEquals(Nachtrag.Ende.GUT, Nachtrag.abgleichen(ctx()))
        homes.naechste += "weg"
        val brot = dazu("Brot")
        EinkaufStore.aendern(ctx(), listOf(brot, Aenderung("einkauf", Was.HAKEN, brot.zeile), Aenderung("einkauf", Was.WEG, "milch-0001")))
        assertFalse("the line broke", Nachtrag.abgleichen(ctx()) == Nachtrag.Ende.GUT)
        assertEquals("Homes did them, the phone cannot know", 3, EinkaufStore.wartet(ctx()).size)
        // meanwhile somebody else took it off the ticked ones: the change sent again must not tick it anew
        homes.listen.getValue("einkauf").first { it.id == brot.zeile }.erledigt = false
        assertEquals(Nachtrag.Ende.GUT, Nachtrag.abgleichen(ctx()))
        assertEquals(listOf("dazu Brot", "haken ${brot.zeile}", "weg milch-0001"), homes.angewandt)
        assertEquals(0, EinkaufStore.wartet(ctx()).size)
        assertEquals(false, zeilen().single { it.text == "Brot" }.erledigt)
    }

    @Test
    fun whatHomesDidLeavesTheRestWaitsInOrder() {
        homes.naechste += "503"
        EinkaufStore.aendern(ctx(), listOf(dazu("Brot"), dazu("Käse"), dazu("Obst")))
        assertEquals(Nachtrag.Ende.STUMM, Nachtrag.abgleichen(ctx()))
        assertEquals(listOf("Käse", "Obst"), EinkaufStore.wartet(ctx()).map { it.text })
        assertEquals(Nachtrag.Ende.GUT, Nachtrag.abgleichen(ctx()))
        assertEquals(listOf("dazu Brot", "dazu Käse", "dazu Obst"), homes.angewandt)
    }

    @Test
    fun moreThanOneRequestHoldsGoesInOrder() {
        EinkaufStore.aendern(ctx(), (1..120).map { dazu("Ding $it") })
        assertEquals(Nachtrag.Ende.GUT, Nachtrag.abgleichen(ctx()))
        assertEquals((1..120).map { "dazu Ding $it" }, homes.angewandt)
    }

    @Test
    fun aRefusedChangeIsSaidNotLostSilently() {
        Nachtrag.abgleichen(ctx())
        EinkaufStore.aendern(ctx(), listOf(Aenderung("fort", Was.DAZU, Aenderung.kennung(), "Kerzen"), dazu("Brot")))
        assertEquals(Nachtrag.Ende.GUT, Nachtrag.abgleichen(ctx()))
        assertEquals(0, EinkaufStore.wartet(ctx()).size)
        val a = schirm()
        val nein = a.findViewById<TextView>(R.id.einkauf_nein)
        assertEquals("„Kerzen“ ging nicht: Diese Liste gibt es nicht mehr.", nein.text.toString())
        nein.performClick()
        assertEquals(View.GONE, nein.visibility)
        assertNull(EinkaufStore.nein(ctx()))
    }

    @Test
    fun theJobSendsWhatWaitsAndComesAgainWithoutANet() {
        fun lauf() = TestWorkerBuilder<EinkaufWorker>(ctx(), Executors.newSingleThreadExecutor()).build().doWork()
        assertEquals("nothing waits: nobody asked", ListenableWorker.Result.success(), lauf())
        assertEquals(0, server.requestCount)
        EinkaufStore.aendern(ctx(), listOf(dazu("Brot")))
        assertEquals(ListenableWorker.Result.success(), lauf())
        assertEquals(listOf("dazu Brot"), homes.angewandt)
        EinkaufStore.aendern(ctx(), listOf(dazu("Käse")))
        netzWeg()
        assertEquals(ListenableWorker.Result.retry(), lauf())
        assertEquals("kept", listOf("Käse"), EinkaufStore.wartet(ctx()).map { it.text })
    }

    @Test
    fun withoutANetTheListIsThereAndEachChangeShowsAndWaits() {
        Nachtrag.abgleichen(ctx())
        netzWeg()
        val a = schirm()
        assertEquals("at once, before any answer", listOf("Milch", "500 g Mehl"), texte(offen(a)))
        assertEquals("Waffeln, Pizza", offen(a).getChildAt(1).findViewById<TextView>(R.id.zeile_herkunft).text.toString())
        assertEquals(listOf("Salz"), texte(erledigt(a)))
        bis("no net said") { stand(a) == "Ohne Netz – so war die Liste zuletzt" }

        offen(a).getChildAt(0).performClick()
        assertEquals(listOf("500 g Mehl"), texte(offen(a)))
        assertEquals(listOf("Milch", "Salz"), texte(erledigt(a)))
        assertTrue(erledigt(a).getChildAt(0).findViewById<CheckBox>(R.id.zeile_haken).isChecked)
        assertEquals("Ohne Netz – wird nachgetragen", stand(a))
        erledigt(a).getChildAt(0).performClick()
        assertEquals("and back", listOf("Milch", "500 g Mehl"), texte(offen(a)))

        val feld = a.findViewById<EditText>(R.id.einkauf_feld)
        feld.setText(" Brot ")
        a.findViewById<View>(R.id.einkauf_dazu).performClick()
        assertEquals(listOf("Milch", "500 g Mehl", "Brot"), texte(offen(a)))
        assertEquals("", feld.text.toString())
        feld.setText("brot")
        a.findViewById<View>(R.id.einkauf_dazu).performClick()
        assertEquals("not twice", 3, offen(a).childCount)
        assertEquals("„Brot“ steht schon drauf", a.findViewById<TextView>(R.id.leiste_text).text.toString())

        offen(a).getChildAt(1).findViewById<View>(R.id.zeile_weg).performClick()
        assertEquals(listOf("Milch", "Brot"), texte(offen(a)))
        a.findViewById<View>(R.id.leiste_zurueck).performClick()
        assertEquals("back with where it came from", "Waffeln, Pizza", zeilen().single { it.text == "500 g Mehl" }.herkunft)
        a.findViewById<View>(R.id.einkauf_aufraeumen).performClick()
        assertEquals(0, erledigt(a).childCount)
        assertEquals(listOf(Was.HAKEN, Was.OFFEN, Was.DAZU, Was.WEG, Was.DAZU, Was.WEG), EinkaufStore.wartet(ctx()).map { it.was })
    }

    @Test
    fun aChangeWithANetIsWithHomesAtOnceAndTheOwnListIsASwitchAway() {
        val a = schirm()
        bis("the lists") { offen(a).childCount == 2 }
        assertNull("nothing said while all is well", stand(a))
        offen(a).getChildAt(0).performClick()
        bis("sent") { homes.angewandt == listOf("haken milch-0001") }
        bis("settled") { EinkaufStore.wartet(ctx()).isEmpty() }
        val wahl = a.findViewById<ViewGroup>(R.id.einkauf_wahl_gruppe)
        assertEquals("the other one, quiet below", listOf("Geschenke", "nur du siehst sie · 0 offen"), worte(wahl))
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.einkauf_reiter).visibility)
        wahl.getChildAt(0).performClick()
        assertEquals("Geschenke", a.findViewById<cloud.dopp.homes.ui.Kopf>(R.id.einkauf_kopf).text.toString())
        assertEquals("recipes are for the shopping", View.GONE, a.findViewById<View>(R.id.einkauf_reiter).visibility)
        assertEquals(0, offen(a).childCount)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.einkauf_leer).visibility)
        a.findViewById<EditText>(R.id.einkauf_feld).setText("Buch")
        a.findViewById<View>(R.id.einkauf_dazu).performClick()
        bis("on the own list") { homes.listen.getValue("anna.geschenke").map { it.text } == listOf("Buch") }
        a.onBackPressedDispatcher.onBackPressed()
        assertEquals("back is the household's list, not out", "Einkauf", a.findViewById<cloud.dopp.homes.ui.Kopf>(R.id.einkauf_kopf).text.toString())
        assertFalse(a.isFinishing)
    }

    /** Said for the list (owner 2026-12-28): its lines are on it at once, what stands there is not put twice, one tap takes them back; a refusal is said. */
    @Test
    fun whatIsSaidGoesOnTheListAndComesBackOff() {
        val a = schirm()
        bis("the lists") { offen(a).childCount == 2 }
        bis("the mic") { a.findViewById<View>(R.id.einkauf_mikro).visibility == View.VISIBLE }
        val feld = a.findViewById<EditText>(R.id.einkauf_feld)
        a.ansagen.verstehen(ByteArray(64))
        assertEquals("Versteht …", feld.hint.toString())
        bis("on the list") { homes.angewandt == listOf("dazu 2 l Hafermilch", "dazu Hefe") }
        assertEquals("Was fehlt?", feld.hint.toString())
        assertTrue(feld.isEnabled)
        assertEquals("Auf der Liste: 2 l Hafermilch, Hefe", a.findViewById<TextView>(R.id.leiste_text).text.toString())
        a.findViewById<View>(R.id.leiste_zurueck).performClick()
        bis("off again") { homes.listen.getValue("einkauf").map { it.text } == listOf("Milch", "500 g Mehl", "Salz") }

        homes.gesagt = MockResponse().setResponseCode(422).setBody("""{"fehler":"Ich habe nichts verstanden."}""")
        a.ansagen.verstehen(ByteArray(64))
        bis("why not") { a.findViewById<TextView>(R.id.leiste_text).text.toString() == "Ich habe nichts verstanden." }
        a.ansagen.verstehen(null)
        assertTrue(a.findViewById<TextView>(R.id.leiste_text).text.startsWith("Nichts aufgenommen."))
    }

    private fun rezept(a: RezepteActivity, titel: String): View =
        views(a.findViewById(R.id.blatt_inhalt)).first { it.id == R.id.rezept_titel && (it as TextView).text.toString() == titel }.parent.parent as View

    /** Owner, 2026-12-24: „Ja beides“ to recipes as Einkauf's second half. */
    @Test
    fun aRecipesIngredientsGoOnTheListAlsoWithoutANetAndComeBackOff() {
        Nachtrag.abgleichen(ctx())
        val liste = schirm()
        liste.findViewById<View>(R.id.einkauf_reiter_rezepte).performClick()
        assertEquals(RezepteActivity::class.java.name, shadowOf(liste).nextStartedActivity.component?.className)
        val a = Robolectric.buildActivity(RezepteActivity::class.java).setup().visible().get()
        bis("the recipes") { "Kürbissuppe" in worte(a.findViewById(R.id.blatt_inhalt)) }
        assertEquals("some of it stands there", "Auf der Liste", rezept(a, "Waffeln").findViewById<TextView>(R.id.rezept_drauf).text.toString())
        assertEquals("3 Zutaten · für 2", rezept(a, "Kürbissuppe").findViewById<TextView>(R.id.rezept_unter).text.toString())
        assertEquals(View.GONE, rezept(a, "Omas Trick").findViewById<View>(R.id.rezept_drauf).visibility)
        netzWeg()
        rezept(a, "Kürbissuppe").findViewById<View>(R.id.rezept_drauf).performClick()
        assertEquals(listOf("1 Kürbis", "2 Zwiebeln", "200 ml Sahne"), zeilen().filter { it.herkunft == "Kürbissuppe" }.map { it.text })
        assertEquals("Auf der Liste", rezept(a, "Kürbissuppe").findViewById<TextView>(R.id.rezept_drauf).text.toString())
        assertEquals("Zutaten für „Kürbissuppe“ stehen auf der Liste", a.findViewById<TextView>(R.id.leiste_text).text.toString())
        a.findViewById<View>(R.id.leiste_zurueck).performClick()
        assertTrue(zeilen().none { it.herkunft == "Kürbissuppe" })
        assertEquals("Auf die Liste", rezept(a, "Kürbissuppe").findViewById<TextView>(R.id.rezept_drauf).text.toString())
        a.findViewById<EditText>(R.id.such_feld).setText("waff")
        assertTrue("Kürbissuppe" !in worte(a.findViewById(R.id.blatt_inhalt)))
        a.findViewById<EditText>(R.id.such_feld).setText("Sushi")
        assertTrue("Nichts gefunden für „Sushi“. Ein Stück vom Wort reicht." in worte(a.findViewById(R.id.blatt_inhalt)))
        a.findViewById<View>(R.id.einkauf_reiter_liste).performClick()
        assertTrue(a.isFinishing)
    }

    @Test
    fun aNewPairingKeepsWhatWaitsAndForgetsTheLists() {
        Nachtrag.abgleichen(ctx())
        EinkaufStore.aendern(ctx(), listOf(dazu("Brot")))
        EinkaufStore.neuGekoppelt(ctx())
        assertNull("perhaps somebody else's phone now", EinkaufStore.einkauf(ctx()))
        assertEquals(1, EinkaufStore.wartet(ctx()).size)
        koppeln("https://woanders.example")
        assertEquals("never to another Homes", 0, EinkaufStore.wartet(ctx()).size)
        koppeln(hier)
        EinkaufStore.clear(ctx())
        assertEquals("unpaired: gone", 0, EinkaufStore.wartet(ctx()).size)
    }

    @Test
    fun aStrangeAnswerSettlesNothing() {
        assertNull(EinkaufClient.Antwort(200, "<html>Bitte anmelden</html>").body)
        assertNull(EinkaufClient.Antwort(502, "Bad Gateway").body)
        assertTrue(EinkaufClient.Antwort(200, "<html></html>").getan.isEmpty())
        assertEquals(50, Aenderung.kennung().length)
    }
}

/** Einkauf on a phone, demo data only: with a net, and without one with something waiting. Into `build/widget-preview/einkauf-<name>.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class EinkaufPreviewTest {

    private val homes = EinkaufHomes()
    private val server = MockWebServer().apply { dispatcher = homes }

    @Before
    fun auf() {
        EinkaufStore.clear(ctx())
        server.start()
        koppeln(server.url("/").toString().trimEnd('/'))
        homes.listen.getValue("einkauf") += listOf(
            EinkaufHomes.Z("eier-0004", "10 Eier", "Waffeln", false), EinkaufHomes.Z("kaffee-05", "Kaffee", null, false), EinkaufHomes.Z("tomaten-6", "Tomaten", "Pizza", true),
        )
        Nachtrag.abgleichen(ctx())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        EinkaufStore.clear(ctx())
    }

    @Test
    fun drawTheList() {
        val a = Robolectric.buildActivity(EinkaufActivity::class.java).setup().visible().get()
        bis("drawn") { offen(a).childCount == 4 }
        malen(a, "liste")
    }

    /** Owner, 2026-12-26: in the shop only the list stays while reading on. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun theHeadGivesWayInTheShop() {
        homes.listen.getValue("einkauf") += listOf("Butter", "Äpfel", "Bananen", "Joghurt", "Nudeln", "Reis", "Zwiebeln", "Käse", "Spülmittel", "Brot").mapIndexed { i, w -> EinkaufHomes.Z("mehr-000$i", w, null, false) }
        Nachtrag.abgleichen(ctx())
        val a = Robolectric.buildActivity(EinkaufActivity::class.java).setup().visible().get()
        bis("drawn") { offen(a).childCount == 14 }
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.einkauf_kopf).visibility)
        malen(a, "platz-ruhe")
        val oben = a.findViewById<com.google.android.material.appbar.AppBarLayout>(R.id.einkauf_oben)
        assertTrue("the large head gives way", oben.totalScrollRange > 0)
        oben.setExpanded(false, false)
        (offen(a).parent.parent as View).scrollBy(0, 300)
        bis("small") { oben.bottom == oben.height - oben.totalScrollRange }
        repeat(5) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() }
        malen(a, "platz-weiter")
    }

    @Test
    fun drawTheRecipes() {
        val a = Robolectric.buildActivity(RezepteActivity::class.java).setup().visible().get()
        bis("drawn") { "Kürbissuppe" in worte(a.findViewById(R.id.blatt_inhalt)) }
        malen(a, "rezepte", R.id.blatt_root)
    }

    @Test
    fun drawTheListWithoutANet() {
        server.shutdown()
        val a = Robolectric.buildActivity(EinkaufActivity::class.java).setup().visible().get()
        a.findViewById<EditText>(R.id.einkauf_feld).setText("Butter")
        a.findViewById<View>(R.id.einkauf_dazu).performClick()
        offen(a).getChildAt(1).findViewById<View>(R.id.zeile_weg).performClick()
        bis("said") { stand(a) == "Ohne Netz – wird nachgetragen" }
        malen(a, "ohne-netz")
    }

    private fun malen(a: android.app.Activity, name: String, root: Int = R.id.einkauf_root) {
        val d = a.resources.displayMetrics.density
        val w = (a.resources.configuration.screenWidthDp * d).toInt()
        val h = (a.resources.configuration.screenHeightDp * d).toInt()
        val v = a.findViewById<View>(root)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(a.getColor(R.color.gestaltung_bg).takeIf { it != 0 } ?: Color.BLACK)
        v.draw(Canvas(bmp))
        listOfNotNull(File(RepoFiles.root, "app/build/widget-preview"), System.getenv("WIDGET_PREVIEW_DIR")?.let(::File)).forEach { dir ->
            dir.mkdirs()
            File(dir, "einkauf-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
