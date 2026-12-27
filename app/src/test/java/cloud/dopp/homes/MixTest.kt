package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.hoeren.BandActivity
import cloud.dopp.homes.hoeren.BandsActivity
import cloud.dopp.homes.hoeren.MixActivity
import cloud.dopp.homes.hoeren.Verlauf
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** „Neue Bands entdecken“ and „Was magst du?“ against Homes' answers (homes `internal/pages/musik_mix_app.go`); invented bands only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class MixTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var antwort = WAHL

    @Volatile private var code = 200
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += "${request.method} ${request.path} ${request.body.clone().readUtf8()}".trim()
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"$NEIN"}""")
                return MockResponse().setBody(if (request.method == "POST") nachher(JSONObject(request.body.clone().readUtf8())) else antwort)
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

    private fun wurzel(a: Activity): View = a.findViewById(R.id.blatt_root)

    private fun <T : Activity> auf(k: Class<T>, i: Intent, wort: String): T =
        Robolectric.buildActivity(k, i).setup().visible().get().also { a -> bis("drawn") { wort in worte(wurzel(a)) } }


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

    /** What Homes answers to a POST: a tap turns the band, „mischen“ makes the mix. */
    private fun nachher(was: JSONObject): String {
        val o = JSONObject(antwort)
        when (was.getString("tun")) {
            "band" -> o.getJSONArray("bands").let { b -> (0 until b.length()).map(b::getJSONObject).first { it.getString("name") == was.getString("name") }.let { it.put("mag", !it.optBoolean("mag")) } }
            "mischen" -> return MIX.also { antwort = it }
            "wunsch" -> return JSONObject(BAND).put("satz", "Steht auf der Wunschliste.").toString()
            "nein" -> o.put("satz", "Gemerkt: Moosgarten kommt nicht mehr.")
            "verlauf" -> o.put("verlauf", "1 Lied von 1 Band")
        }
        antwort = JSONObject(o.toString()).apply { remove("satz") }.toString()
        return o.toString()
    }

    private fun posts() = gefragt.filter { it.startsWith("POST") }.map { it.substringAfter("/napi/mix ") }

    @Test
    fun whoWasNeverAskedIsAskedFirst() {
        val a = auf(MixActivity::class.java, Intent(ctx(), MixActivity::class.java), "Dein Mix")
        assertEquals(BandsActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    /** Tapped fast one after the other: each shows at once and none is lost; „Fertig“ waits for the last. */
    @Test
    fun bandsAreTappedAndMixed() {
        val a = auf(BandsActivity::class.java, Intent(ctx(), BandsActivity::class.java), "Glasperlen")
        malen(wurzel(a), "bands")
        assertTrue("Ohne Auswahl weiter" in worte(wurzel(a)))
        tippen(wurzel(a), "Glasperlen")
        tippen(wurzel(a), "Die Kieselsteine")
        assertTrue("at once: ${worte(wurzel(a))}", "Fertig · 2 Bands" in worte(wurzel(a)))
        tippen(wurzel(a), "Fertig · 2 Bands")
        bis("mixed") { a.isFinishing }
        assertEquals(listOf("""{"tun":"band","name":"Glasperlen"}""", """{"tun":"band","name":"Die Kieselsteine"}""", """{"tun":"mischen"}"""), posts())
    }

    @Test
    fun theFieldNarrowsAndItsPlusLooksUp() {
        val a = auf(BandsActivity::class.java, Intent(ctx(), BandsActivity::class.java), "Glasperlen")
        val feld = a.findViewById<EditText>(R.id.such_feld)
        feld.setText("kies")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Die Kieselsteine" in worte(wurzel(a)) && "Glasperlen" !in worte(wurzel(a)))
        feld.setText("Neue Band")
        a.findViewById<View>(R.id.such_dazu).performClick()
        bis("looked up") { posts() == listOf("""{"tun":"suchen","name":"Neue Band"}""") && feld.text.isEmpty() }
        code = 409
        feld.setText("Gibtsnicht")
        a.findViewById<View>(R.id.such_dazu).performClick()
        bis("refused in Homes' words") { NEIN in worte(wurzel(a)) }
        assertEquals("what was typed stays", "Gibtsnicht", feld.text.toString())
    }

    @Test
    fun theMixAndTheBandsToFind() {
        antwort = MIX
        val a = auf(MixActivity::class.java, Intent(ctx(), MixActivity::class.java), "Moosgarten")
        malen(wurzel(a), "mix")
        assertEquals("new ones before those one has", true, worte(wurzel(a)).run { indexOf("Neu für dich") < indexOf("Habt ihr schon") })
        tippen(wurzel(a), "40 Lieder")
        malen(blatt(), "mix-blatt")
        tippen(blatt(), "Nicht mehr erneuern")
        bis("off") { posts() == listOf("""{"tun":"aus"}""") }
        tippen(wurzel(a), "Moosgarten")
        assertEquals(BandActivity::class.java.name, shadowOf(a).nextStartedActivity.component?.className)
    }

    @Test
    fun chartsAndNewRecordsAreWishedWithATap() {
        antwort = MIX
        val a = auf(MixActivity::class.java, Intent(ctx(), MixActivity::class.java), "Charts in Deutschland")
        assertTrue("5. Hit 5" in worte(wurzel(a)) && "6. Hit 6" !in worte(wurzel(a)))
        tippen(wurzel(a), "Alle zeigen (50)")
        assertTrue("50. Hit 50" in worte(wurzel(a)))
        tippen(wurzel(a), "6. Hit 6")
        bis("wished") { "Steht auf der Wunschliste." in worte(wurzel(a)) }
        assertEquals("""{"tun":"wunsch","id":"c6"}""", posts().single())
    }

    @Test
    fun aSongIsWishedAndABandRefused() {
        antwort = BAND
        val a = auf(BandActivity::class.java, BandActivity.intent(ctx(), "b 1"), "Moosgarten")
        malen(wurzel(a), "band")
        assertTrue("$gefragt", gefragt.first().startsWith("GET /napi/mix?id=b+1"))
        tippen(wurzel(a), "Lied im Regen")
        bis("wished") { "Steht auf der Wunschliste." in worte(wurzel(a)) }
        assertEquals("""{"tun":"wunsch","id":"b 1","name":"Lied im Regen"}""", posts().single())
        bis("quiet") { gefragt.last().startsWith("GET") }
        tippen(wurzel(a), "Nicht meins")
        bis("back, and said there") { a.isFinishing }
        assertEquals("Gemerkt: Moosgarten kommt nicht mehr.", shadowOf(a).resultIntent.getStringExtra(BandActivity.SATZ))
    }

    // --- Google's export ---------------------------------------------------------------

    private fun lied(titel: String, kanal: String, zeit: String, kopf: String = "YouTube Music") =
        """{"header":"$kopf","title":"$titel","titleUrl":"https://example.org","subtitles":[{"name":"$kanal","url":"x"},{"name":"zweiter"}],"time":"$zeit","products":["YouTube"]}"""

    private fun zip(vararg dateien: Pair<String, String>) = ByteArrayOutputStream().also { aus ->
        ZipOutputStream(aus).use { z -> dateien.forEach { (name, text) -> z.run { putNextEntry(ZipEntry(name)); write(text.toByteArray()); closeEntry() } } }
    }.toByteArray()

    private fun lesen(b: ByteArray) = Verlauf.lesen(b.inputStream().buffered())

    /** Each song once, how often and when last; no other video, no other file of the export. */
    @Test
    fun theHistoryIsReadOutOfTheExport() {
        val liste = listOf(lied("A", "Neu - Topic", "2026-05-01T10:00:00.123Z"), lied("A", "Neu - Topic", "2026-05-02T10:00:00Z"), lied("Video", "Kanal", "2026-05-02T10:00:00Z", "YouTube"), """{"header":"YouTube Music","title":"ohne Kanal"}""").joinToString(",", "[", "]")
        val b = zip("Takeout/Fotos/bild.json" to "[$liste]", "Takeout/YouTube und YouTube Music/abos.json" to "{}", "Takeout/YouTube und YouTube Music/Verlauf/Wiedergabeverlauf.json" to liste)
        listOf(b, liste.toByteArray()).forEach {
            val l = (lesen(it) as Verlauf.Fund.Lieder).lieder
            assertEquals("""[{"Titel":"A","Kanal":"Neu - Topic","Mal":2,"Zuletzt":1777716000}]""", l.toString())
        }
    }

    @Test
    fun aFileWithoutAHistorySaysWhatToDo() {
        fun warum(b: ByteArray) = (lesen(b) as Verlauf.Fund.Nichts).warum
        assertEquals(R.string.verlauf_webseite, warum(zip("Takeout/YouTube und YouTube Music/Verlauf/Wiedergabeverlauf.html" to "<html>")))
        assertEquals(R.string.verlauf_leer, warum(zip("Takeout/YouTube und YouTube Music/abos.json" to "[]")))
        assertEquals(R.string.verlauf_leer, warum("kein JSON".toByteArray()))
    }

    private fun malen(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b).apply { drawColor(ctx().getColor(R.color.gestaltung_bg)) })
        File("build/widget-preview").apply { mkdirs() }.resolve("mix-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val NEIN = "Das ging nicht, hier steht warum."
        const val WAHL = """{"gefragt":false,"an":false,"lieder":0,"bands":[{"name":"Glasperlen"},{"name":"Die Kieselsteine"},{"name":"Nordlicht Kapelle"},{"name":"Papierflieger und die langen Schatten"},{"name":"Blechdach"}],"vorschlaege":[]}"""
        val MIX = """{"gefragt":true,"an":true,"lieder":40,"wann":"neu am Montag, 28.12.","bands":[{"name":"Glasperlen","mag":true},{"name":"Die Kieselsteine","mag":true}],"vorschlaege":[{"id":"b2","name":"Blechdach","da":true,"text":"weil du Glasperlen magst"},{"id":"b 1","name":"Moosgarten","text":"weil du Glasperlen und Die Kieselsteine magst"}],"neuheiten":[{"id":"r1","name":"Frisch gepresst","text":"Glasperlen · Album · 18.12.","wunsch":true}],"charts":[${(1..50).joinToString(",") { """{"id":"c$it","name":"Hit $it","text":"Band $it","wunsch":true}""" }}]}"""
        const val BAND = """{"gefragt":true,"an":true,"lieder":40,"bands":[],"vorschlaege":[],"band":{"id":"b 1","name":"Moosgarten","text":"Passt zu Glasperlen und Die Kieselsteine","lieder":["Lied im Regen","Zweites Lied"],"wunsch":true}}"""
    }
}
