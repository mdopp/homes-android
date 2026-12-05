package cloud.dopp.homes.auftraege

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Rect
import android.text.SpannableStringBuilder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.doOnLayout
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.Brett
import cloud.dopp.homes.einrichtung.Abschnitte
import kotlin.concurrent.thread

/**
 * The open card (laib ADR 0038 §4; the owner's redesign 2026-12-04). Its head is one line — the back arrow and the
 * title (a tap shows it whole) — and under it one small line: the state, the worker to switch ([ArbeiterWahl]) or the
 * way to the Inbox or Laib, „48k/131k“, and the 2 dp gauge while it is not done; with the keyboard open or while he
 * reads further up only the first line stays ([Ansicht.kopfKlein]). The thread is a chat: his words right, the others'
 * left, who and when only where the speaker changes, pictures (a diagram too) inline at the bubble's width, a tap
 * to zoom; while the worker runs one live line at its end. A question's choices are chips above the [Eingabe].
 * Drawn again only when the board says something new, so a poll neither jumps the scroll nor fetches a picture twice.
 */
class KarteAnsicht(private val a: AuftraegeActivity) {

    private val titel: TextView = a.findViewById(R.id.auftraege_karte_titel)
    private val meta: LinearLayout = a.findViewById(R.id.auftraege_meta)
    private val gauge: ProgressBar = a.findViewById(R.id.auftraege_gauge)
    private val liste: LinearLayout = a.findViewById(R.id.auftraege_verlauf)
    private val scroll: ScrollView = a.findViewById(R.id.auftraege_scroll)
    private val pane: ViewGroup = a.findViewById(R.id.auftraege_karte_pane)
    private val wurzelEingabe: View = a.findViewById(R.id.auftraege_antwort)
    private val eingabe = Eingabe(a, wurzelEingabe, this)
    private var gezeigt: Verlauf? = null
    private var amEnde = true
    private val schwelle = a.resources.getDimensionPixelSize(R.dimen.auftrag_knopf)
    private var leer = true
    private val bilder = LinkedHashMap<String, Datei>()
    private var live: ObjectAnimator? = null

    init {
        titel.setOnClickListener { titel.maxLines = if (titel.maxLines == 1) TITEL_GANZ else 1 }
        // the keyboard or a growing field makes the thread shorter: at its end it stays at its end (the live line whole)
        scroll.addOnLayoutChangeListener { _, _, oben, _, unten, _, altOben, _, altUnten ->
            if (altUnten - altOben != unten - oben && Ansicht.amEnde(liste.height, scroll.scrollY, altUnten - altOben, schwelle)) scroll.post { nachUnten() }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            val ende = Ansicht.amEnde(liste.height, scroll.scrollY, scroll.height, schwelle)
            if (ende != amEnde) {
                amEnde = ende
                kopf()
            }
        }
    }

    /** Another card: nothing of the last one stays on screen. */
    fun leeren() {
        gezeigt = null
        amEnde = true
        titel.text = null
        titel.maxLines = 1
        meta.removeAllViews()
        pane.touchDelegate = null
        liste.removeAllViews()
        stillLive()
        eingabe.leeren()
        kopf()
    }

    fun weg() {
        stillLive()
        eingabe.weg()
    }

    /** No card open (unfolded, nothing chosen): „Wähle links einen Auftrag.“ alone. */
    fun anordnen(nichts: Boolean) {
        leer = nichts
        a.findViewById<View>(R.id.auftraege_karte_leer).visibility = if (nichts) View.VISIBLE else View.GONE
        listOf(R.id.auftraege_kopf, R.id.auftraege_scroll).forEach { a.findViewById<View>(it).visibility = if (nichts) View.GONE else View.VISIBLE }
        eingabeZeigen()
        kopf()
    }

    /** The input only where he can write: a card of the board's own, open. */
    private fun eingabeZeigen() {
        val art = gezeigt?.karte?.art
        wurzelEingabe.visibility = if (!leer && (art == null || art == Brett.AUFTRAG)) View.VISIBLE else View.GONE
    }

    /** The head's second line and gauge, unless the keyboard is open or he reads further up. */
    fun kopf() {
        val k = gezeigt?.karte
        val klein = leer || k == null || Ansicht.kopfKlein(a.tastatur, amEnde)
        meta.visibility = if (klein) View.GONE else View.VISIBLE
        gauge.visibility = if (!klein && k != null && Ansicht.gaugeInKarte(k)) View.VISIBLE else View.GONE
        if (amEnde) scroll.post { nachUnten() }
    }

