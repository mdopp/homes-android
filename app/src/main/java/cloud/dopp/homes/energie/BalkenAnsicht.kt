package cloud.dopp.homes.energie

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.EnergieJson
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * kWh by hour, day or month: upwards what the house used, from the sun, the battery and the grid; downwards what went into
 * the battery and the grid (owner 2026-12-28, of a day lived from the battery: „wirkt falsch“). Hatched in their
 * colours: what the rest of the time may bring; grey and wider behind them: the same time before, the day's hatched too
 * (owner 2026-12-28). A tap or a finger along them chooses one, the same one again none.
 */
class BalkenAnsicht @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    /** What the house used, from the sun, the battery and the grid, and what went [weg]. */
    class Menge(val solar: Float, val bezug: Float, val einsp: Float, val akku: Float = 0f, val geladen: Float = 0f) {
        val rein get() = solar + akku + bezug
        val weg get() = einsp + geladen
    }

    class Saeule(val kurz: String, val da: Menge, val dazu: Menge, val vorher: Menge?) {
        val oben get() = maxOf(da.rein + dazu.rein, vorher?.rein ?: 0f)
        val unten get() = maxOf(da.weg + dazu.weg, vorher?.weg ?: 0f)
    }

    private var saeulen: List<Saeule> = emptyList()
    private var gestern = false
    private var jetzt = -1
    private var waehlt: (Int) -> Unit = {}

    /** The bar chosen; −1: none. */
    private var wahl = -1

    private val stift = Stift(ctx)
    private val dp = stift.dp
    private val ink = stift.farbe(R.color.gestaltung_ink)
    private val wort = stift.wort(WORT_SP, stift.farbe(R.color.gestaltung_muted))
    private val dieses = stift.wort(WORT_SP, ink, fett = true)
    private val schatten = stift.flaeche(ink, GEWAEHLT)
    private val form = Path()
    private val schwelle = ViewConfiguration.get(ctx).scaledTouchSlop
    private var ab = 0f
    private var streicht = false

    init {
        listOf(R.string.energie_naechster to 1, R.string.energie_voriger to -1).forEach { (was, um) ->
            ViewCompat.addAccessibilityAction(this, ctx.getString(was)) { _, _ -> waehle(wahl + um).let { true } }
        }
    }

    /** [nun]: the bar of now, its word strong; [tag]: what was before is yesterday. */
    fun zeigen(s: List<Saeule>, welche: Int, nun: Int, tag: Boolean, gewaehlt: (Int) -> Unit) {
        saeulen = s
        wahl = welche
        jetzt = nun
        gestern = tag
        waehlt = gewaehlt
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility") // a reader steps through them with the actions above
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (saeulen.isEmpty()) return false
        val hier = (event.x / width * saeulen.size).toInt()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ab = event.x
                streicht = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - ab) > schwelle) {
                    streicht = true
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                if (streicht) waehle(hier)
            }
            MotionEvent.ACTION_UP -> if (!streicht) waehle(if (hier == wahl) -1 else hier)
        }
        return true
    }

    private fun waehle(i: Int) {
        val neu = i.coerceIn(-1, saeulen.lastIndex)
        if (neu == wahl) return
        wahl = neu
        waehlt(neu)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (saeulen.isEmpty()) return
        val hoechste = rund(saeulen.maxOf { it.oben }.coerceAtLeast(KLEIN))
        val fuss = maxOf(FUSS * dp, wort.fontSpacing)
        val je = width / saeulen.size.toFloat()
        val kwh = (height - fuss - KOPF * dp) / (hoechste + saeulen.maxOf { it.unten })
        val null0 = KOPF * dp + hoechste * kwh
        val breit = minOf(je * if (saeulen.size <= MONATE) DICK else DICHT, DICKSTE * dp)
        if (wahl in saeulen.indices) canvas.drawRoundRect(wahl * je, 0f, (wahl + 1) * je, height.toFloat(), RUND * dp, RUND * dp, schatten)
        val linie = stift.strich(ink, dp, GITTER)
        canvas.drawLine(0f, KOPF * dp, width.toFloat(), KOPF * dp, linie)
        canvas.drawLine(0f, null0, width.toFloat(), null0, stift.strich(ink, dp, NULL))
        saeulen.forEachIndexed { i, s ->
            val x = i * je + (je - breit) / 2
            s.vorher?.let { canvas.vorher(it, x, breit, minOf(WEITER * dp, (je - breit) / 2 - LUECKE * dp / 2), null0, kwh) }
            canvas.farbig(s, x, breit, null0, kwh)
            val stil = if (i == jetzt) dieses else wort
            val w = stil.measureText(s.kurz)
            canvas.drawText(s.kurz, (x + (breit - w) / 2).coerceIn(0f, maxOf(0f, width - w)), height - 4 * dp, stil)
        }
        canvas.drawText(context.getString(R.string.energie_kwh, ZAHL.format(hoechste)), 0f, (KOPF - 4) * dp, wort)
    }

    private fun Canvas.vorher(m: Menge, x: Float, breit: Float, mehr: Float, null0: Float, kwh: Float) {
        val p = if (gestern) stift.schraffur(stift.farbe(R.color.gestaltung_muted)) else stift.flaeche(stift.grau(Stift.DAMALS))
        stueck(x - mehr, breit + 2 * mehr, null0, -m.rein * kwh, p)
        stueck(x - mehr, breit + 2 * mehr, null0 + LUECKE * dp, m.weg * kwh, p)
    }

    /** What is measured, then what may still come, away from the line; the last piece is rounded. */
    private fun Canvas.farbig(s: Saeule, x: Float, breit: Float, null0: Float, kwh: Float) {
        fun stapel(teile: List<Pair<Float, Paint>>, y0: Float, richtung: Int) {
            val sichtbar = teile.filter { it.first * kwh >= KAUM * dp }
            var y = y0
            sichtbar.forEachIndexed { j, (wert, p) ->
                val h = wert * kwh
                val letzte = j == sichtbar.lastIndex
                stueck(x, breit, y, richtung * if (letzte) h else maxOf(KAUM * dp, h - LUECKE * dp), p, letzte)
                y += richtung * h
            }
        }
        fun teile(id: String, wie: (Menge) -> Float): List<Pair<Float, Paint>> = listOf(wie(s.da) to stift.reihe(id), wie(s.dazu) to stift.schraffur(stift.farbe(Stift.reihe(id))))
        stapel(teile(EnergieJson.SOLAR, Menge::solar) + teile(EnergieJson.AKKU, Menge::akku) + teile(EnergieJson.BEZUG, Menge::bezug), null0, -1)
        stapel(teile(EnergieJson.EINSP, Menge::einsp) + teile(EnergieJson.GELADEN, Menge::geladen), null0 + LUECKE * dp, 1)
    }

    /** From [y] on by [hoch], up when below 0; its far end [rund]. */
    private fun Canvas.stueck(x: Float, breit: Float, y: Float, hoch: Float, p: Paint, rund: Boolean = true) {
        if (abs(hoch) < KAUM * dp) return
        val r = if (rund) minOf(ECKE * dp, abs(hoch), breit / 2) else 0f
        form.rewind()
        val ecken = if (hoch < 0) floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) else floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
        form.addRoundRect(x, minOf(y, y + hoch), x + breit, maxOf(y, y + hoch), ecken, Path.Direction.CW)
        drawPath(form, p)
    }

    private companion object {
        const val WORT_SP = 12f
        const val MONATE = 12
        const val DICK = 0.56f
        const val DICHT = 0.7f
        const val DICKSTE = 24f
        const val WEITER = 3f
        const val KOPF = 22f
        const val FUSS = 20f
        const val RUND = 8f
        const val ECKE = 3f
        const val LUECKE = 1.5f
        const val KAUM = 0.8f
        const val KLEIN = 0.1f
        const val GEWAEHLT = 0.13f
        const val GITTER = 0.09f
        const val NULL = 0.3f
        val ZAHL: NumberFormat = NumberFormat.getNumberInstance(Locale.GERMANY).apply { maximumFractionDigits = 1 }

        /** The next plain number the bars stay under: 5 for 4,1; 800 for 750. */
        fun rund(hoechste: Float): Float {
            val zehner = 10f.pow(floor(log10(hoechste)))
            return listOf(1f, 1.2f, 1.5f, 2f, 2.5f, 3f, 4f, 5f, 6f, 8f, 10f).first { it * zehner >= hoechste * 0.9999f || it == 10f } * zehner
        }
    }
}
