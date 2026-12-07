package cloud.dopp.homes.sprechen

import android.Manifest
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Diktat
import cloud.dopp.homes.kann.Kann
import kotlin.concurrent.thread

/**
 * The start screen's microphone (the owner, 2026-12-07: the „Sprechen“ tile goes, „so wenig dahinter“; a small mic in
 * the head that listens on a tap, like Google search's): a tap listens at once, in place — the mic turns the accent and
 * the line under the head says „Hört zu … 0:03“, a second tap ends it; the box's speech-to-text makes words of it (the
 * voice stays in the house, [Diktat] keeps it in memory only) and the words go to the box's assistant; its reply opens
 * in [SprechenBlatt]. Each step says itself on that line — „Erkennt …“, then the sheet's „… denkt nach“ — and every
 * end is visible: the reply, or why not in plain German, in the line's red. The mic is there only while Homes offers
 * Sprechen ([angeboten]): never a dead button.
 */
class Sprechen(private val a: ComponentActivity, private val client: () -> SprechenClient? = { SprechenClient.fuer(a) }) {

    /** Where the mic stands: [BEREIT] to listen, [HOERT] while recording, [ERKENNT] while the words are made. */
    enum class Stand(val farbe: Int, val wort: Int, val an: Boolean) {
        BEREIT(R.color.gestaltung_muted, R.string.sprechen_mikro, true),
        HOERT(R.color.gestaltung_accent, R.string.sprechen_mikro_stopp, true),
        ERKENNT(R.color.gestaltung_muted, R.string.sprechen_erkennt, false),
    }

    var stand = Stand.BEREIT
        private set
    private var knopf: ImageButton? = null
    private var zeile: TextView? = null
    private var satz: String? = null
    private val diktat = Diktat()
    private val uhr = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (stand != Stand.HOERT) return
            if (!diktat.aktiv) return tippen() // four minutes: it ends by itself, as if tapped
            val s = diktat.sekunden
            zeigen(a.getString(R.string.sprechen_hoert, s / MINUTE, s % MINUTE))
            uhr.postDelayed(this, SEKUNDE_MS)
        }
    }
    private val erlaubnis = a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        if (ja) start() else fertig(a.getString(R.string.sprechen_erlaubnis))
    }

    /** The head's mic [knopf] and the line [zeile] under the head, where each step says itself. */
    fun binden(knopf: ImageButton, zeile: TextView) {
        this.knopf = knopf
        this.zeile = zeile
        knopf.setOnClickListener { tippen() }
        zeigen(null)
    }

    /** The mic there while Homes offers Sprechen ([da]); gone, a recording ends unsent. */
    fun anbieten(da: Boolean) {
        if (!da) weg().also { zeile?.isVisible = false }
        knopf?.isVisible = da
    }

    /** The mic's tap: listen, or end the listening. */
    fun tippen() {
        when (stand) {
            Stand.BEREIT -> erlaubnis.launch(Manifest.permission.RECORD_AUDIO)
            Stand.HOERT -> {
                uhr.removeCallbacks(tick)
                gehoert(diktat.stopp())
            }
            Stand.ERKENNT -> Unit // no second tap while the words are made
        }
    }

    /** Another sentence from the sheet („Antworten“ or a tapped choice): straight to the assistant. */
    fun weiter(text: String, blatt: SprechenBlatt) = fragen(text, blatt)

    /** The screen left: a recording ends unsent, the mic is ready again. */
    fun weg() {
        uhr.removeCallbacks(tick)
        if (diktat.aktiv) diktat.stopp()
        if (stand == Stand.HOERT) stand = Stand.BEREIT
        zeigen(null)
    }

    private fun start() {
        if (!diktat.start(a)) return fertig(a.getString(R.string.sprechen_mikro_kaputt))
        stand = Stand.HOERT
        satz = null
        uhr.post(tick)
    }

    /** The recording ended: [wav] to words („Erkennt …“), then to the assistant; null: nothing was heard. */
    internal fun gehoert(wav: ByteArray?) {
        if (wav == null) return fertig(a.getString(R.string.sprechen_nichts))
        val c = client() ?: return fertig(a.getString(R.string.auftraege_nicht_gekoppelt))
        stand = Stand.ERKENNT
        satz = null
        zeigen(a.getString(R.string.sprechen_erkennt))
        thread(name = "sprechen-hoeren") {
            val r = c.hoeren(wav)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                when (r) {
                    is Antwort.Ok -> {
                        fertig(null)
                        fragen(r.wert, SprechenBlatt(a, this))
                    }
                    else -> fertig(AuftraegeActivity.satz(a, r)) // an older Homes' 404: „kommt mit dem nächsten Homes-Update“
                }
            }
        }
    }

    /** [text] to the assistant, shown in [blatt] at once with „… denkt nach“; then its reply there, or why not. */
    private fun fragen(text: String, blatt: SprechenBlatt) {
        val c = client() ?: return blatt.nein(text, a.getString(R.string.auftraege_nicht_gekoppelt))
        blatt.fragt(text)
        thread(name = "sprechen-sagen") {
            val r = c.sagen(text)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                if (r is Antwort.Ok) blatt.antwort(r.wert) else blatt.nein(text, AuftraegeActivity.satz(a, r))
            }
        }
    }

    /** Ready again; [warum] not, on the line until the next tap (null: the line gone). */
    private fun fertig(warum: String?) {
        stand = Stand.BEREIT
        satz = warum
        zeigen(null)
    }

    /** The mic as [stand] wears it, and the line: [laufend] in the accent, else why not in red, else nothing. */
    private fun zeigen(laufend: String?) {
        knopf?.apply {
            imageTintList = ColorStateList.valueOf(ContextCompat.getColor(a, stand.farbe))
            isActivated = stand == Stand.HOERT
            isEnabled = stand.an
            alpha = if (stand.an) 1f else GEDAEMPFT
            contentDescription = a.getString(stand.wort)
        }
        val z = zeile ?: return
        val text = laufend ?: satz
        z.text = text
        z.isVisible = text != null
        z.setTextColor(ContextCompat.getColor(a, if (laufend != null) R.color.gestaltung_accent else R.color.gestaltung_bad))
    }

    companion object {
        private const val SEKUNDE_MS = 1000L
        private const val MINUTE = 60
        private const val GEDAEMPFT = 0.45f
        private const val SPRECHEN = "sprechen"

        /**
         * Does the box's Homes offer `/napi/sprechen`? Only while its `/napi/kann` lists the area `sprechen` — Homes lists
         * it while the sprechen module is on, the one switch for that route too. An older Homes without the list, or
         * none read yet: no (no mic that cannot answer).
         */
        fun angeboten(kann: Kann?): Boolean = kann?.bereiche?.any { it.id == SPRECHEN } == true
    }
}
