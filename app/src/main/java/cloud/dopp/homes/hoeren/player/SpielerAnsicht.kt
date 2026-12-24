package cloud.dopp.homes.hoeren.player

import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** What the player's screen shows: [satz] is how it stands in words, [box] the speaker it plays on. */
data class Spielstand(
    val stueck: Stueck,
    val wo: Double,
    val dauer: Double,
    val spielt: Boolean,
    val tempo: Float = 1f,
    val satz: String? = null,
    val box: Box? = null,
    val bild: List<String> = emptyList(),
)

/** The player's screen, drawn from a [Spielstand]; its taps go to the caller. */
class SpielerAnsicht(private val root: View, private val taten: Taten) {
    interface Taten {
        fun pause()
        fun springen(vor: Boolean)
        fun suchen(sekunden: Double)
        fun tempo(t: Float)
        fun lautsprecher()
    }

    private val bar = root.findViewById<SeekBar>(R.id.spieler_bar)
    private var zieht = false
    private var gezeigt: Spielstand? = null
    private val tempi: List<Button>

    init {
        root.findViewById<View>(R.id.spieler_pause).setOnClickListener { taten.pause() }
        root.findViewById<View>(R.id.spieler_zurueck).setOnClickListener { taten.springen(false) }
        root.findViewById<View>(R.id.spieler_vor).setOnClickListener { taten.springen(true) }
        root.findViewById<View>(R.id.spieler_lautsprecher).setOnClickListener { taten.lautsprecher() }
        val ids = listOf(R.id.spieler_tempo_1, R.id.spieler_tempo_2, R.id.spieler_tempo_3, R.id.spieler_tempo_4, R.id.spieler_tempo_5)
        tempi = ids.zip(TEMPI).map { (id, t) ->
            root.findViewById<Button>(id).apply {
                text = ZAHL.format(t)
                contentDescription = context.getString(R.string.hoeren_tempo, ZAHL.format(t))
                setOnClickListener { taten.tempo(t) }
            }
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, wo: Int, vomMenschen: Boolean) {
                if (vomMenschen) zeiten(wo.toDouble(), b.max.toDouble())
            }

            override fun onStartTrackingTouch(b: SeekBar) {
                zieht = true
            }

            override fun onStopTrackingTouch(b: SeekBar) {
                zieht = false
                taten.suchen(b.progress.toDouble())
            }
        })
    }

    fun zeigen(z: Spielstand) {
        if (z == gezeigt) return
        gezeigt = z
        root.findViewById<TextView>(R.id.spieler_titel).text = z.stueck.titel
        root.findViewById<TextView>(R.id.spieler_von).text = z.stueck.von
        Bilder.zeigen(root.findViewById(R.id.spieler_bild), z.bild)
        root.findViewById<TextView>(R.id.spieler_text).text = z.stueck.text
        root.findViewById<View>(R.id.spieler_worum).isVisible = z.stueck.text.isNotEmpty()
        root.findViewById<ImageButton>(R.id.spieler_pause).apply {
            setImageResource(if (z.spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            contentDescription = context.getString(if (z.spielt) R.string.hoeren_pause else R.string.hoeren_abspielen)
        }
        root.findViewById<View>(R.id.spieler_hier).isVisible = z.box == null
        if (!zieht) {
            bar.max = z.dauer.toInt().coerceAtLeast(1)
            bar.progress = z.wo.toInt()
            zeiten(z.wo, z.dauer)
        }
        tempi.zip(TEMPI).forEach { (b, t) -> b.isSelected = t == z.tempo }
        root.findViewById<TextView>(R.id.spieler_satz).apply {
            text = z.satz
            isVisible = z.satz != null
        }
        root.findViewById<Button>(R.id.spieler_lautsprecher).apply {
            isVisible = z.stueck.feed != null // a book has no address a speaker may fetch
            setText(if (z.box == null) R.string.hoeren_lautsprecher else R.string.hoeren_hier_weiter)
        }
    }

    private fun zeiten(wo: Double, dauer: Double) {
        root.findViewById<TextView>(R.id.spieler_wo).text = Liste.uhr(wo)
        root.findViewById<TextView>(R.id.spieler_rest).text = if (dauer > 0) "−" + Liste.uhr(dauer - wo) else ""
        bar.contentDescription = root.context.getString(R.string.hoeren_stelle, Liste.uhr(wo), Liste.uhr(dauer))
    }

    companion object {
        val TEMPI = listOf(1f, 1.2f, 1.5f, 1.8f, 2f)
        private val ZAHL = DecimalFormat("0.#", DecimalFormatSymbols(Locale.GERMANY))
    }
}
