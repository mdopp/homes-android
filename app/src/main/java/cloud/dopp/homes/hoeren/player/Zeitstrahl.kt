package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import androidx.appcompat.R as AppCompat
import androidx.appcompat.widget.AppCompatSeekBar
import androidx.core.content.ContextCompat
import androidx.core.graphics.withClip
import cloud.dopp.homes.R

/**
 * The bar over the whole piece (owner 2026-12-26): a song's is its loudness, „damit man schätzen kann wo die richtige
 * Stelle ist“; one with chapters has a small gap where the next begins. Else, and to the finger, Android's own.
 */
class Zeitstrahl @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : AppCompatSeekBar(ctx, attrs, AppCompat.attr.seekBarStyle) {
    /** How loud it is, 0 to 100, over the whole length. */
    var welle: List<Int> = emptyList()
        set(neu) {
            if (field != neu) invalidate()
            field = neu
        }

    /** Where chapters begin, in seconds, as [getMax]. */
    var grenzen: List<Double> = emptyList()
        set(neu) {
            if (field != neu) invalidate()
            field = neu
        }

    private val dp = resources.displayMetrics.density
    private val gehoert = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.gestaltung_ink) }
    private val offen = Paint(gehoert).apply { alpha = OFFEN }

    override fun onDraw(canvas: Canvas) {
        val breit = (width - paddingLeft - paddingRight).toFloat()
        val stuecke = if (welle.isNotEmpty()) balken(breit) else kapitel(breit)
        if (stuecke.isEmpty()) return super.onDraw(canvas)
        val wo = breit * progress / max
        canvas.translate(paddingLeft.toFloat(), height / 2f)
        for ((links, rechts, hoch) in stuecke) {
            malen(canvas, links, rechts, hoch, offen)
            if (links >= wo) continue
            canvas.withClip(links, -hoch, minOf(rechts, wo), hoch) { malen(this, links, rechts, hoch, gehoert) }
        }
        if (welle.isEmpty()) canvas.drawCircle(wo, 0f, KNOPF * dp, gehoert)
    }

    private fun malen(c: Canvas, links: Float, rechts: Float, hoch: Float, p: Paint) = minOf(hoch, (rechts - links) / 2).let { c.drawRoundRect(links, -hoch, rechts, hoch, it, it, p) }

    /** Left, right and half the height of each. */
    private fun balken(breit: Float): List<Triple<Float, Float, Float>> {
        val je = breit / welle.size
        val hoch = height / 2f - RAND * dp
        return welle.mapIndexed { i, laut -> Triple(i * je, (i + DICK) * je, maxOf(dp, hoch * laut / LAUT)) }
    }

    /** Chapters closer than a gap are one. */
    private fun kapitel(breit: Float): List<Triple<Float, Float, Float>> {
        val luecke = LUECKE * dp
        val ab = grenzen.map { (breit * it / max).toFloat() }.filter { it > 2 * luecke && it < breit - 2 * luecke }
        val fest = ab.fold(listOf(0f)) { da, x -> if (x - da.last() > 2 * luecke) da + x else da }
        if (fest.size < 2) return emptyList()
        return fest.zip(fest.drop(1) + (breit + luecke)) { a, b -> Triple(a, b - luecke, STRICH * dp) }
    }

    private companion object {
        const val OFFEN = 90
        const val LAUT = 100f
        const val DICK = 0.62f
        const val RAND = 4f
        const val LUECKE = 3f
        const val STRICH = 2.5f
        const val KNOPF = 7f
    }
}
