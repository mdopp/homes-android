package cloud.dopp.homes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import cloud.dopp.homes.ui.Kopf
import com.google.android.material.appbar.AppBarLayout
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.energie.BalkenAnsicht
import cloud.dopp.homes.energie.EnergieActivity
import cloud.dopp.homes.energie.HausAnsicht
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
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

/** Energie against Homes' answer (homes `internal/pages/energie_app.go`), as the approved sketch draws it; every number is invented. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class EnergieTest {
    private enum class Wann { MITTAG, NACHT, LEER, ALT }

    @Volatile private var wann = Wann.MITTAG

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.requestUrl!!.encodedPath == "/napi/energie") MockResponse().setBody(energie(request.requestUrl!!.queryParameter("zeitraum")!!).toString()) else MockResponse().setResponseCode(404)
        }
    }

    /** As a house with a battery: a third of what stayed of the sun went through it. */
    private fun menge(solar: Double, bezug: Double, einsp: Double): JSONObject {
        val akku = (solar - einsp).coerceAtLeast(0.0) / 3
        return JSONObject(mapOf("solar" to (solar - einsp).coerceAtLeast(0.0) - akku, "akku" to akku, "bezug" to bezug, "geladen" to akku, "einsp" to einsp))
    }

    private fun balken(kurz: String, satz: String, kwh: JSONObject?, dazu: Map<String, Any?> = emptyMap()) = JSONObject(mapOf("kurz" to kurz, "satz" to satz, "kwh" to (kwh ?: JSONObject()))).apply {
        if (kwh != null) put("woher", "0,6 von der Sonne · 0,2 aus dem Netz").put("dinge", "Waschmaschine 0,5 kWh · Rest 0,3 kWh")
        dazu.forEach { (k, w) -> put(k, w) }
    }

    private fun jetzt(): JSONObject {
        fun k(id: String, zahl: String, watt: Double, voll: Int? = null) = JSONObject(mapOf("id" to id, "zahl" to zahl, "text" to id)).put("voll", voll).apply { if (wann != Wann.ALT) put("watt", watt) }
        return if (wann == Wann.NACHT || wann == Wann.LEER) {
            JSONObject(mapOf("satz" to "Der Akku trägt das Haus", "nacht" to true)).put("knoten", JSONArray(listOf(k("solar", "0 W", 0.0), k("haus", "310 W", 310.0), k("netz", "50 W", 50.0), k("akku", "260 W", 260.0, 48))))
        } else {
            JSONObject().put("satz", if (wann == Wann.ALT) null else "Die Sonne schafft alles").put("knoten", JSONArray(listOf(k("solar", "4,2 kW", 4200.0), k("haus", "900 W", 900.0), k("netz", "1,5 kW", -1500.0), k("akku", "1,8 kW", -1800.0, 64))))
        }
    }

    private fun summe(eigen: Int, haus: Double, solar: Double, bezug: Double, einsp: Double) = JSONObject(mapOf("titel" to "", "knoten" to JSONArray(), "eigen" to eigen))
        .put("kwh", menge(solar, bezug, einsp).put("haus", haus)).put("dinge", "Wärmepumpe 4,2 kWh · Trockner 1,8 kWh · Kühlschrank 0,9 kWh")

    private fun energie(z: String): JSONObject {
        val o = JSONObject(mapOf("jetzt" to jetzt(), "zeitraum" to z, "wahl" to 2, "heute" to -1))
        if (wann == Wann.LEER) return o.put("hinweis", "Für diesen Zeitraum gibt es noch keine Werte.")
        when (z) {
            "tag" -> tag(o)
            "woche" -> o.put("titel", "Die letzten sieben Tage").put("summe", summe(81, 98.0, 131.0, 18.6, 51.6)).put(
                "balken",
                JSONArray(listOf("Mi" to 22.0, "Do" to 9.0, "Fr" to 14.0, "Sa" to 25.0, "So" to 24.0, "Mo" to 21.0, "Di" to 16.0).map { (t, s) -> balken(t, "$t: 14 kWh verbraucht", menge(s, 30 / s, s * 0.4)) }),
            )
            "monat" -> o.put("titel", "September 2026").put("heute", 17.5).put("summe", summe(84, 212.0, 330.0, 34.0, 152.0)).put(
                "balken",
                JSONArray((0 until 30).map { i ->
                    val s = 12.0 + 9 * kotlin.math.sin(i * 1.7) + 2 * kotlin.math.cos(i * 0.6)
                    balken(if (i % 7 == 0) "${i + 1}" else "", "${i + 1}. September: 12 kWh verbraucht", menge(s, 2.0, s * 0.45).takeIf { i < 18 }, mapOf("vorjahr" to 16.0 + 4 * kotlin.math.cos(i.toDouble()), "geschaetzt" to menge(14.0, 2.4, 6.0).takeIf { i >= 18 }))
                }),
            ).put("gegen", gegen(z))
            else -> o.put("titel", "Das Jahr 2026").put("heute", 8.6).put("summe", summe(77, 2870.0, 4290.0, 660.0, 2080.0)).put(
                "balken",
                JSONArray(JAHR.mapIndexed { i, m ->
                    balken("JFMAMJJASOND"[i].toString(), "Juli: 347 kWh verbraucht", menge(m[0], m[1], m[2]).takeIf { i < 9 }, mapOf("vorjahr" to m[3], "geschaetzt" to menge(m[4], m[5], m[6]).takeIf { i >= 8 }))
                        .apply { if (i == 6) put("woher", "210 von der Sonne · 125 aus dem Akku · 12 aus dem Netz") }
                }),
            ).put("gegen", gegen(z))
        }
        if (wann == Wann.ALT) { // a box from before: none of the new fields
            o.remove("gegen")
            o.remove("gestern")
            o.getJSONObject("summe").run { listOf("eigen", "kwh", "dinge").forEach(::remove) }
        }
        return o
    }

    /** Midnight to midnight, yesterday behind it; at night nothing is measured yet. */
    private fun tag(o: JSONObject) {
        val bis = if (wann == Wann.NACHT) 0 else 13
        o.put("titel", "Heute, Stunde für Stunde").put("gestern", summe(92, 16.8, 25.3, 1.4, 9.9)).put(
            "balken",
            JSONArray((0 until 24).map { i ->
                balken(if (i % 6 == 0) "$i" else "", if (i < bis) "$i–${i + 1} Uhr: 0,8 kWh verbraucht" else "$i–${i + 1} Uhr gestern: 0,8 kWh verbraucht", menge(HEUTE[i], NETZ[i], EINSP[i]).takeIf { i < bis }, mapOf("gestern" to menge(GESTERN[i], NETZ[(i + 1) % 24], GESTERN_EINSP[i])))
            }),
        )
        if (bis > 0) o.put("summe", summe(86, 7.3, 11.6, 1.0, 2.6)) else o.put("hinweis", "Für diesen Zeitraum gibt es noch keine Werte.")
    }

    private fun gegen(z: String): JSONObject {
        fun r(id: String, satz: String, gut: Boolean?, ist: Double, rest: Double, vj: Double, vjRest: Double) =
            JSONObject(mapOf("id" to id, "satz" to satz, "ist" to ist, "rest" to rest, "vorjahr" to vj, "vorjahr_rest" to vjRest)).put("gut", gut)
        val zeilen = if (z == "jahr") {
            listOf(r("solar", "6 % mehr Sonne · besser", true, 4290.0, 720.0, 4040.0, 720.0), r("bezug", "14 % mehr · schlechter", false, 660.0, 540.0, 580.0, 540.0), r("einsp", "6 % mehr", null, 2080.0, 225.0, 1960.0, 225.0))
        } else {
            listOf(r("solar", "8 % weniger Sonne · schlechter", false, 318.0, 170.0, 346.0, 170.0), r("bezug", "11 % weniger · besser", true, 32.0, 29.0, 36.0, 29.0), r("einsp", "gleich viel", null, 148.0, 72.0, 148.0, 72.0))
        }
        return JSONObject(mapOf("jahr" to 2026, "text" to "Bis gestern gemessen, der Rest geschätzt wie im Vorjahr.")).put("zeilen", JSONArray(zeilen))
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
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
        Vorrat.leeren(ctx())
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was")
    }

    private fun seite(w: Wann): EnergieActivity {
        wann = w
        return Robolectric.buildActivity(EnergieActivity::class.java).setup().visible().get().also { a -> bis("drawn") { root(a).findViewById<View>(R.id.energie_haus) != null } }
    }

    private fun root(a: EnergieActivity): View = a.findViewById(R.id.blatt_root)

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun worte(a: EnergieActivity) = views(root(a)).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }.map { it.text.toString() }

    private fun zeit(a: EnergieActivity, id: Int, wort: String) {
        a.findViewById<View>(id).performClick()
        bis(wort) { wort in worte(a) }
    }

    private fun tippen(a: EnergieActivity, i: Int, von: Int) = a.findViewById<BalkenAnsicht>(R.id.energie_balken).run {
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { dispatchTouchEvent(MotionEvent.obtain(0, 0, it, (i + 0.5f) * width / von, 10f, 0)) }
    }

    private fun malen(a: EnergieActivity, name: String) {
        val v = root(a)
        val d = v.resources.displayMetrics.density
        val w = (411 * d).toInt()
        val h = maxOf(891 * d, a.findViewById<View>(R.id.blatt_inhalt).height + 130 * d).toInt()
        repeat(2) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
        }
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(v.context.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "energie-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun alle(art: String) {
        val a = seite(Wann.MITTAG)
        bis("the day") { "86 %" in worte(a) }
        malen(a, "tag$art")
        zeit(a, R.id.energie_woche, "81 %")
        malen(a, "woche$art")
        zeit(a, R.id.energie_monat, "84 %")
        malen(a, "monat$art")
        zeit(a, R.id.energie_jahr, "77 %")
        tippen(a, 6, 12)
        malen(a, "jahr$art")
        malen(seite(Wann.NACHT), "nacht$art")
        malen(seite(Wann.LEER), "leer$art")
    }

    /** By its icon the page starts as every other does: large, Homes and Energie; reading on, the light stays with the house (owner 2026-12-28). */
    @Test
    fun byItsIconItStartsLarge() {
        for ((w, name) in listOf(Wann.MITTAG to "gross", Wann.NACHT to "gross-nacht")) {
            Kopf.kommtVonAussen()
            val a = seite(w)
            val kopf = a.findViewById<Kopf>(R.id.blatt_titel)
            assertTrue(kopf.gross)
            bis("large") { kopf.height > 3 * kopf.minimumHeight }
            malen(a, name)
            val bar = a.findViewById<AppBarLayout>(R.id.blatt_oben)
            val b = (bar.layoutParams as CoordinatorLayout.LayoutParams).behavior as AppBarLayout.Behavior
            for ((teil, wie) in listOf(2 to "halb", 1 to "klein")) {
                b.topAndBottomOffset = -bar.totalScrollRange / teil
                bar.offsetTopAndBottom(0)
                bar.requestLayout()
                malen(a, "$name-$wie")
            }
        }
    }

    @Test fun asTheSketchInTheDark() = alle("")

    @Test
    @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun asTheSketchInTheLight() = alle("-hell")

    @Test
    fun theHouseIsSaidInWordsAndABarWhenTouched() {
        val a = seite(Wann.MITTAG)
        bis("the day") { "86 %" in worte(a) }
        assertEquals("4,2 kW von der Sonne. 900 W braucht das Haus. 1,5 kW ins Netz. 1,8 kW lädt 64 % voll", a.findViewById<HausAnsicht>(R.id.energie_haus).contentDescription)
        assertTrue("Am meisten verbraucht: Wärmepumpe 4,2\u00a0kWh · Trockner 1,8\u00a0kWh · Kühlschrank 0,9\u00a0kWh" in worte(a))
        tippen(a, 3, 24)
        assertTrue(worte(a).containsAll(listOf("3–4 Uhr: 0,8 kWh verbraucht", "0,6 von der Sonne · 0,2 aus dem Netz")))
        tippen(a, 20, 24)
        assertTrue("20–21 Uhr gestern: 0,8 kWh verbraucht" in worte(a))
        tippen(a, 20, 24)
        assertTrue("the same again: none", worte(a).any { it.startsWith("Am meisten") })
    }

    @Test
    fun beforeTodaysFirstValueTheNumbersAreYesterdays() {
        val a = seite(Wann.NACHT)
        bis("yesterday's") { "92 %" in worte(a) }
        assertTrue(worte(a).containsAll(listOf("16,8 kWh hat das Haus gestern verbraucht", "10,3 kWh", "aus dem Akku", "in den Akku", "gestern", "Gestern insgesamt")))
        assertFalse(worte(a).any { "noch keine Werte" in it })
    }

    @Test
    fun theYearStandsAgainstTheLastOne() {
        val a = seite(Wann.MITTAG)
        zeit(a, R.id.energie_jahr, "77 %")
        assertTrue(worte(a).containsAll(listOf("Gegen letztes Jahr", "Von der Sonne erzeugt", "6 % mehr Sonne · besser", "2025", "geschätzt", "Bis gestern gemessen, der Rest geschätzt wie im Vorjahr.")))
        assertEquals("2026: 4.290 Kilowattstunden bis gestern, geschätzt 5.010 im Ganzen. 2025: 4.040 bis zum selben Tag, 4.760 im Ganzen.", a.findViewById<View>(R.id.gegen_balken).contentDescription)
    }

    @Test
    fun aBoxFromBeforeStillShowsItsBars() {
        val a = seite(Wann.ALT)
        bis("the bars") { a.findViewById<View>(R.id.energie_balken) != null }
        assertFalse(worte(a).any { "%" in it })
        malen(a, "alte-box")
    }

    private companion object {
        val HEUTE = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.1, 0.6, 1.4, 2.3, 3.2, 3.9, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val EINSP = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.3, 0.9, 1.4, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        val NETZ = listOf(0.1, 0.1, 0.0, 0.2, 0.3, 0.2, 0.1, 0.1, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.1, 0.1)
        val GESTERN = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.1, 0.5, 1.3, 2.2, 3.1, 3.8, 4.1, 3.6, 2.9, 2.0, 1.1, 0.5, 0.1, 0.0, 0.0, 0.0, 0.0)
        val GESTERN_EINSP = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.3, 0.8, 1.3, 2.4, 2.2, 1.7, 0.9, 0.3, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)

        /** Sun, from the grid, into it; the year before; what the rest may bring of the three. */
        val JAHR = listOf(
            listOf(95.0, 260.0, 10.0, 345.0, 0.0, 0.0, 0.0), listOf(190.0, 185.0, 50.0, 335.0, 0.0, 0.0, 0.0), listOf(410.0, 95.0, 160.0, 460.0, 0.0, 0.0, 0.0),
            listOf(560.0, 45.0, 260.0, 625.0, 0.0, 0.0, 0.0), listOf(690.0, 20.0, 360.0, 626.0, 0.0, 0.0, 0.0), listOf(720.0, 14.0, 390.0, 702.0, 0.0, 0.0, 0.0),
            listOf(735.0, 12.0, 400.0, 711.0, 0.0, 0.0, 0.0), listOf(640.0, 18.0, 330.0, 595.0, 0.0, 0.0, 0.0), listOf(250.0, 11.0, 120.0, 473.0, 240.0, 12.0, 110.0),
            listOf(0.0, 0.0, 0.0, 360.0, 290.0, 70.0, 90.0), listOf(0.0, 0.0, 0.0, 310.0, 120.0, 190.0, 18.0), listOf(0.0, 0.0, 0.0, 338.0, 70.0, 268.0, 7.0),
        )
    }
}
