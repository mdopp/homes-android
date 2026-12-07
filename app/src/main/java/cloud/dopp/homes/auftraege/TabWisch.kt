package cloud.dopp.homes.auftraege

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import cloud.dopp.homes.R
import kotlin.math.abs

/**
 * The tabs switch by a sideways swipe as well as by a tap (the owner, 2026-12-07: „Wenn man schon Tabs einbaut, dann
 * sollte man per swipe wechseln können. Gerade wenn man die auf einem Telefon oben links hinsetzt.“): to the left from
 * Aufträge to Skills, to the right back. Both tabs stay drawn, only hidden, so going back is instant and keeps where
 * he scrolled.
 *
 * The rule beside the row's own swipe ([Wegraeumen]): a swipe that starts on something that moves sideways itself — a
 * card that can be cleared away, a horizontal scroller — is that thing's; one that starts anywhere else in the list
 * pane (the tab heads, the search, a skill, a done card, the space below) switches the tab. A vertical move first is
 * the list's scroll. Taken, the touch is cancelled for the views below, so nothing is tapped or long pressed by it.
 */
class TabWisch(private val a: AuftraegeActivity, private val weiter: (MotionEvent) -> Boolean) {

    private val slop = ViewConfiguration.get(a).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f
    private var moeglich = false
    private var zieht = false

    /** Every touch of the window first; true: it is the tab swipe's, not the views'. */
    fun nimmt(e: MotionEvent): Boolean = when (e.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            x0 = e.rawX
            y0 = e.rawY
            zieht = false
            moeglich = imListenbereich(e) && !seitwaertsDarunter(a.window.decorView, e.rawX.toInt(), e.rawY.toInt())
            false
        }
        MotionEvent.ACTION_MOVE -> ziehen(e)
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> loslassen(e)
        else -> zieht
    }

    private fun ziehen(e: MotionEvent): Boolean {
        val dx = e.rawX - x0
        val dy = e.rawY - y0
        if (moeglich && !zieht) {
            when {
                abs(dy) > slop && abs(dy) >= abs(dx) -> moeglich = false // the list scrolls
                abs(dx) > slop * SCHWELLE && abs(dx) > abs(dy) * 2 -> {
                    zieht = true
                    weiter(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL })
                }
            }
        }
        if (zieht) inhalt().translationX = dx * FOLGT
        return zieht
    }

    private fun loslassen(e: MotionEvent): Boolean {
        if (!zieht) return false
        zieht = false
        val dx = e.rawX - x0
        val v = inhalt()
        v.animate().translationX(0f).setDuration(ZURUECK_MS).start()
        if (e.actionMasked == MotionEvent.ACTION_UP && abs(dx) > v.width / WEIT) {
            val skills = a.tab == AuftraegeActivity.TAB_SKILLS
            if (dx < 0 && !skills) a.zeigeTab(AuftraegeActivity.TAB_SKILLS)
            if (dx > 0 && skills) a.zeigeTab(AuftraegeActivity.TAB_AUFTRAEGE)
        }
        return true
    }

    /** The tab's own content, which follows the finger a little while it swipes. */
    private fun inhalt(): View =
        a.findViewById(if (a.tab == AuftraegeActivity.TAB_SKILLS) R.id.skills_pane else R.id.auftraege_liste_scroll)

    /** Did the touch start in the list pane, shown now? */
    private fun imListenbereich(e: MotionEvent): Boolean {
        val pane = a.findViewById<View>(R.id.auftraege_liste_pane)
        if (pane.visibility != View.VISIBLE || !pane.isShown) return false
        return trifft(pane, e.rawX.toInt(), e.rawY.toInt())
    }

    private fun trifft(v: View, x: Int, y: Int): Boolean {
        val r = Rect()
        if (!v.getGlobalVisibleRect(r)) return false
        return r.contains(x, y)
    }

    /** Is there, under the point, a view that moves sideways itself: a row that can be swiped away, a horizontal scroller? */
    private fun seitwaertsDarunter(v: View, x: Int, y: Int): Boolean {
        if (!v.isShown || !trifft(v, x, y)) return false
        if (a.weg.wischt(v) || v.canScrollHorizontally(1) || v.canScrollHorizontally(-1)) return true
        return v is ViewGroup && (0 until v.childCount).any { seitwaertsDarunter(v.getChildAt(it), x, y) }
    }

    private companion object {
        /** The tab swipe takes a longer sideways move than a row's (one touch slop), so the row always claims first. */
        const val SCHWELLE = 3
        const val FOLGT = 0.3f
        const val WEIT = 5
        const val ZURUECK_MS = 150L
    }
}
