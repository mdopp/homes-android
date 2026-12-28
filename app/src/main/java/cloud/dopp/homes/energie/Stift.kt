package cloud.dopp.homes.energie

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.EnergieJson
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/** What the energy pictures draw with: the series' colours, greys between ground and ink, words, and the hatching. */
internal class Stift(private val ctx: Context) {
    val dp = ctx.resources.displayMetrics.density
    private val sp = dp * ctx.resources.configuration.fontScale.coerceAtMost(GROESSTE)
    private val schraffuren = mutableMapOf<Int, Shader>()

    @ColorInt fun farbe(@ColorRes c: Int): Int = ctx.getColor(c)

    /** Between the ground (0) and the ink (1). */
    @ColorInt fun grau(wieviel: Float): Int = ColorUtils.blendARGB(farbe(R.color.gestaltung_bg), farbe(R.color.gestaltung_ink), wieviel)

    fun wort(gross: Float, @ColorInt c: Int, fett: Boolean = false, wo: Paint.Align = Paint.Align.LEFT) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = gross * sp
        color = c
        textAlign = wo
        if (fett) typeface = Typeface.DEFAULT_BOLD
    }

    fun flaeche(@ColorInt c: Int, durch: Float = 1f) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(c, (durch * VOLL).toInt()) }

    /** The series [id]'s; what went into the battery fainter than what came out of it. */
    fun reihe(id: String) = flaeche(farbe(Companion.reihe(id)), if (id == EnergieJson.GELADEN) HALB else 1f)

    fun strich(@ColorInt c: Int, dick: Float, durch: Float = 1f) = flaeche(c, durch).apply {
        style = Paint.Style.STROKE
        strokeWidth = dick
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** [c] in slanting lines: what is not measured now. */
    fun schraffur(@ColorInt c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = schraffuren.getOrPut(c) {
            val gross = ceil(KACHEL * dp).toInt()
            val b = createBitmap(gross, gross, Bitmap.Config.ARGB_8888)
            Canvas(b).run {
                drawColor(ColorUtils.setAlphaComponent(c, BLASS))
                drawRect(0f, 0f, gross * LINIE, gross.toFloat(), flaeche(c, DECKT))
            }
            BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply { setLocalMatrix(Matrix().apply { setRotate(SCHRAEG) }) }
        }
    }

    companion object {
        private const val GROESSTE = 1.2f
        private const val VOLL = 255
        private const val BLASS = 46
        private const val DECKT = 0.85f
        private const val KACHEL = 5f
        private const val LINIE = 0.4f
        private const val HALB = 0.45f
        private const val SCHRAEG = 45f
        private const val GANZ_AB = 99.95

        /** How strong the grey of what was before is. */
        const val DAMALS = 0.22f

        @ColorRes fun reihe(id: String): Int = when (id) {
            EnergieJson.SOLAR -> R.color.energie_solar
            EnergieJson.BEZUG -> R.color.energie_netz
            EnergieJson.AKKU, EnergieJson.GELADEN -> R.color.energie_akku
            else -> R.color.energie_einsp
        }

        /** An amount as Homes writes it: one decimal below 100, then whole. */
        fun zahl(kwh: Double, genau: Boolean = abs(kwh) < GANZ_AB): String = NumberFormat.getNumberInstance(Locale.GERMANY).apply {
            minimumFractionDigits = if (genau) 1 else 0
            maximumFractionDigits = minimumFractionDigits
        }.format(kwh)
    }
}

/** A series' little field before its word. */
internal class Feld(private val farbe: Paint, private val dp: Float) : Drawable() {
    init {
        setBounds(0, 0, intrinsicWidth, intrinsicHeight)
    }

    override fun getIntrinsicWidth() = (GROSS * dp).toInt()

    override fun getIntrinsicHeight() = intrinsicWidth

    override fun draw(canvas: Canvas) = bounds.let { canvas.drawRoundRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat(), RUND * dp, RUND * dp, farbe) }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val GROSS = 10
        const val RUND = 3
    }
}
