package cloud.dopp.homes.energie

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.EnergieJson
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where the power flows now, drawn (owner 2026-12-28: „Ja bitte genau so bauen!“): the sun or the moon over the house, the
 * pylon left, the battery right, an arrow the way each takes, as thick as it carries. What the house does not have is not
 * there; all of it in words is its description. Measures are the sketch's, [BREIT] wide.
 */
class HausAnsicht @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    /** [watt]: into the house above 0, out of it below; null: only [text] says it. */
    class Knoten(val zahl: String, val watt: Double?, val text: String, val voll: Int?)

    private var knoten: Map<String, Knoten> = emptyMap()
    private var nacht = false
    private var staerkste = 1.0

    private val stift = Stift(ctx)
    private val ink = stift.farbe(R.color.gestaltung_ink)
    private val solar = stift.farbe(R.color.energie_solar)
    private val akku = stift.farbe(R.color.energie_akku)
    private val ruhig = stift.farbe(R.color.gestaltung_faint)
    private val leise = stift.farbe(R.color.gestaltung_muted)
    private val zahl = stift.wort(20f, ink, fett = true)
    private val wort = stift.wort(13f, leise)
    private val innen = stift.wort(28f, ink, fett = true, wo = Paint.Align.CENTER)
    private val prozent = stift.wort(15f, ink, fett = true, wo = Paint.Align.CENTER)
    private val weg = Path()

    fun zeigen(k: Map<String, Knoten>, nachts: Boolean) {
        knoten = k
        nacht = nachts
        staerkste = k.values.maxOfOrNull { abs(it.watt ?: 0.0) }?.coerceAtLeast(1.0) ?: 1.0
        contentDescription = k.map { (id, n) ->
            listOfNotNull(n.zahl, worte(id, n), n.voll?.let { context.getString(R.string.energie_voll, it) }).joinToString(" ")
        }.joinToString(". ")
        requestLayout()
        invalidate()
    }

    private fun worte(id: String, k: Knoten): String {
        val w = k.watt ?: return k.text
        val ruht = R.string.energie_ruht
        return context.getString(
            when (id) {
                EnergieJson.SOLAR -> R.string.energie_solar
                EnergieJson.HAUS -> R.string.energie_haus
                EnergieJson.NETZ -> if (w >= 1) R.string.energie_bezug else if (w <= -1) R.string.energie_einsp else ruht
                else -> if (w >= 1) R.string.energie_gibt_ab else if (w <= -1) R.string.energie_laedt else ruht
            },
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = MeasureSpec.getSize(widthMeasureSpec).let { setMeasuredDimension(it, (HOCH * mass(it)).roundToInt()) }

    /** A pixel per unit: the page's width, on a tablet not beyond a fifth more. */
    private fun mass(breite: Int) = (breite / BREIT).coerceAtMost(stift.dp * 1.2f)

    override fun onDraw(canvas: Canvas) {
        val m = mass(width)
        listOf(zahl to 20f, wort to 13f, innen to 28f, prozent to 15f).forEach { (p, g) -> p.textSize = g * m * resources.configuration.fontScale.coerceIn(1f, 1.15f) }
        canvas.withTranslation((width - BREIT * m) / 2, 0f) {
            scale(m, m)
            // the letters are measured in pixels: back to units
            listOf(zahl, wort, innen, prozent).forEach { it.textSize /= m }
            himmel(this)
            boden(this)
            haus(this)
            knoten[EnergieJson.NETZ]?.let { netz(this, it) }
            knoten[EnergieJson.AKKU]?.let { batterie(this, it) }
        }
    }

    private fun Canvas.zeilen(k: Knoten, id: String, x: Float, y: Float, wo: Paint.Align, @ColorInt farbe: Int = ink) {
        zahl.textAlign = wo
        zahl.color = farbe
        wort.textAlign = wo
        drawText(k.zahl.ifEmpty { "–" }, x, y, zahl)
        drawText(worte(id, k), x, y + 18.5f, wort)
    }

    private fun himmel(c: Canvas) {
        val k = knoten[EnergieJson.SOLAR]
        if (nacht) {
            STERNE.forEach { (x, y, r) -> c.drawCircle(x, y, r, stift.flaeche(ink, 0.6f)) }
            weg.rewind()
            weg.addCircle(206f, 46f, 24f, Path.Direction.CW)
            weg.op(Path().apply { addCircle(218f, 38f, 22f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
            c.drawPath(weg, stift.flaeche(stift.grau(0.86f)))
        } else if (k != null) {
            val strahl = stift.strich(solar, 3.5f)
            repeat(12) { i ->
                val a = i * PI / 6
                val bis = if (i % 2 == 0) 48f else 44f
                c.drawLine(206 + 36 * cos(a).toFloat(), 50 + 36 * sin(a).toFloat(), 206 + bis * cos(a).toFloat(), 50 + bis * sin(a).toFloat(), strahl)
            }
            c.drawCircle(206f, 50f, 27f, stift.flaeche(solar))
        }
        k?.let { c.zeilen(it, EnergieJson.SOLAR, 266f, 48f, Paint.Align.LEFT, if (nacht) leise else ink) }
    }

    private fun boden(c: Canvas) = c.drawRect(0f, 262f, BREIT, 263.2f, Paint().apply {
        val da = ColorUtils.setAlphaComponent(ink, 64)
        val weg = ColorUtils.setAlphaComponent(ink, 0)
        shader = LinearGradient(0f, 0f, BREIT, 0f, intArrayOf(weg, da, da, weg), floatArrayOf(0f, 0.2f, 0.8f, 1f), Shader.TileMode.CLAMP)
    })

    private fun haus(c: Canvas) {
        c.drawRect(146f, 170f, 266f, 262f, stift.flaeche(stift.grau(if (nacht) 0.1f else 0.13f)))
        val dach = stift.grau(if (nacht) 0.16f else 0.2f)
        val rund = stift.strich(dach, 6f).apply { style = Paint.Style.FILL_AND_STROKE }
        c.drawPath(vieleck(154f, 118f, 258f, 118f, 282f, 172f, 130f, 172f), rund)
        val sonne = knoten[EnergieJson.SOLAR]
        if (sonne != null) for (reihe in 0..1) for (spalte in 0..3) {
            val oben = 122f + reihe * 23
            val unten = oben + 20
            fun x(y: Float, q: Float) = 158 - (y - 120) * 0.4f + (96 + (y - 120) * 0.8f) * q
            val a = spalte / 4f + 0.008f
            val b = (spalte + 1) / 4f - 0.008f
            c.drawPath(vieleck(x(oben, a), oben, x(oben, b), oben, x(unten, b), unten, x(unten, a), unten), if (nacht) stift.flaeche(stift.grau(0.25f)) else stift.flaeche(solar, 0.95f - reihe * 0.12f))
        }
        if (!nacht && (sonne?.watt ?: 0.0) >= 1) c.pfeil(206f, 88f, 206f, 115f, solar, 4f)
        knoten[EnergieJson.HAUS]?.let {
            c.drawText(it.zahl.ifEmpty { "–" }, 206f, 218f, innen)
            wort.textAlign = Paint.Align.CENTER
            c.drawText(worte(EnergieJson.HAUS, it), 206f, 240f, wort)
        }
    }

    private fun netz(c: Canvas, k: Knoten) {
        val w = k.watt ?: 0.0
        val farbe = if (w >= 1) stift.farbe(R.color.energie_netz) else if (w <= -1) stift.farbe(R.color.energie_einsp) else ruhig
        c.withTranslation(12f, 0f) {
            val strich = stift.strich(farbe, 2.4f)
            MAST.forEach { drawPath(zug(it, zu = false), strich) }
        }
        c.zeilen(k, EnergieJson.NETZ, 64f, 286f, Paint.Align.CENTER)
        if (w >= 1) c.pfeil(94f, 232f, 138f, 232f, farbe, dick(w)) else if (w <= -1) c.pfeil(138f, 232f, 94f, 232f, farbe, dick(w))
    }

    private fun batterie(c: Canvas, k: Knoten) {
        c.drawRoundRect(344f, 178f, 368f, 186f, 3f, 3f, stift.flaeche(akku, 0.7f))
        val dose = RectF(332f, 184f, 380f, 262f)
        c.drawRoundRect(dose, 9f, 9f, stift.flaeche(stift.farbe(R.color.gestaltung_bg)))
        c.drawRoundRect(dose, 9f, 9f, stift.strich(akku, 2.4f))
        k.voll?.let {
            weg.rewind()
            weg.addRoundRect(335f, 187f, 377f, 259f, 6f, 6f, Path.Direction.CW)
            c.withClip(weg) { drawRect(335f, 260f - 74f * it / 100, 377f, 260f, stift.flaeche(akku, 0.5f)) }
            c.drawText(context.getString(R.string.energie_prozent, it), 356f, 229f, prozent)
        }
        c.zeilen(k, EnergieJson.AKKU, 356f, 286f, Paint.Align.CENTER)
        val w = k.watt ?: 0.0
        if (w <= -1) c.pfeil(274f, 232f, 326f, 232f, akku, dick(w)) else if (w >= 1) c.pfeil(328f, 232f, 274f, 232f, akku, dick(w))
    }

    private fun dick(watt: Double) = 2.5f + 3.5f * (abs(watt) / staerkste).toFloat()

    /** From one point to the other, dotted with light, its head at the end. */
    private fun Canvas.pfeil(x1: Float, y1: Float, x2: Float, y2: Float, @ColorInt farbe: Int, dick: Float) {
        val lang = hypot(x2 - x1, y2 - y1)
        val dx = (x2 - x1) / lang
        val dy = (y2 - y1) / lang
        val bx = x2 - dx * (6 + dick)
        val by = y2 - dy * (6 + dick)
        val h = 5 + dick * 0.7f
        drawLine(x1, y1, bx, by, stift.strich(farbe, dick, 0.55f))
        drawPath(vieleck(x1, y1, bx, by, zu = false), stift.strich(stift.farbe(R.color.gestaltung_dunkel_ink), maxOf(1.6f, dick * 0.4f), 0.9f).apply { pathEffect = DashPathEffect(floatArrayOf(0.1f, 9f), 0f) })
        drawPath(vieleck(x2, y2, bx - dy * h, by + dx * h, bx + dy * h, by - dx * h), stift.strich(farbe, 2f).apply { style = Paint.Style.FILL_AND_STROKE })
    }

    private fun vieleck(vararg p: Float, zu: Boolean = true): Path = zug(p, zu)

    private fun zug(p: FloatArray, zu: Boolean): Path = weg.apply {
        rewind()
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        if (zu) close()
    }

    private companion object {
        const val BREIT = 412f
        const val HOCH = 316f
        val STERNE = listOf(
            Triple(40f, 20f, 1.2f), Triple(88f, 66f, 1f), Triple(126f, 14f, 1.4f), Triple(300f, 14f, 1.1f), Triple(372f, 92f, 1.4f),
            Triple(384f, 18f, 1f), Triple(66f, 112f, 1f), Triple(322f, 120f, 1f), Triple(148f, 84f, 0.9f),
        )
        val MAST = listOf(
            floatArrayOf(34f, 262f, 48f, 180f, 56f, 180f, 70f, 262f), floatArrayOf(30f, 206f, 30f, 200f, 74f, 200f, 74f, 206f), floatArrayOf(36f, 184f, 68f, 184f),
            floatArrayOf(44.5f, 200f, 64f, 228f, 34f, 262f), floatArrayOf(59.5f, 200f, 40f, 228f, 70f, 262f),
        )
    }
}