    private fun nachUnten() = scroll.scrollTo(0, liste.height)

    /** What the board said of the open card. */
    fun zeigen(v: Antwort<Verlauf>) {
        when (v) {
            is Antwort.Ok -> if (v.wert != gezeigt) zeichnen(v.wert)
            else -> if (gezeigt == null) eingabe.sage(AuftraegeActivity.satz(a, v))
        }
    }

    private fun zeichnen(v: Verlauf) {
        gezeigt = v
        kopfZeichnen(v.karte)
        stillLive()
        liste.removeAllViews()
        val breite = ((if (scroll.width > 0) scroll.width else a.resources.displayMetrics.widthPixels) * BLASE).toInt()
        v.eintraege.forEachIndexed { i, e ->
            val vorher = v.eintraege.getOrNull(i - 1)
            val wechsel = vorher == null || vorher.von != e.von || vorher.name != e.name
            liste.addView(blase(v.karte.id, e, wechsel, breite))
        }
        liveZeile(v.karte)
        eingabe.wahl(Ansicht.wahl(v))
        eingabeZeigen()
        kopf()
    }

    private fun kopfZeichnen(k: Karte) {
        titel.text = k.titel
        titel.contentDescription = k.titel
        meta.removeAllViews()
        val link = k.link
        val wort = Ansicht.linkWort(k)
        if (k.art == Brett.FREIGABE && link != null) {
            meta.addView(tippbar(Ansicht.zeilenMeta(a, k)) { Abschnitte.oeffnen(a, link.toUri()) })
            return
        }
        val chip = k.art == Brett.AUFTRAG
        meta.addView(Ansicht.einzeilig(a, SpannableStringBuilder(Ansicht.standZeile(a, k, mitZeit = false)).append(if (chip) TRENNER else ""), R.style.Text_Homes_Label))
        if (chip) {
            // the worker: neutral (the accent reads as a warning, owner 2026-12-04), small, but a thumb's 48 dp to hit
            val w = tippbar(a.getString(R.string.auftraege_arbeiter_waehlen, Ansicht.arbeiter(a, k.arbeiter))) { arbeiterWaehlen(k) }
            w.setTextColor(farbe(R.color.homes_text))
            a.resources.getDimensionPixelSize(R.dimen.space_xs).let { p -> w.setPadding(0, p, 0, p) }
            meta.addView(w)
            w.doOnLayout { daumen(w) }
        }
        if (wort != null && link != null) meta.addView(tippbar(TRENNER + a.getString(wort)) { Abschnitte.oeffnen(a, link.toUri()) })
        k.kontext?.let { kx ->
            meta.addView(Ansicht.einzeilig(a, (if (chip) "" else TRENNER) + Ansicht.kontext(a, kx), R.style.Text_Homes_Label).apply {
                setTextColor(farbe(R.color.homes_text_faint))
                if (chip) setPadding(a.resources.getDimensionPixelSize(R.dimen.space_sm), 0, 0, 0)
            })
            Ansicht.gauge(a, gauge, kx)
        }
    }

    /** [v]'s touch area grown to [R.dimen.auftrag_knopf] each way (its look stays small), held by the card's pane. */
    private fun daumen(v: View) {
        val r = Rect()
        v.getDrawingRect(r)
        pane.offsetDescendantRectToMyCoords(v, r)
        pane.touchDelegate = TouchDelegate(Ansicht.mindestens(r, a.resources.getDimensionPixelSize(R.dimen.auftrag_knopf)), v)
    }

    /** A small word in the head line that does something: the accent, a little air for the thumb, the pressed ripple. */
    private fun tippbar(s: CharSequence, tun: () -> Unit): TextView = Ansicht.einzeilig(a, s, R.style.Text_Homes_Label).apply {
        setTextColor(farbe(R.color.homes_accent))
        val luft = a.resources.getDimensionPixelSize(R.dimen.bereich_abstand)
        setPadding(0, luft, 0, luft)
        setBackgroundResource(Ansicht.ripple(a))
        setOnClickListener { tun() }
    }

    private fun arbeiterWaehlen(k: Karte) {
        val c = a.client ?: return
        ArbeiterWahl(a, k.arbeiter) { auf, fertig ->
            thread(name = "auftrag-arbeiter") {
                val r = c.arbeiter(k.id, auf)
                a.runOnUiThread {
                    if (a.isDestroyed) return@runOnUiThread
                    fertig(r)
                    if (r is Antwort.Ok) a.laden()
                }
            }
        }.dialog.show()
    }

