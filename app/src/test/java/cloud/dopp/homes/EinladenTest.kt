package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kontakte.KontakteActivity
import cloud.dopp.homes.teilen.EinladenActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.util.Collections

/** „Einladen“ against Homes' answer (homes `internal/pages/gaeste_app.go`); invented names only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class EinladenTest {
    private val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile private var code = 200

    @Volatile private var codes = 0

    @Volatile private var voll = VOLL
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                if (request.path != "/napi/gaeste") return MockResponse().setResponseCode(404)
                gefragt += "${request.method} $body".trim()
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"$NEIN"}""")
                val o = JSONObject(voll)
                if ("\"neu\"" in body) {
                    o.put("link", LINK)
                    o.getJSONArray("einladungen").put(JSONObject("""{"id":"e9","name":"Opa","text":"Noch nicht angemeldet · bis du es beendest","darf":"1 Raum, 1 Gerät, bis du es beendest"}"""))
                    voll = JSONObject(o.toString()).apply { remove("link") }.toString()
                }
                if ("\"neuer\"" in body) o.put("link", LINK + ++codes)
                if ("beenden" in body) o.put("einladungen", JSONArray()).put("satz", "Die Einladung ist beendet.")
                if ("herein" in body) o.put("satz", "Lena ist drin.")
                return MockResponse().setBody(o.toString())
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
        KannStore.clear(ctx())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        Vorrat.leeren(ctx())
        KannStore.clear(ctx())
    }

    private fun bis(was: String, b: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (b()) return
            Thread.sleep(20)
        }
        throw AssertionError("never: $was; asked $gefragt")
    }

    private fun seite(): AppCompatActivity = Robolectric.buildActivity(EinladenActivity::class.java).setup().visible().get().also { a -> bis("drawn") { "Oma" in worte(root(a)) } }

    private fun root(a: Activity): View = a.findViewById(R.id.blatt_root)

    private fun views(v: View): List<View> = listOf(v) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun texte(v: View) = views(v).filterIsInstance<TextView>().filter { it.isShown && it.text.isNotEmpty() }

    private fun worte(v: View) = texte(v).map { it.text.toString() }

    private fun tippen(v: View, wort: String) {
        var ziel: View? = texte(v).last { it.text.toString() == wort }
        while (ziel != null && !ziel.hasOnClickListeners() && ziel !is CompoundButton) ziel = ziel.parent as? View
        ziel!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    private fun posts() = gefragt.filter { it.startsWith("POST") }.map { it.removePrefix("POST ") }

    /** One row each with one state: who waits on top with the two answers, who was thrown out nowhere, what is over folded. */
    @Test
    fun theListSaysOneThingPerInvitation() {
        val a = seite()
        malen(root(a), "liste")
        val w = worte(root(a))
        assertTrue(w.toString(), w.containsAll(listOf("Gäste", "Lena", "Möchte herein, seit 21:19", "Nein", "Ja", "Oma", "Ist dabei · bis Sonntag", "Tom", "Noch nicht angemeldet · nur heute", "Vorbei · 1", "Gast einladen")))
        assertTrue("who waits is on top", w.indexOf("Lena") < w.indexOf("Oma"))
        assertEquals("the invitation of who waits is not a second row", 1, w.count { it == "Lena" })
        assertFalse("folded", "Handwerker" in w)
        tippen(root(a), "Vorbei · 1")
        assertTrue("Handwerker" in worte(root(a)))
    }

    @Test
    fun whoWaitsIsLetInWithOneTap() {
        val a = seite()
        tippen(root(a), "Ja")
        bis("said") { "Lena ist drin." in worte(root(a)) }
        assertEquals(listOf("""{"tun":"herein","name":"e4.p1"}"""), posts())
    }

    @Test
    fun nobodyInvitedIsSaid() {
        voll = """{"einladungen":[],"raeume":[]}"""
        val a = Robolectric.buildActivity(EinladenActivity::class.java).setup().visible().get()
        bis("drawn") { "Gerade ist niemand eingeladen." in worte(root(a)) }
        assertTrue("Gast einladen" in worte(root(a)))
    }

    /** Two of one name are told apart by their time, and throwing out asks first, for the one tapped. */
    @Test
    fun anInvitationHasItsOwnPageWithWhoIsIn() {
        val a = seite()
        tippen(root(a), "Oma")
        malen(root(a), "eine")
        val w = worte(root(a))
        assertTrue(w.toString(), w.containsAll(listOf("Darf", "9 Räume, 2 Geräte, bis Sonntag", "Dabei", "Seit heute, 15:02", "Seit heute, 16:40", "QR-Code zeigen", "Einladung beenden")))
        assertFalse("this one alone", "Tom" in w || "Gast einladen" in w)
        views(root(a)).filterIsInstance<TextView>().filter { it.text == "Rauswerfen" }[1].performClick()
        assertTrue(worte(blatt()).any { it == "Clara rauswerfen?" })
        assertTrue("asked first", posts().isEmpty())
        tippen(blatt(), "Rauswerfen")
        bis("sent") { posts().isNotEmpty() }
        assertEquals(listOf("""{"tun":"hinaus","name":"e1.p2"}"""), posts())
        a.onBackPressedDispatcher.onBackPressed()
        assertFalse("back is the list, not out", a.isFinishing)
        assertTrue("Tom" in worte(root(a)))
    }

    /** A new code at once and unasked; again on this screen it is the same one, which may be on its way to somebody. */
    @Test
    fun theCodeIsMadeAtOnceAndSaysWhatItEnds() {
        val a = seite()
        tippen(root(a), "Oma")
        tippen(root(a), "QR-Code zeigen")
        bis("the sheet") { ShadowDialog.getLatestDialog() != null }
        assertEquals(listOf("""{"tun":"neuer","name":"e1"}"""), posts())
        assertTrue(worte(blatt()).toString(), worte(blatt()).containsAll(listOf("In eurem WLAN mit der Kamera scannen. Frühere Codes gelten nicht mehr. Wer dabei ist, bleibt dabei.", "Link schicken", "Handy an Handy")))
        assertTrue(blatt().findViewById<View>(R.id.gast_qr).isShown)
        malen(blatt(), "code")
        assertFalse("the link is not kept", "/gast/" in Vorrat.lies(ctx(), "box/gaeste").orEmpty())
        tippen(blatt(), "Link schicken")
        val teilen = shadowOf(a).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(LINK + 1, teilen?.getStringExtra(Intent.EXTRA_TEXT))
        tippen(root(a), "QR-Code zeigen")
        assertEquals("the sent link stays good", 1, posts().size)
    }

    @Test
    fun aRefusedCodeIsSaid() {
        val a = seite()
        tippen(root(a), "Oma")
        code = 409
        tippen(root(a), "QR-Code zeigen")
        bis("refused") { NEIN in worte(root(a)) }
        assertTrue("the button has its word again", "QR-Code zeigen" in worte(root(a)))
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun endingAsksFirstAndGoesBackToTheList() {
        val a = seite()
        tippen(root(a), "Oma")
        tippen(root(a), "Einladung beenden")
        assertTrue(worte(blatt()).any { "Die Einladung für Oma beenden?" in it })
        assertTrue("asked first", posts().isEmpty())
        tippen(blatt(), "Einladung beenden")
        bis("ended") { "Die Einladung ist beendet." in worte(root(a)) && "Gast einladen" in worte(root(a)) }
        assertEquals(listOf("""{"tun":"beenden","name":"e1"}"""), posts())
    }

    @Test
    fun aGuestIsInvitedAndTheCodeIsThereAtOnceButNeverKept() {
        val a = seite()
        tippen(root(a), "Gast einladen")
        assertFalse("the form alone", "Oma" in worte(root(a)))
        root(a).findViewById<EditText>(R.id.einladen_name).setText("Opa ")
        tippen(root(a), "Küche")
        tippen(root(a), "Flurlicht, Leselampe")
        tippen(root(a), "Leselampe")
        tippen(root(a), "Eure Radiosender")
        tippen(root(a), "Bis ich es beende")
        malen(root(a), "formular")
        tippen(root(a), "Einladen")
        bis("sent") { ShadowDialog.getLatestDialog() != null }
        assertEquals("""{"tun":"neu","name":"Opa","bis":"","raum":["Küche"],"geraet":["light.lese"],"musik":["radio"],"liste":[]}""", posts().single())
        assertTrue("on its own page", worte(root(a)).containsAll(listOf("Opa", "1 Raum, 1 Gerät, bis du es beendest")))
        assertFalse("the link is not kept", "/gast/" in Vorrat.lies(ctx(), "box/gaeste").orEmpty())
    }

    @Test
    fun aRefusalIsSaidAndTheFormStaysAsItWas() {
        val a = seite()
        tippen(root(a), "Gast einladen")
        root(a).findViewById<EditText>(R.id.einladen_name).setText("Opa")
        code = 409
        tippen(root(a), "Einladen")
        bis("refused") { NEIN in worte(root(a)) }
        assertEquals("Opa", root(a).findViewById<EditText>(R.id.einladen_name).text.toString())
        code = 200
        a.onBackPressedDispatcher.onBackPressed()
        assertFalse("back is the list, not out", a.isFinishing)
        assertTrue("Oma" in worte(root(a)))
    }

    @Test
    fun someoneNewInTheHouseGoesThroughTheLogin() {
        val a = seite()
        tippen(root(a), "Gehört jemand fest zu euch? Konto anlegen")
        assertTrue(shadowOf(a).nextStartedActivity.dataString!!.endsWith("/box/personen"))
    }

    @Test
    fun onlyAnAdminsPlusOffersIt() {
        for (admin in listOf(true, false)) {
            KannStore.neu(ctx(), """{"version":1,"module":[],"app":{"mehr":[${if (admin) "\"gaeste\"" else ""}]}}""", "\"$admin\"")
            val a = Robolectric.buildActivity(KontakteActivity::class.java).setup().visible().get()
            a.findViewById<View>(R.id.such_dazu).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val wege = ShadowDialog.getLatestDialog().findViewById<ViewGroup>(R.id.ad_items)
            assertEquals(if (admin) 3 else 2, wege.childCount)
            if (!admin) continue
            wege.getChildAt(2).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(EinladenActivity::class.java.name, shadowOf(a).nextStartedActivity?.component?.className)
        }
        KannStore.clear(ctx())
        assertNull(KannStore.kann(ctx()))
    }

    private fun malen(v: View, name: String) {
        val w = (411 * v.resources.displayMetrics.density).toInt()
        val h = if (v.id == R.id.blatt_root) (HOCH * v.resources.displayMetrics.density).toInt() else v.height.coerceAtLeast(1)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        v.jumpDrawablesToCurrentState()
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(v.context.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "einladen-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val HOCH = 891
        const val NEIN = "Wähl mindestens einen Raum oder ein Gerät aus."
        const val LINK = "https://gast.homes.example/gast/AbCdEf"
        const val VOLL = """{"fragen":[
            {"titel":"Lena","text":"Möchte herein, seit 21:19","knoepfe":[{"wort":"Ja","haupt":true,"tun":"herein","name":"e4.p1"},{"wort":"Nein","tun":"hinaus","name":"e4.p1"}]}],
          "einladungen":[{"id":"e4","name":"Lena","text":"Noch nicht angemeldet · nur heute","darf":"2 Räume, nur heute"},
            {"id":"e1","name":"Oma","text":"Ist dabei · bis Sonntag","darf":"9 Räume, 2 Geräte, bis Sonntag","dabei":[
              {"titel":"Clara","text":"Seit heute, 15:02","knoepfe":[{"wort":"Rauswerfen","frage":"Clara rauswerfen?","tun":"hinaus","name":"e1.p1"}]},
              {"titel":"Clara","text":"Seit heute, 16:40","knoepfe":[{"wort":"Rauswerfen","frage":"Clara rauswerfen?","tun":"hinaus","name":"e1.p2"}]}]},
            {"id":"e2","name":"Küchen-Tablet","text":"Ist dabei · bis du es beendest","darf":"1 Raum, bis du es beendest","dabei":[{"titel":"Tablet","text":"Seit gestern, 09:00","knoepfe":[]}]},
            {"id":"e3","name":"Tom","text":"Noch nicht angemeldet · nur heute","darf":"1 Raum, nur heute"}],
          "vorbei":[{"titel":"Handwerker","text":"Vorbei seit Sonntag"}],
          "raeume":[{"name":"Flur","wert":"Flur","alles":"Alles in Flur","dinge":[{"id":"light.flur","name":"Flurlicht"},{"id":"light.lese","name":"Leselampe"}]},
            {"name":"Küche","wert":"Küche","alles":"Alles in Küche","dinge":[{"id":"light.kueche","name":"Küchenlicht"},{"id":"media_player.radio","name":"Radio"}]},
            {"name":"Ohne Raum","dinge":[{"id":"switch.stern","name":"Weihnachtsstern"}]}],
          "musik":[{"feld":"musik","wert":"radio","text":"Eure Radiosender"},{"feld":"musik","wert":"podcasts","text":"Deine Podcasts: alle Folgen; wie weit du gehört hast, sieht der Gast nicht. Sein Handy bekommt die Adressen, bei bezahlten Podcasts also auch deine private"},{"feld":"liste","wert":"p1","text":"Deine Playlist „Küchenparty“"}]}"""
    }
}
