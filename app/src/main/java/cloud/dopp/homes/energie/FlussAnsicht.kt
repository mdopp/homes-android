package cloud.dopp.homes.energie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import androidx.annotation.ColorRes
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.EnergieJson

/**
 * Where the power goes: the sun above, the grid left, the battery right, the house below; a way as thick as what takes it,
 * in the colour it comes from, with its arrow. The words of each stand in it, and all of them are its description.
 */
class FlussAnsicht @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    class Knoten(val id: String, val zahl: String, val text: String, val mehr: String?)
    class Weg(val von: String, val nach: String, val teil: Float)

    private var knoten: List<Knoten> = emptyList()
    private var wege: List<Weg> = emptyList()

    private val dp = resources.displayMetrics.density
    private val sp = dp * resources.configuration.fontScale
    private val grund = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ctx.getColor(R.color.gestaltung_card) }
    private val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val zahl = schrift(ZAHL_SP, R.color.gestaltung_ink).apply { isFakeBoldText = true }
    private val wort = schrift(WORT_SP, R.color.gestaltung_muted)

    private fun schrift(gross: Float, @ColorRes farbe: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = gross * sp
        color = context.getColor(farbe)
        textAlign = Paint.Align.CENTER
    }

    fun zeigen(k: List<Knoten>, w: List<Weg>) {
        knoten = k
        wege = w
        contentDescription = k.joinToString(". ") { listOfNotNull(it.text, it.zahl.ifEmpty { null }, it.mehr).joinToString(" ") }
        requestLayout()
        invalidate()
    }

    /** Without a sun, or without grid and battery, that part of the picture is not there. */
    private fun reihen(): List<Float> {
        val da = knoten.map { it.id }.toSet()
        val oben = EnergieJson.SOLAR in da
        val mitte = EnergieJson.NETZ in da || EnergieJson.AKKU in da
        var y = 0f
        return listOf(oben, mitte, true).map { gibt -> y.also { if (gibt) y += (HOCH + LUFT) * sp } }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val hoch = reihen().last() + HOCH * sp + 2 * RAND * dp
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), hoch.toInt())
    }

    private fun platz(id: String): RectF {
        val breit = minOf(BREIT * sp, (width - 2 * RAND * dp - LUFT * dp) / 2)
        val (oben, mitte, unten) = reihen()
        val x = when (id) {
            EnergieJson.NETZ -> RAND * dp
            EnergieJson.AKKU -> width - RAND * dp - breit
            else -> (width - breit) / 2
        }
        val y = RAND * dp + when (id) {
            EnergieJson.SOLAR -> oben
            EnergieJson.HAUS -> unten
            else -> mitte
        }
        return RectF(x, y, x + breit, y + HOCH * sp)
    }

    override fun onDraw(canvas: Canvas) {
        wege.forEach { weg(canvas, it) }
        knoten.forEach { kasten(canvas, it) }
    }

    /** From the middle of one edge to the other's, stopping before it for the arrow. */
    private fun weg(c: Canvas, w: Weg) {
        val a = platz(w.von)
        val b = platz(w.nach)
        val quer = a.top == b.top
        val vonX = if (quer) (if (a.left < b.left) a.right else a.left) else a.centerX().coerceIn(a.left, a.right)
        val vonY = if (quer) a.centerY() else if (a.top < b.top) a.bottom else a.top
        val bisX = if (quer) (if (a.left < b.left) b.left else b.right) else b.centerX() + (a.centerX() - b.centerX()).coerceIn(-b.width() * SEITE, b.width() * SEITE)
        val bisY = if (quer) b.centerY() else if (a.top < b.top) b.top else b.bottom
        strich.color = context.getColor(farbe(w.von))
        strich.strokeWidth = (DUENN + w.teil.coerceIn(0f, 1f) * (DICK - DUENN)) * dp
        val lang = kotlin.math.hypot(bisX - vonX, bisY - vonY).coerceAtLeast(1f)
        val dx = (bisX - vonX) / lang
        val dy = (bisY - vonY) / lang
        val endeX = bisX - dx * PFEIL * dp
        val endeY = bisY - dy * PFEIL * dp
        c.drawLine(vonX + dx * PFEIL * dp, vonY + dy * PFEIL * dp, endeX, endeY, strich)
        val weit = strich.strokeWidth / 2 + PFEIL * dp
        listOf(-1, 1).forEach { s -> c.drawLine(endeX, endeY, endeX - (dx - s * dy) * weit * SPITZ, endeY - (dy + s * dx) * weit * SPITZ, strich) }
    }

    private fun kasten(c: Canvas, k: Knoten) {
        val r = platz(k.id)
        c.drawRoundRect(r, RUND * dp, RUND * dp, grund)
        val zeilen = listOfNotNull(k.zahl.ifEmpty { null }?.let { it to zahl }, k.text to wort, k.mehr?.let { it to wort })
        val hoch = zeilen.sumOf { (_, p) -> p.fontSpacing.toDouble() }.toFloat()
        var y = r.centerY() - hoch / 2
        zeilen.forEach { (was, p) ->
            val mitte = if (p === zahl) p.color else null
            if (mitte != null && k.id != EnergieJson.HAUS) p.color = context.getColor(farbe(k.id))
            c.drawText(TextUtils.ellipsize(was, p, r.width() - 2 * RAND * dp, TextUtils.TruncateAt.END).toString(), r.centerX(), y - p.ascent(), p)
            mitte?.let { p.color = it }
            y += p.fontSpacing
        }
    }

    @ColorRes
    private fun farbe(id: String): Int = when (id) {
        EnergieJson.SOLAR -> R.color.energie_solar
        EnergieJson.AKKU -> R.color.energie_akku
        else -> R.color.energie_netz
    }

    private companion object {
        const val ZAHL_SP = 17f
        const val WORT_SP = 13f
        const val BREIT = 152f
        const val HOCH = 72f
        const val LUFT = 32f
        const val RAND = 4f
        const val RUND = 16f
        const val DUENN = 2f
        const val DICK = 8f
        const val PFEIL = 6f
        const val SPITZ = 0.7f
        const val SEITE = 0.35f
    }
}
