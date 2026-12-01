package cloud.dopp.homes.sicherung

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.edit

/**
 * A contact's UID for good (Namen-Entwurf 2026-11-30, rule 4): the lookup key the app first sent
 * for it. A contact only on the phone has its name in its lookup key, so a rename gave it a new
 * key — and Homes' mirror a second card. The app keeps each UID it sent with the contact it was;
 * a contact whose key is not one of them, but whose id one of them still finds through Android
 * (`Contacts.lookupContact`, which resolves an older key), keeps that UID. Only the contacts
 * renamed since the last export cost a lookup. [uid] for each contact of an export, then [fertig]
 * forgets the UIDs no contact has any more.
 */
class FesteUid(private val ctx: Context) {

    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val bekannt: MutableMap<String, Long> =
        prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap(HashMap())
    private val benutzt = HashMap<String, Long>()
    private val gefunden = HashMap<String, Long?>() // lookupContact's answers, each UID asked once an export

    /**
     * The UID of contact [id] whose lookup key (without the Homes account's part) is [schluessel]: that key when the app
     * sent it before; else a UID it sent before that Android still finds as this contact — first those it kept with
     * this contact's id, then any other (a rename may join the contact anew under another id); else the key.
     */
    fun uid(id: Long, schluessel: String): String {
        val uid = when {
            schluessel in bekannt -> schluessel
            else -> bekannt.entries.sortedByDescending { it.value == id }
                .firstOrNull { (u, _) -> u !in benutzt && u != schluessel && gefunden.getOrPut(u) { findet(u) } == id }?.key ?: schluessel
        }
        benutzt[uid] = id
        return uid
    }

    /** After a whole export: the UIDs of this one kept, the others forgotten. */
    fun fertig() {
        prefs.edit {
            clear()
            benutzt.forEach { (u, id) -> putLong(u, id) }
        }
    }

    /** The contact [uid] finds as a lookup key; null none (a contact's id is not a key). */
    private fun findet(uid: String): Long? =
        if (uid.all { it.isDigit() }) {
            null
        } else {
            runCatching {
                ContactsContract.Contacts.lookupContact(ctx.contentResolver, Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, Uri.encode(uid)))
                    ?.let { ContentUris.parseId(it) }
            }.getOrNull()
        }

    private companion object {
        const val PREFS = "kontakt_uids"
    }
}
