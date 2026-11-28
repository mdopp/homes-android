package cloud.dopp.homes.teilen

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import cloud.dopp.homes.R

/**
 * The launcher's „Kontaktdaten erfragen“ (owner 2026-11-28): „Link schicken“ in one step, without a screen of its
 * own — „Macht den Link …“ at once, then the share sheet, then one line of what came of it, and gone. Not exported:
 * only the app's own shortcut ([LinkSchicken.verknuepfung], published last by `widget/AppShortcuts`) starts it.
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
            savedInstanceState == null -> schicken.los()
            !LinkSchicken.offen -> finish() // recreated while the link was being made: nothing comes back here
            else -> Unit // recreated while the sheet is open: its result comes to [schicken]
        }
    }
}
