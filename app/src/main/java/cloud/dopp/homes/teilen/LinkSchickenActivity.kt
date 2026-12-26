package cloud.dopp.homes.teilen

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import cloud.dopp.homes.R
import cloud.dopp.homes.fragen.KontaktWahl
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet

/**
 * The launcher's „Kontaktdaten erfragen“ (owner 2026-11-28): one question first (owner field test 2026-11-29: a
 * contact one has is asked too) in the one dialog — „Neue Person“ is „Link schicken“ in one step, without a screen
 * of its own: „Macht den Link …“ at once, then the share sheet, then one line of what came of it, and gone;
 * „Bestehender Kontakt“ opens Daten erfragen with the contact picker ([KontaktWahl]). Abbrechen ends it. Not
 * exported: only the app's own shortcut ([LinkSchicken.verknuepfung], published last by `widget/AppShortcuts`)
 * starts it.
 */
class LinkSchickenActivity : ComponentActivity() {

    private val schicken = LinkSchicken(this) { stand ->
        val satz = LinkSchicken.zeile(this, stand)
        Toast.makeText(this, satz ?: getString(R.string.link_laeuft), if (satz == null) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        if (stand != LinkSchicken.Stand.Laeuft) finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when {
            savedInstanceState == null -> fragen()
            !LinkSchicken.offen -> finish() // recreated while asking or making the link: nothing comes back here
            else -> Unit // recreated while the sheet is open: its result comes to [schicken]
        }
    }

    /** „Wen möchtest du fragen?“: a new person's link, or a contact of the phone's. */
    private fun fragen() {
        ActionDialog.show(
            activity = this,
            title = getString(R.string.kurz_erfragen),
            message = getString(R.string.erfragen_frage) + "\n\n" + getString(R.string.erfragen_erklaerung),
            sheet = ActionSheet(listOf(ActionItem(R.string.erfragen_neu, icon = R.drawable.ic_ctl_plus), ActionItem(R.string.erfragen_bestehend, icon = R.drawable.ic_modul_kontakte))),
            onPick = { i -> if (i == 0) schicken.los() else bestehend() },
            onCancel = { finish() },
        )
    }

    private fun bestehend() {
        if (!KontaktWahl.starten(this)) Toast.makeText(this, getString(R.string.link_aus), Toast.LENGTH_LONG).show()
        finish()
    }
}
