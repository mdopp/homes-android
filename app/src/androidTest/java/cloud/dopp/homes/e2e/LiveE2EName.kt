package cloud.dopp.homes.e2e

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.OperationApplicationException
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.EinName
import cloud.dopp.homes.sicherung.HandyKontakte
import cloud.dopp.homes.sicherung.HandyKorrektur
import cloud.dopp.homes.sicherung.Korrigieren
import cloud.dopp.homes.sicherung.Schritt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A name is one unit, on Android's real contacts provider (field bug 2026-11-30: „Björn Siebrands)“; e2e/live_e2e.sh
 * step 11). The unit tests' rows are what a test wrote; here Android itself splits a contact saved with nothing but
 * its display name „Björn Würfel (Siebrands)“, as a phone's contacts app or a sync leaves one. „Kontakte übertragen“
 * sends that name 1:1 with its row (homes Namen-Entwurf 2026-11-30); the correction made against it is written into
 * that row as one, nothing folded, the display name Android's to make; against a name the phone no longer has it writes
 * nothing and says the row as it is; and a batch the provider refuses halfway leaves the name as it was.
 */
@RunWith(AndroidJUnit4::class)
class LiveE2EName {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private var roh = -1L

    @Before
    fun setUp() {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .withValue(StructuredName.DISPLAY_NAME, ANZEIGE).build(),
        )
        roh = ContentUris.parseId(ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)[0].uri!!)
    }

    @After
    fun tearDown() {
        if (roh > 0) {
            ctx.contentResolver.delete(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, roh).buildUpon()
                    .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true").build(),
                null, null,
            )
        }
    }

    /** The contact's lookup key, the UID „Kontakte übertragen“ sends. */
    private fun schluessel(): String =
        ctx.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.CONTACT_ID), "${ContactsContract.RawContacts._ID} = ?", arrayOf(roh.toString()), null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }?.let { id ->
            ctx.contentResolver.query(
                ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } ?: error("no contact for raw contact $roh")

    /** The name „Kontakte übertragen“ sends for this contact, 1:1, with the row it names (N and X-HOMES-NAMENSZEILE). */
    private fun wieHomes(uid: String): Korrektur.Teile {
        val f = File(ctx.cacheDir, "e2e-name.vcf")
        HandyKontakte(ctx).exportieren(f)
        val karte = f.readText().also { f.delete() }.split("END:VCARD").firstOrNull { it.contains("UID:$uid\r\n") }
        assertNotNull("the contact is exported", karte)
        val n = karte!!.lineSequence().first { it.startsWith("N:") }.removePrefix("N:").trim().split(";").map { it.replace("\\,", ",") } + List(5) { "" }
        val zeile = karte.lineSequence().first { it.startsWith("X-HOMES-NAMENSZEILE:") }.removePrefix("X-HOMES-NAMENSZEILE:").trim().split(";")
        Log.i(TAG, "Android split „$ANZEIGE“ into N=${n.take(5)}, row $zeile")
        return Korrektur.Teile(praefix = n[3], vorname = n[1], weitere = n[2], nachname = n[0], suffix = n[4], zeile = zeile[0].toLong(), version = zeile.getOrElse(1) { "" })
    }

    /** The contact's name row: given, middle, family, suffix, display name. */
    private fun zeile(): List<String?> =
        ctx.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(StructuredName.GIVEN_NAME, StructuredName.MIDDLE_NAME, StructuredName.FAMILY_NAME, StructuredName.SUFFIX, StructuredName.DISPLAY_NAME),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(roh.toString(), StructuredName.CONTENT_ITEM_TYPE), null,
        )?.use { c -> if (c.moveToFirst()) (0..4).map { c.getString(it) } else null } ?: error("no name row")

    private fun korrektur(vorher: Korrektur.Teile) = Korrektur(
        "e2e", schluessel(), ANZEIGE,
        listOf(Korrektur.Aenderung(0, EinName.ART, "", "", vorherTeile = vorher, nachherTeile = Korrektur.Teile(vorname = "Björn", nachname = "Würfel geb. Siebrands"))),
    )

    @Test
    fun theWholeNameIsWrittenIntoTheRealRow() {
        val uid = schluessel()
        val vorher = wieHomes(uid)
        val buch = HandyKorrektur(ctx)
        val k = korrektur(vorher)
        val (schritte, geschrieben) = Korrigieren.plan(k, buch.zeilen(uid, ANZEIGE)!!)
        assertEquals("the name Homes knows is the phone's", listOf(0), geschrieben)
        buch.schreiben(schritte)
        val z = zeile()
        assertEquals(listOf("Björn", null, "Würfel geb. Siebrands", null, "Björn Würfel geb. Siebrands"), z)
        // the contact's own display name, as the dialer shows it (its lookup key changes with the name: by its raw contact)
        val anzeige = ctx.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.CONTACT_ID), "${ContactsContract.RawContacts._ID} = ?", arrayOf(roh.toString()), null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }?.let { id ->
            ctx.contentResolver.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }
        assertEquals("Björn Würfel geb. Siebrands", anzeige)
        // a second run, by the key Homes has (Android follows it to the renamed contact), finds it written: nothing to write, said written
        assertEquals(Pair(emptyList<Schritt>(), listOf(0)), Korrigieren.plan(k, buch.zeilen(uid, ANZEIGE)!!))
    }

    @Test
    fun aNameThePhoneNoLongerHasIsNotTouchedAndSaid() {
        val uid = schluessel()
        val vor = zeile()
        val k = korrektur(Korrektur.Teile(vorname = "Björn Würfel", nachname = "Siebrands)")) // the field bug's „before“, no row named
        val zeilen = HandyKorrektur(ctx).zeilen(uid, ANZEIGE)!!
        val (schritte, geschrieben) = Korrigieren.plan(k, zeilen)
        val ist = wieHomes(uid)
        if (ist.vorname == "Björn Würfel" && ist.weitere.isEmpty() && ist.nachname == "Siebrands)") return // Android split it just so: nothing to show here
        assertTrue("writes $schritte", schritte.isEmpty() && geschrieben.isEmpty())
        val jetzt = EinName.jetzt(k.aenderungen[0], zeilen)
        assertNotNull(jetzt)
        assertEquals(listOf(ist.vorname, ist.weitere, ist.nachname), listOf(EinName.form(jetzt!!.vorname), EinName.form(jetzt.weitere), EinName.form(jetzt.nachname)))
        assertEquals(vor, zeile())
    }

    @Test
    fun aBatchRefusedHalfwayLeavesTheNameAsItWas() {
        val uid = schluessel()
        val vor = zeile()
        val buch = HandyKorrektur(ctx)
        val (schritte, _) = Korrigieren.plan(korrektur(wieHomes(uid)), buch.zeilen(uid, ANZEIGE)!!)
        assertTrue(schritte.isNotEmpty())
        try {
            buch.schreiben(schritte + Schritt.Aendern(Long.MAX_VALUE / 2, mapOf(StructuredName.GIVEN_NAME to "X"))) // a row that is not there
            fail("a batch with a row that went was written")
        } catch (e: OperationApplicationException) {
            Log.i(TAG, "refused as it should be: ${e.message}")
        }
        assertEquals("nothing of the name written", vor, zeile())
    }

    private companion object {
        const val TAG = "LiveE2EName"
        const val ANZEIGE = "Björn Würfel (Siebrands)"
    }
}
