package cloud.dopp.homes.einkauf

import android.Manifest
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.widget.EditText
import android.widget.ImageButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.Diktat
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import kotlin.concurrent.thread

/**
 * The mic in the list's field (owner 2026-12-28: „Beim Einkaufen bitte noch einen Aufnahme Button“): a tap listens, the
 * next one ends it, and Homes gives back what was said as lines. The field says each step in place of its hint; [dazu]
 * puts the lines on the list, [sagen] says why there are none. The voice stays in the house, nothing of it is kept.
 */
class Ansagen(
    private val a: AppCompatActivity,
    private val liste: () -> String?,
    private val dazu: (String, List<String>) -> Unit,
    private val sagen: (String) -> Unit,
) {
    private val feld: EditText = a.findViewById(R.id.einkauf_feld)
    private val knopf: ImageButton = a.findViewById(R.id.einkauf_mikro)
    private val diktat = Diktat()
    private val uhr = Handler(Looper.getMainLooper())
    private var versteht = false
    private val tick = object : Runnable {
        override fun run() {
            if (!diktat.aktiv) return ende() // four minutes: as if tapped
            val s = diktat.sekunden
            zeigen(a.getString(R.string.auftraege_mikro_hoert, s / MINUTE, s % MINUTE))
            uhr.postDelayed(this, SEKUNDE_MS)
        }
    }
    private val erlaubnis = a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        if (!ja) sagen(a.getString(R.string.auftraege_mikro_erlaubnis)) else if (diktat.start(a)) tick.run() else sagen(a.getString(R.string.mikro_kaputt))
    }

    init {
        knopf.setOnClickListener { if (diktat.aktiv) ende() else if (!versteht) erlaubnis.launch(Manifest.permission.RECORD_AUDIO) }
    }

    /** There while Homes understands what is said for a list. */
    fun anbieten(da: Boolean) {
        knopf.isVisible = da || diktat.aktiv || versteht
    }

    /** The screen left: a recording ends unsent. */
    fun weg() {
        uhr.removeCallbacks(tick)
        if (!diktat.aktiv) return
        diktat.stopp()
        zeigen(null)
    }

    private fun ende() {
        uhr.removeCallbacks(tick)
        verstehen(diktat.stopp())
    }

    /** [wav] to lines („Versteht …“); null: nothing was recorded. */
    internal fun verstehen(wav: ByteArray?) {
        zeigen(null)
        val z = liste() ?: return
        if (wav == null) return sagen(a.getString(R.string.auftraege_mikro_nichts))
        val c = EinkaufClient(ServerStore.baseUrl(a) ?: return, TokenStore.get(a) ?: return)
        versteht = true
        zeigen(a.getString(R.string.einkauf_versteht))
        thread(name = "einkauf-gesagt") {
            val r = c.gesagt(z, wav)
            a.runOnUiThread {
                versteht = false
                if (a.isDestroyed) return@runOnUiThread
                zeigen(null)
                if (r is Antwort.Ok) dazu(z, r.wert) else sagen(AuftraegeActivity.satz(a, r))
            }
        }
    }

    /** The field with [schritt] in it and no typing meanwhile; null: as always. */
    private fun zeigen(schritt: String?) {
        feld.isEnabled = schritt == null
        feld.hint = schritt ?: a.getString(R.string.einkauf_feld)
        knopf.isEnabled = !versteht
        knopf.setImageResource(if (diktat.aktiv) R.drawable.ic_stopp else R.drawable.ic_mikro)
        knopf.imageTintList = ColorStateList.valueOf(a.getColor(if (versteht) R.color.gestaltung_muted else R.color.gestaltung_accent))
        knopf.contentDescription = a.getString(if (diktat.aktiv) R.string.auftraege_mikro_stopp else R.string.einkauf_ansagen)
    }

    private companion object {
        const val MINUTE = 60
        const val SEKUNDE_MS = 1000L
    }
}
