package cloud.dopp.homes.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.res.use
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import com.google.android.material.appbar.AppBarLayout
import kotlin.math.roundToInt

/**
 * The head of every page (gestaltung ADR 0002; owner 2026-12-26: „es fängt so deutlich an, und wenn man nach unten scrollt,
 * wird das Logo kleiner“). Opened from outside Homes ([gross]) it says Homes, a green line in the middle, and the page's
 * [text]; reading on, the logo turns into the area's sign at the top left, with the name and the field (the one child a
 * layout gives it) beside it. It rests only large or small. First in an [AppBarLayout], with the scroll flags
 * `scroll|exitUntilCollapsed|snap`.
 */
class Kopf(ctx: Context, attrs: AttributeSet?) : Rutschkopf(ctx, attrs) {
    private val logo = ImageView(ctx).also(::marke)
    private val zeichen = ImageView(ctx).apply { setPadding(dp(ZEICHEN / 5), dp(ZEICHEN / 5), dp(ZEICHEN / 5), dp(ZEICHEN / 5)) }
    private val homes = wort(R.style.Text_Homes_Hero).apply { setText(R.string.assistent_name) }
    private val strich = View(ctx).apply { setBackgroundColor(ctx.getColor(R.color.gestaltung_homes)) }
    private val titel = wort(R.style.Text_Homes_Seite).apply { ViewCompat.setAccessibilityHeading(this, true) }
    private val eigene = listOf(logo, homes, strich, zeichen, titel)
    private val feld get() = (0 until childCount).map(::getChildAt).firstOrNull { it !in eigene && it.isVisible }

    var text: CharSequence
        get() = titel.text
        set(t) { titel.text = t }

    /** Whether it starts large. */
    var gross = false
        set(g) { field = g; requestLayout() }

    /** Whether it is large now, and not only began so. */
    val istGross get() = gross && ((parent as? View)?.top ?: 0) == 0

    init {
        eigene.forEach(::addView)
        listOf(logo, homes, strich, zeichen).forEach { it.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        ctx.obtainStyledAttributes(attrs, R.styleable.Kopf).use {
            text = it.getText(R.styleable.Kopf_android_text) ?: ""
            bereich(it.getResourceId(R.styleable.Kopf_android_src, R.drawable.ic_modul_hoeren), it.getResourceId(R.styleable.Kopf_android_tint, R.color.bereich_hoeren))
        }
    }

    /** The area's sign and colour. */
    fun bereich(@DrawableRes bild: Int, @ColorRes farbe: Int) {
        val f = context.getColor(farbe)
        zeichen.setImageResource(bild)
        zeichen.setColorFilter(f)
        zeichen.background = grund(this, ColorUtils.setAlphaComponent(f, GRUND))
    }

    private fun wort(stil: Int) = TextView(ContextThemeWrapper(context, stil), null, 0, stil).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        includeFontPadding = false
    }

    /** Where the title's letters stand when large: as far below the green line as Homes' are above it. */
    private fun grundlinie() = dp(OBEN + LOGO + space(1)) + homes.baseline + 2 * dp(MITTE) + dp(STRICH) + gross(titel)

    private fun space(n: Int) = n * 4

    override fun onMeasure(breite: Int, hoehe: Int) {
        val b = MeasureSpec.getSize(breite)
        val frei = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val platz = b - dp(TITEL) - if (feld == null) 0 else dp(LUECKE + FELD_MIN)
        homes.measure(MeasureSpec.makeMeasureSpec(b, MeasureSpec.AT_MOST), frei)
        titel.measure(MeasureSpec.makeMeasureSpec(minOf(b, (platz / SCHRUMPF).toInt()), MeasureSpec.AT_MOST), frei)
        val gross = grundlinie() + dp(UNTER) + if (feld == null) 0 else dp(FELD + space(1))
        setMeasuredDimension(b, if (this.gross) gross else minimumHeight)
    }

