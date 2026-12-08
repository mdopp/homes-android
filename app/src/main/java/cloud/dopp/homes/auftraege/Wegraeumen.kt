package cloud.dopp.homes.auftraege

import android.animation.ValueAnimator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.animation.doOnEnd
import androidx.core.view.ViewCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.Brett
import java.util.Collections
import java.util.WeakHashMap
import kotlin.concurrent.thread

/**
 * „Wegräumen“ (the owner's field report 2026-12-07, the list full of old blocked cards: „Wie werde ich alte wieder
 * los?“; Homes' `DELETE /napi/auftraege/{id}`, laib Ablauf L-154). A row swiped aside ([Wisch]: „Wegräumen“ behind it,
 * stronger once letting go clears it), a row's long press or TalkBack's action „Wegräumen“, or the open card's archive
 * button: the row slides out and folds away, and „‚…‘ weggeräumt · Rückgängig“ stands under the list for [RUECK_MS]
 * (longer when the phone asks for longer, accessibility's recommended timeout) — through polls and refreshes (the
 * owner's field report 2026-12-08: „Das Rückgängig wird nur sehr kurz angezeigt.“). Several cleared in a row wait
 * together, „2 weggeräumt“, and „Rückgängig“ brings them all back; each clear starts the time anew. Only when it is
 * over does the app ask Homes, which archives each on the board — never a delete, it comes back under „Erledigt“.
 * Leaving the screen sends the waiting ones at once. Sending, the line says „Räumt weg …“; refused (a running card:
 * Homes says to stop it first), timed out or offline, the card comes back and the line says why.
 */
class Wegraeumen(private val a: AuftraegeActivity) {

    private val leiste: View = a.findViewById(R.id.auftraege_weg_leiste)
    private val text: TextView = a.findViewById(R.id.auftraege_weg_text)
    private val rueck: View = a.findViewById(R.id.auftraege_weg_rueck)
    private val haupt = Handler(Looper.getMainLooper())
    private val schliessen = Runnable { leiste.visibility = View.GONE }
    private val los = Runnable { senden() }

    /** The cards the list does not show now: waiting out „Rückgängig“, or sent and not yet back as archived. */
    val versteckt = mutableSetOf<String>()

    /** The cards waiting out „Rückgängig“, in the order they were cleared. */
    private val warten = mutableListOf<Karte>()

