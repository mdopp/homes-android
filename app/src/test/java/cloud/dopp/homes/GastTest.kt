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
import cloud.dopp.homes.ui.Gast
import cloud.dopp.homes.ui.GastActivity
import cloud.dopp.homes.ui.GastSpielerActivity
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
    private val daneben: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val cover: ByteArray by lazy {
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff2e6f8e.toInt()) }
        java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun laeuft() = when (was) {
        "" -> ""
        "p1" -> ""","spielt":{"box":"$wo","name":"${if (wo.endsWith("bad")) "Badbox" else "Küchenbox"}","tun":"musik.liste","wert":"p1","lied":"l1","titel":"Lichter am Kai","von":"Nordlicht","bilder":["bild/a2"],"dauer":245,"da":true,"spielt":$spielt,"springt":true,"sekunden":97,"laut":0.35}"""
        else -> ""","spielt":{"box":"$wo","name":"Küchenbox","tun":"musik.sender","wert":"https://radio.example.org/n","titel":"Radio Nord","von":"Nachrichten","da":true,"spielt":$spielt,"springt":false,"laut":0.35}"""
    }

    @Volatile private var stand = "name"

    @Volatile private var licht = false

    @Volatile private var box = "idle"

    @Volatile private var zweite = ""

    /** What this guest started: the playlist or the station, and whether it plays. */
    @Volatile private var was = ""

    @Volatile private var spielt = true

    @Volatile private var wo = "media_player.kueche"

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val form = request.body.readUtf8()
                val neben = request.requestUrl!!.encodedPath.substringAfter("$TOKEN", "")
                if (neben.isNotEmpty()) {
                    daneben += "$neben ${request.getHeader("Cookie")}"
                    if (neben.startsWith("/lied/")) return MockResponse().setBody("""{"welle":[${(0 until 60).joinToString { "${20 + it * 37 % 80}" }}],"zeilen":[{"ab":90,"text":"Am Kai gehn die Lichter an"},{"ab":97,"text":"und keiner fragt wohin"}]}""")
                    return MockResponse().setBody(okio.Buffer().write(cover))
                }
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
                if ("musik.liste" in form || "musik.sender" in form) {
                    was = if ("liste" in form) "p1" else "sender"
                    wo = form.substringAfter("geraet=").substringBefore('&')
                    spielt = true
                }
                if ("wert=pause" in form) spielt = false
                if ("wert=weiter" in form) spielt = true
                if ("cover" in form) fehler = "Das hat nicht geklappt."
                return r.setBody(antwort(fehler))
            }
        }
    }

    private fun antwort(fehler: String) = when (stand) {
        "name" -> """{"stand":"name","titel":"Willkommen","text":"Sag kurz, wer du bist.","karten":[],"fehler":"$fehler"}"""
        "wartet" -> """{"stand":"wartet","titel":"Hallo Mia","text":"Deine Gastgeber lassen dich gleich rein.","karten":[],"fehler":""}"""
        "zu" -> """{"stand":"zu","titel":"Du hast hier keinen Zugang.","text":"Frag deine Gastgeber.","karten":[],"fehler":""}"""
        else -> """{"stand":"drin","titel":"Hallo Mia","text":"Du bist zu Gast bei Am Hang.","fehler":"$fehler","karten":[],"raeume":[
          {"room":"Gästezimmer","cards":[{"entity_id":"light.gast","name":"Leselampe","domain":"light","state":"off","text":"aus","wort":"aus"}]},
          {"room":"Küche","cards":[
            {"entity_id":"light.kueche","name":"Küchenlicht","domain":"light","state":"${if (licht) "on" else "off"}","text":"${if (licht) "an" else "aus"}","wort":"aus"},
            {"entity_id":"cover.kueche","name":"Küchenrollo","domain":"cover","device_class":"shutter","state":"open","text":"offen","wort":"offen","supported_features":11},
            {"entity_id":"media_player.kueche","name":"Küchenbox","domain":"media_player","state":"$box","text":"spielt","wort":"spielt","supported_features":17413}]}],
          "musik":{"boxen":[{"id":"media_player.kueche","name":"Küchenbox","spielt":false}$zweite],"wahl":[
            {"name":"Küchenparty","tun":"musik.liste","wert":"p1","bilder":["bild/a1"]},
            {"name":"Hafenradio","text":"Lieder und Wetter","tun":"musik.sender","wert":"https://radio.example.org/a?b=1&c"},
            {"name":"Radio Nord","text":"Nachrichten","tun":"musik.sender","wert":"https://radio.example.org/n"}]${laeuft()}}}"""
    }

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    @Before
    fun auf() {
        server.start()
        Tresor.schluessel = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        ServerStore.clear(ctx())
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        Vorrat.leeren(ctx())
        Gast.zuletzt = null
        Gast.merken(ctx(), server.url("/gast/$TOKEN").toString())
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
        throw AssertionError("never: $was; asked $gefragt beside $daneben")
    }

    private fun seite(wort: String): Activity = Robolectric.buildActivity(GastActivity::class.java).setup().visible().get().also { a -> bis("drawn $wort") { sagt(a, wort) } }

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

    private fun sagt(a: Activity, wort: String) = worte(root(a)).any { wort in it }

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
        bis("waits") { sagt(a, "Deine Gastgeber lassen dich gleich rein.") }
        assertEquals("POST null name=Mia", posts().last())
        assertFalse("nothing before the yes", "Küchenlicht" in worte(root(a)))
        malen(root(a), "wartet")
        stand = "drin"
        val b = seite("Küchenlicht") // as after a moment
        assertEquals("known from now on", "GET homes_gast_1=eigen", gefragt.last())
        malen(root(b), "drin")
        val an = root(b).findViewWithTag<View>("light.kueche").contentDescription
        root(b).findViewWithTag<View>("light.kueche").performClick()
        bis("on") { root(b).findViewWithTag<View>("light.kueche").contentDescription != an && licht && "schaltet …" !in worte(root(b)) }
        assertEquals("POST homes_gast_1=eigen geraet=light.kueche&tun=light.turn_on&wert=", posts().last())
    }

    @Test
    fun aFailureIsSaidAndTheTileSaysHowItIs() {
        stand = "drin"
        val a = seite("Küchenrollo")
        root(a).findViewWithTag<View>("cover.kueche").performClick()
        bis("said") { "Das hat nicht geklappt." in worte(root(a)) }
        assertEquals("POST null geraet=cover.kueche&tun=cover.close_cover&wert=", posts().last())
        assertFalse("schaltet …" in worte(root(a)))
    }

    /** The start page is the family's: its head, the card of what plays, the tiles, the covers. */
    @Test
    fun musicStartsOnTheChosenSpeakerAndOpensThePlayer() {
        stand = "drin"
        zweite = """,{"id":"media_player.bad","name":"Badbox","spielt":false}"""
        val a = seite("Hafenradio")
        assertTrue(worte(root(a)).containsAll(listOf("Homes", "Deine Geräte", "Küchenparty")))
        assertFalse(a.findViewById<View>(R.id.laeuft)?.isVisible == true)
        tippen(root(a), "Küchenparty")
        malen(blatt(), "wo")
        tippen(blatt(), "Küchenbox")
        bis("the player") { shadowOf(a).peekNextStartedActivity()?.component?.className == GastSpielerActivity::class.java.name }
        assertEquals("POST null geraet=media_player.kueche&tun=musik.liste&wert=p1", posts().last())
        bis("the card") { "Lichter am Kai" in worte(root(a)) }
        malen(root(a), "musik")
        a.findViewById<View>(R.id.laeuft_pause).performClick()
        bis("held") { !spielt }
        assertEquals("POST null geraet=media_player.kueche&tun=musik.steuern&wert=pause", posts().last())
    }

    private fun spieler(wort: String): Activity = Robolectric.buildActivity(GastSpielerActivity::class.java).setup().visible().get().also { a -> bis("player $wort") { wort in worte(a.findViewById(R.id.spieler_root)) } }

    /** The family's player, without what is not a guest's; every tap is Homes' to decide. */
    @Test
    fun thePlayerIsTheFamilys() {
        stand = "drin"
        was = "p1"
        zweite = """,{"id":"media_player.bad","name":"Badbox","spielt":false}"""
        Tresor.schreiben(ctx(), "gast_keks", "homes_gast_1=eigen")
        val a = spieler("Lichter am Kai")
        val r = a.findViewById<View>(R.id.spieler_root)
        bis("the words") { "und keiner fragt wohin" in worte(r) }
        bis("the cover") { "/bild/a2 homes_gast_1=eigen" in daneben }
        assertTrue(worte(r).containsAll(listOf("Nordlicht", "Läuft auf „Küchenbox“.", "Lautsprecher")))
        listOf(R.id.spieler_herz, R.id.spieler_reihe, R.id.spieler_schlaf, R.id.spieler_tempo, R.id.spieler_web).forEach { assertFalse(a.resources.getResourceEntryName(it), a.findViewById<View>(it).isShown) }
        listOf(R.id.spieler_vor, R.id.spieler_zurueck, R.id.spieler_laut_reihe, R.id.spieler_bar).forEach { assertTrue(a.resources.getResourceEntryName(it), a.findViewById<View>(it).isShown) }
        malen(r, "player")
        a.findViewById<View>(R.id.spieler_vor).performClick()
        bis("next") { posts().last().endsWith("tun=musik.steuern&wert=vor") }
        a.findViewById<View>(R.id.spieler_pause).performClick()
        bis("held") { "Angehalten auf „Küchenbox“." in worte(r) }
        tippen(r, "Lautsprecher")
        tippen(blatt(), "Badbox")
        bis("over there") { "Läuft auf „Badbox“." in worte(r) }
        assertEquals("POST homes_gast_1=eigen geraet=media_player.bad&tun=musik.liste&wert=p1", posts().last())
        was = "" // the family plays something else
        a.findViewById<View>(R.id.spieler_vor).performClick()
        bis("closed") { a.isFinishing }
    }

    @Test
    fun aStationHasNoPlaceAndNoNext() {
        stand = "drin"
        was = "sender"
        val a = spieler("Radio Nord")
        listOf(R.id.spieler_bar, R.id.spieler_vor, R.id.spieler_lautsprecher).forEach { assertFalse(a.resources.getResourceEntryName(it), a.findViewById<View>(it).isShown) }
        malen(a.findViewById(R.id.spieler_root), "player-radio")
        stand = "draussen"
        a.findViewById<View>(R.id.spieler_pause).performClick()
        bis("said") { ctx().getString(R.string.gast_stumm) in worte(a.findViewById(R.id.spieler_root)) }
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
        assertEquals(gut, Gast.link(" $gut\n"))
        listOf("http://homes.example.org/gast/$TOKEN", "$gut/x", "$gut?a=b", "https://a@homes.example.org/gast/$TOKEN", "https://homes.example.org/gast/kurz", "https://homes.example.org").forEach {
            assertNull(it, Gast.link(it))
        }
        Tresor.schreiben(ctx(), "gast_keks", "homes_gast_1=eigen")
        Gast.merken(ctx(), gut)
        assertNull("nobody yet elsewhere", Tresor.lesen(ctx(), "gast_keks"))
        assertEquals("homes.example.org", Gast.bei(ctx()))
    }

    private fun malen(v: View, name: String) {
        val w = (411 * v.resources.displayMetrics.density).toInt()
        val h = if (v.id == R.id.blatt_root || v.id == R.id.spieler_root) (891 * v.resources.displayMetrics.density).toInt() else v.height.coerceAtLeast(1)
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
