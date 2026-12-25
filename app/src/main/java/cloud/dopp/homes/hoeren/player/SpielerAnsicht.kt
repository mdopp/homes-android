package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the player's screen shows: [satz] is how it stands in words, [box] the speaker it plays on, [laut] that one's
 * volume (0 to 1; null: not to be set from here); [springt] false: it cannot go to another place.
 */
data class Spielstand(
    val stueck: Stueck,
    val wo: Double,
    val dauer: Double,
    val spielt: Boolean,
    val tempo: Float = 1f,
    val satz: String? = null,
    val box: Box? = null,
    val bild: List<String> = emptyList(),
    val springt: Boolean = true,
    val laut: Double? = null,
)

/** The player's screen, drawn from a [Spielstand]; its taps go to the caller. */
class SpielerAnsicht(private val root: View, private val taten: Taten) {
    interface Taten {
        fun pause()
        fun springen(vor: Boolean)
        fun suchen(sekunden: Double)
        fun tempo()
        fun lautsprecher()
        fun kapitel(vor: Boolean)
        fun laut(wert: Double)
    }

    private val bar = root.findViewById<SeekBar>(R.id.spieler_bar)
    private val rolle = root.findViewById<ScrollView>(R.id.spieler_rolle)
    private val liste = root.findViewById<LinearLayout>(R.id.spieler_kapitel_liste)
    private var gelistet: List<Kapitel> = emptyList()
    private val laut = root.findViewById<SeekBar>(R.id.spieler_laut)
    private var zieht = false
    private var gezeigt: Spielstand? = null

    init {
        root.findViewById<ImageButton>(R.id.spieler_pause).imageTintList = ContextCompat.getColorStateList(root.context, R.color.gestaltung_dunkel_bg)
        root.findViewById<View>(R.id.spieler_pause).setOnClickListener { taten.pause() }
        root.findViewById<View>(R.id.spieler_zurueck).setOnClickListener { taten.springen(false) }
        root.findViewById<View>(R.id.spieler_vor).setOnClickListener { taten.springen(true) }
        root.findViewById<View>(R.id.spieler_kapitel_zurueck).setOnClickListener { taten.kapitel(false) }
        root.findViewById<View>(R.id.spieler_kapitel_vor).setOnClickListener { taten.kapitel(true) }
        root.findViewById<View>(R.id.spieler_kapitel).setOnClickListener { rolle.smoothScrollTo(0, liste.top) }
        root.findViewById<View>(R.id.spieler_lautsprecher).setOnClickListener { taten.lautsprecher() }
        root.findViewById<View>(R.id.spieler_tempo).setOnClickListener { taten.tempo() }
        bar.setOnSeekBarChangeListener(Zug({ zeiten(it, bar.max.toDouble()) }, taten::suchen))
        laut.setOnSeekBarChangeListener(Zug({}, { taten.laut(it / laut.max) }))
    }

    /** A bar under a finger: [dabei] while it moves, [dann] when it is let go; nothing else moves it meanwhile. */
    private inner class Zug(private val dabei: (Double) -> Unit, private val dann: (Double) -> Unit) : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(b: SeekBar, wo: Int, vomMenschen: Boolean) {
            if (vomMenschen) dabei(wo.toDouble())
        }

        override fun onStartTrackingTouch(b: SeekBar) {
            zieht = true
        }

