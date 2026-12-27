package cloud.dopp.homes.ui

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import com.google.android.material.appbar.AppBarLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** A head that is large, or one line of [KLEIN] at the top once one reads on ([Kopf], [StartKopf]); it rests only in one of the two. */
abstract class Rutschkopf(ctx: Context, attrs: AttributeSet?) : ViewGroup(ctx, attrs) {
    private var oben = 0
    private val gerollt = AppBarLayout.OnOffsetChangedListener { _, o -> if (oben != -o) { oben = -o; ordnen() } }

    init {
        minimumHeight = dp(KLEIN)
    }

    /** Everything to where it stands now: [p] 0 large, 1 the one line. */
    protected abstract fun ordnen(p: Float)

    private fun ordnen() = (height - minimumHeight).let { weg -> ordnen(if (weg <= 0) 1f else (oben.toFloat() / weg).coerceIn(0f, 1f)) }

    override fun onLayout(neu: Boolean, l: Int, t: Int, r: Int, b: Int) = ordnen()

    protected fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    /** From the line below the letters up to a capital's top. */
    protected fun gross(t: TextView) = Rect().also { t.paint.getTextBounds("H", 0, 1, it) }.height()

    /** The head itself is pushed up by [oben], what is in it is not. */
    protected fun setze(v: View, x: Int, y: Int, b: Int, h: Int) {
        if (v.measuredWidth != b || v.measuredHeight != h) v.measure(MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        v.layout(x, y + oben, x + b, y + oben + h)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val bar = parent as? AppBarLayout ?: return
        bar.addOnOffsetChangedListener(gerollt)
        (bar.layoutParams as? CoordinatorLayout.LayoutParams)?.behavior = Einrasten()
    }

    override fun onDetachedFromWindow() {
        (parent as? AppBarLayout)?.removeOnOffsetChangedListener(gerollt)
        super.onDetachedFromWindow()
    }

    /** Someone types: the room is for what is found. */
    override fun requestChildFocus(kind: View?, darin: View?) {
        super.requestChildFocus(kind, darin)
        (parent as? AppBarLayout)?.setExpanded(false)
    }

    /** A short swipe decides: it runs on to where it was going, and never rests in between. */
    private class Einrasten : AppBarLayout.Behavior() {
        private var ruhe = 0
        private var art = ViewCompat.TYPE_TOUCH

        override fun onStartNestedScroll(eltern: CoordinatorLayout, bar: AppBarLayout, kind: View, ziel: View, achsen: Int, art: Int): Boolean {
            this.art = art
            if (-topAndBottomOffset in setOf(0, bar.totalScrollRange)) ruhe = -topAndBottomOffset
            return super.onStartNestedScroll(eltern, bar, kind, ziel, achsen, art)
        }

        override fun onStopNestedScroll(eltern: CoordinatorLayout, bar: AppBarLayout, ziel: View, art: Int) {
            super.onStopNestedScroll(eltern, bar, ziel, art)
            if (this.art != ViewCompat.TYPE_TOUCH && art == ViewCompat.TYPE_TOUCH) return // the finger is off, the page still runs
            val jetzt = -topAndBottomOffset
            val ganz = bar.totalScrollRange
            if (jetzt !in 1 until ganz) return
            val weiter = abs(jetzt - ruhe) > KURZ * bar.resources.displayMetrics.density
            bar.setExpanded(if (weiter) jetzt < ruhe else ruhe == 0)
        }
    }

    protected companion object {
        const val KLEIN = 56
        const val ZEICHEN = 36
        private const val KURZ = 24

        fun weich(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    }
}
