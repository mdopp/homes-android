package cloud.dopp.homes.auftraege

import android.annotation.SuppressLint
import android.graphics.Rect
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.sign

/**
 * A row swiped aside to clear its card away, as Google Inbox did (the owner's field report 2026-12-08: „Wenn ich einen
 * Auftrag zur Seite swipe, wird mir nicht angezeigt, dass dieser jetzt gelöscht wird“). Once the finger moves sideways
 * more than the touch slop the row follows it, and [hinter] — the archive box and „Wegräumen“ — shows where the row
 * uncovers it, on that side. Past [weit] of the row's width it turns from the accent's tint to the accent, the box
 * grows, and the phone ticks once; back under it, the same in reverse. Let go past it, the row slides out and
 * [fertig] clears the card; short of it the row springs back. A tap and a vertical scroll stay the row's and the list's.
 */
@SuppressLint("ClickableViewAccessibility") // a tap goes on to the row's own click: only a sideways drag is taken
class Wisch(
    private val row: View,
    private val hinter: View,
    private val halten: (Boolean) -> Unit,
    private val fertig: () -> Unit,
) : View.OnTouchListener {
    private val slop = ViewConfiguration.get(row.context).scaledTouchSlop
    private val box: View = hinter.findViewById(cloud.dopp.homes.R.id.weg_icon)
    private var x0 = 0f
    private var y0 = 0f
    private var zieht = false

    override fun onTouch(v: View, e: MotionEvent): Boolean = when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            x0 = e.rawX
            y0 = e.rawY
            zieht = false
            false
        }
        MotionEvent.ACTION_MOVE -> ziehen(v, e.rawX - x0, e.rawY - y0)
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> loslassen(e.actionMasked == MotionEvent.ACTION_UP, e.rawX - x0)
        else -> zieht
    }

    private fun ziehen(v: View, dx: Float, dy: Float): Boolean {
        if (!zieht && abs(dx) > slop && abs(dx) > abs(dy)) {
            zieht = true
            halten(true)
            row.animate().cancel()
            v.parent?.requestDisallowInterceptTouchEvent(true)
            v.cancelLongPress()
            v.isPressed = false
        }
        if (zieht) zeigen(dx)
        return zieht
    }

    private fun loslassen(oben: Boolean, dx: Float): Boolean {
        if (!zieht) return false
        zieht = false
        if (oben && weit(dx, row.width)) weg(sign(dx)) else zurueck()
        return true
    }

    /** Clears the card away: the row slides out to [richtung] (1 right, -1 left), „Wegräumen“ strong behind it. */
    fun weg(richtung: Float) {
        halten(true)
        row.animate().translationX(richtung * row.width).setDuration(RAUS_MS).setInterpolator(DecelerateInterpolator())
            .setUpdateListener { zeigen(row.translationX, tick = false) }
            .withEndAction { fertig(); halten(false) }
            .start()
    }

    /** Let go too soon: the row springs back and what was behind it goes. */
    private fun zurueck() {
        row.animate().translationX(0f).setDuration(ZURUECK_MS).setInterpolator(DecelerateInterpolator())
            .setUpdateListener { zeigen(row.translationX, tick = false) }
            .withEndAction { zeigen(0f, tick = false); halten(false) }
            .start()
    }

    /** The row at [dx], and behind it, on the side it uncovers, „Wegräumen“: strong once letting go would clear it. */
    private fun zeigen(dx: Float, tick: Boolean = true) {
        row.translationX = dx
        val w = hinter.width
        if (dx == 0f || w == 0) {
            hinter.visibility = View.INVISIBLE
            hinter.isActivated = false
            return
        }
        hinter.visibility = View.VISIBLE
        // the label on the side the row uncovers: right to left when the row moves left, so the box is at the edge
        hinter.layoutDirection = if (dx > 0) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        hinter.clipBounds = if (dx > 0) Rect(0, 0, dx.toInt().coerceAtMost(w), hinter.height) else Rect((w + dx).toInt().coerceAtLeast(0), 0, w, hinter.height)
        val stark = weit(dx, row.width)
        if (stark == hinter.isActivated) return
        hinter.isActivated = stark
        box.animate().scaleX(if (stark) GROSS else 1f).scaleY(if (stark) GROSS else 1f).setDuration(ZURUECK_MS).start()
        if (tick) row.performHapticFeedback(ticken(stark))
    }

    companion object {
        /** A third of the row: letting go further clears the card away. */
        private const val WEIT_TEIL = 3f
        private const val GROSS = 1.3f
        private const val RAUS_MS = 180L
        private const val ZURUECK_MS = 150L

        /** Is [dx] far enough that letting go clears the card away? */
        fun weit(dx: Float, breite: Int): Boolean = breite > 0 && abs(dx) > breite / WEIT_TEIL

        /** The one tick at the threshold: the platform's own for a gesture's threshold where it has one. */
        private fun ticken(stark: Boolean): Int = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                if (stark) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE
            else -> HapticFeedbackConstants.CLOCK_TICK
        }
    }
}
