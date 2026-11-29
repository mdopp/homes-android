package cloud.dopp.homes

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.NotificationManager
import android.content.Context
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.ausloeser.AusloeserActivity
import cloud.dopp.homes.ausloeser.Karte
import cloud.dopp.homes.ausloeser.NfcSchreiber
import cloud.dopp.homes.ausloeser.TagBefund
import cloud.dopp.homes.ausloeser.TagSchreiber
import cloud.dopp.homes.ausloeser.Typ4Tag
import cloud.dopp.homes.ausloeser.WlanAnbietenActivity
import cloud.dopp.homes.ausloeser.WlanAnbietenDienst
import cloud.dopp.homes.ausloeser.WlanAngebot
import cloud.dopp.homes.ausloeser.WlanTag
import cloud.dopp.homes.teilen.AustauschActivity
import cloud.dopp.homes.teilen.Behalten
import cloud.dopp.homes.teilen.GastWlanActivity
import cloud.dopp.homes.teilen.Teilen
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.teilen.Visitenkarte
import org.junit.After
import org.junit.Assert.assertArrayEquals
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
import javax.crypto.KeyGenerator

/**
 * „Teilen per Berührung“ (owner approved 2026-11-28: „Ja, aber auch Karten
 * die ich ausgelesen habe“): nothing is answered without a choice, a choice
 * answers one reader within two minutes, the question comes at most every
 * 30 s, the card is a vCard 3.0, and what is kept is encrypted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TeilenTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()
    private val hex = TagBefund::hex
    private val select = hex("00A4040007D276000085010100")
    private val ok = hex("9000")
    private val nichtDa = hex("6A82")
    private val uri = NdefMessage(arrayOf(NdefRecord.createUri("https://example.org/speisekarte")))
    private val schluessel = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val vorher = Tresor.schluessel

    @Before
    fun an() {
        Tresor.schluessel = { schluessel } // Robolectric has no Keystore: the same AES-GCM with a key in memory
        WlanAnbietenActivity.warum = { null }
    }

    @After
    fun zu() {
        Tresor.schluessel = vorher
        WlanAngebot.vergessen()
        AusloeserActivity.schreiber = NfcSchreiber
        ctx().getSharedPreferences("tresor", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // --- the answer -------------------------------------------------------------------------------

    /** A reader: SELECT, the NDEF file, its length and the message in steps of MLe. */
    private fun lies(t: Typ4Tag): ByteArray? {
        if (!t.antwort(select).contentEquals(ok)) return null
        t.antwort(hex("00A4000C02E104"))
        val nlen = t.antwort(hex("00B0000002"))
        val laenge = (nlen[0].toInt() and 0xFF shl 8) or (nlen[1].toInt() and 0xFF)
        var ab = 2
        var out = ByteArray(0)
        while (ab < laenge + 2) {
            val a = t.antwort(byteArrayOf(0, 0xB0.toByte(), (ab shr 8).toByte(), ab.toByte(), 0x3B))
            out += a.copyOf(a.size - 2)
            ab += a.size - 2
        }
        return out
    }

    private fun tag() = Typ4Tag(WlanAngebot::gelesen) { WlanAngebot.nachricht(T0 + 1_000) }

    @Test
    fun nothingIsAnsweredWithoutAChoice() {
        assertArrayEquals(nichtDa, tag().antwort(select))
        assertNull(lies(tag()))
    }

    @Test
    fun aChoiceAnswersOneReaderThenNothing() {
        WlanAngebot.vorbereiten("Speisekarte", uri, nurEinmal = true)
        WlanAngebot.anfangen(T0)
        assertArrayEquals("the first reader gets it byte for byte", uri.toByteArray(), lies(tag()))
        assertTrue(WlanAngebot.geteilt)
        assertNull("then it is over", WlanAngebot.nachricht(T0 + 2_000))
        assertArrayEquals("the next reader gets nothing", nichtDa, tag().antwort(select))
    }

    @Test
    fun theWlanOfferStaysForMoreReaders() {
        WlanAngebot.vorbereiten("Zuhause", WlanTag.nachricht("Zuhause", "geheim123", WlanTag.Schutz.WPA2))
        WlanAngebot.anfangen(T0)
        assertNotNull(lies(tag()))
        assertFalse(WlanAngebot.geteilt)
        assertNotNull("not „einmal“: still offered", lies(tag()))
    }

    @Test
    fun aChoiceExpiresAfterTwoMinutes() {
        WlanAngebot.vorbereiten("Speisekarte", uri, nurEinmal = true)
        WlanAngebot.anfangen(T0)
        assertNull(WlanAngebot.nachricht(T0 + WlanAngebot.DAUER_MS))
    }

    // --- the question -----------------------------------------------------------------------------

    @Test
    fun theQuestionComesAtMostEvery30Seconds() {
        Teilen.zuletzt = 0 // another test may have asked already
        assertTrue(Teilen.fragt(1_000, 0))
        assertFalse(Teilen.fragt(30_999, 1_000))
        assertTrue(Teilen.fragt(31_000, 1_000))
        val nm = shadowOf(ctx().getSystemService(NotificationManager::class.java))
        Teilen.anfrage(ctx(), 50_000_000)
        assertEquals(1, nm.allNotifications.size)
        ctx().getSystemService(NotificationManager::class.java).cancelAll()
        Teilen.anfrage(ctx(), 50_010_000)
        assertEquals("10 s later: not again", 0, nm.size())
        Teilen.anfrage(ctx(), 50_030_000)
        assertEquals("30 s later: again", 1, nm.size())
        val n = nm.allNotifications.single()
        assertEquals("Ein Telefon möchte etwas von dir. Was teilen?", shadowOf(n).contentTitle.toString())
        assertEquals("the one entry now: „Kontakt austauschen“", AustauschActivity::class.java.name, shadowOf(n.contentIntent).savedIntent.component?.className)
    }

    @Test
    fun aReaderAskingWithNothingChosenPostsTheQuestionAndGetsNothing() {
        val dienst = Robolectric.setupService(WlanAnbietenDienst::class.java)
        assertArrayEquals(nichtDa, dienst.processCommandApdu(select, null))
        assertTrue(Typ4Tag.waehltNdef(select))
        assertFalse(Typ4Tag.waehltNdef(hex("00A4000C02E104")))
    }

    // --- what is shared -----------------------------------------------------------------------------

    private val anna = Visitenkarte.Kontakt("Anna Muster", "+49 30 1234", "anna@example.org", "Hauptstr. 1, 10115 Berlin", "Muster; GmbH")

    @Test
    fun theCardIsAVcard30OfTheTickedFields() {
        val v = Visitenkarte.vcard(anna, setOf(Visitenkarte.Feld.NAME, Visitenkarte.Feld.TELEFON, Visitenkarte.Feld.FIRMA))
        assertEquals(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Anna Muster\r\nN:Muster;Anna;;;\r\nTEL;TYPE=VOICE:+49 30 1234\r\nORG:Muster\\; GmbH\r\nEND:VCARD\r\n",
            v,
        )
        assertFalse("not ticked: not in it", v.contains("anna@example.org") || v.contains("Hauptstr"))
        val r = NdefMessage(arrayOf(NdefRecord.createMime(Visitenkarte.MIME, v.toByteArray()))).records.single()
        assertEquals(NdefRecord.TNF_MIME_MEDIA, r.tnf)
        assertEquals("text/vcard", String(r.type))
        assertArrayEquals(v.toByteArray(), r.payload)
    }

    @Test
    fun aContactFromItsRows() {
        val z = { mime: String, wert: String, art: Int -> Visitenkarte.Zeile(mime, wert, art) }
        val k = Visitenkarte.kontakt(
            listOf(
                z("vnd.android.cursor.item/name", "Anna Muster", 0), z("vnd.android.cursor.item/phone_v2", "+49 30 1234", 1),
                z("vnd.android.cursor.item/phone_v2", "+49 170 9999", 2), z("vnd.android.cursor.item/email_v2", "anna@example.org", 0),
                z("vnd.android.cursor.item/contact_event", "1990-04-01", 3), z("vnd.android.cursor.item/contact_event", "2015-06-01", 1),
            ),
        )
        assertEquals(Visitenkarte.Kontakt("Anna Muster", "+49 30 1234", "anna@example.org", null, null, mobil = "+49 170 9999", geburtstag = "1990-04-01"), k)
    }

    @Test
    fun theCardIsReadBackForTheExchange() {
        val k = anna.copy(mobil = "+49 170 9999", geburtstag = "--04-01")
        val (vorname, felder) = Visitenkarte.lesen(Visitenkarte.vcard(k, Visitenkarte.Feld.entries.toSet()))
        assertEquals("Anna", vorname)
        assertEquals(
            mapOf(
                Visitenkarte.Feld.NAME to "Anna Muster", Visitenkarte.Feld.MOBIL to "+49 170 9999", Visitenkarte.Feld.TELEFON to "+49 30 1234",
                Visitenkarte.Feld.MAIL to "anna@example.org", Visitenkarte.Feld.ADRESSE to "Hauptstr. 1, 10115 Berlin",
                Visitenkarte.Feld.GEBURTSTAG to "--04-01", Visitenkarte.Feld.FIRMA to "Muster; GmbH",
            ),
            felder,
        )
        val ohneName = Visitenkarte.lesen(Visitenkarte.vcard(k, setOf(Visitenkarte.Feld.MAIL)))
        assertNull("no name ticked: none", ohneName.first)
        assertEquals(mapOf(Visitenkarte.Feld.MAIL to "anna@example.org"), ohneName.second)
    }

    @Test
    fun aWlanForTheIphoneCamera() {
        val n = WlanTag.lesen(WlanTag.nutzlast("Gast;1", "ge:heim12", WlanTag.Schutz.WPA2))!!
        assertEquals("WIFI:T:WPA;S:Gast\\;1;P:ge\\:heim12;;", Visitenkarte.wifi(n))
        val offen = WlanTag.lesen(WlanTag.nutzlast("Gast", "", WlanTag.Schutz.OFFEN))!!
        assertEquals("WIFI:T:nopass;S:Gast;;", Visitenkarte.wifi(offen))
        assertEquals(200, Visitenkarte.qrBild(Visitenkarte.wifi(n), 200).width)
    }

    // --- what is kept -----------------------------------------------------------------------------------

    @Test
    fun theTresorKeepsItEncryptedAndOpensItAgain() {
        Tresor.schreiben(ctx(), "x", "geheim123")
        val roh = ctx().getSharedPreferences("tresor", Context.MODE_PRIVATE).getString("x", null)!!
        assertFalse("never in clear", roh.contains("geheim123"))
        assertEquals("geheim123", Tresor.lesen(ctx(), "x"))
        assertFalse("a fresh IV each time", Tresor.verschluesseln("a".toByteArray()) == Tresor.verschluesseln("a".toByteArray()))
        Tresor.schluessel = { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
        assertNull("another key opens nothing", Tresor.lesen(ctx(), "x"))
    }

    @Test
    fun keptTagsKeepTheirBytesAndGo() {
        Behalten.dazu(ctx(), "Speisekarte", uri)
        val wlan = WlanTag.nachricht("Gast", "geheim123", WlanTag.Schutz.WPA2)
        Behalten.dazu(ctx(), "Gast-WLAN", wlan)
        val alle = Behalten.alle(ctx())
        assertEquals(listOf("Speisekarte", "Gast-WLAN"), alle.map { it.name })
        assertArrayEquals(wlan.toByteArray(), alle[1].nachricht.toByteArray())
        assertFalse("its text names it, not its content", alle[1].toString().contains("geheim"))
        Behalten.weg(ctx(), 0)
        assertEquals(listOf("Gast-WLAN"), Behalten.alle(ctx()).map { it.name })
    }

    // --- where it is handed out now (owner feedback 2026-11-28: the list „Teilen“ went) --------------------------

    private fun View.text(id: Int) = findViewById<TextView>(id).let { if (it.visibility == View.VISIBLE) it.text.toString() else null }

    private fun View.knopf(id: Int) = findViewById<Button>(id)

    private fun ausloeser(): AusloeserActivity {
        AusloeserActivity.schreiber = object : TagSchreiber {
            override fun bereit(ctx: Context) = TagSchreiber.Bereit.JA
            override fun an(activity: Activity, uri: () -> String?, ergebnis: (TagSchreiber.Ergebnis) -> Unit) = Unit
            override fun aus(activity: Activity) = Unit
        }
        return Robolectric.buildActivity(AusloeserActivity::class.java).setup().get()
    }

    private fun weitergeben(a: Activity): List<View> = a.findViewById<ViewGroup>(R.id.ausloeser_weitergeben_liste).let { g -> (0 until g.childCount).map { g.getChildAt(it) } }

    @Test
    fun theKeptCardsAreHandedOutUnderAusloeserWithNfcAndQr() {
        assertEquals("none kept: no section", View.GONE, ausloeser().findViewById<View>(R.id.ausloeser_weitergeben).visibility)
        Behalten.dazu(ctx(), "Speisekarte", uri)
        Behalten.dazu(ctx(), "Fremd", NdefMessage(arrayOf(NdefRecord.createMime("application/x-fremd", byteArrayOf(1, 2)))))
        val a = ausloeser()
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.ausloeser_weitergeben).visibility)
        val reihen = weitergeben(a)
        assertEquals(listOf("Speisekarte", "Fremd"), reihen.map { it.text(R.id.teile_titel) })
        assertTrue("a link: QR", reihen[0].knopf(R.id.teile_qr).isEnabled)
        assertFalse("no sensible QR form: off", reihen[1].knopf(R.id.teile_qr).isEnabled)
        assertTrue(reihen[1].text(R.id.teile_unter)!!.contains("Nur per NFC, ohne QR-Code"))
        reihen[0].knopf(R.id.teile_nfc).performClick()
        val i = shadowOf(a).nextStartedActivity
        assertEquals("NFC: „WLAN anbieten“'s screen answers", WlanAnbietenActivity::class.java.name, i.component?.className)
        val anbieten = Robolectric.buildActivity(WlanAnbietenActivity::class.java, i).setup()
        assertArrayEquals(uri.toByteArray(), WlanAngebot.nachricht())
        anbieten.pause().stop().destroy()
        reihen[0].knopf(R.id.teile_qr).performClick()
        val d = ShadowDialog.getLatestDialog() as Dialog
        assertEquals("Speisekarte", d.findViewById<TextView>(R.id.qr_titel).text.toString())
        assertEquals(1f, d.window!!.attributes.screenBrightness)
    }

    @Test
    fun theGuestWifiIsHandedOutWhereItIsSetUp() {
        val g = Robolectric.buildActivity(GastWlanActivity::class.java).setup().get()
        assertEquals("not saved: nothing to hand out", View.GONE, g.findViewById<View>(R.id.gast_weitergeben).visibility)
        g.findViewById<EditText>(R.id.gast_ssid).setText("Gast")
        g.findViewById<EditText>(R.id.gast_passwort).setText("kurz")
        g.findViewById<Button>(R.id.gast_sichern).performClick()
        assertTrue(g.findViewById<TextView>(R.id.gast_stand).text.contains("8 bis 63 Zeichen"))
        assertNull("not saved", Behalten.gastWlan(ctx()))
        g.findViewById<EditText>(R.id.gast_passwort).setText("geheim123")
        g.findViewById<Button>(R.id.gast_sichern).performClick()
        assertFalse("it stays", g.isFinishing)
        assertEquals("Gesichert: „Gast“. Weitergeben per NFC oder QR.", g.findViewById<TextView>(R.id.gast_stand).text.toString())
        assertEquals(View.VISIBLE, g.findViewById<View>(R.id.gast_weitergeben).visibility)
        g.findViewById<Button>(R.id.gast_nfc).performClick()
        val i = shadowOf(g).nextStartedActivity
        assertEquals(WlanAnbietenActivity::class.java.name, i.component?.className)
        val anbieten = Robolectric.buildActivity(WlanAnbietenActivity::class.java, i).setup()
        assertArrayEquals(WlanTag.nachricht("Gast", "geheim123", WlanTag.Schutz.WPA2).toByteArray(), WlanAngebot.nachricht())
        anbieten.pause().stop().destroy()
        g.findViewById<Button>(R.id.gast_qr).performClick()
        val d = ShadowDialog.getLatestDialog() as Dialog
        assertTrue(d.isShowing)
        assertEquals("Gast-WLAN", d.findViewById<TextView>(R.id.qr_titel).text.toString())
        assertEquals(1f, d.window!!.attributes.screenBrightness)
        assertNotNull(d.findViewById<android.widget.ImageView>(R.id.qr_bild).drawable)
        d.findViewById<Button>(R.id.qr_zu).performClick()
        assertFalse(d.isShowing)
    }

    @Test
    fun theGuestWifiIsChangedAndRemovedUnderDiesesTelefon() {
        Behalten.setzeGastWlan(ctx(), WlanTag.Netz("Gast", WlanTag.Schutz.WPA2.authentifizierung, "geheim123"))
        val g = Robolectric.buildActivity(GastWlanActivity::class.java).setup().get()
        assertEquals("Gast", g.findViewById<EditText>(R.id.gast_ssid).text.toString())
        g.findViewById<RadioGroup>(R.id.gast_schutz).check(R.id.gast_offen)
        assertEquals(View.GONE, g.findViewById<EditText>(R.id.gast_passwort).visibility)
        assertEquals(View.GONE, g.findViewById<CheckBox>(R.id.gast_zeigen).visibility)
        g.findViewById<Button>(R.id.gast_sichern).performClick()
        assertEquals(WlanTag.Schutz.OFFEN, Behalten.gastWlan(ctx())!!.schutz)
        g.findViewById<Button>(R.id.gast_entfernen).performClick()
        assertNull(Behalten.gastWlan(ctx()))
        assertEquals("Entfernt.", g.findViewById<TextView>(R.id.gast_stand).text.toString())
        assertEquals("removed: nothing to hand out", View.GONE, g.findViewById<View>(R.id.gast_weitergeben).visibility)
    }

    @Test
    fun theGuestWifiIsKeptEncrypted() {
        Behalten.setzeGastWlan(ctx(), WlanTag.Netz("Gast", WlanTag.Schutz.WPA2.authentifizierung, "geheim123"))
        val roh = ctx().getSharedPreferences("tresor", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(roh.contains("geheim123") || roh.contains("Gast"))
    }

    @Test
    fun aKeptTagsQrCode() {
        assertEquals("https://example.org/speisekarte", Visitenkarte.qrText(uri))
        val v = Visitenkarte.vcard(anna, setOf(Visitenkarte.Feld.NAME))
        assertEquals(v, Visitenkarte.qrText(NdefMessage(arrayOf(NdefRecord.createMime(Visitenkarte.MIME, v.toByteArray())))))
        assertEquals("WIFI:T:nopass;S:Gast;;", Visitenkarte.qrText(WlanTag.nachricht("Gast", "", WlanTag.Schutz.OFFEN)))
        assertNull(Visitenkarte.qrText(NdefMessage(arrayOf(NdefRecord.createMime("application/x-fremd", byteArrayOf(1))))))
        assertNull("a phone number is no QR of ours", Visitenkarte.qrText(NdefMessage(arrayOf(NdefRecord.createUri("tel:+4930123")))))
    }

    // --- „Im Telefon behalten“ on the Tag-Inhalt card -----------------------------------------------------

    private class Schreiber : TagSchreiber {
        var ergebnis: ((TagSchreiber.Ergebnis) -> Unit)? = null
        override fun bereit(ctx: Context) = TagSchreiber.Bereit.JA
        override fun an(activity: Activity, uri: () -> String?, ergebnis: (TagSchreiber.Ergebnis) -> Unit) {
            this.ergebnis = ergebnis
        }
        override fun aus(activity: Activity) = Unit
    }

    private fun halte(e: TagSchreiber.Ergebnis): AusloeserActivity {
        val s = Schreiber()
        AusloeserActivity.schreiber = s
        val a = Robolectric.buildActivity(AusloeserActivity::class.java).setup().get()
        s.ergebnis!!(e)
        shadowOf(Looper.getMainLooper()).idle()
        return a
    }

    @Test
    fun anNdefTagIsKeptUnderAName() {
        val a = halte(TagSchreiber.Ergebnis.Gelesen(uri, byteArrayOf(1)))
        val behalten = a.findViewById<Button>(R.id.inhalt_drei)
        assertEquals(View.VISIBLE, behalten.visibility)
        assertEquals("Im Telefon behalten", behalten.text.toString())
        behalten.performClick()
        val d = ShadowDialog.getLatestDialog() as AlertDialog
        (shadowOf(d).view as EditText).setText("Speisekarte")
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Speisekarte", Behalten.alle(ctx()).single().name)
        assertEquals("„Speisekarte“ ist im Telefon behalten.", a.findViewById<TextView>(R.id.inhalt_stand).text.toString())
    }

    @Test
    fun aDataCardCannotBeReplayed() {
        val a = halte(TagSchreiber.Ergebnis.EigeneDaten(Karte("MIFARE Classic 1K", byteArrayOf(4, 1, 2, 3))))
        assertTrue(a.findViewById<TextView>(R.id.inhalt_text).text.contains("Diese Karte kann ein Telefon nicht nachspielen."))
        assertEquals("no keep button", View.GONE, a.findViewById<Button>(R.id.inhalt_drei).visibility)
    }

    private companion object {
        const val T0 = 1_000_000L
    }
}
