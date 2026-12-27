package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.dokumente.DokumenteActivity
import cloud.dopp.homes.energie.BalkenAnsicht
import cloud.dopp.homes.energie.EnergieActivity
import cloud.dopp.homes.notizen.Entwurf
import cloud.dopp.homes.notizen.NotizActivity
import cloud.dopp.homes.notizen.NotizenActivity
import cloud.dopp.homes.ui.ShareActivity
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Notizen, Dokumente and Energie against Homes' answers (homes `internal/pages/…_app.go`); invented contents only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class SeitenTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    /** The answer to the next write, else the fitting one. */
    @Volatile private var nein: MockResponse? = null

    @Volatile private var stand = "s1"

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val was = request.body.readUtf8()
                gefragt += "${request.method} ${request.path} $was".trim()
                val url = request.requestUrl!!
                if (request.method == "POST") nein?.let { return it }
                return MockResponse().setBody(
                    when (url.encodedPath) {
                        "/napi/notizen" -> if (request.method == "POST") getan(JSONObject(was)) else url.queryParameter("name")?.let(::notiz) ?: notizen(url.queryParameter("q"))
                        "/napi/dokumente" -> dokumente(url.queryParameter("q"), url.queryParameter("typ"), if (was.isEmpty()) url.queryParameter("tut") else "start")
                        "/napi/energie" -> energie(url.queryParameter("zeitraum")!!)
                        else -> return MockResponse().setResponseCode(404)
                    },
                )
            }
        }
    }

    private fun notizen(q: String?) = if (q == null) {
        """{"notizen":[{"name":"n/garten.md","titel":"Gartenplan","text":"Beete im Frühjahr, Kompost umsetzen","art":"notiz"},
            {"name":"n/pfannkuchen.md","titel":"Pfannkuchen","text":"Rezept · 4 Zutaten","art":"rezept"},
            {"name":"n/pack.md","titel":"Packliste Hütte","text":"Schlafsack, Stirnlampe, Karten","art":"notiz"}],
            "tags":["haushalt","reisen"],"weg":[{"id":"k9","titel":"Alte Liste","text":"bis 12.1."}]}"""
    } else {
        """{"suche":"$q","notizen":[{"name":"n/garten.md","titel":"Gartenplan","text":"… der Kompost kommt nach hinten …","art":"notiz"}]}"""
    }

    /** What the note holds: Homes keeps what is saved. */
    @Volatile private var garten = "Kompost umsetzen"

    private fun notiz(name: String) = if ("pfann" in name) {
        """{"name":"$name","titel":"Pfannkuchen","art":"rezept","text":"## Zutaten\n- 250 g Mehl","stand":"$stand","quelle":"https://rezepte.example.org/pfannkuchen","rezept":{"portionen":4,"zutaten":["250 g Mehl","3 Eier"]},
            "html":"<h2>Zutaten</h2><ul><li>250 g Mehl</li><li>3 Eier</li><li>500 ml Milch</li><li>1 Prise Salz</li></ul><h2>So geht es</h2><ol><li>Alles glatt rühren und eine halbe Stunde stehen lassen.</li><li>In der heißen Pfanne dünn ausbacken.</li></ol>"}"""
    } else {
        """{"name":"$name","titel":"Gartenplan","art":"notiz","text":"$garten","html":"<p>$garten</p>","stand":"$stand","tags":["haushalt","garten"]}"""
    }

    private fun getan(b: JSONObject): String = when (b.getString("tun")) {
        "loeschen" -> JSONObject(notizen(null)).put("satz", "Gelöscht.").put("korb", "k1").toString()
        "neu" -> JSONObject(notiz("n/neu.md")).put("titel", b.getString("titel")).put("text", b.getString("text")).put("html", "<p>${b.getString("text")}</p>").toString()
        else -> {
            garten = b.optString("text")
            stand = "s2"
            notiz(b.optString("name"))
        }
    }

    private fun dokumente(q: String?, typ: String?, tut: String?): String {
        val scan = if (tut == null) """{"titel":"Der Scanner ist bereit","tun":[{"wort":"Stapel scannen","tun":"start"}],"eins":true}"""
        else """{"titel":"Scannt …","text":"3 Seiten bis jetzt","laeuft":true}"""
        if (q != null || typ != null) return """{"suche":"${q.orEmpty()}","dokumente":[{"titel":"Rechnung Zimmerei Holzmann","text":"März 2026","link":"https://akten.example.org/documents/7/"}]}"""
        return """{"dokumente":[{"titel":"Rechnung Zimmerei Holzmann","text":"Zimmerei Holzmann · abgelegt heute","link":"https://akten.example.org/documents/7/"},
            {"titel":"Beitragsbescheid Musikschule","text":"Musikschule · abgelegt gestern","link":"https://akten.example.org/documents/8/"}],
            "teile":[{"titel":"Bereiche","wahl":[{"wort":"Haus","feld":"bereich","wert":"3"}]},{"titel":"Arten","wahl":[{"wort":"Rechnungen","feld":"typ","wert":"5"},{"wort":"Verträge","feld":"typ","wert":"6"}]}],
            "ablegen":true,"scan":$scan${if (tut == null) "" else ""","tut":"start","seit":1766740000"""}}"""
    }

    private fun energie(z: String): String {
        val fluss = { titel: String, e: String ->
            """{"titel":"$titel","knoten":[{"id":"solar","zahl":"3,2 $e","text":"Solar erzeugt"},{"id":"haus","zahl":"1,1 $e","text":"Haus verbraucht"},
              {"id":"netz","zahl":"0,9 $e","text":"ins Netz"},{"id":"akku","zahl":"1,2 $e","text":"Akku lädt","voll":74}],
              "wege":[{"von":"solar","nach":"haus","teil":0.9},{"von":"solar","nach":"netz","teil":0.7},{"von":"solar","nach":"akku","teil":1}]"""
        }
        val balken = (0 until if (z == "tag") 24 else 7).joinToString(",") { i ->
            val sonne = maxOf(0.0, 3.0 - (i - 12) * (i - 12) / 12.0)
            val dazu = if (z == "tag" && i > 15) ""","geschaetzt":{"solar":0.6}""" else ""
            val alt = if (z == "woche") ""","vorjahr":${1 + i / 4.0}""" else ""
            """{"kurz":"${if (z != "tag") "Tag" else if (i % 6 == 0) "$i" else ""}","lang":"$i–${i + 1} Uhr","haus":"0,9 kWh verbraucht · 0,6 selbst erzeugt","dinge":"Waschmaschine 0,5 kWh","kwh":{"solar":$sonne,"bezug":0.5,"einsp":${sonne / 3}}$dazu$alt}"""
        }
        return """{"jetzt":${fluss("Gerade jetzt", "kW")}},"zeitraum":"$z","titel":"Heute, Stunde für Stunde","summe":${fluss("Heute bis jetzt", "kWh")},"autarkie":"82 %"},
            "balken":[$balken],"wahl":2,"heute":${if (z == "tag") 15.4 else -1},"vergleich":[{"titel":"Diese Woche","zeilen":[{"name":"Erzeugt","zahl":"41 kWh","gegen":"+12 % · besser","gut":true},{"name":"Netzbezug","zahl":"9 kWh","gegen":"+4 % · mehr","gut":false}]}]}"""
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        Vorrat.leeren(ctx())
        Entwurf.leeren(ctx())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
        Vorrat.leeren(ctx())
        Entwurf.leeren(ctx())
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt")
    }

    private fun warten() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))

    private fun <A : ComponentActivity> auf(art: Class<A>, wort: String, i: Intent = Intent(ctx(), art)): A =
        Robolectric.buildActivity(art, i).also { seite = it }.setup().visible().get().also { a -> bis("drawn $wort") { worte(root(a)).any { wort in it } } }

    /** The screen goes and comes. */
    private fun wieder() = seite!!.pause().resume().also { shadowOf(Looper.getMainLooper()).idle() }

    private var seite: ActivityController<*>? = null

    private fun root(a: Activity): View = a.findViewById(R.id.blatt_root)

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }

    private fun worte(v: View) = texte(v).map { it.text.toString() }

    private fun tippen(v: View, wort: String) {
        var ziel: View? = texte(v).last { it.text.toString() == wort }
        while (ziel != null && !ziel.hasOnClickListeners()) ziel = ziel.parent as? View
        ziel!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun posts() = gefragt.filter { it.startsWith("POST") }

    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    private fun notizSeite(name: String?, wort: String) = auf(NotizActivity::class.java, wort, NotizActivity.intent(ctx(), name))

    @Test
    fun theFieldNarrowsAtOnceAndHomesFindsInside() {
        val a = auf(NotizenActivity::class.java, "Pfannkuchen")
        malen(a, "notizen")
        val feld = a.findViewById<EditText>(R.id.such_feld)
        feld.setText("kompost")
        assertTrue("known ones at once", "Sucht …" in worte(root(a)) && "Pfannkuchen" !in worte(root(a)))
        warten()
        bis("inside") { "… der Kompost kommt nach hinten …" in worte(root(a)) }
        assertTrue(gefragt.any { it == "GET /napi/notizen?q=kompost" })
        server.shutdown()
        feld.setText("pack")
        warten()
        assertTrue("without a net what the phone knows", "Packliste Hütte" in worte(root(a)))
        a.findViewById<View>(R.id.such_dazu).performClick()
        assertEquals("pack", shadowOf(a).nextStartedActivityForResult.intent.getStringExtra("titel"))
    }

    @Test
    fun aRecipeIsReadableAndKeepsTheScreenOn() {
        val a = notizSeite("n/pfannkuchen.md", "Pfannkuchen")
        malen(a, "rezept")
        val text = a.findViewById<TextView>(R.id.notiz_lesen).text.toString()
        assertTrue(text, "1. Alles glatt" in text && "2. In der" in text && "250 g Mehl" in text)
        assertTrue("Zur Webseite" in worte(root(a)))
        assertTrue(a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
    }

    @Test
    fun aTapWritesAndLeavingSaves() {
        val a = notizSeite("n/garten.md", "Gartenplan")
        a.findViewById<View>(R.id.notiz_lesen).performClick()
        val feld = a.findViewById<EditText>(R.id.notiz_text)
        assertTrue(feld.isShown)
        malen(a, "notiz-schreiben")
        feld.setText("Kompost ist fertig")
        a.onBackPressedDispatcher.onBackPressed()
        bis("saved") { "Kompost ist fertig" in worte(root(a)) && !feld.isShown }
        assertEquals("""{"tun":"speichern","name":"n\/garten.md","text":"Kompost ist fertig","stand":"s1"}""", posts().single().removePrefix("POST /napi/notizen "))
        assertFalse(a.isFinishing)
    }

    @Test
    fun whatIsWrittenWhileSavingIsNotLost() {
        val a = notizSeite("n/garten.md", "Gartenplan")
        a.findViewById<View>(R.id.notiz_lesen).performClick()
        val feld = a.findViewById<EditText>(R.id.notiz_text)
        feld.setText("Kompost")
        a.onBackPressedDispatcher.onBackPressed()
        feld.append(" ist fertig")
        bis("saved, still writing") { garten == "Kompost" && "Speichern" in worte(root(a)) }
        assertTrue(feld.isShown)
        assertEquals("Kompost ist fertig", feld.text.toString())
        a.onBackPressedDispatcher.onBackPressed()
        bis("the rest too") { garten == "Kompost ist fertig" && !feld.isShown }
    }

    @Test
    fun whatIsNotSavedStaysOnThePhone() {
        nein = MockResponse().setResponseCode(503)
        val a = notizSeite("n/garten.md", "Gartenplan")
        a.findViewById<View>(R.id.notiz_lesen).performClick()
        a.findViewById<EditText>(R.id.notiz_text).setText("Nur hier")
        a.onBackPressedDispatcher.onBackPressed()
        bis("refused") { posts().size == 1 && "Speichern" in worte(root(a)) }
        assertFalse(a.isFinishing)
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue("the next back leaves", a.isFinishing)
        wieder()
        nein = null
        val b = auf(NotizActivity::class.java, "Nur hier", NotizActivity.intent(ctx(), "n/garten.md"))
        tippen(root(b), "Speichern")
        bis("saved") { posts().size == 2 && Entwurf.lies(ctx(), "n/garten.md") == null }
    }

    @Test
    fun somebodyElsesChangeIsNeverOverwritten() {
        val a = notizSeite("n/garten.md", "Gartenplan")
        a.findViewById<View>(R.id.notiz_lesen).performClick()
        a.findViewById<EditText>(R.id.notiz_text).setText("Meins")
        stand = "s9"
        wieder()
        bis("said") { "Als neue Notiz speichern" in worte(root(a)) }
        malen(a, "notiz-anders")
        tippen(root(a), "Als neue Notiz speichern")
        bis("beside it") { posts().size == 1 }
        val b = JSONObject(posts().single().removePrefix("POST /napi/notizen "))
        assertEquals("neu Meins", b.getString("tun") + " " + b.getString("text"))
        assertNull(b.opt("stand"))
    }

    @Test
    fun aSubjectFindsItsNotesAndTheDeletedComeBackLater() {
        val a = auf(NotizenActivity::class.java, "Themen")
        tippen(root(a), "#reisen")
        warten()
        bis("asked") { gefragt.any { it == "GET /napi/notizen?q=%23reisen" } }
        a.findViewById<EditText>(R.id.such_feld).setText("")
        tippen(root(a), "Zurückholen")
        bis("back") { posts().any { "zurueckholen" in it && "k9" in it } }
    }

    @Test
    fun subjectsAreWrittenWithTheNote() {
        val a = notizSeite("n/garten.md", "Gartenplan")
        assertTrue("#haushalt #garten" in worte(root(a)))
        a.findViewById<View>(R.id.notiz_lesen).performClick()
        val feld = a.findViewById<EditText>(R.id.notiz_themen)
        assertEquals("haushalt, garten", feld.text.toString())
        feld.setText("garten")
        a.onBackPressedDispatcher.onBackPressed()
        bis("saved") { posts().size == 1 && !feld.isShown }
        assertEquals("garten", JSONObject(posts().single().removePrefix("POST /napi/notizen ")).getString("tags"))
    }

    @Test
    fun aDeletedNoteComesBack() {
        val a = notizSeite("n/garten.md", "Gartenplan")
        tippen(root(a), "Löschen")
        bis("gone") { a.isFinishing }
        assertEquals("k1", shadowOf(a).resultIntent.getStringExtra("korb"))
        val l = auf(NotizenActivity::class.java, "Gartenplan")
        l.findViewById<View>(R.id.such_dazu).performClick()
        shadowOf(l).receiveResult(shadowOf(l).nextStartedActivityForResult.intent, Activity.RESULT_OK, shadowOf(a).resultIntent)
        bis("offered") { "Rückgängig" in worte(root(l)) }
        tippen(root(l), "Rückgängig")
        bis("back") { posts().any { "zurueckholen" in it && "k1" in it } }
    }

    @Test
    fun documentsAreFoundNarrowedAndScanned() {
        val a = auf(DokumenteActivity::class.java, "Musikschule")
        malen(a, "dokumente")
        assertFalse("a scanner that only waits says nothing", "Der Scanner ist bereit" in worte(root(a)))
        tippen(root(a), "Rechnungen")
        val eng = shadowOf(a).nextStartedActivity
        val b = Robolectric.buildActivity(DokumenteActivity::class.java, eng).setup().visible().get()
        bis("narrowed") { "März 2026" in worte(root(b)) }
        assertTrue(gefragt.any { it == "GET /napi/dokumente?typ=5" })
        a.findViewById<View>(R.id.such_dazu).performClick()
        malenBlatt("dokumente-dazu")
        tippen(blatt(), "Stapel scannen: ein Dokument")
        tippen(blatt(), "Nur ich")
        bis("scans") { "Scannt …" in worte(root(a)) }
        assertEquals("""POST /napi/dokumente {"tun":"start","wie":"eins","fuer":"mich"}""", posts().single())
        bis("asked with it") { gefragt.any { it == "GET /napi/dokumente?tut=start&seit=1766740000" } }
        assertFalse(ShareActivity::class.java.name == shadowOf(a).peekNextStartedActivity()?.component?.className)
    }

    @Test
    fun energyShowsNowAndAnotherTimeAndSaysTheChosenBar() {
        val a = auf(EnergieActivity::class.java, "Heute, Stunde für Stunde")
        malen(a, "energie")
        val balken = a.findViewById<BalkenAnsicht>(R.id.energie_balken)
        assertEquals("2–3 Uhr", a.findViewById<TextView>(R.id.energie_wann).text)
        balken.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, balken.width - 1f, 10f, 0))
        assertEquals("23–24 Uhr", a.findViewById<TextView>(R.id.energie_wann).text)
        tippen(root(a), "Woche")
        bis("a week") { gefragt.any { "zeitraum=woche" in it } && "Strich: Vorjahr" in worte(root(a)) }
        malen(a, "energie-woche")
        assertTrue("82 % ohne Strom aus dem Netz" in worte(root(a)))
    }

    private fun malen(a: Activity, name: String) = root(a).let { v ->
        val d = v.resources.displayMetrics.density
        val w = (411 * d).toInt()
        val hoch = views(v.findViewById(R.id.blatt_inhalt)).first().height + 260 * d
        malen(v, name, w, maxOf(891 * d, hoch).toInt())
    }

    private fun malenBlatt(name: String) = warten().let { blatt() }.let { malen(it, name, (411 * it.resources.displayMetrics.density).toInt(), it.height.coerceAtLeast(1)) }

    private fun malen(v: View, name: String, w: Int, h: Int) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(v.context.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "seite-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
