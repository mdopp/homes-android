package cloud.dopp.homes.sicherung

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import cloud.dopp.homes.konto.HomesKonto

/**
 * The phone's contacts for Kontakt prüfen lassen (owner 2026-11-07): the one
 * place the app writes a person's own contact, and only the data rows a
 * correction the person accepted on Homes names ([Korrigieren]); since
 * 2026-11-09 also those Homes asks for itself (a contact's person renamed in
 * Immich, and a new contact of a person newly named there, its one new raw
 * contact made with its rows).
 *
 * The UID is the one „Kontakte übertragen“ sent ([HandyKontakte]): the
 * contact's lookup key without the Homes account's part, which Android
 * resolves even after it joined or split raw contacts
 * (`Contacts.lookupContact`); a contact that had no key went by its id,
 * which Android may give another contact later, so that one is taken only
 * when its name is still the one the link showed. Its raw contacts that may
 * be written are those not of the Homes account, not deleted and not read
 * only (a messenger's). The writes go as the app, not as a sync adapter, so
 * the account they belong to (Google) syncs them as the person's own edit.
 */
class HandyKorrektur(private val ctx: Context) : Kontaktbuch {

    override fun zeilen(uid: String, name: String): List<Zeile>? {
        val r = ctx.contentResolver
        val kontakt = if (uid.all { it.isDigit() }) {
            uid.toLongOrNull()?.takeIf { anzeigename(it)?.trim() == name.trim() }
        } else {
            ContactsContract.Contacts.lookupContact(r, Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, Uri.encode(uid)))
                ?.let { ContentUris.parseId(it) }
        } ?: return null
        val roh = ArrayList<Long>()
        r.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0 AND " +
                "${ContactsContract.RawContacts.RAW_CONTACT_IS_READ_ONLY} = 0 AND " +
                "(${ContactsContract.RawContacts.ACCOUNT_TYPE} IS NULL OR ${ContactsContract.RawContacts.ACCOUNT_TYPE} != ?)",
            arrayOf(kontakt.toString(), HomesKonto.TYP), null,
        )?.use { c -> while (c.moveToNext()) roh += c.getLong(0) }
        if (roh.isEmpty()) return null
        val out = ArrayList<Zeile>()
        val zeigt = namensRoh(kontakt) // the raw contact whose name Android shows (homes Namen-Entwurf 2026-11-30, rule 3)
        val spalten = arrayOf(ContactsContract.Data._ID, ContactsContract.Data.RAW_CONTACT_ID, ContactsContract.Data.MIMETYPE) + DATEN
        r.query(
            ContactsContract.Data.CONTENT_URI, spalten,
            "${ContactsContract.Data.RAW_CONTACT_ID} IN (${roh.joinToString(",") { "?" }}) AND ${ContactsContract.Data.MIMETYPE} IN (${MIMES.joinToString(",") { "?" }})",
            (roh.map { it.toString() } + MIMES).toTypedArray(), "${ContactsContract.Data.RAW_CONTACT_ID} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val werte = DATEN.associateWith { s -> c.getColumnIndex(s).let { i -> if (i < 0 || c.isNull(i)) null else c.getString(i) } }
                out += Zeile(c.getLong(0), c.getLong(1), c.getString(2), werte + (EinName.ZEIGT to (if (c.getLong(1) == zeigt) "1" else null)))
            }
        }
        val titel = gruppen() // a membership by its group's title (owner 2026-11-29)
        val mit = out.map { z -> if (z.mime == GRUPPE) z.copy(werte = z.werte + (Kennen.TITEL to titel[z.wert("data1").toLongOrNull()])) else z }
        // a raw contact without any of these rows still takes new ones: the first of them
        return mit.ifEmpty { listOf(Zeile(-1, roh.first(), "", emptyMap())) }
    }

    /** The contact [id]'s `NAME_RAW_CONTACT_ID`; null unknown. */
    private fun namensRoh(id: Long): Long? =
        ctx.contentResolver.query(
            ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), arrayOf(ContactsContract.Contacts.NAME_RAW_CONTACT_ID), null, null, null,
        )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    override fun karte(uid: String): String? = HandyKontakte(ctx).karte(uid)

    private fun anzeigename(id: Long): String? =
        ctx.contentResolver.query(
            ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** A new contact (owner 2026-11-09) only where no own contact has that name, so a report that did not arrive makes no second. */
    override fun neu(name: String): List<Zeile>? {
        val da = ctx.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts._ID),
            "${ContactsContract.RawContacts.DISPLAY_NAME_PRIMARY} = ? AND ${ContactsContract.RawContacts.DELETED} = 0 AND " +
                "(${ContactsContract.RawContacts.ACCOUNT_TYPE} IS NULL OR ${ContactsContract.RawContacts.ACCOUNT_TYPE} != ?)",
            arrayOf(name.trim(), HomesKonto.TYP), null,
        )?.use { it.count > 0 } ?: true
        return if (da) null else listOf(Zeile(-1, Korrigieren.NEU, "", emptyMap()))
    }

    /**
     * The account a new contact goes to: the one the person's own contacts are written in,
     * the Google account most of them are in; none: the phone itself.
     */
    private fun konto(): Pair<String?, String?> {
        val n = HashMap<String, Int>()
        ctx.contentResolver.query(
            ContactsContract.RawContacts.CONTENT_URI, arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME),
            "${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND ${ContactsContract.RawContacts.DELETED} = 0", arrayOf(GOOGLE), null,
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.let { n[it] = (n[it] ?: 0) + 1 } }
        return n.maxByOrNull { it.value }?.key?.let { GOOGLE to it } ?: (null to null)
    }

    override fun schreiben(schritte: List<Schritt>) {
        val ops = ArrayList<ContentProviderOperation>()
        if (schritte.any { it is Schritt.Neu && it.roh == Korrigieren.NEU }) { // the new contact's raw contact, the first write
            val (typ, name) = konto()
            ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, typ).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, name).build()
        }
        for (s in schritte) {
            ops += when (s) {
                // a row that went meanwhile fails the whole batch: all or none (field bug 2026-11-30)
                is Schritt.Aendern -> ContentProviderOperation.newUpdate(zeile(s.zeile)).withExpectedCount(1).also { b -> s.werte.forEach { (k, v) -> b.withValue(k, v) } }.build()
                is Schritt.Neu -> ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .also { b -> if (s.roh == Korrigieren.NEU) b.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0) else b.withValue(ContactsContract.Data.RAW_CONTACT_ID, s.roh) }
                    .withValue(ContactsContract.Data.MIMETYPE, s.mime)
                    .also { b -> mitGruppe(s).forEach { (k, v) -> b.withValue(k, v) } }.build()
                is Schritt.Weg -> ContentProviderOperation.newDelete(zeile(s.zeile)).withExpectedCount(1).build()
            }
        }
        if (ops.isNotEmpty()) ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    /** The phone's own groups (not deleted, not a system group): id → title. */
    private fun gruppen(): Map<Long?, String> {
        val out = HashMap<Long?, String>()
        ctx.contentResolver.query(
            ContactsContract.Groups.CONTENT_URI, arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE),
            "${ContactsContract.Groups.DELETED} = 0", null, null,
        )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { out[c.getLong(0)] = it } }
        return out
    }

    /**
     * A new row's columns; a group membership's title ([Kennen.TITEL]) becomes its group's id: the group of that
     * title in the raw contact's account, made there when it has none (owner 2026-11-29).
     */
    private fun mitGruppe(s: Schritt.Neu): Map<String, Any?> {
        val titel = s.werte[Kennen.TITEL]?.toString() ?: return s.werte
        val (typ, name) = if (s.roh == Korrigieren.NEU) konto() else kontoVon(s.roh)
        val r = ctx.contentResolver
        val (konto, args) = if (typ == null || name == null) {
            "${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL AND ${ContactsContract.Groups.ACCOUNT_NAME} IS NULL" to arrayOf(titel)
        } else {
            "${ContactsContract.Groups.ACCOUNT_TYPE} = ? AND ${ContactsContract.Groups.ACCOUNT_NAME} = ?" to arrayOf(titel, typ, name)
        }
        val id = r.query(
            ContactsContract.Groups.CONTENT_URI, arrayOf(ContactsContract.Groups._ID),
            "${ContactsContract.Groups.TITLE} = ? AND ${ContactsContract.Groups.DELETED} = 0 AND $konto", args, null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            ?: r.insert(
                ContactsContract.Groups.CONTENT_URI,
                ContentValues().apply {
                    put(ContactsContract.Groups.TITLE, titel)
                    put(ContactsContract.Groups.ACCOUNT_TYPE, typ)
                    put(ContactsContract.Groups.ACCOUNT_NAME, name)
                    put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                },
            )?.let { ContentUris.parseId(it) }
        return s.werte - Kennen.TITEL + (ContactsContract.CommonDataKinds.GroupMembership.GROUP_ROW_ID to id)
    }

    /** The account of the raw contact [roh]: its type and name, null for the phone itself. */
    private fun kontoVon(roh: Long): Pair<String?, String?> =
        ctx.contentResolver.query(
            ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, roh),
            arrayOf(ContactsContract.RawContacts.ACCOUNT_TYPE, ContactsContract.RawContacts.ACCOUNT_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else null } ?: (null to null)

    private fun zeile(id: Long): Uri = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, id)

    private companion object {
        const val GOOGLE = "com.google"
        const val GRUPPE = ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE
        val DATEN = (1..10).map { "data$it" }.toTypedArray() + ContactsContract.Data.DATA_VERSION
        val MIMES = listOf(
            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Relation.CONTENT_ITEM_TYPE, // owner 2026-11-09: relations, Korrigieren.beziehung
            ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE, ImZeile.MIME, // owner 2026-11-29: nicknames and gamer tags
            ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE, // owner 2026-11-29: Kennengelernt bei, Kennen
        )
    }
}
