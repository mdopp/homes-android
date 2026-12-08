package cloud.dopp.homes

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import android.provider.ContactsContract
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.auftraege.AuftragTeilenActivity
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.fragen.FragenClient
import cloud.dopp.homes.fragen.FragenClient.Ausgang
import cloud.dopp.homes.fragen.GeteilteKarte
import cloud.dopp.homes.fragen.KeinKontakt
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.fragen.KontaktWahl
import cloud.dopp.homes.fragen.Weitergeben
import cloud.dopp.homes.kann.Kann
import cloud.dopp.homes.kann.Teilen
import cloud.dopp.homes.ui.ShareActivity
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
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Daten erfragen (owner 2026-11-28; owner field test 2026-11-29): the card a
 * contacts app shares, or the contact picked in Android's picker, is read
 * tolerantly (Samsung's vCard 2.1 with QUOTED-PRINTABLE, Google's 3.0), Homes'
 * answer is said on the screen itself in each state (owner 2026-11-28: „direkt
 * als Screen“, never a dialog) — reading, picking, running, found in one's own
 * contacts, in the household's book, in none (asked all the same), no way but
 * „Andere App …“, more than one (a button each), failed, timed out, not paired,
 * the picker cancelled or refused — and the target follows the box's `kontakte`
 * module.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KontaktFragenTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private inner class Homes : Dispatcher() {
        var antwort: () -> MockResponse = { MockResponse().setBody(GEFUNDEN) }
        val anfragen = CopyOnWriteArrayList<Pair<String, String>>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            anfragen += "${request.method} ${request.path}" to request.body.readUtf8()
            return if (request.path == "/napi/kontakte/fragen") antwort() else MockResponse().setResponseCode(404)
        }
    }

    private val homes = Homes()
    private val server = MockWebServer().also { it.dispatcher = homes }
    private val base get() = server.url("/").toString().trimEnd('/')

    @Before
    fun gekoppelt() {
        // the plain test server as the paired Homes (ServerStore keeps https only)
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().putString("base_url", base).commit()
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
    }

    @After
    fun zu() {
        KontaktFragenActivity.http = null
        ctx().getSharedPreferences("homes_server", Context.MODE_PRIVATE).edit().clear().commit()
        TokenStore.clear(ctx())
        Teilen.schalten(ctx(), null)
        runCatching { server.shutdown() }
    }

    // --- the card ---------------------------------------------------------------

    @Test
    fun samsungsVcard21WithQuotedPrintableIsRead() {
        val k = GeteilteKarte.lies(SAMSUNG)!!
        assertEquals("Dr. Jürgen Müller-Lüdenscheid von und zu Großenhain", k.name)
        assertEquals("each number once, in the card's order", listOf("+49 170 1234567", "030 1234567"), k.telefon)
        assertEquals(listOf("juergen@example.de"), k.mail)
    }

    @Test
    fun googlesVcard30IsRead() {
        val k = GeteilteKarte.lies(GOOGLE)!!
        assertEquals("Anna Schäfer", k.name)
        assertEquals(listOf("+49 151 2345678", "+49 89 123456-0"), k.telefon)
        assertEquals(listOf("anna@example.org", "anna.schaefer@firma.example"), k.mail)
    }

    @Test
    fun theFirstCardOfSeveralAndItsFoldsCount() {
        val zwei = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Maximilian von Hohenzollern-Sigmar\r\n ingen\r\nTEL;VALUE=uri;TYPE=cell:tel:+49-170-1\r\n" +
            "END:VCARD\r\nBEGIN:VCARD\r\nVERSION:3.0\r\nFN:Zweite Karte\r\nTEL:0800 2\r\nEND:VCARD\r\n"
        val k = GeteilteKarte.lies(zwei)!!
        assertEquals("Maximilian von Hohenzollern-Sigmaringen", k.name)
        assertEquals(listOf("+49-170-1"), k.telefon)
    }

    @Test
    fun withoutFnTheNameIsNsPartsAndAnOtherCharsetIsDecoded() {
        val n = "BEGIN:VCARD\nVERSION:2.1\nN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller;J=C3=BCrgen;;;\nEND:VCARD\n"
        assertEquals("Jürgen Müller", GeteilteKarte.lies(n)!!.name)
        val latin = "BEGIN:VCARD\nVERSION:2.1\nFN;QUOTED-PRINTABLE;CHARSET=ISO-8859-1:J=FCrgen\nEND:VCARD\n"
        assertEquals("2.1's bare parameter", "Jürgen", GeteilteKarte.lies(latin)!!.name)
    }

    @Test
    fun textThatIsNoVcardIsNoCardAndAnEmptyCardIsEmpty() {
        assertNull(GeteilteKarte.lies("Anna Schäfer\nMobil: 0151 2345678"))
        assertNull(GeteilteKarte.lies(""))
        assertTrue(GeteilteKarte.lies("BEGIN:VCARD\nVERSION:3.0\nNOTE:nur das\nEND:VCARD")!!.leer)
        assertEquals("a broken escape stays as it stands", "a=Zb", String(GeteilteKarte.qpBytes("a=Zb")))
    }

    // --- Homes' answer ------------------------------------------------------------

    @Test
    fun everyAnswerIsAnOutcome() {
        val g = FragenClient.ausgangAus(200, GEFUNDEN) as Ausgang.Gefunden
        assertEquals(Ausgang.Gefunden("Anna Schäfer", "Anna", TEXT, listOf("Adresse", "Geburtstag"), "+491512345678", "anna@example.org", "eigen"), g)
        val alt = FragenClient.ausgangAus(200, """{"ok":true,"kontakt":"A","link":"https://x/k","telefon":"","mail":""}""") as Ausgang.Gefunden
        assertEquals("https://x/k", alt.text)
        assertEquals("\"\" is none", Triple(null, null, null), Triple(alt.telefon, alt.mail, alt.wo))
        assertEquals("a uid gone", Ausgang.Abgelehnt(404, WEG), FragenClient.ausgangAus(404, """{"ok":false,"error":"$WEG"}"""))
        assertEquals(Ausgang.Abgelehnt(404, null), FragenClient.ausgangAus(404, "404 page not found"))
        assertEquals(
            Ausgang.Mehrere(listOf(FragenClient.Kandidat("Anna Schäfer (Schwester)", "u1"), FragenClient.Kandidat("Anna Schäfer", "u2")), null),
            FragenClient.ausgangAus(409, MEHRERE),
        )
        assertEquals(Ausgang.Abgelehnt(403, "Das darfst du nicht."), FragenClient.ausgangAus(403, """{"ok":false,"error":"Das darfst du nicht."}"""))
        assertEquals(Ausgang.NichtGekoppelt, FragenClient.ausgangAus(401, """{"error":"unauthorized"}"""))
        assertEquals("ok without a text", Ausgang.Abgelehnt(200, null), FragenClient.ausgangAus(200, """{"ok":true}"""))
    }

    @Test
    fun theRequestCarriesTheCardAndTheClientEndsInTimeOrOffline() {
        val k = GeteilteKarte.lies(GOOGLE)!!
        val c = FragenClient(base, "homes_device_T", OkHttpClient())
        assertTrue(c.fragen(k) is Ausgang.Gefunden)
        val body = JSONObject(homes.anfragen.last().second)
        assertEquals("POST /napi/kontakte/fragen", homes.anfragen.last().first)
        assertEquals("Anna Schäfer", body.getString("name"))
        assertEquals(2, body.getJSONArray("telefon").length())
        assertEquals("anna@example.org", body.getJSONArray("mail").getString(0))
        assertFalse(body.has("anlegen") || body.has("uid"))
        c.fragen(k, uid = "u2")
        val wieder = JSONObject(homes.anfragen.last().second)
        assertFalse("no step to add it any more", wieder.has("anlegen"))
        assertEquals("u2", wieder.getString("uid"))

        homes.antwort = { MockResponse().setBody(GEFUNDEN).setBodyDelay(2, TimeUnit.SECONDS) }
        assertEquals(Ausgang.Zeit, FragenClient(base, "homes_device_T", kurz()).fragen(k))
        server.shutdown()
        assertEquals(Ausgang.Offline, c.fragen(k))
    }

    // --- the screen ---------------------------------------------------------------

    @Test
    fun runningSaysWhomItLooksForThenWhatIsMissingAndTheWays() {
        homes.antwort = { MockResponse().setBody(GEFUNDEN).setBodyDelay(600, TimeUnit.MILLISECONDS) }
        val a = geteilt(text(GOOGLE))
        warte { meldung() == "Sucht Anna Schäfer …" }
        assertEquals("running", "Sucht Anna Schäfer …", meldung())
        assertEquals("Anna Schäfer", (sicht(R.id.fragen_name) as TextView).text.toString())
        assertEquals("AS", (sicht(R.id.fragen_initialen) as TextView).text.toString())
        assertEquals("its progress", View.VISIBLE, sicht(R.id.fragen_laeuft).visibility)
        assertTrue("no button while it runs", wahl().isEmpty())
        warte { meldung().startsWith("Bei") }
        assertEquals("Bei Anna fehlen: Adresse, Geburtstag", meldung())
        assertEquals("done: no progress", View.GONE, sicht(R.id.fragen_laeuft).visibility)
        assertEquals("found in one's own contacts", "In deinen Kontakten. Die Antwort kommt dorthin zurück.", wo())
        assertEquals("no WhatsApp on this phone", listOf("Per SMS", "Per E-Mail", "Andere App …"), wahl())
        assertNull("no dialog at all", ShadowDialog.getLatestDialog())
        tippe("Per SMS")
        val sms = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, sms.action)
        assertEquals("smsto:%2B491512345678", sms.data.toString())
        assertEquals(TEXT, sms.getStringExtra("sms_body"))
        assertTrue("ends the share", a.isFinishing)
    }

    @Test
    fun withWhatsAppItIsTheFirstWayAndAnyAppIsTheLast() {
        shadowOf(ctx().packageManager).installPackage(
            PackageInfo().apply {
                packageName = Weitergeben.WHATSAPP
                applicationInfo = ApplicationInfo().apply { packageName = Weitergeben.WHATSAPP }
            },
        )
        val a = geteilt(text(GOOGLE))
        warte { meldung().startsWith("Bei") }
        assertEquals(listOf("Per WhatsApp an Anna", "Per SMS", "Per E-Mail", "Andere App …"), wahl())
        tippe("Per WhatsApp an Anna")
        val wa = shadowOf(a).nextStartedActivity
        assertEquals(Weitergeben.WHATSAPP, wa.`package`)
        assertEquals("wa.me", wa.data!!.host)
        assertEquals("/491512345678", wa.data!!.path)
        assertEquals(TEXT, wa.data!!.getQueryParameter("text"))
        assertTrue(a.isFinishing)

        val b = geteilt(text(GOOGLE))
        warte { meldung().startsWith("Bei") }
        tippe("Andere App …")
        val chooser = shadowOf(b).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(TEXT, inner.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun allThereStillAsks() {
        homes.antwort = { MockResponse().setBody("""{"ok":true,"kontakt":"Anna Schäfer","vorname":"Anna","link":"https://x/k","text":"$TEXT","fehlt":[]}""") }
        geteilt(text(GOOGLE))
        warte { meldung().startsWith("Alles") }
        assertEquals("Alles da – trotzdem fragen?", meldung())
        assertEquals("no number or address from Homes: the card's", listOf("Per SMS", "Per E-Mail", "Andere App …"), wahl())
        assertEquals("a Homes that does not say where: no line", View.GONE, sicht(R.id.fragen_wo).visibility)
    }

    /**
     * Owner field test 2026-11-29: where Homes found the contact is one line, and only the household's card says
     * „Haushalts-Adressbuch“; a contact in no book is asked all the same, never „aufnehmen“ first.
     */
    @Test
    fun whereItWasFoundIsOneLineAndNotFoundIsAskedAtOnce() {
        for ((wo, zeile) in listOf(
            "haushalt" to "Im Haushalts-Adressbuch.",
            "neu" to "Noch in keinem Adressbuch. Anna prüft und ergänzt, was dein Telefon weiß; die Antwort kommt in deine Kontakte.",
        )) {
            homes.antwort = { MockResponse().setBody(GEFUNDEN.replace("\"wo\":\"eigen\"", "\"wo\":\"$wo\"")) }
            geteilt(text(GOOGLE))
            warte { meldung().startsWith("Bei") }
            assertEquals(wo, zeile, wo())
            assertEquals(wo, listOf("Per SMS", "Per E-Mail", "Andere App …"), wahl())
            assertTrue(wo, wahl().none { it.contains("aufnehmen") })
        }
        assertEquals("one request each, no second step", 2, homes.anfragen.size)
        assertFalse(homes.anfragen.any { JSONObject(it.second).has("anlegen") })
    }

    /** E-Mail with an address: `mailto:` to it, the subject and Homes' text. */
    @Test
    fun anAddressIsWrittenTo() {
        val a = geteilt(text(GOOGLE))
        warte { meldung().startsWith("Bei") }
        tippe("Per E-Mail")
        val m = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, m.action)
        assertEquals("mailto:anna@example.org", m.data.toString())
        assertEquals("Deine Kontaktdaten", m.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(TEXT, m.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(a.isFinishing)
    }

    /** No number and no address, on the card or from Homes: only „Andere App …“, still one tap. */
    @Test
    fun noWayButAnyApp() {
        homes.antwort = { MockResponse().setBody("""{"ok":true,"wo":"neu","kontakt":"Jürgen","vorname":"Jürgen","link":"https://x/k","text":"$TEXT","fehlt":["Mobilnummer","E-Mail"],"telefon":"","mail":""}""") }
        geteilt(text("BEGIN:VCARD\nVERSION:3.0\nFN:Jürgen\nEND:VCARD\n"))
        warte { meldung().startsWith("Bei") }
        assertEquals("Bei Jürgen fehlen: Mobilnummer, E-Mail", meldung())
        assertEquals(listOf("Andere App …"), wahl())
    }

    @Test
    fun moreThanOneIsPickedAndAskedAgainByUid() {
        homes.antwort = { MockResponse().setResponseCode(409).setBody(MEHRERE) }
        geteilt(text(GOOGLE))
        warte { meldung() == "Mehrere Kontakte passen. Wer ist gemeint?" }
        assertEquals(listOf("Anna Schäfer (Schwester)", "Anna Schäfer"), wahl())
        homes.antwort = { MockResponse().setBody(GEFUNDEN) }
        tippe("Anna Schäfer")
        warte { meldung().startsWith("Bei") }
        assertEquals("u2", JSONObject(homes.anfragen.last().second).getString("uid"))
    }

    @Test
    fun aRefusalATimeoutAndNoCardAreSaid() {
        homes.antwort = { MockResponse().setResponseCode(403).setBody("""{"ok":false,"error":"Das darfst du nicht."}""") }
        val a = geteilt(text(GOOGLE))
        warte { meldung() == "Das darfst du nicht." }
        assertEquals("a refusal: no second try", listOf("Schließen"), wahl())
        tippe("Schließen")
        assertTrue(a.isFinishing)

        homes.antwort = { MockResponse().setResponseCode(502).setBody("bad gateway") }
        geteilt(text(GOOGLE))
        warte { meldung().contains("502") }
        assertEquals("Homes hat nicht lesbar geantwortet (502). Bitte später noch einmal teilen.", meldung())
        assertEquals(listOf("Noch einmal", "Schließen"), wahl())
        homes.antwort = { MockResponse().setBody(GEFUNDEN) }
        tippe("Noch einmal")
        warte { meldung().startsWith("Bei") }
        assertEquals("asked again", "Bei Anna fehlen: Adresse, Geburtstag", meldung())

        KontaktFragenActivity.http = kurz()
        homes.antwort = { MockResponse().setBody(GEFUNDEN).setBodyDelay(2, TimeUnit.SECONDS) }
        geteilt(text(GOOGLE))
        warte { meldung().contains("rechtzeitig") }
        assertEquals("timed out", "Homes hat nicht rechtzeitig geantwortet. Bitte gleich noch einmal teilen.", meldung())
        assertEquals(listOf("Noch einmal", "Schließen"), wahl())

        val vorher = homes.anfragen.size
        // no other target on: the old sentence, how to share a contact
        ctx().packageManager.setComponentEnabledSetting(ComponentName(ctx(), "cloud.dopp.homes.ui.TeilenMerken"), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        geteilt(text("Anna Schäfer\nMobil: 0151 2345678"))
        warte { meldung().startsWith("Das ist keine") }
        assertTrue("no vCard: no request", homes.anfragen.size == vorher)
        assertEquals(listOf("Schließen"), wahl())
        assertEquals("no name, no circle", View.GONE, sicht(R.id.fragen_initialen).visibility)
        assertNull("no dialog at all", ShadowDialog.getLatestDialog())
    }

    @Test
    fun aVcfFileIsReadAndUnpairedIsSaid() {
        val uri = Uri.parse("content://contacts/as_vcard/42")
        shadowOf(ctx().contentResolver).registerInputStream(uri, ByteArrayInputStream(SAMSUNG.toByteArray()))
        geteilt(Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, uri))
        warte { meldung().startsWith("Bei") }
        assertEquals("Dr. Jürgen Müller-Lüdenscheid von und zu Großenhain", JSONObject(homes.anfragen.last().second).getString("name"))

        TokenStore.clear(ctx())
        geteilt(text(GOOGLE))
        warte { meldung().contains("gekoppelt") }
        assertTrue(meldung().contains("nicht mit Homes gekoppelt"))
        assertEquals(listOf("Schließen"), wahl())
        sicht(R.id.fragen_zu).performClick()
        assertTrue("← closes", letzte!!.isFinishing)
    }

    // --- what is no contact (owner 2026-12-08) -----------------------------------------

    /** A vCard as `text/x-vcard`, as a file and as text: asked for at once, no sheet. */
    @Test
    fun aVcardAsXVcardIsAskedForWithoutTheSheet() {
        geteilt(Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_TEXT, GOOGLE))
        warte { meldung().startsWith("Bei") }
        assertEquals("Bei Anna fehlen: Adresse, Geburtstag", meldung())
        assertNull("no sheet", ShadowDialog.getLatestDialog())
        assertEquals(1, homes.anfragen.size)
    }

    /** A vCard as `text/plain`, as some phones share a contact: a contact all the same. */
    @Test
    fun aVcardAsPlainTextIsAContact() {
        geteilt(text("Kontakt von Anna:\n$GOOGLE"))
        warte { meldung().startsWith("Bei") }
        assertEquals("Bei Anna fehlen: Adresse, Geburtstag", meldung())
        assertNull("no sheet", ShadowDialog.getLatestDialog())
        assertEquals("Anna Schäfer", JSONObject(homes.anfragen.last().second).getString("name"))
    }

    /**
     * A web link: the sheet, „Das ist kein Kontakt. Was soll Homes damit tun?“, the page's title and address on its
     * card; „Merken“ hands the same share to „In Homes merken“, „An einen Auftrag“ to the card's flow; Homes is not
     * asked for a contact.
     */
    @Test
    fun aLinkIsOfferedToMerkenAndToACard() {
        auftraegeAn()
        val link = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Kürbissuppe mit Ingwer").putExtra(Intent.EXTRA_TEXT, URL)
        val a = geteilt(link)
        val blatt = blatt()
        assertEquals("Das ist kein Kontakt. Was soll Homes damit tun?", text(blatt, R.id.kein_kontakt_frage))
        assertEquals("Kürbissuppe mit Ingwer", text(blatt, R.id.teilen_titel))
        assertEquals("www.chefkoch.example/rezepte/kuerbissuppe", text(blatt, R.id.teilen_ort))
        assertEquals(listOf("Merken", "An einen Auftrag", "Abbrechen"), knoepfe(blatt))
        assertTrue("no request to Homes", homes.anfragen.isEmpty())

        blatt.findViewById<Button>(R.id.kein_kontakt_merken)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val merken = shadowOf(a).nextStartedActivity
        assertEquals(ShareActivity::class.java.name, merken.component!!.className)
        assertEquals(Intent.ACTION_SEND, merken.action)
        assertEquals("passed on, not shared again", URL, merken.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("Kürbissuppe mit Ingwer", merken.getStringExtra(Intent.EXTRA_SUBJECT))
        assertFalse("not the chooser", merken.action == Intent.ACTION_CHOOSER)
        assertFalse("the sheet is gone", blatt.isShowing)
        assertTrue("and the screen with it", a.isFinishing)

        val b = geteilt(link)
        blatt().findViewById<Button>(R.id.kein_kontakt_auftrag)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val karte = shadowOf(b).nextStartedActivity
        assertEquals(AuftragTeilenActivity::class.java.name, karte.component!!.className)
        assertEquals(URL, karte.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(b.isFinishing)
    }

    /** Plain prose: the sheet, its first line as the card's title; „An einen Auftrag“ only on an admin's phone. */
    @Test
    fun proseIsOfferedAndTheCardOnlyWhereItIsOn() {
        val a = geteilt(text(PROSA))
        val blatt = blatt()
        assertEquals("Der Herbst im Garten", text(blatt, R.id.teilen_titel))
        assertTrue(text(blatt, R.id.teilen_auszug).startsWith("Wenn die Blätter fallen"))
        assertEquals("no Aufträge on this phone", listOf("Merken", "Abbrechen"), knoepfe(blatt))
        blatt.findViewById<Button>(R.id.kein_kontakt_abbrechen)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("cancelled: nothing started", shadowOf(a).nextStartedActivity)
        assertTrue(a.isFinishing)
        assertTrue(homes.anfragen.isEmpty())
    }

    /** A file that is no card goes only to a card („Merken“ keeps texts); a hand-on that fails is said on the sheet. */
    @Test
    fun aFileGoesToACardAndAFailedHandOnIsSaid() {
        auftraegeAn()
        val uri = Uri.parse("content://downloads/notiz.txt")
        shadowOf(ctx().contentResolver).registerInputStream(uri, ByteArrayInputStream("Einkaufsliste: Milch, Brot".toByteArray()))
        geteilt(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri))
        val blatt = blatt()
        assertEquals(listOf("An einen Auftrag", "Abbrechen"), knoepfe(blatt))

        geteilt(text(PROSA))
        val zweites = blatt()
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).checkActivities(true)
        ctx().packageManager.setComponentEnabledSetting(ComponentName(ctx(), AuftragTeilenActivity::class.java), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0)
        zweites.findViewById<Button>(R.id.kein_kontakt_auftrag)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("the sheet stays", zweites.isShowing)
        assertTrue(text(zweites, R.id.kein_kontakt_frage), text(zweites, R.id.kein_kontakt_frage).startsWith("Das ging gerade nicht."))
    }

    /** Nothing in the share: said on the screen, with „Schließen“; no sheet, no request. */
    @Test
    fun anEmptyShareIsSaid() {
        val a = geteilt(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "  "))
        warte { meldung().startsWith("Hier kam") }
        assertEquals("Hier kam nichts an. Teile den Kontakt noch einmal aus deinen Kontakten.", meldung())
        assertEquals(listOf("Schließen"), wahl())
        assertNull("no sheet", ShadowDialog.getLatestDialog())
        assertTrue(homes.anfragen.isEmpty())
        tippe("Schließen")
        assertTrue(a.isFinishing)
    }

    @Test
    fun theCardOfWhatWasShared() {
        assertEquals(KeinKontakt.Vorschau("chefkoch.example", "www.chefkoch.example/rezepte/kuerbissuppe", null), KeinKontakt.vorschau(null, URL, null))
        assertEquals(KeinKontakt.Vorschau("Einkauf", null, "Milch\nBrot"), KeinKontakt.vorschau(null, "Einkauf\nMilch\nBrot", null))
        assertEquals(KeinKontakt.Vorschau("Titel", null, "nur eine Zeile"), KeinKontakt.vorschau("Titel", "nur eine Zeile", null))
        assertEquals(KeinKontakt.Vorschau("notiz.txt", null, null), KeinKontakt.vorschau(null, null, "notiz.txt"))
    }

    // --- the contact picker (Kontakt fragen; the shortcut's „Bestehender Kontakt“) --------------

    /** Picked: „Wähle den Kontakt …“, Android's picker, the contact's vCard by its lookup key, then asked as shared. */
    @Test
    fun aPickedContactIsReadAsItsVcardAndAsked() {
        shadowOf(ctx().contentResolver).registerInputStream(KontaktWahl.vcard("0r7-ANNA"), ByteArrayInputStream(GOOGLE.toByteArray()))
        val a = gewaehlt()
        assertEquals("Wähle den Kontakt …", meldung())
        val pick = shadowOf(a).nextStartedActivityForResult
        assertEquals(Intent.ACTION_PICK, pick.intent.action)
        assertEquals(ContactsContract.Contacts.CONTENT_URI, pick.intent.data)
        shadowOf(a).receiveResult(pick.intent, Activity.RESULT_OK, Intent().setData(PICKED))
        warte { meldung().startsWith("Bei") }
        assertEquals("Bei Anna fehlen: Adresse, Geburtstag", meldung())
        val body = JSONObject(homes.anfragen.last().second)
        assertEquals("Anna Schäfer", body.getString("name"))
        assertEquals("anna@example.org", body.getJSONArray("mail").getString(0))
        assertEquals("In deinen Kontakten. Die Antwort kommt dorthin zurück.", wo())
    }

    /** Nothing picked: back where it was started, no request. */
    @Test
    fun aCancelledPickEndsIt() {
        val a = gewaehlt()
        val pick = shadowOf(a).nextStartedActivityForResult
        shadowOf(a).receiveResult(pick.intent, Activity.RESULT_CANCELED, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(a.isFinishing)
        assertTrue(homes.anfragen.isEmpty())
    }

    /**
     * A provider that wants READ_CONTACTS for the vCard: one honest line and „Zugriff erlauben“; allowed, read again
     * and asked; refused, said with the share sheet's way. A read that fails otherwise: „Noch einmal“ picks again.
     */
    @Test
    fun aRefusedReadAsksForTheContactsOnce() {
        val uri = KontaktWahl.vcard("0r7-ANNA")
        shadowOf(ctx().contentResolver).registerInputStreamSupplier(uri) { throw SecurityException("READ_CONTACTS") }
        val a = gewaehlt()
        shadowOf(a).receiveResult(shadowOf(a).nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(PICKED))
        warte { meldung().startsWith("Homes darf") }
        assertEquals("Homes darf diesen Kontakt noch nicht lesen. Erlaube einmal den Zugriff auf deine Kontakte – gelesen wird nur der gewählte.", meldung())
        assertEquals(listOf("Zugriff erlauben", "Schließen"), wahl())
        assertTrue("nothing asked yet", homes.anfragen.isEmpty())
        tippe("Zugriff erlauben")
        val frage = shadowOf(a).lastRequestedPermission
        assertEquals(listOf(Manifest.permission.READ_CONTACTS), frage.requestedPermissions.toList())
        shadowOf(ctx().contentResolver).registerInputStream(uri, ByteArrayInputStream(GOOGLE.toByteArray()))
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).grantPermissions(Manifest.permission.READ_CONTACTS)
        a.onRequestPermissionsResult(frage.requestCode, frage.requestedPermissions, intArrayOf(PackageManager.PERMISSION_GRANTED))
        warte { meldung().startsWith("Bei") }
        assertEquals("Bei Anna fehlen: Adresse, Geburtstag", meldung())

        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).denyPermissions(Manifest.permission.READ_CONTACTS)
        shadowOf(ctx().contentResolver).registerInputStreamSupplier(uri) { throw SecurityException("READ_CONTACTS") }
        val b = gewaehlt()
        shadowOf(b).receiveResult(shadowOf(b).nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(PICKED))
        warte { meldung().startsWith("Homes darf") }
        tippe("Zugriff erlauben")
        val nein = shadowOf(b).lastRequestedPermission
        b.onRequestPermissionsResult(nein.requestCode, nein.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(meldung(), meldung().startsWith("Ohne Zugriff kann Homes den Kontakt nicht lesen."))
        assertEquals(listOf("Schließen"), wahl())

        shadowOf(ctx().contentResolver).registerInputStreamSupplier(uri) { throw java.io.FileNotFoundException("weg") }
        val c = gewaehlt()
        shadowOf(c).receiveResult(shadowOf(c).nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(PICKED))
        warte { meldung().startsWith("Der Kontakt") }
        assertEquals(listOf("Noch einmal", "Schließen"), wahl())
        tippe("Noch einmal")
        assertEquals("picked again", Intent.ACTION_PICK, shadowOf(c).nextStartedActivityForResult.intent.action)
    }

    /** The lookup key: from the picked address itself; „Kontakt fragen“ on „Was teilen?“ opens the picker's screen. */
    @Test
    fun theLookupKeyAndTheWayIn() {
        assertEquals("0r7-ANNA", KontaktWahl.schluessel(ctx().contentResolver, PICKED))
        assertEquals("content://com.android.contacts/contacts/as_vcard/0r7-ANNA", KontaktWahl.vcard("0r7-ANNA").toString())
        val von = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertTrue(KontaktWahl.starten(von))
        val i = shadowOf(von).nextStartedActivity
        assertEquals(KontaktFragenActivity::class.java.name, i.component?.className)
        assertEquals(KontaktFragenActivity.WAEHLEN, i.action)
    }

    // --- the share sheet ------------------------------------------------------------

    @Test
    fun theTargetTakesVcardsAndFollowsTheBox() {
        val manifest = File(RepoFiles.main, "AndroidManifest.xml").readText()
        val act = manifest.substringAfter("""android:name=".fragen.KontaktFragenActivity"""").substringBefore("</activity>")
        listOf("text/x-vcard", "text/vcard", "text/plain").forEach { assertTrue(it, act.contains("""android:mimeType="$it"""")) }
        assertTrue(act, act.contains("""android:taskAffinity=""""") && act.contains("android.intent.action.SEND"))
        assertTrue("a screen of its own, opened directly", act.contains("""android:theme="@style/Theme.Homes"""") && !act.contains("Translucent"))
        assertTrue("WhatsApp is visible to the app", manifest.contains("""<package android:name="com.whatsapp" />"""))

        val c = ComponentName(ctx(), KontaktFragenActivity::class.java)
        val pm = ctx().packageManager
        Teilen.schalten(ctx(), Kann.lesen(kann(an = false)))
        assertEquals("kontakte off", PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(c))
        Teilen.schalten(ctx(), Kann.lesen(kann(an = true)))
        assertTrue("kontakte on, no teilen key needed", Teilen.an(ctx(), "kontakt-fragen"))
        Teilen.schalten(ctx(), Kann.lesen("""{"version":1,"module":[],"app":{"teilen":["kontakt-fragen"]}}"""))
        assertFalse("without the module, a key alone does not", Teilen.an(ctx(), "kontakt-fragen"))
        Teilen.schalten(ctx(), null)
        assertTrue("unknown: on", Teilen.an(ctx(), "kontakt-fragen"))
    }

    // --- helpers ------------------------------------------------------------------

    /** „An einen Auftrag“ on, as on an admin's phone. */
    private fun auftraegeAn() = ctx().packageManager.setComponentEnabledSetting(
        ComponentName(ctx(), AuftragTeilenActivity::class.java), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0,
    )

    /** The sheet „Das ist kein Kontakt“, once it is up. */
    private fun blatt(): Dialog {
        warte { ShadowDialog.getLatestDialog()?.isShowing == true && ShadowDialog.getLatestDialog()?.findViewById<View>(R.id.kein_kontakt_frage) != null }
        return ShadowDialog.getLatestDialog()!!
    }

    private fun text(d: Dialog, id: Int): String = d.findViewById<TextView>(id)!!.text.toString()

    private fun knoepfe(d: Dialog): List<String> =
        listOf(R.id.kein_kontakt_merken, R.id.kein_kontakt_auftrag, R.id.kein_kontakt_abbrechen).map { d.findViewById<Button>(it)!! }.filter { it.isShown }.map { it.text.toString() }

    private fun kann(an: Boolean) = """{"version":1,"module":[{"name":"kontakte","titel":"Kontakte","an":$an,""" +
        """"bietet":{"widgets":[],"teilen":[],"konto":[],"sicherung":["kontakte"],"mehr":[]}}],""" +
        """"app":{"widgets":[],"teilen":[],"konto":[],"sicherung":[],"mehr":[]}}"""

    private fun kurz() = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()

    private fun text(t: String) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)

    /** The screen shared to last. */
    private var letzte: KontaktFragenActivity? = null

    private fun geteilt(i: Intent): KontaktFragenActivity =
        Robolectric.buildActivity(KontaktFragenActivity::class.java, i).create().get().also { letzte = it }

    /** Started from „Kontakt fragen“: the picker first; resumed, as a picked result is delivered only to a started screen. */
    private fun gewaehlt(): KontaktFragenActivity =
        Robolectric.buildActivity(KontaktFragenActivity::class.java, Intent(KontaktFragenActivity.WAEHLEN)).setup().get().also { letzte = it }

    private fun sicht(id: Int): View = letzte!!.findViewById(id)

    private fun meldung(): String = (sicht(R.id.fragen_stand) as TextView).text.toString()

    private fun wo(): String = (sicht(R.id.fragen_wo) as TextView).text.toString()

    private fun knoepfe(): List<Button> = (sicht(R.id.fragen_knoepfe) as ViewGroup).let { k -> (0 until k.childCount).map { k.getChildAt(it) as Button } }

    private fun wahl(): List<String> = knoepfe().map { it.text.toString() }

    private fun tippe(was: String) {
        knoepfe().first { it.text.toString() == was }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Until [bis] holds, the main looper run between looks; background threads answer meanwhile. */
    private fun warte(bis: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!bis() && System.currentTimeMillis() < ende) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private companion object {
        const val URL = "https://www.chefkoch.example/rezepte/kuerbissuppe"
        const val PROSA = "Der Herbst im Garten\nWenn die Blätter fallen, ist Zeit für die Tulpenzwiebeln."
        const val TEXT = "Hallo Anna, magst du kurz deine Adresse und deinen Geburtstag eintragen? https://www.box.test/k/abc123"
        val PICKED: Uri = Uri.parse("content://com.android.contacts/contacts/lookup/0r7-ANNA/42")
        const val WEG = "Diesen Kontakt gibt es nicht mehr. Teile ihn noch einmal aus den Kontakten."
        const val GEFUNDEN = """{"ok":true,"wo":"eigen","kontakt":"Anna Schäfer","vorname":"Anna","link":"https://www.box.test/k/abc123",""" +
            """"text":"$TEXT","fehlt":["Adresse","Geburtstag"],"telefon":"+491512345678","mail":"anna@example.org","gueltig_bis":"2099-01-01T00:00:00Z"}"""
        const val MEHRERE = """{"ok":false,"kandidaten":[{"kontakt":"Anna Schäfer (Schwester)","uid":"u1"},{"kontakt":"Anna Schäfer","uid":"u2"},{"kontakt":"ohne"}]}"""

        /** Samsung Contacts → „Senden“ → „vCard-Datei (VCF)“: vCard 2.1, CRLF, QUOTED-PRINTABLE with a soft break, a photo. */
        val SAMSUNG = listOf(
            "BEGIN:VCARD",
            "VERSION:2.1",
            "N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller-L=C3=BCdenscheid;J=C3=BCrgen;;Dr.;",
            "FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Dr. J=C3=BCrgen M=C3=BCller-L=C3=BCdenscheid von und zu Gro=C3=9F=",
            "enhain",
            "TEL;CELL;PREF:+49 170 1234567",
            "TEL;HOME:030 1234567",
            "TEL;CELL:+49 170 1234567",
            "EMAIL;HOME:juergen@example.de",
            "ADR;HOME;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:;;Hauptstra=C3=9Fe 1;Berlin;;10115;",
            "PHOTO;ENCODING=BASE64;JPEG:/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRof",
            " Hh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIy",
            "",
            "END:VCARD",
            "",
        ).joinToString("\r\n")

        /** Google Contacts' export: vCard 3.0, LF. */
        val GOOGLE = listOf(
            "BEGIN:VCARD",
            "VERSION:3.0",
            "FN:Anna Schäfer",
            "N:Schäfer;Anna;;;",
            "EMAIL;TYPE=INTERNET;TYPE=HOME:anna@example.org",
            "EMAIL;TYPE=INTERNET;TYPE=WORK:anna.schaefer@firma.example",
            "TEL;TYPE=CELL:+49 151 2345678",
            "TEL;TYPE=WORK:+49 89 123456-0",
            "ADR;TYPE=HOME:;;Lindenweg 3;München;;80331;Deutschland",
            "item1.URL:https\\://anna.example",
            "item1.X-ABLabel:_\$!<HomePage>!\$_",
            "CATEGORIES:myContacts",
            "END:VCARD",
            "",
        ).joinToString("\n")
    }
}
