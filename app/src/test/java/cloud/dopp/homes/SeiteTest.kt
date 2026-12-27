package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.ui.SeiteActivity
import cloud.dopp.homes.widget.HomesPages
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
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The pages that ask something, against Homes' answers (homes `internal/pages/seite_app.go`); invented people only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class SeiteTest {
    private val gefragt: MutableList<String> = CopyOnWriteArrayList()

    @Volatile private var antwort = FAMILIE

    @Volatile private var nein: Int = 0
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                gefragt += "${request.method} ${request.path} ${request.body.readUtf8()}".trim()
                if (request.method != "POST") return MockResponse().setBody(antwort)
                if (nein != 0) return MockResponse().setResponseCode(nein).setBody("""{"fehler":"$NEIN"}""")
                return MockResponse().setBody(JSONObject(antwort).put("satz", "Gemacht.").toString())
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

    private fun seite(art: String, wort: String, name: String = ""): SeiteActivity =
        Robolectric.buildActivity(SeiteActivity::class.java, SeiteActivity.intent(ctx(), art, name)).setup().visible().get()
            .also { a -> bis("drawn") { wort in worte(wurzel(a)) } }

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }

    private fun worte(v: View) = texte(v).map { it.text.toString() }

    private fun tippen(v: View, wort: String) {
        var ziel: View? = texte(v).last { it.text.toString() == wort }
        while (ziel != null && !ziel.hasOnClickListeners()) ziel = ziel.parent as? View
        ziel!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    private fun posts() = gefragt.filter { it.startsWith("POST") }.map { JSONObject(it.substringAfter("/napi/seite ")) }

    @Test
    fun aFormIsFilledInAndARefusalLosesNothing() {
        val a = seite("familie", "Jemanden dazunehmen")
        assertEquals("GET /napi/seite?art=familie", gefragt.first())
        malen(wurzel(a), "familie")
        tippen(wurzel(a), "Jemanden dazunehmen")
        malen(blatt(), "formular")
        views(blatt()).filterIsInstance<EditText>().first().setText("Berta Beispiel")
        val chips = views(blatt()).filterIsInstance<CheckBox>()
        chips.first { it.text == "Mutter" }.performClick()
        views(blatt()).filterIsInstance<CheckBox>().first { it.text == "Schwester" }.performClick()
        assertEquals("one of them only", listOf("Schwester"), views(blatt()).filterIsInstance<CheckBox>().filter { it.isChecked }.map { it.text.toString() })
        nein = 409
        tippen(blatt(), "Dazunehmen")
        bis("said in the sheet") { NEIN in worte(blatt()) }
        assertTrue(ShadowDialog.getLatestDialog().isShowing)
        nein = 0
        tippen(blatt(), "Dazunehmen")
        bis("closed") { !ShadowDialog.getLatestDialog().isShowing }
        val p = posts()
        assertEquals(2, p.size)
        assertEquals("""{"art":"familie","name":"","mit":{"tun":["neu"],"name":["Berta Beispiel"],"rolle":["schwester"]}}""", p.last().toString())
        assertEquals(p.first().toString(), p.last().toString())
    }

    @Test
    fun whatIsNotNamedMayBeWritten() {
        val a = seite("familie", "Verbindung dazu")
        tippen(wurzel(a), "Verbindung dazu")
        views(blatt()).filterIsInstance<EditText>().first().setText("Taufpate")
        tippen(blatt(), "Eintragen")
        bis("sent") { posts().isNotEmpty() }
        assertEquals("""["Taufpate"]""", posts().single().getJSONObject("mit").getJSONArray("rolle").toString())
    }

    /** Many to choose from are searched; who is ticked stays in sight. */
    @Test
    fun manyAreSearched() {
        antwort = VIELE
        val a = seite("gruppen", "Wer gehört dazu?")
        tippen(wurzel(a), "Wer gehört dazu?")
        assertEquals("the chosen and the first few", 13, views(blatt()).filterIsInstance<CheckBox>().size)
        views(blatt()).filterIsInstance<EditText>().first().setText("mensch 29")
        assertEquals(listOf("Mensch 3", "Mensch 29"), views(blatt()).filterIsInstance<CheckBox>().map { it.text.toString() })
        views(blatt()).filterIsInstance<CheckBox>().last().performClick()
        malen(blatt(), "viele")
        tippen(blatt(), "Speichern")
        bis("sent") { posts().isNotEmpty() }
        assertEquals("""["3","29"]""", posts().single().getJSONObject("mit").getJSONArray("wer").toString())
    }

    /** Faces beside the question, and one tap takes the answer back. */
    @Test
    fun facesAreShownAndTheAnswerTakenBack() {
        antwort = GESICHTER
        val a = seite("gesichter", "Ist das dieselbe Person?")
        assertEquals(2, views(wurzel(a)).filterIsInstance<ImageView>().count { it is com.google.android.material.imageview.ShapeableImageView })
        malen(wurzel(a), "gesichter")
        tippen(wurzel(a), "Ist das dieselbe Person?")
        malen(blatt(), "gesichter-blatt")
        tippen(blatt(), "Nein, zwei Menschen")
        bis("said") { "Gemacht." in worte(wurzel(a)) }
        a.findViewById<View>(R.id.leiste_zurueck).performClick()
        bis("back") { posts().size == 2 }
        assertEquals("""{"tun":["doch"],"paar":["p1"]}""", posts().last().getJSONObject("mit").toString())
        assertEquals("faces are not kept on the phone", null, Vorrat.lies(ctx(), "seite-gesichter-0"))
    }

    @Test
    fun aPageThatIsGoneClosesAndOneOpensAnother() {
        val a = seite("familie", "Anna Beispiel", "p7")
        assertEquals("GET /napi/seite?art=familie&name=p7", gefragt.first())
        tippen(wurzel(a), "Anna Beispiel")
        val hin = shadowOf(a).nextStartedActivity
        assertEquals(SeiteActivity::class.java.name, hin.component?.className)
        tippen(wurzel(a), "Aus der Familie nehmen")
        tippen(blatt(), "Herausnehmen")
        bis("closed") { a.isFinishing }
    }

    /** What Signal and other apps link to opens here. */
    @Test
    fun homesLinksOpenTheApp() {
        for (pfad in listOf("/familie", "/kontakte/dieselbe", "/kontakte/gruppen", "/dokumente/zuordnen")) {
            assertEquals(pfad, SeiteActivity::class.java.name, HomesPages.eigener(ctx(), server.url(pfad).toString().toUri())?.component?.className)
        }
        assertFalse(HomesPages.eigener(ctx(), server.url("/standort").toString().toUri()) != null)
    }

    private fun malen(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b).apply { drawColor(ctx().getColor(R.color.gestaltung_bg)) })
        File("build/widget-preview").apply { mkdirs() }.resolve("seite-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val NEIN = "Das ging nicht, hier steht warum."
        private fun gesicht(farbe: Int): String = ByteArrayOutputStream().also { o ->
            Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(farbe) }.compress(Bitmap.CompressFormat.JPEG, 90, o)
        }.let { Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP) }

        const val FAMILIE = """{"titel":"Familie","karten":[{"titel":"Meine Generation","zeilen":[
            {"titel":"Anna Beispiel","text":"Schwester · geboren am 3. Mai","knoepfe":[{"wort":"Öffnen","seite":"familie","name":"p7"}]},
            {"titel":"Bernd Beispiel","text":"Schwager","knoepfe":[{"wort":"Öffnen","seite":"familie","name":"p8"}]}]},
            {"zeilen":[{"titel":"Jemanden dazunehmen","text":"Mit Namen und wie ihr verwandt seid","knoepfe":[{"wort":"Dazunehmen","haupt":true,"mit":{"tun":["neu"]},"felder":[
              {"name":"name","wort":"Name","hinweis":"Vorname und Nachname"},
              {"name":"rolle","wort":"Sie oder er ist für mich","wahl":[{"wert":"mutter","wort":"Mutter"},{"wert":"vater","wort":"Vater"},{"wert":"schwester","wort":"Schwester"},{"wert":"bruder","wort":"Bruder"}]}]}]},
            {"titel":"Verbindung dazu","knoepfe":[{"wort":"Eintragen","mit":{"tun":["rolle"]},"felder":[{"name":"rolle","wort":"Welche?","frei":true,"wahl":[{"wert":"Patin","wort":"Patin"}]}]}]},
            {"titel":"Aus der Familie nehmen","knoepfe":[{"wort":"Herausnehmen","mit":{"tun":["weg"]},"zurueck":true},{"wort":"Weiß ich nicht","mit":{"tun":["spaeter"]}}]}]}]}"""
        val VIELE = """{"titel":"Chor","karten":[{"zeilen":[{"titel":"Wer gehört dazu?","knoepfe":[{"wort":"Speichern","mit":{"tun":["wer"]},"felder":[{"name":"wer","viele":true,"wahl":[${
            (1..60).joinToString(",") { """{"wert":"$it","wort":"Mensch $it"${if (it == 3) ""","an":true""" else ""}}""" }}]}]}]}]}]}"""
        val GESICHTER by lazy { """{"titel":"Gesichter auf deinen Fotos","karten":[{"zeilen":[{"titel":"Ist das dieselbe Person?","text":"Anna Beispiel · 120 Fotos\nohne Namen · 14 Fotos","bilder":["${gesicht(0xFF7A5C46.toInt())}","${gesicht(0xFF4F6F7A.toInt())}"],"knoepfe":[
            {"wort":"Ja, dieselbe","haupt":true,"mit":{"tun":["ja"],"paar":["p1"]}},{"wort":"Nein, zwei Menschen","mit":{"tun":["nein"],"paar":["p1"]},"rueck":{"tun":["doch"],"paar":["p1"]}}]}]}]}""" }
    }
}
