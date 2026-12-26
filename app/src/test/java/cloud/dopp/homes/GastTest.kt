package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.ui.GastActivity
import cloud.dopp.homes.ui.HomeActivity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import javax.crypto.spec.SecretKeySpec

/** „Zu Gast“ against Homes' answer (homes `internal/pages/gast_app.go`), on a phone that is paired with nothing; invented names only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi")
class GastTest {
    private val gefragt: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile private var stand = "name"

    @Volatile private var licht = false

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val form = request.body.readUtf8()
                gefragt += "${request.method} ${request.getHeader("Cookie")} $form".trim()
                val r = MockResponse().setHeader("Content-Type", "application/json")
                if (stand == "draussen") return MockResponse().setResponseCode(302).setHeader("Location", "https://auth.example.org/")
                assertEquals("application/json", request.getHeader("Accept"))
                assertNull(request.getHeader("Authorization"))
                var fehler = ""
                if (form.startsWith("name=")) {
                    if (form == "name=") return r.setBody(antwort("Trag bitte deinen Namen ein.")) // as on a name too long
                    stand = "wartet"
                    r.setHeader("Set-Cookie", "homes_gast_1=eigen; Path=/gast/; HttpOnly; Secure")
                }
                if ("light.turn" in form) licht = "turn_on" in form
                if ("cover" in form) fehler = "Das hat nicht geklappt."
                return r.setBody(antwort(fehler))
            }
        }
    }

    private fun antwort(fehler: String) = when (stand) {
        "name" -> """{"stand":"name","titel":"Willkommen","text":"Sag kurz, wer du bist.","karten":[],"fehler":"$fehler"}"""
        "wartet" -> """{"stand":"wartet","titel":"Hallo Mia","text":"Deine Gastgeber lassen dich gleich rein.","karten":[],"fehler":""}"""
        "zu" -> """{"stand":"zu","titel":"Du hast hier keinen Zugang.","text":"Frag deine Gastgeber.","karten":[],"fehler":""}"""
        else -> """{"stand":"drin","titel":"Hallo Mia","text":"Du bist zu Gast bei Am Hang.","fehler":"$fehler","karten":[
          {"titel":"Küche","zeilen":[
            {"titel":"Küchenlicht","text":"${if (licht) "an" else "aus"}","knoepfe":[{"wort":"${if (licht) "Ausschalten" else "Einschalten"}","tun":"light.turn_${if (licht) "off" else "on"}","name":"light.kueche"}]},
            {"titel":"Küchenrollo","text":"offen","knoepfe":[{"wort":"Hoch","tun":"cover.open_cover","name":"cover.kueche"},{"wort":"Stopp","tun":"cover.stop_cover","name":"cover.kueche"},{"wort":"Runter","tun":"cover.close_cover","name":"cover.kueche"}]}]},
          {"titel":"Musik","zeilen":[{"titel":"Auf Küchenbox aussuchen","knoepfe":[{"wort":"Hafenradio","tun":"musik.sender","name":"media_player.kueche","wert":"https://radio.example.org/a?b=1&c"},{"wort":"Küchenparty","tun":"musik.liste","name":"media_player.kueche","wert":"p1"}]}]}]}"""
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        ServerStore.clear(ctx())
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        Vorrat.leeren(ctx())
        GastActivity.merken(ctx(), server.url("/gast/$TOKEN").toString())
    }

    @After
    fun zu() {
        runCatching { server.shutdown() }
        ctx().getSharedPreferences("tresor", Context.MODE_PRIVATE).edit().clear().commit()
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

    private fun seite(wort: String): Activity = Robolectric.buildActivity(GastActivity::class.java).setup().visible().get().also { a -> bis("drawn $wort") { wort in worte(root(a)) } }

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

    private fun blatt() = ShadowDialog.getLatestDialog().window!!.decorView

    private fun posts() = gefragt.filter { it.startsWith("POST") }

    @Test
    fun aNameThenAYesThenWhatTheInvitationNames() {
        val a = seite("Willkommen")
        tippen(root(a), "Los geht’s")
        bis("said") { "Trag bitte deinen Namen ein." in worte(root(a)) }
        root(a).findViewById<EditText>(R.id.gast_name).setText(" Mia ")
        malen(root(a), "name")
        tippen(root(a), "Los geht’s")
        bis("waits") { "Deine Gastgeber lassen dich gleich rein." in worte(root(a)) }
        assertEquals("POST null name=Mia", posts().last())
        assertFalse("nothing before the yes", "Küchenlicht" in worte(root(a)))
        malen(root(a), "wartet")
        stand = "drin"
        val b = seite("Küchenlicht") // as after a moment
        assertEquals("known from now on", "GET homes_gast_1=eigen", gefragt.last())
        malen(root(b), "drin")
        assertTrue("Einschalten" in worte(root(b)))
        tippen(root(b), "Küchenlicht")
        bis("on") { "Ausschalten" in worte(root(b)) }
        assertEquals("POST homes_gast_1=eigen geraet=light.kueche&tun=light.turn_on&wert=", posts().last())
    }

    @Test
    fun moreThanOneAnswerComesFromBelowAndAFailureIsSaid() {
        stand = "drin"
        val a = seite("Küchenrollo")
        tippen(root(a), "Küchenrollo")
        malen(blatt(), "rollo")
        tippen(blatt(), "Runter")
        bis("said") { "Das hat nicht geklappt." in worte(root(a)) }
        tippen(root(a), "Auf Küchenbox aussuchen")
        assertTrue(worte(blatt()).containsAll(listOf("Hafenradio", "Küchenparty")))
        malen(blatt(), "musik")
        tippen(blatt(), "Hafenradio")
        bis("played") { posts().size == 2 }
        assertEquals("POST null geraet=media_player.kueche&tun=musik.sender&wert=https%3A%2F%2Fradio.example.org%2Fa%3Fb%3D1%26c", posts().last())
    }

    @Test
    fun shownOutOrNotInTheWifiNothingCanBeSwitched() {
        stand = "zu"
        val a = seite("Du hast hier keinen Zugang.")
        assertFalse("Küchenlicht" in worte(root(a)))
        Vorrat.leeren(ctx())
        stand = "draussen"
        seite(ctx().getString(R.string.gast_stumm))
    }

    @Test
    fun aGuestsPhoneStartsAtItsPageAndOnlyARealLinkMakesOne() {
        val h = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        assertEquals(GastActivity::class.java.name, shadowOf(h).nextStartedActivity.component?.className)
        assertTrue(h.findViewById<Button>(R.id.gast_btn).isVisible)
        val gut = "https://homes.example.org/gast/$TOKEN"
        assertEquals(gut, GastActivity.link(" $gut\n"))
        listOf("http://homes.example.org/gast/$TOKEN", "$gut/x", "$gut?a=b", "https://a@homes.example.org/gast/$TOKEN", "https://homes.example.org/gast/kurz", "https://homes.example.org").forEach {
            assertNull(it, GastActivity.link(it))
        }
        Tresor.schreiben(ctx(), "gast_keks", "homes_gast_1=eigen")
        GastActivity.merken(ctx(), gut)
        assertNull("nobody yet elsewhere", Tresor.lesen(ctx(), "gast_keks"))
        assertEquals("homes.example.org", GastActivity.bei(ctx()))
    }

    private fun malen(v: View, name: String) {
        val w = (411 * v.resources.displayMetrics.density).toInt()
        val h = if (v.id == R.id.blatt_root) (891 * v.resources.displayMetrics.density).toInt() else v.height.coerceAtLeast(1)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        v.jumpDrawablesToCurrentState()
        views(v).forEach(View::jumpDrawablesToCurrentState)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(v.context.getColor(R.color.gestaltung_bg))
        v.draw(Canvas(bmp))
        val dir = File(RepoFiles.root, "app/build/widget-preview").apply { mkdirs() }
        File(dir, "gast-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789_-ABCDE"
    }
}
