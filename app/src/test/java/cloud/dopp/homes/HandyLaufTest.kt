package cloud.dopp.homes

import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.sicherung.Adressbuch
import cloud.dopp.homes.sicherung.Anzeige
import cloud.dopp.homes.sicherung.Auszug
import cloud.dopp.homes.sicherung.Kontakt
import cloud.dopp.homes.sicherung.KontakteLauf
import cloud.dopp.homes.sicherung.Kontaktgedaechtnis
import cloud.dopp.homes.sicherung.Lauf
import cloud.dopp.homes.sicherung.Marken
import cloud.dopp.homes.sicherung.Meldung
import cloud.dopp.homes.sicherung.AnrufLauf
import cloud.dopp.homes.sicherung.SicherungStore
import cloud.dopp.homes.sicherung.Telefon
import cloud.dopp.homes.sicherung.Vcard
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/** [Marken] in memory. */
class MapMarken : Marken {
    var marke = 0L
    var letzte: Pair<Long, Int>? = null
    val ausstehend = HashMap<String, Auszug>()
    override fun marke() = marke
    override fun setzeMarke(wert: Long) { marke = wert }
    override fun ausstehend(name: String) = ausstehend[name]
    override fun merkeAusstehend(name: String, was: Auszug?) {
        if (was == null) ausstehend.remove(name) else ausstehend[name] = was
    }
    override fun merkeLetzte(zeit: Long, anrufe: Int) { letzte = zeit to anrufe }
}

