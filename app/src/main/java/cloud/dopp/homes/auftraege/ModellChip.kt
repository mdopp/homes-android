package cloud.dopp.homes.auftraege

import android.content.Context
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import cloud.dopp.homes.R
import kotlin.math.roundToInt

/**
 * The card's model chip in its title row (laib ADR 0038, the owner 2026-12-05): the model's name is its only text,
 * and its ground fills from the left as far as the card's context is used — green, then amber from half full, the
 * accent's orange from 70 %, red from 85 % — a hairline edge around it. Always there, also with the keyboard open;
 * a tap opens [ModellAuswahl], which says the exact „48k von 131k“. TalkBack hears „Qwen 4, Kontext 37 Prozent voll“.
 */
object ModellChip {

    /** The colour of a context [anteil] (0…1) used. */
    fun farbe(anteil: Float): Int = when {
        anteil < HALB -> R.color.gestaltung_ok
        anteil < SIEBZIG -> R.color.gestaltung_warn
        anteil < ACHTZIG_FUENF -> R.color.gestaltung_accent
        else -> R.color.gestaltung_bad
    }

    /** How much of [k]'s window is used, 0…1; null without a gauge. */
    fun anteil(k: Kontext?): Float? = k?.takeIf { it.fenster > 0 }?.let { (it.benutzt.toFloat() / it.fenster).coerceIn(0f, 1f) }

    /** The chip's word: the card's model as Homes named it, else its lane's. */
    fun name(ctx: Context, k: Karte): String = k.modellName ?: Ansicht.arbeiter(ctx, k.arbeiter)

    /** What TalkBack says of the chip. */
    fun beschreibung(ctx: Context, name: String, anteil: Float?): String = if (anteil == null) {
        ctx.getString(R.string.auftraege_modell_beschreibung_ohne, name)
    } else {
        (anteil * HUNDERT).roundToInt().let { p -> ctx.resources.getQuantityString(R.plurals.auftraege_modell_beschreibung, p, name, p) }
    }

    /** [chip] showing [k]'s model and how full its context is. */
    fun zeigen(chip: TextView, k: Karte) {
        val ctx = chip.context
        val anteil = anteil(k.kontext)
        val name = name(ctx, k)
        chip.text = name
        chip.contentDescription = beschreibung(ctx, name, anteil)
        chip.background = fuellung(ctx, anteil)
        ctx.resources.getDimensionPixelSize(R.dimen.space_sm).let { h -> chip.setPadding(h, 0, h, 0) }
    }

    /** The chip's ground: a pill inset to the chip's look within its 48 dp to touch, filled from the left to [anteil]. */
    private fun fuellung(ctx: Context, anteil: Float?): Drawable {
        val dichte = ctx.resources.displayMetrics.density
        fun pille(farbe: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = HOEHE_DP * dichte / 2
            setColor(farbe)
        }
        val grund = pille(ContextCompat.getColor(ctx, R.color.gestaltung_card)).apply {
            setStroke(dichte.roundToInt().coerceAtLeast(1), ContextCompat.getColor(ctx, R.color.gestaltung_edge))
        }
        val fuell = ClipDrawable(
            pille(ColorUtils.setAlphaComponent(ContextCompat.getColor(ctx, farbe(anteil ?: 0f)), DECKKRAFT)),
            Gravity.START,
            ClipDrawable.HORIZONTAL,
        ).apply { level = ((anteil ?: 0f) * VOLL).roundToInt() }
        val einzug = ((ctx.resources.getDimension(R.dimen.auftrag_knopf) - HOEHE_DP * dichte) / 2).roundToInt().coerceAtLeast(0)
        return InsetDrawable(LayerDrawable(arrayOf(grund, fuell)), 0, einzug, 0, einzug)
    }

    private const val HALB = 0.5f
    private const val SIEBZIG = 0.7f
    private const val ACHTZIG_FUENF = 0.85f
    private const val HUNDERT = 100
    private const val DECKKRAFT = 0x80
    private const val HOEHE_DP = 30
    private const val VOLL = 10_000
}
