package cloud.dopp.homes.teilen

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.LiedBlatt

/**
 * „Welcher Kontakt bist du?“ (owner 2026-12-24: the card and its exchange are one): the person's own contact, picked
 * once from the phone's contacts and kept whole in the [Tresor], on this phone only; what of it is shared the switches
 * of [AustauschActivity] say. Made with its screen; [fertig] with why it did not work, or null.
 */
class KarteWahl(private val a: AppCompatActivity, private val fertig: (Int?) -> Unit) {

    private var gewaehlt: Uri? = null

    private val waehlen = a.registerForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        gewaehlt = uri ?: return@registerForActivityResult
        if (darf()) lies() else erlauben.launch(Manifest.permission.READ_CONTACTS)
    }

    private val erlauben = a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        if (ja) lies() else fertig(R.string.karte_ohne_recht)
    }

    /** Picks at once while there is no card; else asks whether another, or none. */
    fun fragen() {
        if (Behalten.visitenkarte(a) == null) return los()
        LiedBlatt(a, a.getString(R.string.karte_waehlen), "")
            .mit(R.drawable.ic_modul_kontakte, a.getString(R.string.karte_andere)) { los() }
            .mit(R.drawable.ic_nicht, a.getString(R.string.karte_entfernen)) {
                Behalten.setzeVisitenkarte(a, null)
                fertig(null)
            }.dialog.show()
    }

    private fun los() {
        runCatching { waehlen.launch(null) }.onFailure { fertig(R.string.karte_nicht_lesbar) }
    }

    private fun darf() = ContextCompat.checkSelfPermission(a, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun lies() {
        val k = gewaehlt?.let { runCatching { kontakt(it) }.getOrNull() } ?: return fertig(R.string.karte_nicht_lesbar)
        Behalten.setzeVisitenkarte(a, Visitenkarte.vcard(k, Visitenkarte.Feld.entries.toSet()))
        fertig(null)
    }

    /** The picked contact's fields, the first of each kind. */
    private fun kontakt(uri: Uri): Visitenkarte.Kontakt? {
        val cr = a.contentResolver
        val id = cr.query(uri, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        } ?: return null
        val zeilen = mutableListOf<Visitenkarte.Zeile>()
        cr.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA5, ContactsContract.Data.DATA6),
            "${ContactsContract.Data.CONTACT_ID} = ?", arrayOf(id.toString()), null,
        )?.use { c ->
            while (c.moveToNext()) {
                c.getString(1)?.let { zeilen += Visitenkarte.Zeile(c.getString(0), it, c.getInt(2), if (c.isNull(3)) null else c.getInt(3), c.getString(4)) }
            }
        }
        return Visitenkarte.kontakt(zeilen)
    }
}
