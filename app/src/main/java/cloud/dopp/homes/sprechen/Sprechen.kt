package cloud.dopp.homes.sprechen

import android.Manifest
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.auftraege.Diktat
import kotlin.concurrent.thread

/**
 * The start screen's „Sprechen“ tile (the owner's field test 2026-12-06: „zu komplex“ — no page of its own, no
 * explanation): a tap listens at once, in place, as the Aufträge' mic does — the tile says „Hört zu … 0:03“, a second
 * tap ends it; the box's speech-to-text makes words of it (the voice stays in the house, [Diktat] keeps it in memory
 * only) and the words go to the box's assistant; its reply opens in [SprechenBlatt]. Each step says itself on the
 * tile's line — „Erkennt …“, then the sheet's „… denkt nach“ — and every end is visible: the reply, or why not in
 * plain German. The first time only, the line says how („Tippen, sprechen, noch einmal tippen.“).
 */
class Sprechen(private val a: ComponentActivity, private val client: () -> SprechenClient? = { SprechenClient.fuer(a) }) {

    /** Where the tile stands: [BEREIT] to listen, [HOERT] while recording, [ERKENNT] while the words are made. */
    enum class Stand { BEREIT, HOERT, ERKENNT }

    var stand = Stand.BEREIT
        private set
    private var zeile: TextView? = null
    private var ruhe: String? = null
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
        if (ja) start() else sagen(a.getString(R.string.sprechen_erlaubnis))
    }

    /** The tile drawn anew: its line [zeile], which shows [ruhe] (Homes' word for it) while nothing goes on. */
    fun binden(zeile: TextView, ruhe: String?) {
        this.zeile = zeile
        this.ruhe = ruhe
        zeigen(null)
    }

    /** The tile's tap: listen, or end the listening. */
    fun tippen() {
        when (stand) {
            Stand.BEREIT -> erlaubnis.launch(Manifest.permission.RECORD_AUDIO)
            Stand.HOERT -> stopp()
            Stand.ERKENNT -> Unit // no second tap while the words are made
        }
    }

    /** Another sentence from the sheet („Antworten“ or a tapped choice): straight to the assistant. */
    fun weiter(text: String, blatt: SprechenBlatt) = fragen(text, blatt)

    /** The screen left: a recording ends unsent, the tile is ready again. */
    fun weg() {
        uhr.removeCallbacks(tick)
        if (diktat.aktiv) diktat.stopp()
        if (stand == Stand.HOERT) stand = Stand.BEREIT
        zeigen(null)
    }

    private fun start() {
        if (!diktat.start(a)) return sagen(a.getString(R.string.sprechen_mikro_kaputt))
        gelernt(a)
        stand = Stand.HOERT
        satz = null
        uhr.post(tick)
    }

    private fun stopp() {
        uhr.removeCallbacks(tick)
        val wav = diktat.stopp()
        if (wav == null) {
            stand = Stand.BEREIT
            return sagen(a.getString(R.string.sprechen_nichts))
        }
        val c = client() ?: return fertig(a.getString(R.string.auftraege_nicht_gekoppelt))
        stand = Stand.ERKENNT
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
                    else -> fertig(AuftraegeActivity.satz(a, r))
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

    private fun fertig(warum: String?) {
        stand = Stand.BEREIT
        sagen(warum)
    }

    /** A sentence on the tile's line until the next tap; null: its own line again. */
    private fun sagen(s: String?) {
        satz = s
        zeigen(null)
    }

    private fun zeigen(laufend: String?) {
        val z = zeile ?: return
        val text = laufend ?: satz ?: if (gelernt(a, nur = true)) ruhe else a.getString(R.string.sprechen_hinweis)
        z.text = text
        z.isVisible = text != null
        z.setTextColor(ContextCompat.getColor(a, if (laufend != null) R.color.gestaltung_accent else R.color.gestaltung_muted))
    }

    companion object {
        private const val PREFS = "sprechen"
        private const val GELERNT = "gelernt"
        private const val SEKUNDE_MS = 1000L
        private const val MINUTE = 60

        /** Has the person used the tile once on this phone? [nur] true reads; else it is now true. */
        fun gelernt(ctx: Context, nur: Boolean = false): Boolean {
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!nur) p.edit { putBoolean(GELERNT, true) }
            return p.getBoolean(GELERNT, false)
        }
    }
}
