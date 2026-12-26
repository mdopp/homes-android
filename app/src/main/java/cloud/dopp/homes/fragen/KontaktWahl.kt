package cloud.dopp.homes.fragen

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import java.io.InputStream

/**
 * „Kontakt fragen“ (owner field test 2026-11-29: the share sheet's target is hard to find): a contact picked in
 * Android's own contact picker (ACTION_PICK on [ContactsContract.Contacts.CONTENT_URI]) read as the vCard its
 * contacts app would share ([ContactsContract.Contacts.CONTENT_VCARD_URI] with its lookup key), for the same screen
 * as a shared one. The picker grants this app that one contact; where a phone's provider wants READ_CONTACTS for its
 * vCard too, [oeffnen] throws [SecurityException] and the screen asks for it in one honest line. Nothing is kept.
 */
object KontaktWahl {

    /** Daten erfragen with the contact picker first; false when it is off (the box's `kontakte`, kann/Teilen.kt). */
    fun starten(ctx: Context): Boolean = try {
        ctx.startActivity(Intent(ctx, KontaktFragenActivity::class.java).setAction(KontaktFragenActivity.WAEHLEN))
        true
    } catch (ignored: ActivityNotFoundException) {
        false
    }

    /** Daten erfragen for [uid] of Homes' address books, [name]; false as above. */
    fun fragen(ctx: Context, name: String, uid: String): Boolean = try {
        ctx.startActivity(Intent(ctx, KontaktFragenActivity::class.java).putExtra(KontaktFragenActivity.NAME, name).putExtra(KontaktFragenActivity.UID, uid))
        true
    } catch (ignored: ActivityNotFoundException) {
        false
    }

    /**
     * The lookup key of a picked contact's [uri]: from `contacts/lookup/<key>/<id>` itself, else asked of the
     * provider (the picker's grant covers [uri]); null when it has none.
     */
    fun schluessel(cr: ContentResolver, uri: Uri): String? {
        val s = uri.pathSegments
        if (s.size >= 3 && s[0] == "contacts" && s[1] == "lookup") return s[2]
        return cr.query(uri, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.ifBlank { null } else null
        }
    }

    /** The vCard address of the contact with [schluessel]. */
    fun vcard(schluessel: String): Uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, Uri.encode(schluessel))

    /** The picked contact's vCard, to be read and closed by the caller; null when it has none. Throws [SecurityException]. */
    fun oeffnen(cr: ContentResolver, uri: Uri): InputStream? = schluessel(cr, uri)?.let { cr.openInputStream(vcard(it)) }
}
