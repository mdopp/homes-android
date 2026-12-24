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
        fun tempo()
        fun lautsprecher()
        fun kapitel(vor: Boolean)
    }

    private val bar = root.findViewById<SeekBar>(R.id.spieler_bar)
    private val rolle = root.findViewById<ScrollView>(R.id.spieler_rolle)
    private val liste = root.findViewById<LinearLayout>(R.id.spieler_kapitel_liste)
    private var gelistet: List<Kapitel> = emptyList()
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
        Bilder.zeigen(root.findViewById(R.id.spieler_bild), z.bild, ::faerben)
        root.findViewById<TextView>(R.id.spieler_text).text = z.stueck.text
        kapitel(z)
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
        root.findViewById<Button>(R.id.spieler_tempo).apply {
            text = tempoWort(context, z.tempo)
            isVisible = z.box == null
        }
        root.findViewById<TextView>(R.id.spieler_satz).apply {
            text = z.satz
            isVisible = z.satz != null
        }
        root.findViewById<Button>(R.id.spieler_lautsprecher).apply {
            isVisible = z.stueck.feed != null // a book has no address a speaker may fetch
            setText(if (z.box == null) R.string.hoeren_lautsprecher else R.string.hoeren_hier_weiter)
        }
    }

    /** The ground in the picture's own colour, running out into the dark. */
    private fun faerben(b: Bitmap?) {
        val unten = ContextCompat.getColor(root.context, R.color.gestaltung_dunkel_bg)
        val oben = if (b == null) ContextCompat.getColor(root.context, R.color.gestaltung_dunkel_card) else Bilder.farbe(b)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(oben, unten))
    }

    /** The chapters to jump to, the one playing marked; nothing of it without chapters or on a speaker. */
    private fun kapitel(z: Spielstand) {
        val ks = z.stueck.kapitel.orEmpty().takeIf { z.box == null }.orEmpty()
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

        /** „Tempo 1,2“ */
        fun tempoWort(ctx: Context, t: Float): String = ctx.getString(R.string.hoeren_tempo, ZAHL.format(t))

        private val ZAHL = DecimalFormat("0.#", DecimalFormatSymbols(Locale.GERMANY))
    }
}