        override fun onStopTrackingTouch(b: SeekBar) {
            zieht = false
            dann(b.progress.toDouble())
        }
    }

    fun zeigen(z: Spielstand) {
        if (z == gezeigt) return
        gezeigt = z
        root.findViewById<TextView>(R.id.spieler_titel).text = z.stueck.titel
        root.findViewById<TextView>(R.id.spieler_von).text = z.stueck.von
        Bilder.zeigen(root.findViewById(R.id.spieler_bild), z.bild, ::faerben)
        root.findViewById<TextView>(R.id.spieler_text).text = z.stueck.text
        kapitel(z)
        val radio = z.stueck.radio != null
        pause(root.findViewById(R.id.spieler_pause), z.spielt, radio)
        listOf(R.id.spieler_bar, R.id.spieler_wo, R.id.spieler_rest).forEach { root.findViewById<View>(it).isVisible = !radio }
        listOf(R.id.spieler_zurueck, R.id.spieler_vor).forEach { root.findViewById<View>(it).isInvisible = !z.springt }
        bar.isEnabled = z.springt
        root.findViewById<View>(R.id.spieler_laut_reihe).isVisible = z.laut != null
        if (!zieht) {
            z.laut?.let { laut.progress = (it * laut.max).roundToInt() }
            bar.max = z.dauer.toInt().coerceAtLeast(1)
            bar.progress = z.wo.toInt()
            zeiten(z.wo, z.dauer)
        }
        root.findViewById<Button>(R.id.spieler_tempo).apply {
            text = tempoWort(context, z.tempo)
            isVisible = z.box == null && !radio
        }
        root.findViewById<TextView>(R.id.spieler_satz).apply {
            text = z.satz
            isVisible = z.satz != null
        }
        root.findViewById<Button>(R.id.spieler_lautsprecher).apply {
            isVisible = z.stueck.buch == null // a book has no address a speaker may fetch
            setText(if (z.box == null) R.string.hoeren_lautsprecher else R.string.hoeren_hier_weiter)
        }
    }

    /** The ground in the picture's own colour, running out into the dark. */
    private fun faerben(b: Bitmap?) {
        val unten = ContextCompat.getColor(root.context, R.color.gestaltung_dunkel_bg)
        val oben = if (b == null) ContextCompat.getColor(root.context, R.color.gestaltung_dunkel_card) else Bilder.farbe(b)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(oben, unten))
    }

    /** The chapters to jump to, the one playing marked; nothing of it without chapters or where it cannot jump. */
    private fun kapitel(z: Spielstand) {
        val ks = z.stueck.kapitel.orEmpty().takeIf { z.springt }.orEmpty()
        listOf(R.id.spieler_kapitel_zurueck, R.id.spieler_kapitel_vor, R.id.spieler_kapitel, R.id.spieler_kapitel_jetzt).forEach { root.findViewById<View>(it).isVisible = ks.isNotEmpty() }
        if (ks != gelistet) {
            gelistet = ks
            liste.removeAllViews()
            ks.forEach { k ->
                val v = LayoutInflater.from(liste.context).inflate(R.layout.item_kapitel, liste, false)
                v.findViewById<TextView>(R.id.kapitel_wann).text = Liste.uhr(k.start)
                v.findViewById<TextView>(R.id.kapitel_titel).text = k.titel
                v.setOnClickListener { taten.suchen(k.start) }
                liste.addView(v)
            }
        }
        val jetzt = Kapitel.jetzt(ks, z.wo)
        liste.children.forEachIndexed { i, v -> v.isSelected = i == jetzt }
        root.findViewById<TextView>(R.id.spieler_kapitel_jetzt).text = ks.getOrNull(jetzt)?.titel
    }

    private fun zeiten(wo: Double, dauer: Double) {
        root.findViewById<TextView>(R.id.spieler_wo).text = Liste.uhr(wo)
        root.findViewById<TextView>(R.id.spieler_rest).text = if (dauer > 0) "−" + Liste.uhr(dauer - wo) else ""
        bar.contentDescription = root.context.getString(R.string.hoeren_stelle, Liste.uhr(wo), Liste.uhr(dauer))
    }

    companion object {
        val TEMPI = listOf(1f, 1.2f, 1.5f, 1.8f, 2f)

        fun pause(v: ImageButton, spielt: Boolean, radio: Boolean = false) {
            v.setImageResource(if (spielt && radio) R.drawable.ic_ctl_stop else if (spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            v.contentDescription = v.context.getString(if (spielt && radio) R.string.radio_stopp else if (spielt) R.string.hoeren_pause else R.string.hoeren_abspielen)
        }

        /** „Tempo 1,2“ */
        fun tempoWort(ctx: Context, t: Float): String = ctx.getString(R.string.hoeren_tempo, ZAHL.format(t))

        private val ZAHL = DecimalFormat("0.#", DecimalFormatSymbols(Locale.GERMANY))
    }
}