    /** The rows that swipe themselves now: a sideways swipe that starts on one is its own, not the tabs' ([TabWisch]). */
    private val wischbar: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())

    fun wischt(v: View): Boolean = v in wischbar

    /** A row in the finger's hand or sliding; a list drawn meanwhile waits until it is let go. */
    private var haelt = false
    private var nachholen = false

    /** Should the list wait with drawing anew (a row is held)? It is drawn once the row is let go. */
    fun haeltListe(): Boolean = haelt.also { if (it) nachholen = true }

    private fun halten(h: Boolean) {
        haelt = h
        if (!h && nachholen) {
            nachholen = false
            a.listeNeu()
        }
    }

    init {
        rueck.setOnClickListener { rueckgaengig() }
    }

    /** Clears [k] away: hidden now ([zeile], its row, folded away first), sent after the undo time unless „Rückgängig“. */
    fun raeumen(k: Karte, zeile: View? = null) {
        if (warten.any { it.id == k.id }) return
        warten += k
        versteckt += k.id
        haupt.removeCallbacks(los)
        sage(warteSatz(), rueckgaengig = true)
        haupt.postDelayed(los, undoMs())
        when {
            a.offen == k.id -> a.oeffne(null)
            zeile != null -> zuklappen(zeile)
            else -> a.listeNeu()
        }
    }

    /** „Rückgängig“: the waiting cards back in the list, nothing asked. */
    fun rueckgaengig() {
        if (warten.isEmpty()) return
        haupt.removeCallbacks(los)
        warten.forEach { versteckt -= it.id }
        warten.clear()
        leiste.visibility = View.GONE
        a.listeNeu()
    }

    /** The waiting cards sent now (the screen left). */
    fun jetzt() {
        if (warten.isEmpty()) return
        haupt.removeCallbacks(los)
        senden()
    }

    /** The list as Homes sent it: a card it shows archived (or no more) need not be hidden any longer. */
    fun gesehen(karten: List<Karte>) {
        versteckt.retainAll { id -> warten.any { it.id == id } || karten.any { it.id == id && it.stand != Brett.ARCHIVIERT } }
    }

    private fun warteSatz(): String = warten.singleOrNull()?.let { a.getString(R.string.auftraege_weggeraeumt, kurz(it.titel)) }
        ?: a.resources.getQuantityString(R.plurals.auftraege_weggeraeumt_mehr, warten.size, warten.size)

    /** How long „Rückgängig“ stands: [RUECK_MS], or what the phone's accessibility settings ask for when that is more. */
    private fun undoMs(): Long {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return RUECK_MS
        val am = a.getSystemService(AccessibilityManager::class.java) ?: return RUECK_MS
        val flags = AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS
        return maxOf(RUECK_MS, am.getRecommendedTimeoutMillis(RUECK_MS.toInt(), flags).toLong())
    }

    private fun senden() {
        val alle = warten.toList()
        warten.clear()
        val c = a.client ?: return zurueck(alle, a.getString(R.string.auftraege_nicht_gekoppelt))
        sage(a.getString(R.string.auftraege_raeumt_weg), rueckgaengig = false)
        thread(name = "auftrag-wegraeumen") {
            val nein = alle.map { it to c.wegraeumen(it.id) }.filter { it.second !is Antwort.Ok }
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                when {
                    nein.isNotEmpty() -> zurueck(nein.map { it.first }, AuftraegeActivity.satz(a, nein.first().second))
                    warten.isEmpty() -> leiste.visibility = View.GONE // else the next clear's „Rückgängig“ stays
                }
                if (nein.size < alle.size) a.laden() // what went, as Homes has it now
            }
        }
    }

    /** Refused: the cards back in the list, and why. */
    private fun zurueck(karten: List<Karte>, warum: String) {
        karten.forEach { versteckt -= it.id }
        sage(a.getString(R.string.auftraege_wegraeumen_nein, warum), rueckgaengig = warten.isNotEmpty())
        if (warten.isEmpty()) haupt.postDelayed(schliessen, FEHLER_MS)
        a.listeNeu()
    }

    private fun sage(s: String, rueckgaengig: Boolean) {
        haupt.removeCallbacks(schliessen)
        text.text = s
        rueck.visibility = if (rueckgaengig) View.VISIBLE else View.GONE
        leiste.visibility = View.VISIBLE
    }

    /**
     * A row's ways to clear its card away: swiped aside, a long press and „Wegräumen“, or TalkBack's action of that
     * name (the swipe is a shortcut, the row's tap stays its click). Returns what goes into the list: the row on top
     * of what a swipe uncovers, or the row itself for a card that cannot be cleared away.
     */
    fun anRow(row: View, k: Karte): View {
        if (!Ansicht.wegraeumbar(k)) return row
        val box = LayoutInflater.from(a).inflate(R.layout.auftrag_zeile_weg, a.findViewById<ViewGroup>(R.id.auftraege_liste), false) as FrameLayout
        box.findViewById<ImageView>(R.id.weg_icon).imageTintList = a.getColorStateList(R.color.weg_wort)
        box.addView(row)
        val wisch = Wisch(row, box.findViewById(R.id.weg_hinter), ::halten) { raeumen(k, box) }
        row.setOnLongClickListener {
            PopupMenu(a, row).apply {
                menu.add(R.string.auftraege_wegraeumen)
                setOnMenuItemClickListener { wisch.weg(1f); true }
            }.show()
            true
        }
        ViewCompat.addAccessibilityAction(row, a.getString(R.string.auftraege_wegraeumen)) { _, _ -> wisch.weg(1f); true }
        row.setOnTouchListener(wisch)
        wischbar += row
        return box
    }

    /** The row's place folds shut, then the list is drawn without it. */
    private fun zuklappen(box: View) {
        val h = box.height
        if (h <= 0 || !box.isAttachedToWindow) return a.listeNeu()
        ValueAnimator.ofInt(h, 0).apply {
            duration = ZU_MS
            addUpdateListener { box.layoutParams.height = it.animatedValue as Int; box.requestLayout() }
            doOnEnd { a.listeNeu() }
            start()
        }
    }

    companion object {
        /** How long „Rückgängig“ stands before the cards are sent (the owner, 2026-12-08: five seconds were too short). */
        const val RUECK_MS = 10_000L
        private const val FEHLER_MS = 8_000L
        private const val ZU_MS = 200L
        private const val KURZ = 32

        /** A title for the undo bar: whole up to [KURZ] characters, else cut at a word with „…“. */
        fun kurz(titel: String): String {
            val t = titel.trim()
            if (t.length <= KURZ) return t
            val schnitt = t.lastIndexOf(' ', KURZ - 1).takeIf { it > KURZ / 2 } ?: (KURZ - 1)
            return t.take(schnitt).trimEnd(' ', ':', ',', '·', '-') + "…"
        }
    }
}
