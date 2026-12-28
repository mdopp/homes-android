package cloud.dopp.homes.energie

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import cloud.dopp.homes.R
import kotlin.math.roundToInt

/** This year over the last as two bars: measured, then what may still come hatched; last year's, up to the same day, then its rest. */
class GegenAnsicht @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    class Reihe(val jahr: Int, val ist: Double, val rest: Double)

    private var dieses: Reihe? = null
    private var letztes: Reihe? = null
    private var farbe = 0

    private val stift = Stift(ctx)
    private val dp = stift.dp

    fun zeigen(reihe: String, jetzt: Reihe, damals: Reihe?) {
        farbe = stift.farbe(Stift.reihe(reihe))
        dieses = jetzt
        letztes = damals
        contentDescription = listOfNotNull(
            context.getString(R.string.energie_gegen_dieses, jetzt.jahr, zahl(jetzt.ist), zahl(jetzt.ist + jetzt.rest)),
            damals?.let { context.getString(R.string.energie_gegen_letztes, it.jahr, zahl(it.ist), zahl(it.ist + it.rest)) },
        ).joinToString(" ")
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ((if (letztes == null) ZEILE else ZEILE + BALKEN) * dp).roundToInt())

    override fun onDraw(canvas: Canvas) {
        val r = dieses ?: return
        val hoechste = maxOf(r.ist + r.rest, letztes?.let { it.ist + it.rest } ?: 0.0).coerceAtLeast(KLEIN)
        val je = ((width - (LINKS + RECHTS) * dp) / hoechste).toFloat()
        val ink = stift.farbe(R.color.gestaltung_ink)
        val leise = stift.farbe(R.color.gestaltung_muted)
        zeile(canvas, r, 0f, je, stift.flaeche(farbe), stift.schraffur(farbe), stift.wort(WORT, stift.farbe(R.color.gestaltung_bg), fett = true), stift.wort(WORT, ink, fett = true), R.string.energie_etwa)
        letztes?.let { zeile(canvas, it, ZEILE * dp, je, stift.flaeche(stift.grau(GEMESSEN)), stift.flaeche(stift.grau(Stift.DAMALS)), stift.wort(WORT, ink, fett = true), stift.wort(WORT, leise), R.string.energie_nur) }
    }

    @Suppress("LongParameterList") // one bar, once for each year
    private fun zeile(c: Canvas, r: Reihe, y: Float, je: Float, voll: Paint, rest: Paint, innen: Paint, aussen: Paint, gesamt: Int) {
        val x = LINKS * dp
        val hoch = BALKEN * dp
        val bis = x + r.ist.toFloat() * je
        val ende = bis + r.rest.toFloat() * je
        val grund = y + (hoch - innen.ascent() - innen.descent()) / 2
        c.drawText(r.jahr.toString(), 0f, grund, aussen)
        c.drawRect(x, y, bis, y + hoch, voll)
        if (ende - bis > LUECKE * dp) c.drawRoundRect(bis + LUECKE * dp, y, ende, y + hoch, RUND * dp, RUND * dp, rest)
        zahl(r.ist).let { if (innen.measureText(it) + 2 * LUFT * dp < bis - x) c.drawText(it, x + LUFT * dp, grund, innen) }
        c.drawText(context.getString(gesamt, zahl(r.ist + r.rest)), ende + LUFT * dp, grund, aussen)
    }

    private fun zahl(kwh: Double) = Stift.zahl(kwh, genau = kwh < EINER)

    private companion object {
        const val WORT = 13f
        const val LINKS = 44
        const val RECHTS = 84
        const val BALKEN = 20
        const val ZEILE = 25
        const val LUFT = 8
        const val LUECKE = 2
        const val RUND = 3
        const val GEMESSEN = 0.38f
        const val EINER = 9.95
        const val KLEIN = 0.1
    }
}
