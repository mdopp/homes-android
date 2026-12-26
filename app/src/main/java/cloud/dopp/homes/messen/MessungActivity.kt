package cloud.dopp.homes.messen

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import cloud.dopp.homes.R
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * The question (homes ADR 0006 §5) in the one dialog: „Die Werkstatt möchte vom Telefon aus prüfen: <beschreibung>“,
 * „Erlauben“, „Für 10 Minuten alle Messungen erlauben“, „Ablehnen“, and „Später“ which answers nothing. A pick says
 * „Misst …“ on the dialog at once, then what came of it, until „Fertig“. From the notification's actions it answers
 * at once. Not exported: only [MessungFrage] starts it.
 */
class MessungActivity : ComponentActivity() {

    private var offen: BottomSheetDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val m = messungAus(intent)
        if (m == null || savedInstanceState != null) { // recreated mid-run: the run goes on and its notification says the end
            finish()
            return
        }
        when (intent.getStringExtra(ANTWORT)) {
            ERLAUBEN -> los(m, true)
            ABLEHNEN -> los(m, false)
            else -> fragen(m)
        }
    }

    private fun fragen(m: Messung) {
        val bis = if (m.bisMs > 0) SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(m.bisMs)) else "?"
        ActionDialog.show(
            activity = this,
            title = getString(R.string.messung_frage),
            message = m.beschreibung + "\n\n" + getString(R.string.messung_von, m.von, bis),
            sheet = ActionSheet(
                listOf(
                    ActionItem(R.string.messung_erlauben, ActionTone.PRIMARY),
                    ActionItem(R.string.messung_alle),
                    ActionItem(R.string.messung_ablehnen, icon = R.drawable.ic_nicht),
                ),
            ),
            onPick = { i ->
                if (i == 1) Freigabe.alleErlauben(this, System.currentTimeMillis())
                los(m, i != 2)
            },
            onCancel = { finish() },
            footer = getString(R.string.ankunft_spaeter),
        )
    }

    /** The answer, and with a yes the measurement; each step said on the dialog, the end until „Fertig“. */
    private fun los(m: Messung, erlaubt: Boolean) {
        MessungFrage.wegMelden(this, m)
        offen = ActionDialog.show(
            activity = this, title = getString(R.string.messung_frage), message = getString(R.string.messung_sagt),
            sheet = ActionSheet(emptyList()), onPick = {}, onCancel = {}, footer = null, cancelable = false,
        )
        val app = applicationContext
        thread(name = "messung-antwort") {
            val s = MessungFrage.durchfuehren(app, m, erlaubt) { schritt ->
                runOnUiThread { offen?.findViewById<TextView>(R.id.ad_message)?.text = MessungFrage.zeile(app, schritt) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) MessungFrage.melden(app, m, MessungFrage.zeile(app, s)) else ende(m, s)
            }
        }
    }

    private fun ende(m: Messung, s: MessungFrage.Stand) {
        offen?.dismiss()
        val titel = when {
            s is MessungFrage.Stand.Gemessen && s.e.ok -> R.string.messung_titel_gemessen
            s is MessungFrage.Stand.Abgelehnt -> R.string.messung_titel_abgelehnt
            else -> R.string.messung_titel_nicht
        }
        ActionDialog.show(
            activity = this, title = getString(titel), message = m.beschreibung + "\n\n" + MessungFrage.zeile(this, s),
            sheet = ActionSheet(emptyList()), onPick = {}, onCancel = { finish() }, footer = getString(R.string.share_done),
        )
    }

    companion object {
        const val ERLAUBEN = "erlauben"
        const val ABLEHNEN = "ablehnen"
        private const val ANTWORT = "antwort"
        private const val ID = "id"
        private const val ART = "art"
        private const val ZIEL = "ziel"
        private const val PORT = "port"
        private const val TLS = "tls"
        private const val KOPF = "kopf"
        private const val SATZ = "beschreibung"
        private const val VON = "von"
        private const val BIS = "bis"

        /** The screen for [m]; [antwort] [ERLAUBEN] or [ABLEHNEN] answers at once (the notification's actions). */
        fun intent(ctx: Context, m: Messung, antwort: String? = null): Intent = Intent(ctx, MessungActivity::class.java)
            .addFlags(ActionDialog.TASK_FLAGS)
            .putExtra(ID, m.id).putExtra(ART, m.art.wire).putExtra(ZIEL, m.ziel).putExtra(PORT, m.port ?: 0)
            .putExtra(TLS, m.tls).putExtra(KOPF, m.kopf).putExtra(SATZ, m.beschreibung).putExtra(VON, m.von).putExtra(BIS, m.bisMs)
            .putExtra(ANTWORT, antwort)

        /** [i]'s request, or null when it carries none. */
        fun messungAus(i: Intent?): Messung? {
            val id = i?.getStringExtra(ID) ?: return null
            val art = Art.aus(i.getStringExtra(ART).orEmpty()) ?: return null
            return Messung(
                id, art, i.getStringExtra(ZIEL).orEmpty(), i.getIntExtra(PORT, 0).takeIf { it > 0 }, i.getBooleanExtra(TLS, false),
                i.getBooleanExtra(KOPF, false), i.getStringExtra(SATZ).orEmpty(), i.getStringExtra(VON).orEmpty(), i.getLongExtra(BIS, 0L),
            )
        }
    }
}
