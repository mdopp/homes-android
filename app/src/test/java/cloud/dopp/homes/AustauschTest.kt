package cloud.dopp.homes

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.nfc.NdefMessage
import android.os.Looper
import android.os.PowerManager
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.ausloeser.WlanAnbietenActivity
import cloud.dopp.homes.ausloeser.WlanAnbietenDienst
import cloud.dopp.homes.ausloeser.WlanAngebot
import cloud.dopp.homes.ausloeser.WlanTag
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.sicherung.Kontaktbuch
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Schritt
import cloud.dopp.homes.sicherung.Zeile
import cloud.dopp.homes.teilen.Ankunft
import cloud.dopp.homes.teilen.Austausch
import cloud.dopp.homes.teilen.AustauschActivity
import cloud.dopp.homes.teilen.AustauschClient
import cloud.dopp.homes.teilen.Behalten
import cloud.dopp.homes.teilen.GastWlanActivity
import cloud.dopp.homes.teilen.Teilen
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.teilen.Visitenkarte
import cloud.dopp.homes.teilen.Vorne
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import okhttp3.OkHttpClient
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
import java.io.File
import java.text.SimpleDateFormat
import java.time.Duration
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

/**
 * „Meine Karte teilen“ (owner approved 2026-11-28 and 2026-12-26; mdopp/homes#398): the
 * session starts on „Teilen“ or a touch, its link goes out at once, by code and by touch;
 * „Teilen“ releases exactly the chips switched on, a touch waits for „Freigeben“ —
 * in each state: starting, armed, shared, opened, filled in, refused, over,
 * ended, timed out.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AustauschTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()
    private val schluessel = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vorher = Tresor.schluessel
    private val buchVorher = Ankunft.buch

    private inner class Homes : Dispatcher() {
        var neu: () -> MockResponse = { MockResponse().setResponseCode(201).setBody(NEU) }
        var setzen: () -> MockResponse = { MockResponse().setBody("""{"ok":true}""") }
        var stand: () -> MockResponse = { MockResponse().setBody(STAND) }
        var uebernehmen: () -> MockResponse = { MockResponse().setBody(UEBERNOMMEN) }
        val anfragen = CopyOnWriteArrayList<Pair<String, String>>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            anfragen += "${request.method} ${request.path}" to request.body.readUtf8()
            return when ("${request.method} ${request.path}") {
                "POST /napi/teilen" -> neu()
                "PUT /napi/teilen/s1" -> setzen()
                "GET /napi/teilen/s1" -> stand()
                "DELETE /napi/teilen/s1" -> MockResponse().setBody("""{"ok":true}""")
                "POST /napi/teilen/s1/uebernehmen" -> uebernehmen()
                "POST /napi/kontakte/korrekturen/k1" -> MockResponse().setBody("""{"ok":true}""")
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    private val homes = Homes()
    private val server = MockWebServer().also { it.dispatcher = homes }

    @Before
    fun an() {
        Tresor.schluessel = { schluessel }
        WlanAnbietenActivity.warum = { null }
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit()
            .putString("base_url", server.url("/").toString().trimEnd('/')).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        val k = Visitenkarte.Kontakt("Anna Muster", "+49 30 1234", "anna@example.org", "Hauptstr. 1", null, mobil = "+49 170 9999", geburtstag = "1990-04-01")
        Behalten.setzeVisitenkarte(ctx(), Visitenkarte.vcard(k, Visitenkarte.Feld.entries.toSet()))
    }

    @After
    fun zu() {
        Tresor.schluessel = vorher
        Ankunft.buch = buchVorher
        WlanAngebot.vergessen()
        Austausch.jetzt = null
        Austausch.getippt = false
        Austausch.startet = false
        Austausch.gescheitert = null
        Austausch.wennGestartet = null
        Austausch.http = null
        Teilen.zuletzt = 0
        Teilen.vorn(ctx(), false)
        listOf("tresor", "austausch", "homes_server").forEach { ctx().getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        TokenStore.clear(ctx())
        runCatching { server.shutdown() }
    }

    /** Until [bis], the clock going on by [takt] ms a look: a question lost or still on its way is asked again in 3 s, as on a phone. */
    private fun warte(takt: Long = 0, bis: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!bis() && System.currentTimeMillis() < ende) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(takt))
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** „Teilen“ on Kontakte. */
    private fun geteilt(): AustauschActivity {
        Austausch.getippt = true
        return offen()
    }

    /** Opened any other way: a link, a notification. */
    private fun offen(): AustauschActivity =
        Robolectric.buildActivity(AustauschActivity::class.java, Intent(ctx(), AustauschActivity::class.java)).setup().visible().get()

    /** All six fields of the card switched on, as somebody did before. */
    private fun allesAn() = Visitenkarte.Feld.entries.forEach { Austausch.setzeFeld(ctx(), it, true) }

    private fun AustauschActivity.stand() = findViewById<TextView>(R.id.austausch_stand).text.toString()
    private fun AustauschActivity.meldung() = findViewById<TextView>(R.id.austausch_meldung).text.toString()
    private fun AustauschActivity.chips(): List<CheckBox> =
        findViewById<ViewGroup>(R.id.austausch_felder).let { g -> (0 until g.childCount).map { g.getChildAt(it) as CheckBox } }.filter { it.id != R.id.austausch_wlan }

    private fun AustauschActivity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun AustauschActivity.zu(id: Int) = findViewById<View>(id).visibility != View.VISIBLE
    private fun AustauschActivity.live() = findViewById<View>(R.id.austausch_live).visibility == View.VISIBLE
    private fun AustauschActivity.karte() = findViewById<View>(R.id.austausch_ankunft).visibility == View.VISIBLE

    private fun puts() = homes.anfragen.filter { it.first == "PUT /napi/teilen/s1" }.map { JSONObject(it.second) }

    /** Opened by a link or a notification, not by „Teilen“: nothing goes out by itself. */
    @Test
    fun openedAnyOtherWayItOnlyOffers() {
        val a = offen()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        assertTrue("nothing asked of Homes", homes.anfragen.isEmpty())
        assertNull(Austausch.jetzt)
        assertTrue(a.zu(R.id.austausch_qr) && a.zu(R.id.austausch_beenden))
        assertEquals("Teilen", a.text(R.id.austausch_freigeben))
        a.findViewById<View>(R.id.austausch_freigeben).performClick()
        warte { a.live() }
        assertEquals(1, puts().size)
    }

    /** Before any choice the other sees the name, and nothing else (owner 2026-12-26). */
    @Test
    fun theFirstTimeOnlyTheNameIsOn() {
        val a = geteilt()
        assertEquals(listOf("Nachname"), a.chips().filter { it.isChecked }.map { it.text.toString() })
        warte { a.live() }
        assertEquals(setOf("name"), puts().single().getJSONObject("karte").keys().asSequence().toSet())
    }

    /** A session of a touch not released yet, opened from its notification: it still waits for „Freigeben“. */
    @Test
    fun openedWhileALinkIsOutItIsNotReleasedByThat() {
        Austausch.jetzt = Austausch.Sitzung("s1", "https://www.box.test/t/tok", "2099-01-01T00:00:00Z")
        val a = offen()
        warte { homes.anfragen.isNotEmpty() }
        assertEquals("Mit der Kamera scannen lassen", a.stand())
        assertTrue(puts().isEmpty() && !a.live())
        assertTrue(!a.zu(R.id.austausch_qr) && !a.zu(R.id.austausch_freigeben) && !a.zu(R.id.austausch_beenden))
    }

    /** „Teilen“ while one goes on: the same page, now with what is switched on; turned, it is neither begun again nor asked. */
    @Test
    fun teilenTakesTheRunningSessionAndSurvivesATurn() {
        Austausch.jetzt = Austausch.Sitzung("s1", "https://www.box.test/t/tok", "2099-01-01T00:00:00Z")
        Austausch.getippt = true
        val c = Robolectric.buildActivity(AustauschActivity::class.java).setup().visible()
        warte { c.get().live() }
        c.recreate()
        warte { puts().size == 2 && c.get().live() }
        assertTrue(homes.anfragen.none { it.first == "POST /napi/teilen" })
        assertTrue("the tap counts once", !Austausch.getippt)
    }

    @Test
    fun oneSaysOnceWhoOneIs() {
        Behalten.setzeVisitenkarte(ctx(), null)
        val a = offen()
        assertEquals("Welcher Kontakt bist du?", a.text(R.id.austausch_wer))
        assertFalse(a.zu(R.id.austausch_wer))
        a.findViewById<View>(R.id.austausch_wer).performClick()
        assertEquals(Intent.ACTION_PICK, shadowOf(a).nextStartedActivity.action)
    }

    private fun malen(a: AustauschActivity, name: String) {
        val v = a.findViewById<ViewGroup>(R.id.seite_inhalt).getChildAt(0)
        val b = a.resources.displayMetrics.widthPixels
        v.measure(View.MeasureSpec.makeMeasureSpec(b, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        v.layout(0, 0, b, v.measuredHeight)
        val bild = Bitmap.createBitmap(b, v.measuredHeight, Bitmap.Config.ARGB_8888)
        Canvas(bild).run {
            drawColor(a.getColor(R.color.gestaltung_bg))
            v.draw(this)
        }
        File(RepoFiles.root, "app/build/widget-preview").run {
            mkdirs()
            File(this, "$name.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun teilenShowsTheCodeAndArmsTheLinkAtOnce() {
        homes.neu = { MockResponse().setResponseCode(201).setBody(NEU).setBodyDelay(300, TimeUnit.MILLISECONDS) }
        val a = geteilt()
        assertEquals("Homes macht den Link …", a.stand())
        warte { a.live() }
        assertEquals("POST /napi/teilen", homes.anfragen.first().first)
        assertEquals("the card's first name", "Anna", JSONObject(homes.anfragen.first().second).getString("vorname"))
        assertEquals("Scannen lassen\noder die Handys aneinander halten", a.stand())
        assertFalse(a.zu(R.id.austausch_qr))
        assertEquals("bright for a camera", 1f, a.window.attributes.screenBrightness)
        assertTrue("„Teilen“ was the release", a.zu(R.id.austausch_freigeben))
        assertEquals("https://www.box.test/t/tok", NdefMessage(WlanAngebot.nachricht()!!).records.single().toUri().toString())
        assertTrue(WlanAngebot.einmal)
        malen(a, "teilen")
        WlanAngebot.gelesen()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue(a.stand(), a.stand().startsWith("Link geteilt"))
        assertFalse("the code stays for the next one", a.zu(R.id.austausch_qr))
    }

    /** Nobody held a phone to it for two minutes: it is armed again, as the code is still there. */
    @Test
    fun theTouchIsOfferedAsLongAsTheCode() {
        val a = geteilt()
        warte { a.live() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(125))
        assertEquals("https://www.box.test/t/tok", NdefMessage(WlanAngebot.nachricht()!!).records.single().toUri().toString())
        assertEquals("Scannen lassen\noder die Handys aneinander halten", a.stand())
    }

    @Test
    fun aPhoneWithoutNfcHasTheCode() {
        WlanAnbietenActivity.warum = { "Kein NFC." }
        val a = geteilt()
        warte { a.live() }
        assertEquals("Mit der Kamera scannen lassen", a.stand())
        assertNull(WlanAngebot.nachricht())
    }

    @Test
    fun theFirstNameAlwaysTheFieldsSwitchedAndRemembered() {
        allesAn()
        val a = geteilt()
        assertEquals("Dein Vorname steht immer da: Anna", a.text(R.id.austausch_vorname))
        val s = a.chips()
        assertEquals(listOf("Nachname", "Mobil", "Telefon", "Mail", "Adresse", "Geburtstag"), s.map { it.text.toString() })
        warte { a.live() }
        s[2].isChecked = false
        s[4].isChecked = false
        assertFalse("remembered", Austausch.feldAn(ctx(), Visitenkarte.Feld.TELEFON))
        warte { a.text(R.id.austausch_sieht) == "✓ Sieht jetzt: Vorname, Nachname, Mobil, Mail, Geburtstag" }
        assertEquals("what the page shows, in one line", "✓ Sieht jetzt: Vorname, Nachname, Mobil, Mail, Geburtstag", a.text(R.id.austausch_sieht))
        assertEquals("", a.meldung())
        val p = puts().last()
        assertEquals("Anna", p.getString("vorname"))
        val k = p.getJSONObject("karte")
        assertEquals(setOf("name", "mobil", "mail", "geburtstag"), k.keys().asSequence().toSet())
        assertEquals("Anna Muster", k.getString("name"))
        assertTrue("no guest Wi-Fi set: none", p.isNull("wlan"))
        assertTrue("the form: on by default (owner feedback 2026-11-28)", p.getBoolean("eintragen"))
        assertFalse("the next time as left", offen().chips()[2].isChecked)
    }

    @Test
    fun theGuestWifiIsOffUntilChosenAndAChipTakesItBack() {
        Behalten.setzeGastWlan(ctx(), WlanTag.Netz("Gast", WlanTag.Schutz.WPA2.authentifizierung, "geheim123"))
        Austausch.setzeFeld(ctx(), Visitenkarte.Feld.NAME, false)
        val a = geteilt()
        warte { a.live() }
        assertTrue("off before a choice", puts().last().isNull("wlan"))
        assertTrue("no field: no card", puts().last().isNull("karte"))
        val wlan = a.findViewById<CheckBox>(R.id.austausch_wlan)
        assertEquals("Gast-WLAN", wlan.text.toString())
        wlan.isChecked = true
        warte { a.text(R.id.austausch_sieht) == "✓ Sieht jetzt: Vorname, Gast-WLAN" }
        assertEquals("""{"ssid":"Gast","kennwort":"geheim123"}""", puts().last().getJSONObject("wlan").toString())
        assertTrue("remembered", Austausch.wlanAn(ctx()))
        wlan.isChecked = false
        warte { a.text(R.id.austausch_sieht) == "✓ Sieht jetzt: Vorname" }
        assertTrue("taken back", puts().last().isNull("wlan"))
    }

    /** Chips switched while Homes still sets the last ones: what is on at the end is what the page shows. */
    @Test
    fun aChipSwitchedWhileOneIsSetGoesAfterIt() {
        val a = geteilt()
        warte { a.live() }
        homes.setzen = { MockResponse().setBody("""{"ok":true}""").setBodyDelay(300, TimeUnit.MILLISECONDS) }
        a.chips()[1].isChecked = true
        a.chips()[3].isChecked = true
        a.chips()[1].isChecked = false
        warte { a.text(R.id.austausch_sieht) == "✓ Sieht jetzt: Vorname, Nachname, Mail" }
        assertEquals(setOf("name", "mail"), puts().last().getJSONObject("karte").keys().asSequence().toSet())
        assertEquals("not one each", 3, puts().size)
    }

    @Test
    fun anOlderHomesThatKeepsTheFormToAdminsSaysSoAndTheSwitchGoesOff() {
        homes.setzen = { MockResponse().setResponseCode(403).setBody("""{"ok":false,"error":"Kontakte des Hauses lässt nur ein Admin prüfen."}""") }
        val a = geteilt()
        val e = a.findViewById<CheckBox>(R.id.austausch_eintragen)
        assertTrue("on by default", e.isChecked)
        warte { a.meldung().isNotEmpty() }
        assertEquals("Kontakte des Hauses lässt nur ein Admin prüfen.", a.meldung())
        assertTrue(puts().single().getBoolean("eintragen"))
        assertFalse("switched off again", e.isChecked)
        homes.setzen = { MockResponse().setBody("""{"ok":true}""") }
        a.findViewById<Button>(R.id.austausch_freigeben).performClick()
        warte { a.live() }
        assertFalse("without it", puts().last().getBoolean("eintragen"))
    }

    @Test
    fun theStatusFollowsThePageEvery3Seconds() {
        homes.stand = { MockResponse().setBody("""{"ok":true,"geoeffnet":true,"eingetragen":false,"gueltig_bis":"2099-01-01T00:00:00Z"}""") }
        val a = geteilt()
        warte(100) { a.stand().contains("Seite geöffnet") }
        assertEquals("Link geteilt · Seite geöffnet", a.stand())
        homes.stand = { MockResponse().setBody("""{"ok":true,"geoeffnet":true,"eingetragen":true,"gueltig_bis":"2099-01-01T00:00:00Z"}""") }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        warte(100) { a.stand().contains("hat eingetragen") }
        assertEquals("Link geteilt · Seite geöffnet · hat eingetragen", a.stand())
    }

    @Test
    fun overOnceHomesSaysSo() {
        homes.stand = { MockResponse().setResponseCode(410).setBody("""{"ok":false,"error":"Dieses Teilen ist schon vorbei. Starte ein neues."}""") }
        val a = geteilt()
        warte(100) { a.stand().contains("vorbei") && !a.findViewById<Button>(R.id.austausch_freigeben).isEnabled }
        assertEquals("Dieses Teilen ist schon vorbei. Starte ein neues.", a.stand())
        assertNull(Austausch.jetzt)
        assertFalse(a.findViewById<Button>(R.id.austausch_freigeben).isEnabled)
        assertEquals("Schließen", a.findViewById<Button>(R.id.austausch_beenden).text.toString())
    }

    @Test
    fun itsTimeIsUpByItself() {
        assertTrue(AustauschActivity.abgelaufen("2026-11-28T10:00:00Z", 1_795_860_000_000))
        assertFalse(AustauschActivity.abgelaufen("2026-11-28T10:00:00Z", 1_795_849_000_000))
        assertFalse("unreadable: not", AustauschActivity.abgelaufen("bald", 0))
    }

    @Test
    fun beendenEndsItOnHomes() {
        val a = geteilt()
        warte { Austausch.jetzt != null }
        a.findViewById<Button>(R.id.austausch_beenden).performClick()
        warte { a.stand().startsWith("Beendet") }
        assertTrue(homes.anfragen.any { it.first == "DELETE /napi/teilen/s1" })
        assertNull(Austausch.jetzt)
        a.findViewById<Button>(R.id.austausch_beenden).performClick()
        assertTrue("then it closes", a.isFinishing)
    }

    @Test
    fun tooManyAndNoAnswerAreSaid() {
        homes.neu = { MockResponse().setResponseCode(429).setBody("""{"ok":false,"error":"Du teilst gerade schon fünfmal. Beende eins davon, dann geht es wieder."}""") }
        val a = geteilt()
        warte { !a.stand().startsWith("Homes macht") }
        assertEquals("Du teilst gerade schon fünfmal. Beende eins davon, dann geht es wieder.", a.stand())
        assertNull(WlanAngebot.nachricht())
        Austausch.http = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        homes.neu = { MockResponse().setResponseCode(201).setBody(NEU).setBodyDelay(2, TimeUnit.SECONDS) }
        val b = geteilt()
        warte { !b.stand().startsWith("Homes macht") }
        assertEquals("Homes hat nicht rechtzeitig geantwortet. Bitte gleich noch einmal tippen.", b.stand())
    }

    private fun nm() = shadowOf(ctx().getSystemService(NotificationManager::class.java))

    /** What the touch started, as the activity it opens. */
    private fun gestartet(): Intent = shadowOf(ctx() as Application).nextStartedActivity

    @Test
    fun aTouchFromTheBoundServiceOpensWasTeilenAtOnceWhichWaitsForTheSession() {
        homes.neu = { MockResponse().setResponseCode(201).setBody(NEU).setBodyDelay(500, TimeUnit.MILLISECONDS) }
        val dienst = Robolectric.setupService(WlanAnbietenDienst::class.java)
        Teilen.zuletzt = 0
        Teilen.anfrage(dienst, 90_000_000)
        val i = gestartet()
        assertEquals("started on the touch, before Homes answered", AustauschActivity::class.java.name, i.component?.className)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(i.getBooleanExtra(AustauschActivity.BERUEHRT, false))
        val a = Robolectric.buildActivity(AustauschActivity::class.java, i).setup().get()
        assertEquals("Homes macht den Link …", a.stand())
        assertFalse(a.findViewById<Button>(R.id.austausch_freigeben).isEnabled)
        warte { Austausch.jetzt != null && !Austausch.startet }
        assertEquals("https://www.box.test/t/tok", NdefMessage(WlanAngebot.nachricht()!!).records.single().toUri().toString())
        assertTrue(a.stand(), a.stand().startsWith("Halte das andere Telefon an deins"))
        assertTrue(a.findViewById<Button>(R.id.austausch_freigeben).isEnabled)
        assertEquals("Freigeben", a.text(R.id.austausch_freigeben))
        assertTrue("a touch is no release: the first name only", puts().isEmpty() && !a.live())
        WlanAngebot.gelesen()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertTrue(a.stand(), a.stand().startsWith("Link geteilt"))
        assertTrue("it came: no notification", nm().allNotifications.isEmpty())
        assertEquals("one session, not two", 1, homes.anfragen.count { it.first == "POST /napi/teilen" })
    }

    @Test
    fun aRefusedStartPostsTheQuestionOnItsNewChannelUntilTheSessionEnds() {
        val bis = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(System.currentTimeMillis() + 3_000))
        homes.neu = { MockResponse().setResponseCode(201).setBody(NEU.replace("2099-01-01T00:00:00Z", bis)) }
        val manager = ctx().getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("teilen", "alt", NotificationManager.IMPORTANCE_DEFAULT))
        val verweigert = object : ContextWrapper(ctx()) {
            override fun startActivity(intent: Intent?) = throw SecurityException("background activity start")
        }
        Teilen.zuletzt = 0
        Teilen.anfrage(verweigert, 94_000_000)
        val n = nm().allNotifications.single()
        assertEquals("Kontakt teilen: Was darf er sehen?", shadowOf(n).contentTitle.toString())
        assertEquals("teilen-frage", n.channelId)
        assertEquals(Notification.CATEGORY_MESSAGE, n.category)
        assertEquals("no timeout", 0L, n.timeoutAfter)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel("teilen-frage").importance)
        assertNull("the old channel, kept at its first importance, is gone", manager.getNotificationChannel("teilen"))
        assertEquals(AustauschActivity::class.java.name, shadowOf(n.contentIntent).savedIntent.component?.className)
        warte { Austausch.jetzt != null && !Austausch.startet }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals("still there, no timeout", 1, nm().allNotifications.size)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertNull("over: no session going", Austausch.jetzt)
        assertTrue("over: the question gone", nm().allNotifications.isEmpty())
    }

    @Test
    fun aStartThatDoesNotComeWithinAMomentPostsTheQuestionAndWasTeilenTakesItAway() {
        Teilen.zuletzt = 0
        Teilen.anfrage(ctx(), 95_000_000)
        val i = gestartet()
        warte { Austausch.jetzt != null && !Austausch.startet }
        assertTrue("not yet", nm().allNotifications.isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Teilen.ERSCHEINT_MS + 100))
        assertEquals("Kontakt teilen: Was darf er sehen?", shadowOf(nm().allNotifications.single()).contentTitle.toString())
        val a = Robolectric.buildActivity(AustauschActivity::class.java, i).setup().get()
        assertTrue("answered: gone", nm().allNotifications.isEmpty())
        WlanAngebot.gelesen()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertTrue(a.stand(), a.stand().startsWith("Link geteilt"))
    }

    @Test
    fun aTouchWhoseSessionHomesRefusesSaysWhyOnWasTeilen() {
        homes.neu = { MockResponse().setResponseCode(429).setBody("""{"ok":false,"error":"Du teilst gerade schon fünfmal. Beende eins davon, dann geht es wieder."}""") }
        Teilen.zuletzt = 0
        Teilen.anfrage(ctx(), 96_000_000)
        val i = gestartet()
        warte { !Austausch.startet }
        val a = Robolectric.buildActivity(AustauschActivity::class.java, i).setup().get()
        assertEquals("Du teilst gerade schon fünfmal. Beende eins davon, dann geht es wieder.", a.stand())
        assertNull(WlanAngebot.nachricht())
        assertNull(Austausch.gescheitert)
    }

    @Test
    fun aStaleSessionDoesNotBlockTheNextTouchAndALiveOneNotOnScreenIsEnded() {
        Austausch.jetzt = Austausch.Sitzung("s0", "https://www.box.test/t/alt", "2000-01-01T00:00:00Z")
        Teilen.zuletzt = 0
        Teilen.anfrage(ctx(), 97_000_000)
        warte { Austausch.jetzt?.id == "s1" && !Austausch.startet }
        assertEquals("expired: not ended, just gone", 0, homes.anfragen.count { it.first == "DELETE /napi/teilen/s0" })
        Austausch.jetzt = Austausch.Sitzung("s0", "https://www.box.test/t/alt", "2099-01-01T00:00:00Z")
        Teilen.anfrage(ctx(), 98_000_000)
        warte { Austausch.jetzt?.id == "s1" && homes.anfragen.any { it.first == "DELETE /napi/teilen/s0" } }
        assertEquals(2, homes.anfragen.count { it.first == "POST /napi/teilen" })
        assertEquals("https://www.box.test/t/tok", NdefMessage(WlanAngebot.nachricht()!!).records.single().toUri().toString())
    }

    @Test
    fun aTouchWhileAScreenOfTheAppIsInFrontOpensWasTeilenAtOnce() {
        val vorn = Robolectric.buildActivity(GastWlanActivity::class.java).setup().get()
        assertEquals("the resumed screen counts, screen on and unlocked", vorn, Vorne.aktivitaet())
        Teilen.zuletzt = 0
        Teilen.anfrage(ctx(), 92_000_000)
        warte { shadowOf(vorn).peekNextStartedActivity() != null }
        assertEquals(AustauschActivity::class.java.name, shadowOf(vorn).nextStartedActivity.component?.className)
        assertTrue("no notification needed", shadowOf(ctx().getSystemService(NotificationManager::class.java)).allNotifications.isEmpty())
        warte { Austausch.jetzt != null && !Austausch.startet }
        assertEquals("https://www.box.test/t/tok", NdefMessage(WlanAngebot.nachricht()!!).records.single().toUri().toString())
    }

    @Test
    fun aScreenGoneToTheBackgroundIsNotWhereWasTeilenStartsFrom() {
        val c = Robolectric.buildActivity(GastWlanActivity::class.java).setup()
        c.pause().stop()
        assertNull("paused: not in front", Vorne.aktivitaet())
        Teilen.zuletzt = 0
        Teilen.anfrage(ctx(), 93_000_000)
        val i = gestartet()
        assertEquals(AustauschActivity::class.java.name, i.component?.className)
        assertTrue("from the touch's context, not the screen in the background", i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        warte { Austausch.jetzt != null && !Austausch.startet }
    }

    @Test
    fun aLockedPhoneIsNotInFront() {
        val vorn = Robolectric.buildActivity(GastWlanActivity::class.java).setup().get()
        shadowOf(ctx().getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertNull(Vorne.aktivitaet())
        shadowOf(ctx().getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(false)
        assertNull("screen off", Vorne.aktivitaet())
        shadowOf(ctx().getSystemService(PowerManager::class.java)).setIsInteractive(true)
        assertEquals(vorn, Vorne.aktivitaet())
    }

    @Test
    fun withTheSwitchOffATouchOnlyAsks() {
        Austausch.setzeBeiBeruehrung(ctx(), false)
        Teilen.zuletzt = 0
        Teilen.anfrage(ctx(), 91_000_000)
        shadowOf(Looper.getMainLooper()).idle()
        val n = shadowOf(ctx().getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Ein Telefon möchte etwas von dir. Was teilen?", shadowOf(n).contentTitle.toString())
        assertTrue(homes.anfragen.isEmpty())
        assertNull(WlanAngebot.nachricht())
    }

    @Test
    fun theRepliesByStatus() {
        val gut: (JSONObject) -> AustauschClient.Antwort? = { AustauschClient.Antwort.Ok }
        assertEquals(AustauschClient.Antwort.Vorbei("weg"), AustauschClient.antwortAus(404, """{"ok":false,"error":"weg"}""", gut))
        assertEquals(AustauschClient.Antwort.Abgelehnt(400, "Ein Feld passt nicht."), AustauschClient.antwortAus(400, """{"ok":false,"error":"Ein Feld passt nicht."}""", gut))
        assertEquals(AustauschClient.Antwort.NichtGekoppelt, AustauschClient.antwortAus(401, null, gut))
        assertNull("a birthday Homes cannot read is left out", Austausch.karteJson(mapOf(Visitenkarte.Feld.GEBURTSTAG to "1.4.1990"), setOf(Visitenkarte.Feld.GEBURTSTAG)))
        assertEquals("""{"ssid":"Gast","offen":true}""", Austausch.wlanJson(WlanTag.Netz("Gast", WlanTag.Schutz.OFFEN.authentifizierung, "")).toString())
    }

    /** The phone's contacts, as a list: what was asked and written. */
    private class Buch : Kontaktbuch {
        val geschrieben = CopyOnWriteArrayList<List<Schritt>>()
        override fun zeilen(uid: String, name: String) = listOf(Zeile(7, 70, StructuredName.CONTENT_ITEM_TYPE, mapOf(StructuredName.DISPLAY_NAME to name)))
        override fun neu(name: String) = listOf(Zeile(-1, Korrigieren.NEU, "", emptyMap()))
        override fun schreiben(schritte: List<Schritt>) {
            geschrieben += schritte
        }
    }

    private val buch = Buch()

    /** „Was teilen?“ with the guest's answer arrived ([eingang] the stand's), the contacts permission granted unless [erlaubt] is false. */
    private fun angekommen(eingang: String = EINGANG, erlaubt: Boolean = true): AustauschActivity {
        Ankunft.buch = { buch }
        if (erlaubt) shadowOf(ctx() as Application).grantPermissions(Manifest.permission.WRITE_CONTACTS)
        homes.stand = { MockResponse().setBody("""{"ok":true,"geoeffnet":true,"eingetragen":true,"gueltig_bis":"2099-01-01T00:00:00Z","eingang":$eingang}""") }
        val a = geteilt()
        warte { a.karte() }
        return a
    }

    private fun uebernahmen() = homes.anfragen.filter { it.first == "POST /napi/teilen/s1/uebernehmen" }.map { JSONObject(it.second) }

    @Test
    fun releasedTheScreenSaysWhatThePageShowsAndWaitsForTheGuest() {
        val a = geteilt()
        warte { a.live() }
        assertEquals("Wartet auf die Daten …", a.text(R.id.austausch_wartet))
        assertFalse("a gentle progress", a.zu(R.id.austausch_fortschritt))
        assertFalse("nothing came yet", a.karte())
        a.findViewById<CheckBox>(R.id.austausch_eintragen).isChecked = false
        assertFalse("remembered", Austausch.eintragenAn(ctx()))
        warte { puts().size == 2 && a.zu(R.id.austausch_fortschritt) }
        assertEquals("no form out: nothing to wait for", "Fertig? Dann Beenden.", a.text(R.id.austausch_wartet))
        assertTrue(a.zu(R.id.austausch_fortschritt))
    }

    @Test
    fun theGuestsAnswerArrivesAsACardAndOneTapPutsItIntoMyContacts() {
        homes.uebernehmen = { MockResponse().setBody(UEBERNOMMEN).setBodyDelay(300, TimeUnit.MILLISECONDS) }
        val a = angekommen()
        assertTrue("at once, on the live state", a.live())
        assertEquals("AB", a.text(R.id.ankunft_avatar))
        assertEquals("Anna Beispiel", a.text(R.id.ankunft_name))
        val chips = a.findViewById<ChipGroup>(R.id.ankunft_felder)
        assertEquals(listOf("+49 170 1234567", "anna@example.org"), (0 until chips.childCount).map { (chips.getChildAt(it) as Chip).text.toString() })
        assertTrue("the waiting line went", a.zu(R.id.austausch_wartet) && a.zu(R.id.austausch_fortschritt))
        val ja = a.findViewById<Button>(R.id.ankunft_ja)
        assertEquals("In meine Kontakte", ja.text.toString())
        assertTrue("one button: no Neu anlegen", a.zu(R.id.ankunft_neu))
        assertFalse(a.zu(R.id.ankunft_spaeter))
        ja.performClick()
        assertEquals("pressed: at once", "Speichert …", ja.text.toString())
        assertFalse(ja.isEnabled)
        warte { !a.zu(R.id.ankunft_haken) }
        assertEquals("Anna ist in deinen Kontakten.", a.text(R.id.ankunft_satz))
        assertTrue("done: no buttons", a.zu(R.id.ankunft_ja) && a.zu(R.id.ankunft_spaeter))
        assertEquals("a new contact", "", uebernahmen().single().getString("ziel"))
        assertTrue("written into the phone", buch.geschrieben.isNotEmpty())
        warte { homes.anfragen.any { it.first == "POST /napi/kontakte/korrekturen/k1" } }
        assertEquals(listOf(0, 2), homes.anfragen.first { it.first == "POST /napi/kontakte/korrekturen/k1" }.second.let { JSONObject(it).getJSONArray("geschrieben") }.let { j -> (0 until j.length()).map(j::getInt) })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        warte { homes.anfragen.count { it.first == "GET /napi/teilen/s1" } > 2 }
        assertFalse("the next poll keeps it done", a.zu(R.id.ankunft_haken))
    }

    @Test
    fun anAnswerThatMayBeOneOfMyContactsAsksOnceWithTwoButtons() {
        val a = angekommen(EINGANG_KANDIDAT)
        assertEquals("Gehört zu Anna B.?", a.text(R.id.ankunft_satz))
        assertEquals("Zusammenführen", a.text(R.id.ankunft_ja))
        assertFalse(a.zu(R.id.ankunft_neu))
        a.findViewById<Button>(R.id.ankunft_ja).performClick()
        warte { !a.zu(R.id.ankunft_haken) }
        assertEquals("lk1", uebernahmen().single().getString("ziel"))
        val b = angekommen(EINGANG_KANDIDAT)
        b.findViewById<Button>(R.id.ankunft_neu).performClick()
        assertEquals("Speichert …", b.text(R.id.ankunft_neu))
        warte { !b.zu(R.id.ankunft_haken) }
        assertEquals("Neu anlegen: a new one", "", uebernahmen().last().getString("ziel"))
    }

    @Test
    fun nothingNewForTheContactItJoinsIsDoneWithNothingWritten() {
        homes.uebernehmen = { MockResponse().setBody("""{"ok":true,"name":"Anna Beispiel"}""") }
        val a = angekommen(EINGANG_KANDIDAT)
        a.findViewById<Button>(R.id.ankunft_ja).performClick()
        warte { !a.zu(R.id.ankunft_haken) }
        assertEquals("Anna ist in deinen Kontakten.", a.text(R.id.ankunft_satz))
        assertTrue(buch.geschrieben.isEmpty())
        assertTrue(homes.anfragen.none { it.first.startsWith("POST /napi/kontakte/korrekturen") })
    }

    @Test
    fun laterLeavesItInMyTasksAndTakesNothing() {
        val a = angekommen()
        a.findViewById<Button>(R.id.ankunft_spaeter).performClick()
        assertEquals("Liegt in deinen Aufgaben.", a.text(R.id.ankunft_satz))
        assertTrue(a.zu(R.id.ankunft_ja))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals("Liegt in deinen Aufgaben.", a.text(R.id.ankunft_satz))
        assertTrue(uebernahmen().isEmpty())
        assertTrue(buch.geschrieben.isEmpty())
    }

    @Test
    fun aRefusalIsSaidOnTheCardAndTheButtonWorksAgain() {
        homes.uebernehmen = { MockResponse().setResponseCode(409).setBody("""{"ok":false,"error":"Das ist schon übernommen."}""") }
        val a = angekommen()
        a.findViewById<Button>(R.id.ankunft_ja).performClick()
        warte { a.text(R.id.ankunft_satz).isNotEmpty() }
        assertEquals("Das ist schon übernommen.", a.text(R.id.ankunft_satz))
        assertTrue("usable again", a.findViewById<Button>(R.id.ankunft_ja).isEnabled)
        assertEquals("In meine Kontakte", a.text(R.id.ankunft_ja))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        warte { homes.anfragen.count { it.first == "GET /napi/teilen/s1" } > 2 }
        assertEquals("kept over the next poll", "Das ist schon übernommen.", a.text(R.id.ankunft_satz))
        assertTrue(buch.geschrieben.isEmpty())
    }

    @Test
    fun noAnswerInTimeIsAnHonestLine() {
        val a = angekommen()
        Austausch.http = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        homes.uebernehmen = { MockResponse().setBody(UEBERNOMMEN).setBodyDelay(2, TimeUnit.SECONDS) }
        a.findViewById<Button>(R.id.ankunft_ja).performClick()
        warte { a.text(R.id.ankunft_satz).isNotEmpty() }
        assertEquals("Homes hat nicht rechtzeitig geantwortet. Bitte gleich noch einmal tippen.", a.text(R.id.ankunft_satz))
        assertTrue(a.findViewById<Button>(R.id.ankunft_ja).isEnabled)
    }

    @Test
    @Suppress("DEPRECATION") // the permission's answer as Android delivers it, through the activity
    fun withoutTheContactsPermissionNothingIsTakenAndItIsSaid() {
        val a = angekommen(erlaubt = false)
        a.findViewById<Button>(R.id.ankunft_ja).performClick()
        val frage = shadowOf(a).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.WRITE_CONTACTS), frage.requestedPermissions.toList())
        a.onRequestPermissionsResult(frage.requestCode, frage.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Ohne Zugriff auf Kontakte geht es nicht. Liegt in deinen Aufgaben.", a.text(R.id.ankunft_satz))
        assertTrue(uebernahmen().isEmpty())
    }

    @Test
    fun openedAgainItSaysWhatBecameOfIt() {
        val a = angekommen(EINGANG.replace("\"offen\"", "\"fertig\""))
        assertFalse("written already: the check", a.zu(R.id.ankunft_haken))
        assertEquals("Anna ist in deinen Kontakten.", a.text(R.id.ankunft_satz))
        assertTrue(a.zu(R.id.ankunft_ja))
        val b = angekommen(EINGANG.replace("\"offen\"", "\"verworfen\""))
        assertEquals("Auf Homes verworfen.", b.text(R.id.ankunft_satz))
        assertTrue(b.zu(R.id.ankunft_ja))
        val c = angekommen(EINGANG_KANDIDAT.replace("\"offen\"", "\"wartet\""))
        assertEquals("taken, not yet on the phone: one button, no question", "In meine Kontakte", c.text(R.id.ankunft_ja))
        assertTrue(c.zu(R.id.ankunft_neu))
    }

    @Test
    fun theAnswerAsHomesSendsIt() {
        val e = AustauschClient.eingangAus(JSONObject("""{"eingang":$EINGANG_KANDIDAT}"""))!!
        assertEquals("e1", e.id)
        assertEquals(listOf("telefon" to "+49 170 1234567", "mail" to "anna@example.org"), e.felder)
        assertEquals(AustauschClient.Kandidat("lk1", "Anna B."), e.kandidat)
        assertEquals(AustauschClient.OFFEN, e.stand)
        assertNull("none came", AustauschClient.eingangAus(JSONObject(STAND)))
        assertNull("no id: none", AustauschClient.eingangAus(JSONObject("""{"eingang":{"name":"x"}}""")))
        val u = AustauschClient.antwortAus(200, UEBERNOMMEN) { o -> AustauschClient.Antwort.Ok.takeIf { o.has("korrektur") } }
        assertEquals(AustauschClient.Antwort.Ok, u)
    }

    private companion object {
        const val EINGANG = """{"id":"e1","name":"Anna Beispiel","initialen":"AB","felder":[{"art":"telefon","wert":"+49 170 1234567"},{"art":"mail","wert":"anna@example.org"}],"stand":"offen"}"""
        const val EINGANG_KANDIDAT = """{"id":"e1","name":"Anna Beispiel","initialen":"AB","felder":[{"art":"telefon","wert":"+49 170 1234567"},{"art":"mail","wert":"anna@example.org"}],""" +
            """"kandidat":{"uid":"lk1","name":"Anna B.","gruende":["mobil"]},"stand":"offen"}"""
        const val UEBERNOMMEN = """{"ok":true,"name":"Anna Beispiel","korrektur":{"id":"k1","uid":"","name":"Anna Beispiel","aenderungen":[""" +
            """{"nr":0,"art":"name","vorher":"","nachher":"Anna Beispiel","vorher_teile":{},"nachher_teile":{"vorname":"Anna","nachname":"Beispiel"}},""" +
            """{"nr":2,"art":"telefon","vorher":"","nachher":"+49 170 1234567","nachher_art":"mobil"}]}}"""
        const val NEU = """{"ok":true,"id":"s1","link":"https://www.box.test/t/tok","gueltig_bis":"2099-01-01T00:00:00Z"}"""
        const val STAND = """{"ok":true,"geoeffnet":false,"eingetragen":false,"gueltig_bis":"2099-01-01T00:00:00Z"}"""
    }
}
