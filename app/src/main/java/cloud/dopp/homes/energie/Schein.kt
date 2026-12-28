package cloud.dopp.homes.energie

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import cloud.dopp.homes.R

/** The light behind the page's head and its house, the sun's or the moon's; it goes up with the page ([weg]). */
internal class Schein(ctx: Context, nacht: Boolean) : Drawable() {
    private val stift = Stift(ctx)
    private val grund = stift.farbe(R.color.gestaltung_bg)
    private val licht = if (nacht) stift.farbe(R.color.energie_netz) else stift.farbe(R.color.energie_solar)
    private val mitte = if (nacht) stift.farbe(R.color.gestaltung_ink) else licht
    private val stark = if (nacht) MOND else SONNE
    private val hof = if (nacht) HOF_NACHT else HOF_TAG
    private val pinsel = Paint()

    var weg = 0
        set(w) {
            if (field != w) {
                field = w
                invalidateSelf()
            }
        }

    @ColorInt private fun mit(@ColorInt c: Int, a: Int) = ColorUtils.setAlphaComponent(c, a)

    override fun draw(canvas: Canvas) {
        canvas.drawColor(grund)
        val hoch = HOCH * stift.dp
        if (weg >= hoch) return
        canvas.withTranslation(0f, -weg.toFloat()) {
            val breit = bounds.width().toFloat()
            pinsel.shader = LinearGradient(0f, 0f, 0f, hoch, ColorUtils.blendARGB(grund, licht, HIMMEL), grund, Shader.TileMode.CLAMP)
            val rand = minOf(0, weg).toFloat() // the sky above it, behind a large head
            drawRect(0f, rand, breit, hoch, pinsel)
            val r = hof * stift.dp
            pinsel.shader = RadialGradient(breit / 2, SONNE_Y * stift.dp, r, intArrayOf(mit(mitte, stark), mit(mitte, stark * 2 / 5), mit(mitte, 0)), floatArrayOf(0f, 0.375f, 1f), Shader.TileMode.CLAMP)
            drawRect(0f, rand, breit, hoch, pinsel)
        }
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private companion object {
        const val HOCH = 480
        const val SONNE_Y = 190
        const val HOF_TAG = 240
        const val HOF_NACHT = 170
        const val SONNE = 82
        const val MOND = 26
        const val HIMMEL = 0.07f
    }
}