/**
 * Kontakte und Anrufe (laib ADR 0029) against the fake Homes: the
 * contacts go whole as vCard 3.0 with UIDs, none means no request; the
 * calls go age-encrypted as `quelle` `sms`, readable with the archive's
 * identity, and the mark moves only once a file is on the box.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HandyLaufTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var homes: FakeHomes
    private val g = MapGedaechtnis()
    private val m = MapMarken()
    private val identitaet = AgeLeser.identitaet("AGE-SECRET-KEY-1EGTZVFFV20835NWYV6270LXYVK2VKNX2MMDKWYKLMGR48UAWX40Q2P2LM0")

    @Before
    fun auf() {
        homes = FakeHomes()
    }

    @After
    fun zu() = homes.schliessen()

    private fun client() = SicherungClient(homes.base, FakeHomes.TOKEN, homes.http)

    // --- contacts ---------------------------------------------------------------

    private class Kg : Kontaktgedaechtnis {
        var meldung: Meldung? = null
        var ergebnis: SicherungClient.Kontakte? = null
        override fun meldeKontakte(meldung: Meldung) { this.meldung = meldung }
        override fun merkeKontakte(zeit: Long, ergebnis: SicherungClient.Kontakte) { this.ergebnis = ergebnis }
    }

    private class Buch(val kontakte: List<Kontakt>) : Adressbuch {
        override fun exportieren(datei: File): Int {
            datei.writeText(kontakte.joinToString("") { Vcard.karte(it) })
            return kontakte.size
        }
    }

    @Test
    fun theContactsGoWholeAsVcardsWithUids() {
        val kg = Kg()
        val ordner = tmp.newFolder("kontakte")
        val buch = Buch(listOf(Kontakt(uid = "a1", anzeigename = "Anna"), Kontakt(uid = "b2", anzeigename = "Ben")))
        assertEquals(Lauf.Ergebnis.FERTIG, KontakteLauf(client(), kg, buch, ordner).laufen())
        val (typ, text) = homes.kontakte.single()
        assertEquals("text/vcard", typ)
        assertEquals(2, Vcard.anzahl(text))
        assertTrue(text.contains("VERSION:3.0\r\nUID:a1\r\n"))
        assertEquals(SicherungClient.Kontakte(2, 2, 0, 0), kg.ergebnis)
        assertEquals(Meldung.Art.OK, kg.meldung?.art)
        assertTrue("the file is gone", ordner.listFiles()!!.isEmpty())
    }

    @Test
    fun noContactsNoRequest() {
        val kg = Kg()
        assertEquals(Lauf.Ergebnis.FERTIG, KontakteLauf(client(), kg, Buch(emptyList()), tmp.newFolder()).laufen())
        assertTrue(homes.anfragen.isEmpty())
        assertEquals(KontakteLauf.KEINE, kg.meldung?.satz)
    }

    // --- calls ------------------------------------------------------------------

    /** A phone with [anrufe] (date → name); writes from the mark on, the mark included, as the phone does. */
    private class FakeTelefon(vararg val anrufe: Pair<Long, String>) : Telefon {
        val gefragt = ArrayList<Long>()
        override fun anrufe(datei: File, seit: Long): Auszug? {
            gefragt += seit
            val ab = anrufe.filter { it.first >= seit }
            if (ab.isEmpty()) return null
            datei.writeText("<calls count=\"${ab.size}\">" + ab.joinToString("") { "<call date=\"${it.first}\" contact_name=\"${it.second}\" />" } + "</calls>")
            return Auszug(ab.maxOf { it.first }, ab.count { it.first > seit })
        }
    }

    private fun lauf(t: Telefon, ordner: File, uhr: Long = 1_762_050_000_000) =
        AnrufLauf(client(), g, m, t, ordner, uhr = { uhr }, teil = 1024)

    private fun klar(b: ByteArray) = String(AgeLeser.entschluesseln(identitaet, ByteArrayInputStream(b)), Charsets.UTF_8)

    @Test
    fun callsGoEncryptedAndTheMarkMovesAfterwards() {
        val ordner = tmp.newFolder("sms")
        val t = FakeTelefon(100L to "eins", 200L to "zwei")
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(t, ordner).laufen())
        assertEquals(setOf("sms|anrufe-20251102T022000Z.xml.age"), homes.fertig.keys)
        assertTrue(klar(homes.fertig.values.single()).contains("contact_name=\"zwei\""))
        assertEquals(200L, m.marke)
        assertTrue("nothing left on the phone", ordner.listFiles()!!.isEmpty())
        assertTrue(m.ausstehend.isEmpty())
        assertEquals(Meldung.Art.OK, g.meldungen[Quelle.ANRUFE]?.art)
        assertEquals(1, g.uebertragen[Quelle.ANRUFE]?.second)
        assertEquals("what the screen counts", 2, m.letzte?.second)

        // the next run: only the boundary call again, nothing asked, not even the key
        val vorher = homes.anfragen.size
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(t, ordner).laufen())
        assertEquals(vorher, homes.anfragen.size)
        assertTrue(ordner.listFiles()!!.isEmpty())
    }

    /** A call of the same millisecond as the last one sent is not missed; the boundary one goes again. */
    @Test
    fun aCallAtTheMarkIsNotMissed() {
        val ordner = tmp.newFolder("sms")
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(FakeTelefon(200L to "zuerst"), ordner).laufen())
        // later another one arrives with the same date, and a newer one
        val t = FakeTelefon(200L to "zuerst", 200L to "gleich danach", 300L to "danach")
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(t, ordner, uhr = 1_762_060_000_000).laufen())
        val zweite = klar(homes.fertig.getValue("sms|anrufe-20251102T050640Z.xml.age"))
        assertTrue(zweite, zweite.contains("gleich danach") && zweite.contains("date=\"300\""))
        assertEquals(300L, m.marke)
    }

    @Test
    fun aCutUploadKeepsTheMarkAndTheNextRunGoesOnWithTheSameFile() {
        val ordner = tmp.newFolder("sms")
        val t = FakeTelefon(*(1L..400L).map { it to "Anruf Nummer $it, etwas länger" }.toTypedArray())
        homes.schneideNach = 100
        assertEquals(Lauf.Ergebnis.UNERREICHBAR, lauf(t, ordner).laufen())
        assertEquals("the mark waits for the file", 0L, m.marke)
        val unterwegs = ordner.listFiles()!!.single()
        assertEquals("anrufe-20251102T022000Z.xml.age", unterwegs.name)
        val datei = unterwegs.readBytes()

        // a later run, a later clock: it sends the file under way, not a new one
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(t, ordner, uhr = 1_762_060_000_000).laufen())
        assertArrayEquals(datei, homes.fertig.getValue("sms|anrufe-20251102T022000Z.xml.age"))
        assertEquals(400L, m.marke)
        assertEquals("written once", 1, t.gefragt.count { it == 0L })
        assertTrue(klar(datei).contains("Anruf Nummer 400"))
    }

    @Test
    fun withoutAKeyNothingGoesAndHomesSentenceIsShown() {
        val ordner = tmp.newFolder("sms")
        homes.empfaenger = null
        assertEquals(Lauf.Ergebnis.HALT, lauf(FakeTelefon(1L to "x"), ordner).laufen())
        assertEquals(FakeHomes.KEIN_SCHLUESSEL, g.meldungen[Quelle.ANRUFE]?.satz)
        assertTrue(homes.patches().isEmpty())
        assertTrue("no plaintext stays", ordner.listFiles()!!.isEmpty())
        assertEquals(0L, m.marke)
    }

    @Test
    fun withoutThePermissionItSaysSo() {
        val ordner = tmp.newFolder("sms")
        val nein = object : Telefon {
            override fun anrufe(datei: File, seit: Long): Auszug? = throw SecurityException()
        }
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(nein, ordner).laufen())
        assertEquals(AnrufLauf.KEINE_ERLAUBNIS, g.meldungen[Quelle.ANRUFE]?.satz)
    }

    @Test
    fun aFileNoRecordKnowsIsDropped() {
        val ordner = tmp.newFolder("sms")
        File(ordner, "sms-20250101T000000Z.xml.age").writeText("alt")
        File(ordner, "20250101T000000Z.xml").writeText("<smses/>")
        assertEquals(Lauf.Ergebnis.FERTIG, lauf(FakeTelefon(), ordner).laufen())
        assertTrue(ordner.listFiles()!!.isEmpty())
        assertTrue(homes.anfragen.isEmpty())
    }

    /** What an app that still read SMS left: its last file reaches the box, the switch and the calls' mark stand. */
    @Test
    fun whatAnOlderAppLeftUnderWayStillGoes() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("homes_sicherung", android.content.Context.MODE_PRIVATE).edit()
            .putString("ausstehend.sms-1.xml.age", "sms=7;mms=5").putString("zahlen.sms-1.xml.age", "sms=2")
            .putLong("marke.anrufe", 40).putLong("marke.sms", 6).putBoolean("sms_an", true).putString("letzte", "9|sms=3;anrufe=4").commit()
        val store = SicherungStore(ctx)
        assertTrue(store.anrufeAn())
        assertEquals(9L to 4, store.letzte())
        val ordner = tmp.newFolder("sms")
        File(ordner, "sms-1.xml.age").writeBytes(FakeHomes.AGE_ANFANG + "alt".toByteArray())
        assertEquals(Lauf.Ergebnis.FERTIG, AnrufLauf(client(), g, store, FakeTelefon(50L to "neu"), ordner, uhr = { 1_762_050_000_000 }).laufen())
        assertEquals(setOf("sms|sms-1.xml.age", "sms|anrufe-20251102T022000Z.xml.age"), homes.fertig.keys)
        assertEquals(50L, store.marke())
        assertEquals("the calls alone are counted", 1, store.letzte()?.second)
        assertNull(store.ausstehend("sms-1.xml.age"))
    }

    @Test
    fun theCountsReadAsAPersonSaysThem() {
        assertEquals("412 Kontakte, 3 neu, 1 geändert", Anzeige.kontakte(412, 3, 1, 0))
        assertEquals("1 Kontakt", Anzeige.kontakte(1, 0, 0, 0))
        assertEquals("1.200 Kontakte, 2 entfernt", Anzeige.kontakte(1200, 0, 0, 2))
        assertEquals("1.789 Anrufe", Anzeige.anrufe(1789))
        assertEquals("1 Anruf", Anzeige.anrufe(1))
        assertEquals("", Anzeige.anrufe(0))
    }
}