    override fun ordnen(p: Float) {
        fun von(a: Int, b: Int, q: Float = p) = a + (b - a) * q
        val klein = dp(KLEIN)

        val s = von(dp(LOGO), dp(ZEICHEN)).roundToInt()
        val lx = von((width - dp(LOGO)) / 2, 0, weich(p / 0.75f)).roundToInt()
        val ly = von(dp(OBEN), (klein - dp(ZEICHEN)) / 2).roundToInt()
        val q = weich((p - 0.35f) / 0.5f)
        listOf(logo to 1 - q, zeichen to q).forEach { (v, da) ->
            v.alpha = da
            setze(v, lx, ly, s, s)
        }
        homes.alpha = (1 - p * 4).coerceAtLeast(0f)
        strich.alpha = homes.alpha
        val hy = dp(OBEN + LOGO + space(1))
        setze(homes, (width - homes.measuredWidth) / 2, hy, homes.measuredWidth, homes.measuredHeight)
        setze(strich, (width - dp(STRICH_BREIT)) / 2, hy + homes.baseline + dp(MITTE), dp(STRICH_BREIT), dp(STRICH))

        val k = von(100, (SCHRUMPF * 100).toInt()) / 100
        titel.pivotX = 0f
        titel.pivotY = 0f
        titel.scaleX = k
        titel.scaleY = k
        val ty = von(grundlinie() - titel.baseline, ((klein + gross(titel) * SCHRUMPF) / 2 - titel.baseline * SCHRUMPF).roundToInt())
        val tx = von((width - titel.measuredWidth) / 2, dp(TITEL), weich(p * 2)).roundToInt()
        setze(titel, tx, ty.roundToInt(), titel.measuredWidth, titel.measuredHeight)

        val f = feld ?: return
        val fx = von(0, tx + (titel.measuredWidth * k).roundToInt() + dp(LUECKE), weich((p - 0.05f) / 0.3f)).roundToInt()
        val fh = von(dp(FELD), dp(FELD_KLEIN)).roundToInt()
        setze(f, fx, von(grundlinie() + dp(UNTER), (klein - dp(FELD_KLEIN)) / 2).roundToInt(), width - fx, fh)
    }

    companion object {
        /** Homes' sign on [v]: the green house on a ground one sees through. */
        fun marke(v: ImageView) {
            val b = BitmapFactory.decodeResource(v.resources, R.mipmap.ic_launcher_foreground) // a launcher's edge around it is a sixth
            v.setImageBitmap(Bitmap.createBitmap(b, b.width / 6, b.height / 6, b.width * 2 / 3, b.height * 2 / 3))
            val hell = ColorUtils.calculateLuminance(v.context.getColor(R.color.gestaltung_bg)) > 0.5
            v.background = grund(v, ColorUtils.setAlphaComponent(v.context.getColor(R.color.terminal_ground), if (hell) SCHATTEN_HELL else SCHATTEN)) // by day the green needs more behind it
        }

        private fun grund(v: View, farbe: Int) = GradientDrawable().apply {
            cornerRadius = v.resources.getDimension(R.dimen.radius_sm)
            setColor(farbe)
        }

        private const val OBEN = 16
        private const val LOGO = 68
        private const val MITTE = 22
        private const val STRICH = 3
        private const val STRICH_BREIT = 44
        private const val TITEL = ZEICHEN + 12
        private const val LUECKE = 14
        private const val UNTER = 24
        private const val FELD = 52
        private const val FELD_KLEIN = 40
        private const val FELD_MIN = 132
        private const val GRUND = 46
        private const val SCHATTEN = 90
        private const val SCHATTEN_HELL = 190
        private const val SCHRUMPF = 0.74f
        private const val FRISCH = 3000L

        private var geklickt = -FRISCH

        /** An icon on the home screen opens the next page. */
        fun kommtVonAussen() { geklickt = SystemClock.elapsedRealtime() }

        /** Whether [a] is opened from outside Homes, by an icon or a link; said once. */
        fun vonAussen(a: Activity, vorher: Bundle?): Boolean {
            val eben = SystemClock.elapsedRealtime() - geklickt < FRISCH
            geklickt = -FRISCH
            return vorher == null && (Reiter.gross(a) ?: (eben || a.isTaskRoot))
        }
    }
}
