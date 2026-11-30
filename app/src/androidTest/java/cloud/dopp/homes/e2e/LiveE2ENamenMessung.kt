package cloud.dopp.homes.e2e

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cloud.dopp.homes.sicherung.HandyKontakte
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What Android stores for a name (homes Namen-Entwurf, PR 0, owner 2026-11-30 „Mach das“): every shape a name has in
 * the field, anonymised, put into the real contacts provider the way a contacts app or a sync leaves it — a display
 * name alone, the parts alone, both, two raw contacts of one person, a read-only messenger's, a Google account's with
 * its SOURCE_ID — then a few writes (a rename, the old per-field write, today's whole-name write). After each, the
 * provider's own answer is recorded, nothing interpreted: every StructuredName column of every raw contact's name row
 * with its data id and DATA_VERSION, the contact's display names, NAME_RAW_CONTACT_ID and lookup key, whether the
 * key from before still finds it, and the card „Kontakte übertragen“ makes of it ([HandyKontakte]). The JSON goes to
 * the app's files (`namen-messung.json`), e2e/namen_messung.sh pulls it, the workflow keeps it as an artifact; the
 * measured truth is mdopp/homes `internal/kontaktantwort/testdata/android-split.json` and its copy here
 * (`src/test/resources/android-split.json`). This is a measurement, not a test: it fails only when it cannot measure.
 */
@RunWith(AndroidJUnit4::class)
class LiveE2ENamenMessung {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cr = ctx.contentResolver

    /** A raw contact to make: its name row's values (by [SPALTEN]' names), its account, a company row. */
    private data class Roh(
        val name: Map<String, String>?,
        val konto: Pair<String, String>? = null,
        val nurLesen: Boolean = false,
        val quelle: String? = null,
        val firma: String? = null,
    )

    /** A write after the shape is made: raw contact [roh]'s name row set to [werte] (null: the column cleared), by the app. */
    private data class Schritt(val was: String, val roh: Int, val werte: Map<String, String?>)

    private data class Form(val id: String, val was: String, val roh: List<Roh>, val schritte: List<Schritt> = emptyList())

    @Test
    fun messen() {
        val out = JSONObject()
            .put("api", Build.VERSION.SDK_INT)
            .put("release", Build.VERSION.RELEASE)
            .put("locale", Locale.getDefault().toLanguageTag())
            .put("fingerprint", Build.FINGERPRINT)
        val formen = JSONArray()
        for (f in FORMEN) {
            formen.put(
                try {
                    messe(f)
                } catch (e: Exception) {
                    JSONObject().put("id", f.id).put("was", f.was).put("fehler", e.toString())
                },
            )
        }
        out.put("formen", formen)
        File(ctx.filesDir, DATEI).writeText(out.toString(1))
    }

    private fun messe(f: Form): JSONObject {
        val roh = f.roh.map { anlegen(it) }
        try {
            if (roh.size > 1) zusammen(roh)
            val staende = JSONArray()
            var schluessel = stand(roh).also { staende.put(it.put("nach", "angelegt")) }.optJSONObject("kontakt")?.optString("lookup")
            for (s in f.schritte) {
                val zeile = namensZeile(roh[s.roh]) ?: error("no name row for ${s.was}")
                val v = ContentValues()
                for ((k, w) in s.werte) if (w == null) v.putNull(SPALTEN.getValue(k)) else v.put(SPALTEN.getValue(k), w)
                val n = cr.update(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, zeile), v, null, null)
                val st = stand(roh).put("nach", s.was).put("geschrieben", werteJson(s.werte)).put("zeilen_geaendert", n)
                // the key from before: does Android still find the contact by it (the UID the mirror has)?
                schluessel?.let { alt ->
                    val gefunden = ContactsContract.Contacts.lookupContact(cr, Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, alt))
                    st.put("alter_schluessel", alt).put("alter_schluessel_findet", gefunden?.let { ContentUris.parseId(it) } ?: JSONObject.NULL)
                }
                schluessel = st.optJSONObject("kontakt")?.optString("lookup")
                staende.put(st)
            }
            return JSONObject().put("id", f.id).put("was", f.was).put("eingabe", eingabe(f)).put("staende", staende)
        } finally {
            roh.forEach { weg(it) }
        }
    }

    private fun eingabe(f: Form): JSONArray = JSONArray().apply {
        for (r in f.roh) {
            put(
                JSONObject().put("name", r.name?.let { werteJson(it) } ?: JSONObject.NULL)
                    .put("konto", r.konto?.let { JSONObject().put("typ", it.first).put("name", it.second) } ?: JSONObject.NULL)
                    .put("nur_lesen", r.nurLesen).put("source_id", r.quelle ?: JSONObject.NULL).put("firma", r.firma ?: JSONObject.NULL),
            )
        }
        for (s in f.schritte) put(JSONObject().put("schritt", s.was).put("roh", s.roh).put("werte", werteJson(s.werte)))
    }

    private fun werteJson(m: Map<String, String?>) = JSONObject().apply { for ((k, v) in m) put(k, v?.let { zeichen(it) } ?: JSONObject.NULL) }

    /** A value with what it is made of when it is not NFC: the NFD umlauts must be seen as such in the JSON. */
    private fun zeichen(s: String): Any =
        if (Normalizer.isNormalized(s, Normalizer.Form.NFC)) s else JSONObject().put("text", s).put("nfd", true).put("nfc", Normalizer.normalize(s, Normalizer.Form.NFC))

    private fun anlegen(r: Roh): Long {
        val sync = r.konto != null
        val rohUri = if (sync) ContactsContract.RawContacts.CONTENT_URI.alsSync() else ContactsContract.RawContacts.CONTENT_URI
        val dataUri = if (sync) ContactsContract.Data.CONTENT_URI.alsSync() else ContactsContract.Data.CONTENT_URI
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(rohUri)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, r.konto?.first)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, r.konto?.second)
                .apply {
                    if (r.quelle != null) withValue(ContactsContract.RawContacts.SOURCE_ID, r.quelle)
                    if (r.nurLesen) withValue(ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY, 1)
                }.build(),
        )
        r.name?.let { n ->
            ops += ContentProviderOperation.newInsert(dataUri).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .apply { for ((k, v) in n) withValue(SPALTEN.getValue(k), v) }.build()
        }
        r.firma?.let {
            ops += ContentProviderOperation.newInsert(dataUri).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE)
                .withValue(Organization.COMPANY, it).build()
        }
        return ContentUris.parseId(cr.applyBatch(ContactsContract.AUTHORITY, ops)[0].uri!!)
    }

    /** Join the raw contacts into one contact, as Android does by itself or a person does with „Verknüpfen“. */
    private fun zusammen(roh: List<Long>) {
        val ops = ArrayList<ContentProviderOperation>()
        for (b in roh.drop(1)) {
            ops += ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI)
                .withValue(ContactsContract.AggregationExceptions.TYPE, ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER)
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, roh[0])
                .withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, b).build()
        }
        cr.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    private fun weg(roh: Long) {
        cr.delete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, roh).alsSync(), null, null)
    }

    private fun Uri.alsSync(): Uri = buildUpon().appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true").build()

    private fun namensZeile(roh: Long): Long? =
        cr.query(
            ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID),
            "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(roh.toString(), StructuredName.CONTENT_ITEM_TYPE), null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    /** Everything Android has now: the contact, each raw contact and its name row, the card the app exports. */
    private fun stand(roh: List<Long>): JSONObject {
        val st = JSONObject()
        val kontaktId = cr.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.CONTACT_ID), "${ContactsContract.RawContacts._ID} = ?", arrayOf(roh[0].toString()), null,
        )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
        var lookup: String? = null
        if (kontaktId != null) {
            cr.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, kontaktId), KONTAKT_SPALTEN, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val k = JSONObject().put("id", kontaktId)
                    for ((i, s) in KONTAKT_SPALTEN.withIndex()) k.put(s, if (c.isNull(i)) JSONObject.NULL else zeichen(c.getString(i)))
                    lookup = c.getString(KONTAKT_SPALTEN.indexOf(ContactsContract.Contacts.LOOKUP_KEY))
                    st.put("kontakt", k)
                }
            }
        }
        val rohe = JSONArray()
        for ((i, r) in roh.withIndex()) {
            val o = JSONObject().put("index", i).put("raw_id", r)
            cr.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID, ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.SOURCE_ID),
                "${ContactsContract.RawContacts._ID} = ?", arrayOf(r.toString()), null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    o.put("contact_id", c.getLong(0)).put("konto_typ", c.getString(1) ?: JSONObject.NULL).put("source_id", c.getString(2) ?: JSONObject.NULL)
                }
            }
            // read only as the app asks it (HandyKontakte.nurLesen): the column is a selection, not a projection
            o.put(
                "nur_lesen",
                cr.query(
                    ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts._ID),
                    "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY} = 1", arrayOf(r.toString()), null,
                )?.use { it.count > 0 } ?: JSONObject.NULL,
            )
            cr.query(
                ContactsContract.Data.CONTENT_URI, ZEILEN_SPALTEN,
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(r.toString(), StructuredName.CONTENT_ITEM_TYPE), null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val z = JSONObject()
                    for ((j, s) in ZEILEN_SPALTEN.withIndex()) {
                        val name = SPALTEN.entries.firstOrNull { it.value == s }?.key ?: s
                        z.put(name, if (c.isNull(j)) JSONObject.NULL else zeichen(c.getString(j)))
                    }
                    o.put("name_zeile", z)
                } else {
                    o.put("name_zeile", JSONObject.NULL)
                }
            }
            rohe.put(o)
        }
        st.put("roh", rohe)
        lookup?.let { st.put("karte", karte(it, kontaktId!!)) }
        return st
    }

    /** The card „Kontakte übertragen“ sends for the contact: its UID is the lookup key (else the contact id). */
    private fun karte(lookup: String, kontaktId: Long): Any {
        val f = File(ctx.cacheDir, "namen-messung.vcf")
        HandyKontakte(ctx).exportieren(f)
        val text = f.readText().also { f.delete() }
        val k = text.split("END:VCARD").firstOrNull { it.contains("\r\nUID:$lookup\r\n") || it.contains("\r\nUID:$kontaktId\r\n") }
            ?: return JSONObject.NULL
        val o = JSONObject().put("text", k.trim() + "\r\nEND:VCARD")
        for (l in k.split("\r\n")) {
            val name = l.substringBefore(':').substringBefore(';')
            if (name == "UID" || name == "N" || name == "FN" || name == "ORG") o.put(name, zeichen(l.substringAfter(':')))
        }
        return o
    }

    private companion object {
        const val DATEI = "namen-messung.json"

        /** The plan's names (Anhang B) for StructuredName's columns. */
        val SPALTEN = linkedMapOf(
            "anzeige" to StructuredName.DISPLAY_NAME,
            "praefix" to StructuredName.PREFIX,
            "vorname" to StructuredName.GIVEN_NAME,
            "weitere" to StructuredName.MIDDLE_NAME,
            "nachname" to StructuredName.FAMILY_NAME,
            "suffix" to StructuredName.SUFFIX,
            "phon_vorname" to StructuredName.PHONETIC_GIVEN_NAME,
            "phon_weitere" to StructuredName.PHONETIC_MIDDLE_NAME,
            "phon_nachname" to StructuredName.PHONETIC_FAMILY_NAME,
            "full_name_style" to StructuredName.FULL_NAME_STYLE,
            "phonetic_name_style" to StructuredName.PHONETIC_NAME_STYLE,
            "data_id" to ContactsContract.Data._ID,
            "data_version" to ContactsContract.Data.DATA_VERSION,
        )
        val ZEILEN_SPALTEN = SPALTEN.values.toTypedArray()
        val KONTAKT_SPALTEN = arrayOf(
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.DISPLAY_NAME_ALTERNATIVE,
            ContactsContract.Contacts.DISPLAY_NAME_SOURCE,
            ContactsContract.Contacts.NAME_RAW_CONTACT_ID,
            ContactsContract.Contacts.PHONETIC_NAME,
            ContactsContract.Contacts.LOOKUP_KEY,
        )

        const val TEST_KONTO = "cloud.dopp.homes.e2e.messung"
        const val MESSENGER = "cloud.dopp.homes.e2e.messenger"
        const val GOOGLE = "com.google"

        fun nfd(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        fun anzeige(s: String) = Roh(mapOf("anzeige" to s))
        fun teile(vararg p: Pair<String, String>) = Roh(mapOf(*p))

        val FORMEN = listOf(
            // a display name alone, as a contacts app's one field or a sync leaves it: Android splits it
            Form("anzeige-geb-klammer", "nur Anzeigename, Feldfall Björn", listOf(anzeige("Björn Würfel (Geb. Siebrands)"))),
            Form("anzeige-klammer", "nur Anzeigename mit Klammer", listOf(anzeige("Björn Würfel (Siebrands)"))),
            Form("anzeige-geb-klammer-2", "nur Anzeigename, Klammer mit Geb.", listOf(anzeige("Jörg Kübel (Geb. Sander)"))),
            Form("anzeige-zusatz-klammer", "nur Anzeigename, Zusatz in Klammern", listOf(anzeige("Alex (Urlaub Kreta)"))),
            Form("anzeige-zusatz-klammer-2", "nur Anzeigename, Zusatz in Klammern nach ganzem Namen", listOf(anzeige("Thomas Müller (Kita)"))),
            Form("anzeige-zusatz-strich", "nur Anzeigename, Zusatz nach Schrägstrich", listOf(anzeige("Tom / Kita"))),
            Form("anzeige-komma", "nur Anzeigename, Nachname, Vorname", listOf(anzeige("Kraus, Tom"))),
            Form("anzeige-komma-bemerkung", "nur Anzeigename, Bemerkung nach Komma", listOf(anzeige("Alexander Block, Lasertag OS aber wann?"))),
            Form("anzeige-doppelname", "nur Anzeigename, Doppelnamen", listOf(anzeige("Anna-Lena Berg-Schmidt"))),
            Form("anzeige-adel", "nur Anzeigename, von der", listOf(anzeige("Ursula von der Heide"))),
            Form("anzeige-zwei-vornamen", "nur Anzeigename, zwei Vornamen", listOf(anzeige("Hans Peter Meier"))),
            Form("anzeige-titel", "nur Anzeigename, Titel", listOf(anzeige("Dr. Eva Roth"))),
            Form("anzeige-jr", "nur Anzeigename, Jr.", listOf(anzeige("Karl Weiß Jr."))),
            Form("anzeige-geb", "nur Anzeigename, geb. ohne Klammer", listOf(anzeige("Maria Schmidt geb. Weber"))),
            Form("anzeige-nfd", "nur Anzeigename, Umlaute NFD", listOf(anzeige(nfd("Jürgen Öztürk")))),
            Form("anzeige-ein-wort", "nur Anzeigename, ein Wort", listOf(anzeige("Oma"))),
            Form("anzeige-emoji", "nur Anzeigename, Emoji", listOf(anzeige("Papa ❤️"))),
            Form("anzeige-firma", "nur Anzeigename, eine Firma", listOf(anzeige("Bäckerei Schmidt GmbH"))),
            Form("anzeige-leerzeichen", "nur Anzeigename, Leerzeichen am Rand und doppelt", listOf(anzeige("  Anna   Lena  Berg "))),
            // the parts alone, as an app or the old per-field writer leaves them: Android makes the display name
            Form("teile-weitere", "Teile, zweiter Vorname im eigenen Feld", listOf(teile("vorname" to "Hans", "weitere" to "Peter", "nachname" to "Meier"))),
            Form("teile-titel", "Teile mit Präfix", listOf(teile("praefix" to "Dr.", "vorname" to "Eva", "nachname" to "Roth"))),
            Form("teile-jr", "Teile mit Suffix Jr.", listOf(teile("vorname" to "Karl", "nachname" to "Weiß", "suffix" to "Jr."))),
            Form("teile-zusatz", "Teile mit dem Zusatz des Besitzers im Suffix", listOf(teile("vorname" to "Thomas", "nachname" to "Müller", "suffix" to "Kita"))),
            Form("teile-nfd", "Teile, Umlaute NFD", listOf(teile("vorname" to nfd("Björn"), "nachname" to nfd("Müller")))),
            Form("teile-leerzeichen", "Teile mit Leerzeichen am Rand und doppelt", listOf(teile("vorname" to " Anna  Lena ", "nachname" to "Berg "))),
            Form("teile-geb", "Teile, Nachname mit geb.", listOf(teile("vorname" to "Maria", "nachname" to "Schmidt geb. Weber"))),
            Form("teile-geb-2", "Teile, Nachname mit geb. (nach einer Korrektur)", listOf(teile("vorname" to "Björn", "nachname" to "Würfel geb. Siebrands"))),
            Form("teile-ein-wort", "Teile, nur ein Vorname", listOf(teile("vorname" to "Oma"))),
            Form(
                "teile-lautschrift", "Teile mit Lautschrift",
                listOf(teile("vorname" to "Jürgen", "nachname" to "Öztürk", "phon_vorname" to "Juergen", "phon_nachname" to "Oeztuerk")),
            ),
            Form(
                "teile-und-anzeige", "Teile und ein Anzeigename, der nicht dazu passt (wie die App mit Zusatz schreibt)",
                listOf(teile("vorname" to "Björn", "nachname" to "Würfel", "anzeige" to "Björn Würfel (Geb. Siebrands)")),
            ),
            Form("firma", "nur eine Firma, keine Namenszeile", listOf(Roh(null, firma = "Bäckerei Schmidt GmbH"))),
            // writes after: what Android does with them
            Form(
                "schreiben-feldweise-alt", "Feldfall: nur Anzeigename, dann nur GIVEN_NAME geschrieben (der alte Schreiber pro Feld)",
                listOf(anzeige("Björn Würfel (Geb. Siebrands)")),
                listOf(Schritt("nur Vorname", 0, mapOf("vorname" to "Björn"))),
            ),
            Form(
                "schreiben-ganz-heute", "Feldfall: nur Anzeigename, dann der ganze Name wie GanzerName heute schreibt",
                listOf(anzeige("Björn Würfel (Geb. Siebrands)")),
                listOf(
                    Schritt(
                        "ganzer Name mit Anzeigename", 0,
                        mapOf("vorname" to "Björn", "weitere" to null, "nachname" to "Geb. Siebrands", "suffix" to null, "anzeige" to "Björn Geb. Siebrands"),
                    ),
                ),
            ),
            Form(
                "schreiben-teile-ohne-anzeige", "nur Anzeigename, dann Teile ohne Anzeigename (rechnet Android ihn neu?)",
                listOf(anzeige("Björn Würfel (Geb. Siebrands)")),
                listOf(Schritt("Teile, Anzeigename gelöscht", 0, mapOf("vorname" to "Björn", "weitere" to null, "nachname" to "Würfel", "suffix" to "Geb. Siebrands", "anzeige" to null))),
            ),
            Form(
                "umbenennen-telefon-anzeige", "reiner Telefon-Kontakt, umbenannt über den Anzeigenamen (Lookup-Key?)",
                listOf(anzeige("Tom Kraus")),
                listOf(Schritt("Anzeigename neu", 0, mapOf("anzeige" to "Thomas Kraus", "vorname" to null, "weitere" to null, "nachname" to null))),
            ),
            Form(
                "umbenennen-telefon-teile", "reiner Telefon-Kontakt, umbenannt über die Teile",
                listOf(anzeige("Tom Kraus")),
                listOf(Schritt("Teile neu", 0, mapOf("vorname" to "Thomas", "weitere" to null, "nachname" to "Kraus", "anzeige" to null))),
            ),
            Form(
                "umbenennen-google", "Google-Konto mit SOURCE_ID, umbenannt (Lookup-Key?)",
                listOf(Roh(mapOf("anzeige" to "Thomas Kraus"), konto = GOOGLE to "e2e.messung@gmail.com", quelle = "e2e-google-1")),
                listOf(Schritt("Teile neu", 0, mapOf("vorname" to "Thomas", "weitere" to null, "nachname" to "Krause", "anzeige" to null))),
            ),
            // one person, two raw contacts
            Form(
                "zwei-roh", "Telefon „Tom Kraus“ und Test-Konto „Thomas Kraus“, verknüpft",
                listOf(anzeige("Tom Kraus"), Roh(mapOf("anzeige" to "Thomas Kraus"), konto = TEST_KONTO to "e2e")),
                listOf(Schritt("Telefon-Zeile neu", 0, mapOf("vorname" to "Tom", "weitere" to null, "nachname" to "Krauß", "anzeige" to null))),
            ),
            Form(
                "zwei-roh-konto-zuerst", "Test-Konto „Thomas Kraus“ zuerst, dann Telefon „Tom Kraus“, verknüpft",
                listOf(Roh(mapOf("anzeige" to "Thomas Kraus"), konto = TEST_KONTO to "e2e"), anzeige("Tom Kraus")),
                listOf(Schritt("Telefon-Zeile neu", 1, mapOf("vorname" to "Tom", "weitere" to null, "nachname" to "Krauß", "anzeige" to null))),
            ),
            Form(
                "messenger-nur-lesen", "Telefon „Tom Kraus“ und ein schreibgeschützter Messenger „Tommy“, verknüpft",
                listOf(anzeige("Tom Kraus"), Roh(mapOf("anzeige" to "Tommy"), konto = MESSENGER to "e2e", nurLesen = true)),
            ),
        )
    }
}
