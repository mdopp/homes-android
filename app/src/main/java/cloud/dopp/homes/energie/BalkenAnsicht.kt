package cloud.dopp.homes.energie

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.annotation.ColorRes
import cloud.dopp.homes.R
import java.text.NumberFormat
import java.util.Locale

/**
 * kWh by hour, day or month: upwards what came in, made here and from the grid; downwards what went out. A finger on them
 * chooses one, the others step back. Pale: what the rest of the time may bring; a line: the year before.
 */
class BalkenAnsicht @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    class Saeule(val kurz: String, val solar: Float, val bezug: Float, val einsp: Float, val dazu: Float, val vorjahr: Float?) {
        val oben get() = maxOf(solar + bezug + dazu, vorjahr ?: 0f)
    }

    private var saeulen: List<Saeule> = emptyList()
    private var wahl = 0
    private var heute = -1f
    private var waehlt: (Int) -> Unit = {}

    private val dp = resources.displayMetrics.density
    private val farbe = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linie = Paint().apply {
        color = ctx.getColor(R.color.gestaltung_edge)
        strokeWidth = dp
    }
    private val wort = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = WORT_SP * dp * resources.configuration.fontScale
        color = ctx.getColor(R.color.gestaltung_muted)
    }

    fun zeigen(s: List<Saeule>, welche: Int, jetzt: Float, gewaehlt: (Int) -> Unit) {
        saeulen = s
        wahl = welche
        heute = jetzt
        waehlt = gewaehlt
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility") // a reader hears the chosen one; its steps are the actions below
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (saeulen.isEmpty()) return false
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) waehle((event.x / width * saeulen.size).toInt())
        return true
    }

    private fun waehle(i: Int) {
        val neu = i.coerceIn(saeulen.indices)
        if (neu == wahl) return
        wahl = neu
        waehlt(neu)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (saeulen.isEmpty()) return
        val hoechste = saeulen.maxOf { it.oben }.coerceAtLeast(KLEIN)
        val tiefste = saeulen.maxOf { it.einsp }
        val fuss = wort.fontSpacing
        val je = width / saeulen.size.toFloat()
        val kwh = (height - 2 * fuss) / (hoechste + tiefste)
        val null0 = fuss + hoechste * kwh
        canvas.drawText(context.getString(R.string.energie_bis, ZAHL.format(hoechste)), 0f, -wort.ascent(), wort)
        saeulen.forEachIndexed { i, s ->
            val x = i * je + je * (1 - DICK) / 2
            val alpha = if (i == wahl) VOLL else LEISE
            var y = null0
            fun stueck(wert: Float, @ColorRes c: Int, a: Int) {
                if (wert <= 0f) return
                farbe.color = context.getColor(c)
                farbe.alpha = a
                canvas.drawRect(x, y - wert * kwh, x + je * DICK, y, farbe)
                y -= wert * kwh
            }
            stueck(s.solar, R.color.energie_solar, alpha)
            stueck(s.bezug, R.color.energie_netz, alpha)
            stueck(s.dazu, R.color.gestaltung_muted, alpha / BLASS)
            y = null0 + s.einsp * kwh
            stueck(s.einsp, R.color.energie_einsp, alpha)
            s.vorjahr?.let {
                farbe.color = context.getColor(R.color.gestaltung_ink)
                canvas.drawRect(x - dp, null0 - it * kwh - dp, x + je * DICK + dp, null0 - it * kwh + dp, farbe)
            }
            canvas.drawText(s.kurz, (x + (je * DICK - wort.measureText(s.kurz)) / 2).coerceIn(0f, maxOf(0f, width - wort.measureText(s.kurz))), height - wort.descent(), wort)
        }
        canvas.drawLine(0f, null0, width.toFloat(), null0, linie)
        if (heute >= 0) canvas.drawLine(heute * je, fuss, heute * je, height - fuss, linie)
    }

    private companion object {
        const val WORT_SP = 12f
        const val DICK = 0.72f
        const val VOLL = 255
        const val LEISE = 140
        const val BLASS = 3
        const val KLEIN = 0.1f
        val ZAHL: NumberFormat = NumberFormat.getNumberInstance(Locale.GERMANY).apply { maximumFractionDigits = 1 }
    }
}
