package cloud.dopp.homes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.teilen.Austausch
import cloud.dopp.homes.teilen.AustauschActivity
import cloud.dopp.homes.teilen.Behalten
import cloud.dopp.homes.teilen.EinladenClient
import cloud.dopp.homes.teilen.LinkSchicken
import cloud.dopp.homes.teilen.LinkSchickenActivity
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.teilen.Visitenkarte
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

/**
 * „Link schicken“ on „Kontakt austauschen“ and the launcher's „Kontaktdaten erfragen“ (owner 2026-11-28):
 * Homes' one-time form link into Android's share sheet, in each state — idle, running („Macht den Link …“ on
 * the button), sent (an app picked), not sent (the sheet closed), refused in Homes' words, timed out, offline,
 * not paired, a box without Kontakte — and the button works again after each.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LinkSchickenTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()
    private val schluessel = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vorher = Tresor.schluessel

    private inner class Homes : Dispatcher() {
        var einladen: () -> MockResponse = { MockResponse().setBody(LINK) }
        val anfragen = CopyOnWriteArrayList<String>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            anfragen += "${request.method} ${request.path}"
            return when ("${request.method} ${request.path}") {
                "POST /napi/kontakte/einladen" -> einladen()
                "POST /napi/teilen" -> MockResponse().setResponseCode(201).setBody(NEU)
                "GET /napi/teilen/s1" -> MockResponse().setBody(STAND)
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private val homes = Homes()
    private val server = MockWebServer().also { it.dispatcher = homes }

    @Before
    fun an() {
        Tresor.schluessel = { schluessel }
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit()
            .putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        karte("Anna Muster")
        ShadowToast.reset()
    }

    @After
    fun zu() {
        Tresor.schluessel = vorher
        Austausch.jetzt = null
        Austausch.http = null
        listOf("tresor", "austausch", "homes_server").forEach { ctx().getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        TokenStore.clear(ctx())
        runCatching { server.shutdown() }
    }

    private fun karte(name: String) {
        val k = Visitenkarte.Kontakt(name, null, "anna@example.org", null, null)
        Behalten.setzeVisitenkarte(ctx(), Visitenkarte.vcard(k, Visitenkarte.Feld.entries.toSet()))
    }

    private fun warte(bis: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!bis() && System.currentTimeMillis() < ende) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun austausch(): AustauschActivity {
        val i = Intent(ctx(), AustauschActivity::class.java).putExtra(AustauschActivity.WIE, AustauschActivity.QR)
        return Robolectric.buildActivity(AustauschActivity::class.java, i).setup().get()
    }

    private fun Activity.knopf() = findViewById<Button>(R.id.austausch_link)
    private fun Activity.zeile() = findViewById<TextView>(R.id.austausch_link_stand)

    /** The share sheet the screen started, once it did; null before. */
    private fun Activity.blatt(): Intent? =
        shadowOf(this).peekNextStartedActivityForResult()?.intent?.takeIf { it.action == Intent.ACTION_CHOOSER }

    /** What the sheet sends: its ACTION_SEND's text. */
    private fun Intent.text(): String? = getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.getStringExtra(Intent.EXTRA_TEXT)

    /** Back from the sheet, [gewaehlt]: an app was picked in it (the sheet's IntentSender fired). */
    private fun Activity.zurueck(gewaehlt: Boolean) {
        val sheet = shadowOf(this).nextStartedActivityForResult
        if (gewaehlt) ctx().sendBroadcast(Intent("cloud.dopp.homes.teilen.LINK_GEWAEHLT").setPackage(ctx().packageName))
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(this).receiveResult(sheet.intent, Activity.RESULT_CANCELED, null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(LinkSchicken.NACHHER_MS + 100))
    }

    @Test
    fun idleTheButtonIsAboveTheSwitchesWithItsSubline() {
        val a = austausch()
        assertEquals("Link schicken", a.knopf().text.toString())
        assertTrue(a.knopf().isEnabled)
        assertEquals(View.GONE, a.zeile().visibility)
        val root = a.findViewById<android.view.ViewGroup>(R.id.austausch_wahl).parent as android.view.ViewGroup
        assertTrue("before the switches", root.indexOfChild(a.knopf()) < root.indexOfChild(a.findViewById(R.id.austausch_wahl)))
        val unter = ArrayList<View>().also { a.window.decorView.findViewsWithText(it, "Wer nicht neben dir steht, trägt sich selbst ein.", View.FIND_VIEWS_WITH_TEXT) }
        assertEquals("the subline", 1, unter.size)
        assertFalse("nothing asked before the tap", homes.anfragen.contains("POST /napi/kontakte/einladen"))
    }

    /** „Kontakt fragen“ beside it (owner field test 2026-11-29): its subline, and a tap opens Daten erfragen's picker. */
    @Test
    fun kontaktFragenIsBesideItAndOpensThePicker() {
        val a = austausch()
        val fragen = a.findViewById<Button>(R.id.austausch_fragen)
        assertEquals("Kontakt fragen", fragen.text.toString())
        val root = fragen.parent as ViewGroup
        assertTrue("after Link schicken", root.indexOfChild(a.knopf()) < root.indexOfChild(fragen))
        val unter = ArrayList<View>().also { a.window.decorView.findViewsWithText(it, "Daten eines Kontakts prüfen und ergänzen lassen", View.FIND_VIEWS_WITH_TEXT) }
        assertEquals("the subline", 1, unter.size)
        fragen.performClick()
        val i = shadowOf(a).nextStartedActivity
        assertEquals(KontaktFragenActivity::class.java.name, i.component?.className)
        assertEquals(KontaktFragenActivity.WAEHLEN, i.action)
        assertEquals("started, nothing to say", View.GONE, a.findViewById<View>(R.id.austausch_fragen_stand).visibility)
        assertFalse(homes.anfragen.any { it.startsWith("POST /napi/kontakte") })
    }

    @Test
    fun aTapSaysItAtOnceThenTheSheetGetsTheLinkInAFriendlySentence() {
        homes.einladen = { MockResponse().setBody(LINK).setBodyDelay(300, TimeUnit.MILLISECONDS) }
        val a = austausch()
        a.knopf().performClick()
        assertEquals("Macht den Link …", a.knopf().text.toString())
        assertFalse("one tap, one link", a.knopf().isEnabled)
        warte { a.blatt() != null }
        val blatt = a.blatt()!!
        assertEquals("Hallo, hier ist Anna! Trag hier bitte deine Kontaktdaten für mich ein: https://www.box.test/kontakt/abc", blatt.text())
        assertNotNull("a picked app is heard", blatt.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER, IntentSender::class.java))
        assertEquals(1, homes.anfragen.count { it == "POST /napi/kontakte/einladen" })
    }

    @Test
    fun anAppPickedSaysSentAndTheButtonWorksAgain() {
        val a = austausch()
        a.knopf().performClick()
        warte { a.blatt() != null }
        a.zurueck(gewaehlt = true)
        assertEquals("Link verschickt. Sobald etwas eingetragen ist, bekommst du Bescheid auf Signal.", a.zeile().text.toString())
        assertEquals(View.VISIBLE, a.zeile().visibility)
        assertEquals("Link schicken", a.knopf().text.toString())
        assertTrue(a.knopf().isEnabled)
    }

    @Test
    fun theSheetClosedWithoutAnAppSaysNotSent() {
        val a = austausch()
        a.knopf().performClick()
        warte { a.blatt() != null }
        a.zurueck(gewaehlt = false)
        assertEquals("Nicht verschickt. Tipp noch einmal, wenn du ihn schicken willst.", a.zeile().text.toString())
        assertTrue(a.knopf().isEnabled)
    }

    @Test
    fun withoutAFirstNameTheSentenceStillGreets() {
        assertEquals("Hallo! Trag hier bitte deine Kontaktdaten für mich ein: https://x.test/k", LinkSchicken.nachricht(ctx(), null, "https://x.test/k"))
        assertEquals("Hallo! Trag hier bitte deine Kontaktdaten für mich ein: https://x.test/k", LinkSchicken.nachricht(ctx(), " ", "https://x.test/k"))
    }

    @Test
    fun homesRefusalIsSaidInItsWordsAndTheButtonWorksAgain() {
        homes.einladen = { MockResponse().setResponseCode(503).setBody("""{"ok":false,"error":"Das Formular ist gerade aus."}""") }
        val a = austausch()
        a.knopf().performClick()
        warte { a.knopf().isEnabled }
        assertEquals("Das Formular ist gerade aus.", a.zeile().text.toString())
        assertEquals("Link schicken", a.knopf().text.toString())
        assertNull("no sheet", a.blatt())
    }

    @Test
    fun aBoxWithoutKontakteSaysSo() {
        homes.einladen = { MockResponse().setResponseCode(404) }
        val a = austausch()
        a.knopf().performClick()
        warte { a.knopf().isEnabled }
        assertEquals("Kontakte sind auf dieser Box nicht eingeschaltet.", a.zeile().text.toString())
    }

    @Test
    fun noAnswerInTimeIsSaid() {
        Austausch.http = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        homes.einladen = { MockResponse().setBody(LINK).setBodyDelay(2, TimeUnit.SECONDS) }
        val a = austausch()
        a.knopf().performClick()
        warte { a.knopf().isEnabled }
        assertEquals("Homes hat nicht rechtzeitig geantwortet. Bitte gleich noch einmal tippen.", a.zeile().text.toString())
        assertNull(a.blatt())
    }

    @Test
    fun notPairedIsSaidWithoutARequest() {
        val a = austausch()
        TokenStore.clear(ctx())
        a.knopf().performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Diese App ist noch nicht mit Homes gekoppelt. Öffne die App und verbinde sie zuerst.", a.zeile().text.toString())
        assertTrue(a.knopf().isEnabled)
        assertFalse(homes.anfragen.contains("POST /napi/kontakte/einladen"))
    }

    @Test
    fun theReplyIsReadByItsStatus() {
        assertEquals(EinladenClient.Ausgang.Link("https://www.box.test/kontakt/abc"), EinladenClient.ausgangAus(200, LINK))
        assertEquals(EinladenClient.Ausgang.NichtGekoppelt, EinladenClient.ausgangAus(401, null))
        assertEquals("a link that is not https is none", EinladenClient.Ausgang.Abgelehnt(200, null), EinladenClient.ausgangAus(200, """{"ok":true,"link":"http://x.test/k"}"""))
        assertEquals(EinladenClient.Ausgang.Abgelehnt(403, "Nein."), EinladenClient.ausgangAus(403, """{"ok":false,"error":"Nein."}"""))
    }

    /**
     * The shortcut asks first (owner field test 2026-11-29), in the one dialog: „Neue Person“ or „Bestehender
     * Kontakt“, Abbrechen under them; nothing is made before a pick, and Abbrechen ends it.
     */
    @Test
    fun theShortcutAsksWhomFirst() {
        val a = Robolectric.buildActivity(LinkSchickenActivity::class.java, Intent("cloud.dopp.homes.teilen.LINK_SCHICKEN")).setup().get()
        val d = ShadowDialog.getLatestDialog() as android.app.AlertDialog
        assertEquals("Kontaktdaten erfragen", d.findViewById<TextView>(R.id.ad_title)!!.text.toString())
        assertTrue(d.findViewById<TextView>(R.id.ad_message)!!.text.startsWith("Wen möchtest du fragen?"))
        val stapel = d.findViewById<ViewGroup>(R.id.ad_items)!!
        assertEquals(listOf("Neue Person", "Bestehender Kontakt"), (0 until stapel.childCount).map { stapel.getChildAt(it).findViewById<TextView>(R.id.ar_label).text.toString() })
        assertFalse(homes.anfragen.any { it.startsWith("POST /napi/kontakte/einladen") })
        d.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Abbrechen ends it", a.isFinishing)
    }

    /** „Bestehender Kontakt“: Daten erfragen with the contact picker first, and gone; no link made. */
    @Test
    fun theShortcutsExistingContactOpensThePicker() {
        val a = Robolectric.buildActivity(LinkSchickenActivity::class.java).setup().get()
        waehle(1)
        val i = shadowOf(a).nextStartedActivity
        assertEquals(KontaktFragenActivity::class.java.name, i.component?.className)
        assertEquals(KontaktFragenActivity.WAEHLEN, i.action)
        assertTrue(a.isFinishing)
        assertFalse(homes.anfragen.any { it.startsWith("POST /napi/kontakte/einladen") })
    }

    @Test
    fun theShortcutSendsInOneStepAndIsGone() {
        val c = Robolectric.buildActivity(LinkSchickenActivity::class.java, Intent("cloud.dopp.homes.teilen.LINK_SCHICKEN")).setup()
        val a = c.get()
        waehle(0)
        assertEquals("said at once", "Macht den Link …", ShadowToast.getTextOfLatestToast())
        warte { a.blatt() != null }
        assertEquals("Hallo, hier ist Anna! Trag hier bitte deine Kontaktdaten für mich ein: https://www.box.test/kontakt/abc", a.blatt()!!.text())
        assertFalse(a.isFinishing)
        a.zurueck(gewaehlt = true)
        assertEquals("Link verschickt. Sobald etwas eingetragen ist, bekommst du Bescheid auf Signal.", ShadowToast.getTextOfLatestToast())
        assertTrue(a.isFinishing)
    }

    @Test
    fun theShortcutSaysAFailureAndIsGone() {
        homes.einladen = { MockResponse().setResponseCode(503).setBody("""{"ok":false,"error":"Das Formular ist gerade aus."}""") }
        val a = Robolectric.buildActivity(LinkSchickenActivity::class.java).setup().get()
        waehle(0)
        warte { a.isFinishing }
        assertEquals("Das Formular ist gerade aus.", ShadowToast.getTextOfLatestToast())
        assertNull(a.blatt())
    }

    @Test
    fun theShortcutOfflineIsSaid() {
        server.shutdown()
        val a = Robolectric.buildActivity(LinkSchickenActivity::class.java).setup().get()
        waehle(0)
        warte { a.isFinishing }
        assertEquals("Homes ist gerade nicht erreichbar. Bitte später noch einmal, im WLAN zu Hause oder mit Netz.", ShadowToast.getTextOfLatestToast())
    }

    /** The shortcut's question answered: [i] 0 „Neue Person“, 1 „Bestehender Kontakt“. */
    private fun waehle(i: Int) {
        val d = ShadowDialog.getLatestDialog() as android.app.AlertDialog
        d.findViewById<ViewGroup>(R.id.ad_items)!!.getChildAt(i).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    companion object {
        const val LINK = """{"ok":true,"link":"https://www.box.test/kontakt/abc","text":"…","gueltig_bis":"2099-01-01T00:00:00Z"}"""
        const val NEU = """{"ok":true,"id":"s1","link":"https://www.box.test/t/tok","gueltig_bis":"2099-01-01T00:00:00Z"}"""
        const val STAND = """{"ok":true,"geoeffnet":false,"eingetragen":false,"gueltig_bis":"2099-01-01T00:00:00Z"}"""
    }
}
