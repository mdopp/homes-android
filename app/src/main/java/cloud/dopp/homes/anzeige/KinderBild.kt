package cloud.dopp.homes.anzeige

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import android.view.MotionEvent
import android.widget.ImageView
import androidx.core.view.isVisible

/**
 * A child's player on a tablet (homes#647; owner 2026-12-29: a room copes with a Kobo as with a phone or a tablet): the same
 * picture the Kobo gets, over the whole page, and [tipp] is where on it a finger was.
 */
@SuppressLint("ClickableViewAccessibility") // it is one picture: what a finger does there only Homes knows
class KinderBild(private val v: ImageView, private val tipp: (x: Int, y: Int) -> Unit) {
    init {
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) wo(e.x, e.y)?.let { (x, y) -> tipp(x, y) }
            true
        }
    }

    /** [bild] is what to show; [an] false: this display is a room's page. Without a new picture the last one stays. */
    fun zeigen(an: Boolean, bild: Bitmap?) {
        if (bild != null) v.setImageBitmap(bild)
        v.isVisible = an && v.drawable != null
        if (!an) v.setImageDrawable(null)
    }

    /** The place on the picture under [x], [y]; null beside it. */
    internal fun wo(x: Float, y: Float): Pair<Int, Int>? {
        val d = v.drawable ?: return null
        val zurueck = Matrix().also { if (!v.imageMatrix.invert(it)) return null }
        val p = floatArrayOf(x - v.paddingLeft, y - v.paddingTop).also(zurueck::mapPoints)
        return (p[0].toInt() to p[1].toInt()).takeIf { it.first in 0 until d.intrinsicWidth && it.second in 0 until d.intrinsicHeight }
    }
}