    /** While the worker runs: „Qwen 4 arbeitet …“ at the thread's end, breathing. */
    private fun liveZeile(k: Karte) {
        if (k.art != Brett.AUFTRAG || !Ansicht.bewegt(k.stand) || k.arbeiter == null) return
        val t = Ansicht.klein(a, a.getString(R.string.auftraege_arbeitet, Ansicht.arbeiter(a, k.arbeiter)))
        t.setPadding(0, a.resources.getDimensionPixelSize(R.dimen.space_xs), 0, 0)
        liste.addView(t)
        live = ObjectAnimator.ofFloat(t, View.ALPHA, 1f, LEISE).apply {
            duration = TAKT_MS
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stillLive() {
        live?.cancel()
        live = null
    }

    /** One entry (`auftrag_blase.xml`): who and when where the speaker changes, the bubble with its text and files. */
    private fun blase(id: String, e: Eintrag, wechsel: Boolean, breite: Int): View {
        val du = e.von == Ansicht.VON_DU
        val v = LayoutInflater.from(a).inflate(R.layout.auftrag_blase, liste, false) as LinearLayout
        v.gravity = if (du) Gravity.END else Gravity.START
        v.setPadding(0, a.resources.getDimensionPixelSize(if (wechsel) R.dimen.space_sm else R.dimen.bereich_abstand), 0, 0)
        val wer = listOf(e.name.ifBlank { e.von }, Ansicht.ms(e.zeit)?.let { Ansicht.zeit(it, System.currentTimeMillis()) }.orEmpty())
        v.findViewById<TextView>(R.id.blase_wer).apply { text = wer.filter { it.isNotBlank() }.joinToString(TRENNER); visibility = if (wechsel) View.VISIBLE else View.GONE }
        val box = v.findViewById<LinearLayout>(R.id.blase_box)
        box.setBackgroundResource(if (du) R.drawable.blase_du else R.drawable.blase_andere)
        v.findViewById<TextView>(R.id.blase_text).apply { text = e.text; maxWidth = breite; visibility = if (e.text.isBlank()) View.GONE else View.VISIBLE }
        e.anhaenge.forEach { box.addView(anhang(id, it, breite)) }
        return v
    }

    /** A picture fetched after the thread (cached by its id), at the bubble's width; another file as its name and size. */
    private fun anhang(id: String, an: Anhang, breite: Int): View {
        if (!Bild.istBild(an.typ, an.name)) return Ansicht.klein(a, Ansicht.datei(a, an))
        val platz = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val schon = bilder[an.id]
        if (schon != null) {
            bildRein(platz, schon, an, breite)
            return platz
        }
        platz.addView(Ansicht.klein(a, a.getString(R.string.auftraege_anhang_laedt)))
        val c = a.client ?: return platz
        thread(name = "auftrag-bild") {
            val d = c.anhang(id, an.id)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                platz.removeAllViews()
                if (d is Antwort.Ok) {
                    merken(an.id, d.wert)
                    bildRein(platz, d.wert, an, breite)
                    if (amEnde) scroll.post { nachUnten() }
                } else {
                    platz.addView(Ansicht.klein(a, Ansicht.datei(a, an) + TRENNER + AuftraegeActivity.satz(a, d)))
                }
            }
        }
        return platz
    }

    private fun bildRein(platz: LinearLayout, d: Datei, an: Anhang, breite: Int) {
        val rand = a.resources.getDimensionPixelSize(R.dimen.bereich_abstand)
        val v = Bild.ansicht(a, d, an.name, breite, a.resources.getDimensionPixelSize(R.dimen.auftrag_bild_hoehe))
        platz.setPadding(0, rand, 0, rand)
        platz.addView(v)
        platz.isClickable = true
        platz.contentDescription = an.name
        platz.setOnClickListener { Bild.gross(a, d, an.name) }
    }

    private fun merken(aid: String, d: Datei) {
        bilder[aid] = d
        while (bilder.size > MAX_BILDER) bilder.remove(bilder.keys.first())
    }

    private fun farbe(id: Int) = ContextCompat.getColor(a, id)

    private companion object {
        const val MAX_BILDER = 24
        const val TITEL_GANZ = 6
        const val BLASE = 0.8
        const val TAKT_MS = 900L
        const val LEISE = 0.35f
        const val TRENNER = " · "
    }
}

/** The thread's scroller: it fades at its top only, so the last line (the live line, over the keyboard) stays whole. */
class ObenBlende @JvmOverloads constructor(ctx: android.content.Context, attrs: android.util.AttributeSet? = null) : ScrollView(ctx, attrs) {
    public override fun getBottomFadingEdgeStrength(): Float = 0f
}
