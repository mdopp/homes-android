package cloud.dopp.homes.sicherung

import android.content.Context
import androidx.core.content.edit

/**
 * A contact's UID for good (Namen-Entwurf 2026-11-30, rule 4): the lookup key the app first sent
 * for it. A contact only on the phone has its name in its lookup key, so a rename gave it a new
 * key — and Homes' mirror a second card; and a write may make Android join it anew under another
 * contact id. The app keeps each UID it sent with a raw contact of that contact (raw contacts keep
 * their ids through renames and joins): a contact whose key is not one it sent keeps the UID kept
 * with one of its raw contacts. [uid] for each contact of an export, then [fertig] forgets the UIDs
 * no contact has any more, or [dazu] after the export of one contact.
 */
class FesteUid(ctx: Context) {

    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val bekannt: Map<String, Long> = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    private val benutzt = HashMap<String, Long>()

    /** The UID of the contact whose raw contacts are [rohe] and whose lookup key (without the Homes account's part) is [schluessel]. */
    fun uid(rohe: List<Long>, schluessel: String): String {
        val uid = when {
            schluessel in bekannt -> schluessel
            else -> bekannt.entries.firstOrNull { (u, roh) -> roh in rohe && u !in benutzt }?.key ?: schluessel
        }
        benutzt[uid] = bekannt[uid]?.takeIf { it in rohe } ?: rohe.firstOrNull() ?: -1L
        return uid
    }

    /** The raw contact [uid] was sent for. */
    fun roh(uid: String): Long? = bekannt[uid]

    /** After a whole export: the UIDs of this one kept, the others forgotten. */
    fun fertig() {
        prefs.edit {
            clear()
            benutzt.forEach { (u, roh) -> putLong(u, roh) }
        }
    }

    /** After the export of one contact: its UID kept beside the others. */
    fun dazu() {
        prefs.edit { benutzt.forEach { (u, roh) -> putLong(u, roh) } }
    }

    private companion object {
        const val PREFS = "kontakt_uids"
    }
}
