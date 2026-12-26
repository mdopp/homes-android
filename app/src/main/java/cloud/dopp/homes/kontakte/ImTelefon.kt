package cloud.dopp.homes.kontakte

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import cloud.dopp.homes.R
import cloud.dopp.homes.konto.HomesKonto
import cloud.dopp.homes.sicherung.Erlaubnis
import cloud.dopp.homes.sicherung.HandyKontakte
import cloud.dopp.homes.sicherung.KorrekturJetzt

/**
 * „Bearbeiten“ (owner 2026-12-27: it „führt noch auf eine Webseite“): somebody of Kontakte in the phone's own form. The
 * household's contact is found by the Homes account's source id, one's own by the UID the phone sent. Back from the form
 * the change goes to Homes at once: the household's by the account's sync, one's own as that one card. Made with its
 * screen; [zurueck] when the form closed, [nein] why it did not open, and whether the account's screen helps.
 */
internal class ImTelefon(private val a: AppCompatActivity, private val zurueck: () -> Unit, private val nein: (Int, Boolean) -> Unit) {
    private var wer: Pair<String, Boolean>? = null

    private val erlauben = a.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Erlaubnis.hat(a, Erlaubnis.KONTAKTE)) oeffnen() else nein(R.string.kontakt_ohne_recht, false)
    }

    private val form = a.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val (uid, haushalt) = wer ?: return@registerForActivityResult
        if (haushalt) HomesKonto.jetzt(HomesKonto.Teil.KONTAKTE) else KorrekturJetzt.karte(a, uid)
        zurueck()
    }

    fun bearbeiten(uid: String, haushalt: Boolean) {
        wer = uid to haushalt
        if (Erlaubnis.hat(a, Erlaubnis.KONTAKTE)) oeffnen() else erlauben.launch(Erlaubnis.KONTAKTE)
    }

    private fun oeffnen() {
        val (uid, haushalt) = wer ?: return
        val nummer = if (haushalt) geteilt(uid) else HandyKontakte.nummer(a, uid)
        val uri = nummer?.let { ContactsContract.Contacts.getLookupUri(a.contentResolver, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, it)) }
            ?: return nein(fehlt(haushalt), haushalt)
        try {
            form.launch(Intent(Intent.ACTION_EDIT).setDataAndType(uri, ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ZURUECK, true))
        } catch (ignored: ActivityNotFoundException) {
            nein(R.string.kontakt_keine_app, false)
        }
    }

    private fun geteilt(uid: String): Long? = HandyKontakte.roher(
        a, "${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND ${ContactsContract.RawContacts.SOURCE_ID} = ?", HomesKonto.TYP, HomesKonto.quelle(uid),
    )

    @StringRes
    private fun fehlt(haushalt: Boolean): Int = when {
        !haushalt -> R.string.kontakt_nicht_hier
        HomesKonto.an(a, HomesKonto.Teil.KONTAKTE) -> R.string.kontakt_noch_nicht_hier
        else -> R.string.kontakt_schalter_aus
    }

    private companion object {
        /** The form's own word: back here once it is saved. */
        const val ZURUECK = "finishActivityOnSaveCompleted"
    }
}
