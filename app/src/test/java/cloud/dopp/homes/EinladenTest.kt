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
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                if (request.path != "/napi/gaeste") return MockResponse().setResponseCode(404)
                gefragt += "${request.method} $body".trim()
                if (code != 200) return MockResponse().setResponseCode(code).setBody("""{"fehler":"$NEIN"}""")
                val o = JSONObject(VOLL)
                if ("\"neu\"" in body) o.put("satz", "Die Einladung für Opa ist fertig.").put("link", LINK)
                if ("herein" in body) o.put("satz", "Mia ist drin.")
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

    @Test
    fun aGuestIsInvitedAndTheCodeIsThereAtOnceButNeverKept() {
        val a = seite()
        malen(root(a), "liste")
        tippen(root(a), "Zu Besuch")
        assertFalse("the form alone", "Oma" in worte(root(a)))
        root(a).findViewById<EditText>(R.id.einladen_name).setText("Opa ")
        tippen(root(a), "Küche")
        tippen(root(a), "Flurlicht, Leselampe")
        tippen(root(a), "Leselampe")
        tippen(root(a), "Eure Radiosender")
        tippen(root(a), "Bis ich es beende")
        malen(root(a), "formular")
        a.findViewById<View>(R.id.einladen_los).performClick()
        bis("sent") { ShadowDialog.getLatestDialog() != null }
        assertEquals(
            """{"tun":"neu","name":"Opa","bis":"","raum":["Küche"],"geraet":["light.lese"],"musik":["radio"],"liste":[]}""",
            gefragt.single { it.startsWith("POST") }.removePrefix("POST "),
        )
        assertTrue(worte(blatt()).toString(), "Im WLAN mit der Kamera scannen" in worte(blatt()))
        assertTrue(worte(root(a)).containsAll(listOf("Die Einladung für Opa ist fertig.", "QR-Code zeigen", "Link schicken", "Oma")))
        malen(root(a), "fertig")
        assertFalse("the link is not kept", "/gast/" in Vorrat.lies(ctx(), "box/gaeste").orEmpty())
        tippen(root(a), "Link schicken")
        val teilen = shadowOf(a).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertEquals(LINK, teilen?.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun aRefusalIsSaidAndTheFormStaysAsItWas() {
        val a = seite()
        tippen(root(a), "Zu Besuch")
        root(a).findViewById<EditText>(R.id.einladen_name).setText("Opa")
        code = 409
        a.findViewById<View>(R.id.einladen_los).performClick()
        bis("refused") { NEIN in worte(root(a)) }
        assertEquals("Opa", root(a).findViewById<EditText>(R.id.einladen_name).text.toString())
        code = 200
        a.onBackPressedDispatcher.onBackPressed()
        assertFalse("back is the list, not out", a.isFinishing)
        assertTrue("Oma" in worte(root(a)))
    }

    @Test
    fun whoWaitsIsLetInWithTwoTaps() {
        val a = seite()
        tippen(root(a), "Mia")
        assertTrue(worte(blatt()).containsAll(listOf("Mia", "Reinlassen", "Ablehnen")))
        malen(blatt(), "wartet")
        tippen(blatt(), "Reinlassen")
        bis("said") { "Mia ist drin." in worte(root(a)) }
        assertEquals("""POST {"tun":"herein","name":"e1.p2"}""", gefragt.single { it.startsWith("POST") })
    }

    @Test
    fun anInvitationIsNamedInItsQuestion() {
        val a = seite()
        tippen(root(a), "gilt bis einschließlich 29.12.2026")
        assertTrue(worte(blatt()).toString(), worte(blatt()).containsAll(listOf("Oma", "Beenden", "Neuer QR-Code")))
        tippen(blatt(), "Beenden")
        assertTrue(worte(blatt()).any { "Der Link geht dann sofort nicht mehr." in it })
        assertTrue("asked first", gefragt.none { it.startsWith("POST") })
    }

    @Test
    fun someoneNewInTheHouseGoesThroughTheLogin() {
        val a = seite()
        tippen(root(a), "Gehört zu uns")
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
        const val HOCH = 1150
        const val NEIN = "Wähl mindestens einen Raum oder ein Gerät aus."
        const val LINK = "https://gast.homes.example/gast/AbCdEf"
        const val VOLL = """{"karten":[{"titel":"Oma","zeilen":[
            {"text":"gilt bis einschließlich 29.12.2026","knoepfe":[
              {"wort":"Beenden","laeuft":"Beendet …","frage":"Die Einladung für Oma beenden? Der Link geht dann sofort nicht mehr.","tun":"beenden","name":"e1"},
              {"wort":"Neuer QR-Code","laeuft":"…","frage":"Einen neuen QR-Code machen?","tun":"neuer","name":"e1"}]},
            {"titel":"Oma","text":"angemeldet am 26.12. 15:02 · 4× geschaltet, zuletzt 26.12. 16:10","knoepfe":[{"wort":"Rauswerfen","frage":"Oma rauswerfen?","tun":"hinaus","name":"e1.p1"}]},
            {"titel":"Mia","text":"möchte rein, seit 26.12. 16:20","knoepfe":[{"wort":"Reinlassen","haupt":true,"tun":"herein","name":"e1.p2"},{"wort":"Ablehnen","tun":"hinaus","name":"e1.p2"}]}]},
           {"titel":"Vorbei","zu":true,"zeilen":[{"titel":"Handwerker","text":"beendet am 20.12.2026"}]}],
          "raeume":[{"name":"Flur","wert":"Flur","alles":"Alles in Flur","dinge":[{"id":"light.flur","name":"Flurlicht"},{"id":"light.lese","name":"Leselampe"}]},
            {"name":"Küche","wert":"Küche","alles":"Alles in Küche","dinge":[{"id":"light.kueche","name":"Küchenlicht"},{"id":"media_player.radio","name":"Radio"}]},
            {"name":"Ohne Raum","dinge":[{"id":"switch.stern","name":"Weihnachtsstern"}]}],
          "musik":[{"feld":"musik","wert":"radio","text":"Eure Radiosender"},{"feld":"musik","wert":"podcasts","text":"Deine Podcasts: alle Folgen; wie weit du gehört hast, sieht der Gast nicht. Sein Handy bekommt die Adressen, bei bezahlten Podcasts also auch deine private"},{"feld":"liste","wert":"p1","text":"Deine Playlist „Küchenparty“"}]}"""
    }
}
