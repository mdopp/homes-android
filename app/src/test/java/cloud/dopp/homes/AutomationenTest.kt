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
import androidx.appcompat.widget.SwitchCompat
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.ausloeser.AusloeserActivity
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.kann.KannStore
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
import java.io.File
import java.util.Collections

/** Homes' answers for „Automationen“, as homes `internal/napi/ausloeser_automationen.go` gives them; demo names only. */
private class AutomationenHomes : Dispatcher() {
    val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile var schaltet = true

    @Volatile var liste = (1..8).joinToString(",") { i ->
        val name = listOf("Robert saugt werktags um 9", "Küchenlicht bei Bewegung", "Rollläden abends zu", "Flurlicht nachts gedimmt", "Heizung aus bei offenem Fenster", "Waschmaschine ist fertig", "Urlaub", "Alte Regel")[i - 1]
        """{"entity_id":"automation.a$i","id":"$i","name":"$name","an":${i != 7}${if (i < 7) ""","zuletzt_ms":${1_798_000_000_000 - i * 3_600_000L}""" else ""}${if (i == 8) ""","weg":true""" else ""}}"""
    }

    override fun dispatch(request: RecordedRequest): MockResponse {
        gefragt += "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
        return when (request.path) {
            "/napi/automationen" -> MockResponse().setBody("""{"ok":true,"automationen":[$liste]}""")
            "/napi/ausloeser/tags" -> MockResponse().setBody(
                """{"ok":true,"tags":[{"tag":"homes-aaaaaaaaaaaa","name":"Bürotür","aktion":"","automationen":[{"id":"9","name":"Bürolicht aus"}]},
                {"tag":"homes-bbbbbbbbbbbb","name":"Nachttisch","aktion":"","automationen":[{"id":"10","name":"Gute Nacht"}]}],"vorschlaege":[],"aktionen":[]}""",
            )
            "/napi/ha/call" -> if (schaltet) MockResponse().setBody("""{"ok":true}""") else MockResponse().setResponseCode(502).setBody("""{"ok":false}""")
            else -> MockResponse().setResponseCode(404).setBody("{}")
        }
    }
}

/** What runs by itself, the tags, and a new one in words, on one screen (owner 2026-12-24); previews into `build/widget-preview/automationen-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AutomationenTest {
    private val homes = AutomationenHomes()
    private val server = MockWebServer().apply { dispatcher = homes }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        kann("\"ausloeser\"")
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        KannStore.clear(ctx())
    }

    private fun kann(mehr: String) = KannStore.neu(
        ctx(),
        """{"version":1,"module":[],"app":{"widgets":[],"mehr":[$mehr]},"bereiche":[{"id":"sprechen","name":"Sprechen","icon":"sprechen","app":true,"nur_telefon":false}]}""",
        "\"k\"",
    )

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked ${homes.gefragt}")
    }

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun haus(a: Activity) = views(a.findViewById(R.id.auto_haus_liste))

    private fun worte(a: Activity) = haus(a).filterIsInstance<TextView>().map { it.text.toString() }

    private fun schalter(a: Activity, name: String) = haus(a).filterIsInstance<SwitchCompat>().single { it.contentDescription == name }

    private fun offen(intent: Intent = Intent()): AusloeserActivity {
        val a = Robolectric.buildActivity(AusloeserActivity::class.java, intent).setup().visible().get()
        bis("the lists") { "Lädt die Automationen …" !in worte(a) && a.findViewById<ViewGroup>(R.id.ausloeser_liste).childCount == 2 }
        return a
    }

    private fun malen(v: View, name: String) {
        val m = v.resources.displayMetrics
        val breit = View.MeasureSpec.makeMeasureSpec(m.widthPixels, View.MeasureSpec.EXACTLY)
        v.measure(breit, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val hoch = maxOf(v.measuredHeight, m.heightPixels)
        v.measure(breit, View.MeasureSpec.makeMeasureSpec(hoch, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, m.widthPixels, hoch)
        val bmp = Bitmap.createBitmap(m.widthPixels, hoch, Bitmap.Config.ARGB_8888).apply { eraseColor(v.context.getColor(R.color.gestaltung_bg)) }
        v.draw(Canvas(bmp))
        File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }.resolve("automationen-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun whatRanLastComesFirstAndTheRestOnAsking() {
        val a = offen()
        malen(a.findViewById(R.id.ausloeser_root), "alles")
        assertEquals("Robert saugt werktags um 9", worte(a).first())
        assertFalse("only the first six", "Urlaub" in worte(a))
        haus(a).filterIsInstance<TextView>().single { it.text == "Alle anzeigen (8)" }.performClick()
        assertTrue(worte(a).containsAll(listOf("Urlaub", "ausgeschaltet · noch nie gelaufen", "Alte Regel", "nicht erreichbar")))
        assertTrue("no switch for one out of reach", haus(a).filterIsInstance<SwitchCompat>().none { it.contentDescription == "Alte Regel" })
    }

    @Test
    fun aSwitchAnswersAtOnceAndGoesBackOnARefusal() {
        val a = offen()
        schalter(a, "Rollläden abends zu").performClick()
        assertTrue("says it runs", "schaltet …" in worte(a))
        bis("switched") { "schaltet …" !in worte(a) }
        assertTrue(homes.gefragt.any { it.startsWith("POST /napi/ha/call") && "automation.a3" in it && "turn_off" in it })
        assertFalse(schalter(a, "Rollläden abends zu").isChecked)
        homes.schaltet = false
        schalter(a, "Robert saugt werktags um 9").performClick()
        bis("refused") { "schaltet …" !in worte(a) }
        assertTrue("back on", schalter(a, "Robert saugt werktags um 9").isChecked)
        assertTrue(worte(a).any { it.startsWith("„Robert saugt werktags um 9“ ließ sich nicht schalten.") })
    }

    @Test
    fun aNewOneInWordsGoesToTheAssistantAsAnAutomation() {
        val a = offen()
        a.findViewById<View>(R.id.auto_neu_senden).performClick()
        assertTrue("nothing typed, nothing sent", homes.gefragt.none { "sprechen" in it })
        a.findViewById<EditText>(R.id.auto_neu_satz).setText("Wenn ich heimkomme, Flurlicht an")
        a.findViewById<View>(R.id.auto_neu_senden).performClick()
        bis("asked") { homes.gefragt.any { it.startsWith("POST /napi/sprechen") && "Neue Automation: Wenn ich heimkomme, Flurlicht an" in it } }
    }

    @Test
    fun withoutTheAssistantNoField() {
        KannStore.clear(ctx())
        assertEquals(View.GONE, offen().findViewById<View>(R.id.auto_neu).visibility)
    }

    /** From the Werkstatt by its third head, and by Homes' „Alle Automationen“ for everyone. */
    @Test
    fun theWaysIn() {
        val w = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        malen(w.findViewById(R.id.auftraege_root), "werkstatt")
        w.findViewById<View>(R.id.auftraege_tab_automationen).performClick()
        assertEquals(AusloeserActivity::class.java.name, shadowOf(w).nextStartedActivity.component?.className)
        val link = Intent(Intent.ACTION_VIEW, "cloud.dopp.homes://automationen".toUri()).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(ctx().packageName)
        assertEquals(AusloeserActivity::class.java.name, link.resolveActivity(ctx().packageManager)?.className)
        kann("")
        val ohne = Robolectric.buildActivity(AuftraegeActivity::class.java).setup().get()
        assertEquals(View.GONE, ohne.findViewById<View>(R.id.auftraege_tab_automationen).visibility)
    }
}
