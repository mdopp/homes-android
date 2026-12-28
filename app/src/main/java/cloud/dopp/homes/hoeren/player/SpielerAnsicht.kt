package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.media3.session.R as Media3
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.musik.Dazu
import cloud.dopp.homes.ui.Stern
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the player's screen shows: [satz] is how it stands in words, [box] the speaker it plays on, [laut] that one's
 * volume (0 to 1; null: not to be set from here); [herz] a song's heart, [schlaf] when it will stop, [dazu] its wave and words; [springt] false: it cannot go to another place; [wer] laid it on the speaker, where it has a [liste] and can go to another room ([umzug]).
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
    val herz: Boolean? = null,
    val schlaf: String? = null,
    val dazu: Dazu? = null,
    val wer: String? = null,
    val umzug: Boolean = true,
    val liste: Boolean = true,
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
        fun herz()
        fun reihe()
        fun schlaf()
        fun webseite()
        fun wer()
    }

    private val bar = root.findViewById<Zeitstrahl>(R.id.spieler_bar)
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
        root.findViewById<View>(R.id.spieler_kapitel).setOnClickListener { rolle.smoothScrollTo(0, if (gelistet.isEmpty()) root.findViewById<View>(R.id.spieler_text).top else liste.top + (liste.children.firstOrNull { it.isSelected }?.top ?: 0)) }
        root.findViewById<View>(R.id.spieler_lautsprecher).setOnClickListener { taten.lautsprecher() }
        root.findViewById<View>(R.id.spieler_tempo).setOnClickListener { taten.tempo() }
        root.findViewById<View>(R.id.spieler_herz).setOnClickListener { taten.herz() }
        root.findViewById<View>(R.id.spieler_reihe).setOnClickListener { taten.reihe() }
        root.findViewById<View>(R.id.spieler_schlaf).setOnClickListener { taten.schlaf() }
        root.findViewById<View>(R.id.spieler_von).setOnClickListener { taten.wer() }
        root.findViewById<View>(R.id.spieler_web).setOnClickListener { taten.webseite() }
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
        root.findViewById<TextView>(R.id.spieler_von).run {
            text = z.stueck.von
            isClickable = z.stueck.musik != null || z.stueck.buch != null // leads to the band, or to the author's books
        }
        Bilder.zeigen(root.findViewById(R.id.spieler_bild), z.bild, if (z.stueck.musik != null) R.drawable.ic_modul_musik else R.drawable.ic_modul_podcasts, ::faerben)
        root.findViewById<TextView>(R.id.spieler_text).run {
            text = z.dazu?.text ?: z.stueck.text
            isVisible = text.isNotEmpty()
        }
        kapitel(z)
        val radio = z.stueck.radio != null
        pause(root.findViewById(R.id.spieler_pause), z.spielt, radio)
        listOf(R.id.spieler_bar, R.id.spieler_wo, R.id.spieler_rest).forEach { root.findViewById<View>(it).isVisible = !radio }
        root.findViewById<View>(R.id.spieler_web).isVisible = z.stueck.web != null
        musik(z)
        bar.isEnabled = z.springt
        root.findViewById<View>(R.id.spieler_laut_reihe).isVisible = z.laut != null
        if (!zieht) {
            z.laut?.let { laut.progress = (it * laut.max).roundToInt() }
            bar.max = z.dauer.toInt().coerceAtLeast(1)
            bar.welle = z.dazu?.welle.orEmpty()
            bar.grenzen = z.stueck.kapitel.orEmpty().map { it.start }
            bar.progress = z.wo.toInt()
            zeiten(z.wo, z.dauer)
        }
        root.findViewById<Button>(R.id.spieler_tempo).apply {
            text = tempoWort(context, z.tempo)
            isVisible = z.box == null && !radio && z.stueck.musik == null
        }
        root.findViewById<TextView>(R.id.spieler_satz).text = z.satz.orEmpty()
        raum(z)
    }

    /** The speaker it plays on, and the way to another. */
    private fun raum(z: Spielstand) {
        root.findViewById<Button>(R.id.spieler_lautsprecher).run {
            setText(if (z.box != null) R.string.raum_anderer else R.string.hoeren_lautsprecher)
            isVisible = z.umzug
        }
        root.findViewById<TextView>(R.id.spieler_raum).run {
            text = z.box?.let { b -> z.wer?.let { context.getString(R.string.hoeren_auf_box, b.name, context.getString(R.string.raum_von, it)) } ?: b.name }
            isVisible = z.box != null
        }
    }

    /** A song has its neighbours beside pause, else 30 seconds; and its heart, and what comes next. */
    private fun musik(z: Spielstand) {
        val musik = z.stueck.musik != null
        listOf(
            Triple(R.id.spieler_zurueck, if (musik) Media3.drawable.media3_icon_previous else Media3.drawable.media3_icon_skip_back_30, if (musik) R.string.musik_zurueck else R.string.hoeren_zurueck),
            Triple(R.id.spieler_vor, if (musik) Media3.drawable.media3_icon_next else Media3.drawable.media3_icon_skip_forward_30, if (musik) R.string.musik_vor else R.string.hoeren_vor),
        ).forEach { (id, bild, wort) ->
            root.findViewById<ImageButton>(id).apply {
                isInvisible = !z.springt && !musik
                setImageResource(bild)
                contentDescription = context.getString(wort)
            }
        }
        root.findViewById<ImageView>(R.id.spieler_herz).apply {
            isVisible = z.herz != null
            Stern.zeigen(this, z.herz == true)
        }
        root.findViewById<View>(R.id.spieler_reihe).isVisible = musik && z.liste
        root.findViewById<Button>(R.id.spieler_schlaf).text = z.schlaf ?: root.context.getString(R.string.schlafuhr)
    }

    /** The ground in the picture's own colour, running out into the dark. */
    private fun faerben(b: Bitmap?) {
        val unten = ContextCompat.getColor(root.context, R.color.gestaltung_dunkel_bg)
        val oben = if (b == null) ContextCompat.getColor(root.context, R.color.gestaltung_dunkel_card) else Bilder.farbe(root.context, b)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(oben, unten))
    }

    /** The marks to jump to, with their time; a song's lines ([worte]) stand close, as a text. */
    private fun auflisten(ks: List<Kapitel>, worte: Boolean) {
        gelistet = ks
        liste.removeAllViews()
        ks.forEach { k ->
            val v = LayoutInflater.from(liste.context).inflate(R.layout.item_kapitel, liste, false)
            v.findViewById<TextView>(R.id.kapitel_wann).run {
                text = Liste.uhr(k.start)
                isVisible = !worte
            }
            v.findViewById<TextView>(R.id.kapitel_titel).text = k.titel
            if (worte) v.minimumHeight = 0 // a song's lines stand close, as a text
            v.isVisible = k.titel.isNotBlank() // a pause in the singing is no line
            v.setOnClickListener { taten.suchen(k.start) }
            liste.addView(v)
        }
    }

    /** The chapters, or a song's lines, to jump to, the one playing marked; nothing of it without chapters or where it cannot jump. */
    private fun kapitel(z: Spielstand) {
        val ks = (z.dazu?.zeilen ?: z.stueck.kapitel.orEmpty()).takeIf { z.springt }.orEmpty()
        listOf(R.id.spieler_kapitel_zurueck, R.id.spieler_kapitel_vor).forEach { root.findViewById<View>(it).isVisible = ks.isNotEmpty() && z.dazu == null }
        root.findViewById<Button>(R.id.spieler_kapitel).apply {
            isEnabled = ks.isNotEmpty() || !z.dazu?.text.isNullOrEmpty()
            isVisible = isEnabled || z.stueck.musik != null // a song's words come later or never: nothing moves for them
            alpha = if (isEnabled) 1f else BLASS
            setText(if (z.stueck.musik == null) R.string.hoeren_kapitel else R.string.musik_text)
        }
        if (ks != gelistet) auflisten(ks, worte = z.dazu != null)
        val jetzt = Kapitel.jetzt(ks, z.wo)
        liste.children.forEachIndexed { i, v -> v.isSelected = i == jetzt }
        root.findViewById<TextView>(R.id.spieler_kapitel_jetzt).run {
            text = ks.getOrNull(jetzt)?.titel
            isVisible = ks.isNotEmpty() || z.stueck.musik != null
        }
    }

    private fun zeiten(wo: Double, dauer: Double) {
        root.findViewById<TextView>(R.id.spieler_wo).text = Liste.uhr(wo)
        root.findViewById<TextView>(R.id.spieler_rest).text = if (dauer > 0) "−" + Liste.uhr(dauer - wo) else ""
        bar.contentDescription = root.context.getString(R.string.hoeren_stelle, Liste.uhr(wo), Liste.uhr(dauer))
    }

    companion object {
        private const val BLASS = 0.35f

        val TEMPI = listOf(1f, 1.2f, 1.5f, 1.8f, 2f)

        fun pause(v: ImageButton, spielt: Boolean, radio: Boolean = false) {
            v.setImageResource(if (spielt && radio) R.drawable.ic_ctl_stop else if (spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            v.contentDescription = v.context.getString(if (spielt && radio) R.string.radio_stopp else if (spielt) R.string.wort_pause else R.string.wort_abspielen)
        }

        /** „Tempo 1,2“ */
        fun tempoWort(ctx: Context, t: Float): String = ctx.getString(R.string.hoeren_tempo, ZAHL.format(t))

        private val ZAHL = DecimalFormat("0.#", DecimalFormatSymbols(Locale.GERMANY))
    }
}
