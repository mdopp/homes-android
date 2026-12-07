package cloud.dopp.homes.auftraege

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.PopupMenu
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.Brett
import java.util.Collections
import java.util.WeakHashMap
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * „Wegräumen“ (the owner's field report 2026-12-07, the list full of old blocked cards: „Wie werde ich alte wieder
 * los?“; Homes' `DELETE /napi/auftraege/{id}`, laib Ablauf L-154). A row swiped aside, a row's long press („Wegräumen“
 * in a small menu) or the open card's archive button: the card leaves the list at once and „Weggeräumt: … ·
 * Rückgängig“ stands under it for [RUECK_MS]; only then does the app ask Homes, which archives it on the board — never
 * a delete, it comes back under „Erledigt“. „Rückgängig“ in that time puts it back and asks nothing. Leaving the
 * screen or clearing the next card sends the waiting one at once. Sending, the line says „Räumt weg …“; refused (a
 * running card: Homes says to stop it first), timed out or offline, the card comes back and the line says why.
 */
class Wegraeumen(private val a: AuftraegeActivity) {

    private val leiste: View = a.findViewById(R.id.auftraege_weg_leiste)
    private val text: TextView = a.findViewById(R.id.auftraege_weg_text)
    private val rueck: View = a.findViewById(R.id.auftraege_weg_rueck)
    private val haupt = Handler(Looper.getMainLooper())
    private val schliessen = Runnable { leiste.visibility = View.GONE }

    /** The cards the list does not show now: waiting out „Rückgängig“, or sent and not yet back as archived. */
    val versteckt = mutableSetOf<String>()

    /** The rows that swipe themselves now: a sideways swipe that starts on one is its own, not the tabs' ([TabWisch]). */
    private val wischbar: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())

    fun wischt(v: View): Boolean = v in wischbar

    /** The card waiting out „Rückgängig“, and what sends it. */
    private var wartet: Pair<String, Runnable>? = null

    init {
        rueck.setOnClickListener { rueckgaengig() }
    }

    /** Clears [k] away: hidden now, sent after [RUECK_MS] unless „Rückgängig“. */
    fun raeumen(k: Karte) {
        jetzt()
        versteckt += k.id
        val los = Runnable { senden(k) }
        wartet = k.id to los
        sage(a.getString(R.string.auftraege_weggeraeumt, k.titel), rueckgaengig = true)
        if (a.offen == k.id) a.oeffne(null) else a.listeNeu()
        haupt.postDelayed(los, RUECK_MS)
    }

    /** „Rückgängig“: the waiting card back in the list, nothing asked. */
    fun rueckgaengig() {
        val (id, los) = wartet ?: return
        haupt.removeCallbacks(los)
        wartet = null
        versteckt -= id
        leiste.visibility = View.GONE
        a.listeNeu()
    }

    /** The waiting card sent now (the screen left, the next card cleared). */
    fun jetzt() {
        val (_, los) = wartet ?: return
        haupt.removeCallbacks(los)
        los.run()
    }

    /** The list as Homes sent it: a card it shows archived (or no more) need not be hidden any longer. */
    fun gesehen(karten: List<Karte>) {
        val warten = wartet?.first
        versteckt.retainAll { id -> id == warten || karten.any { it.id == id && it.stand != Brett.ARCHIVIERT } }
    }

    private fun senden(k: Karte) {
        wartet = null
        val c = a.client ?: return zurueck(k, a.getString(R.string.auftraege_nicht_gekoppelt))
        sage(a.getString(R.string.auftraege_raeumt_weg), rueckgaengig = false)
        thread(name = "auftrag-wegraeumen") {
            val r = c.wegraeumen(k.id)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                if (r is Antwort.Ok) {
                    leiste.visibility = View.GONE
                    a.laden()
                } else {
                    zurueck(k, AuftraegeActivity.satz(a, r))
                }
            }
        }
    }

    /** Refused: the card back in the list, and why. */
    private fun zurueck(k: Karte, warum: String) {
        versteckt -= k.id
        sage(a.getString(R.string.auftraege_wegraeumen_nein, warum), rueckgaengig = false)
        haupt.postDelayed(schliessen, FEHLER_MS)
        a.listeNeu()
    }

    private fun sage(s: String, rueckgaengig: Boolean) {
        haupt.removeCallbacks(schliessen)
        text.text = s
        rueck.visibility = if (rueckgaengig) View.VISIBLE else View.GONE
        leiste.visibility = View.VISIBLE
    }

    /** A row's ways to clear its card away: swiped aside, or a long press and „Wegräumen“ (also how TalkBack gets there:
     *  the swipe is a shortcut, the row's tap stays its click). */
    @SuppressLint("ClickableViewAccessibility")
    fun anRow(row: View, k: Karte) {
        if (!Ansicht.wegraeumbar(k)) return
        row.setOnLongClickListener {
            PopupMenu(a, row).apply {
                menu.add(R.string.auftraege_wegraeumen)
                setOnMenuItemClickListener { raeumen(k); true }
            }.show()
            true
        }
        row.setOnTouchListener(Wisch(row) { raeumen(k) })
        wischbar += row
    }

    /**
     * A row swiped aside: it follows the finger once it moves sideways more than the touch slop, and past a third of
     * its width it is cleared away; short of that it slides back. A tap and a vertical scroll stay the row's and the list's.
     */
    @SuppressLint("ClickableViewAccessibility") // a tap goes on to the row's own click: only a sideways drag is taken
    private class Wisch(private val row: View, private val weg: () -> Unit) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(row.context).scaledTouchSlop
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
                v.parent?.requestDisallowInterceptTouchEvent(true)
                v.cancelLongPress()
                v.isPressed = false
            }
            if (zieht) {
                row.translationX = dx
                row.alpha = 1f - minOf(abs(dx) / row.width.coerceAtLeast(1), 1f) / 2
            }
            return zieht
        }

        private fun loslassen(oben: Boolean, dx: Float): Boolean {
            if (!zieht) return false
            zieht = false
            if (oben && abs(dx) > row.width / DRITTEL) {
                weg()
            } else {
                row.animate().translationX(0f).alpha(1f).setDuration(ZURUECK_MS).start()
            }
            return true
        }
    }

    companion object {
        /** How long „Rückgängig“ stands before the card is sent (the platform's long snackbar). */
        const val RUECK_MS = 5_000L
        private const val FEHLER_MS = 8_000L
        private const val ZURUECK_MS = 150L
        private const val DRITTEL = 3f
    }
}
