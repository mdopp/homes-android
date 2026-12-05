package cloud.dopp.homes.auftraege

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.Napi.Brett
import cloud.dopp.homes.einrichtung.Abschnitte
import kotlin.concurrent.thread

/**
 * The open card (laib ADR 0038 §4; the owner's redesign 2026-12-04 and 2026-12-05). Its head is one line — the back
 * arrow, the title (a tap shows it whole; it ellipsizes first) and the model chip ([ModellChip]: the card's model,
 * its ground filled as far as the context is used; a tap opens [ModellAuswahl]), which stays also with the keyboard
 * open — and under it one small line: the state or the way to the Inbox or Laib, and the 2 dp gauge while it is not
 * done; with the keyboard open or while he reads further up only the first line stays ([Ansicht.kopfKlein]). The thread is a chat: his words right, the others'
 * left, who and when only where the speaker changes, pictures (a diagram too) inline at the bubble's width, a tap
 * to zoom; while the worker runs one live line at its end. A question's choices are chips above the [Eingabe].
 * Drawn again only when the board says something new, so a poll neither jumps the scroll nor fetches a picture twice.
 * The Besprechung (the owner 2026-12-05): the brief folded under the head ([BriefBlock]), „Los“ beside the field, the
 * household model's „… antwortet …“ at the thread's end while it writes; on a card that waits for, works for or asks
 * its worker „Anhalten“ in the head's small line, which brings it back into the Besprechung.
 */
class KarteAnsicht(private val a: AuftraegeActivity) {

    private val titel: TextView = a.findViewById(R.id.auftraege_karte_titel)
    private val chip: TextView = a.findViewById(R.id.auftraege_modell)
    private val meta: LinearLayout = a.findViewById(R.id.auftraege_meta)
    private val gauge: ProgressBar = a.findViewById(R.id.auftraege_gauge)
    private val liste: LinearLayout = a.findViewById(R.id.auftraege_verlauf)
    private val scroll: ScrollView = a.findViewById(R.id.auftraege_scroll)
    private val wurzelEingabe: View = a.findViewById(R.id.auftraege_antwort)
    private val eingabe = Eingabe(a, wurzelEingabe, this)
    private val brief = BriefBlock(a)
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
        chip.visibility = View.GONE
        meta.removeAllViews()
        liste.removeAllViews()
        stillLive()
        eingabe.leeren()
        brief.leeren()
        kopf()
    }

    /** A line above the field, from elsewhere (the list's „Sofort losgeschickt“ for the card it opened). */
    fun sage(satz: String) = eingabe.sage(satz, kurz = true)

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
        brief.sichtbar(klein)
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
        liveZeile(v)
        eingabe.wahl(Ansicht.wahl(v))
        eingabe.los(v.karte)
        eingabeZeigen()
        kopf()
    }

    private fun kopfZeichnen(k: Karte) {
        titel.text = k.titel
        titel.contentDescription = k.titel
        meta.removeAllViews()
        chipZeichnen(k)
        val link = k.link
        val wort = Ansicht.linkWort(k)
        if (k.art == Brett.FREIGABE && link != null) {
            meta.addView(tippbar(Ansicht.zeilenMeta(a, k)) { Abschnitte.oeffnen(a, link.toUri()) })
            return
        }
        meta.addView(Ansicht.einzeilig(a, Ansicht.standZeile(a, k, mitZeit = false), R.style.Text_Homes_Label))
        if (wort != null && link != null) meta.addView(tippbar(TRENNER + a.getString(wort)) { Abschnitte.oeffnen(a, link.toUri()) })
        if (Ansicht.anhaltenZeigen(k)) meta.addView(anhaltenWort(k))
        brief.zeigen(k)
        k.kontext?.let { Ansicht.gauge(a, gauge, it) }
    }

    /** „· Anhalten“: „Hält an …“ while Homes answers, no second tap; then the card in the Besprechung, or why not. */
    private fun anhaltenWort(k: Karte): TextView {
        val wort = TRENNER + a.getString(R.string.auftraege_anhalten)
        val haeltAn = TRENNER + a.getString(R.string.auftraege_anhalten_laeuft)
        lateinit var t: TextView
        t = tippbar(wort) {
            val c = a.client ?: return@tippbar eingabe.sage(a.getString(R.string.auftraege_nicht_gekoppelt))
            t.isEnabled = false
            t.text = haeltAn
            thread(name = "auftrag-anhalten") {
                val r = c.anhalten(k.id)
                a.runOnUiThread {
                    if (a.isDestroyed) return@runOnUiThread
                    t.isEnabled = true
                    t.text = wort
                    if (r is Antwort.Ok) a.laden() else eingabe.sage(AuftraegeActivity.satz(a, r))
                }
            }
        }
        return t
    }

    /** The model chip: only a card of the board's own has a model. */
    private fun chipZeichnen(k: Karte) {
        if (k.art != Brett.AUFTRAG) {
            chip.visibility = View.GONE
            return
        }
        ModellChip.zeigen(chip, k)
        chip.visibility = View.VISIBLE
        chip.setOnClickListener { modellWaehlen(k) }
    }

    /** A small word in the head line that does something: the accent, a little air for the thumb, the pressed ripple. */
    private fun tippbar(s: CharSequence, tun: () -> Unit): TextView = Ansicht.einzeilig(a, s, R.style.Text_Homes_Label).apply {
        setTextColor(farbe(R.color.homes_accent))
        val luft = a.resources.getDimensionPixelSize(R.dimen.bereich_abstand)
        setPadding(0, luft, 0, luft)
        setBackgroundResource(Ansicht.ripple(a))
        setOnClickListener { tun() }
    }

    private fun modellWaehlen(k: Karte) {
        val c = a.client ?: return
        val aktuell = k.modell ?: k.arbeiter?.takeIf { it == Brett.CLAUDE }
        ModellAuswahl(a, aktuell, k.kontext, laden = { fertig ->
            thread(name = "auftrag-modelle") {
                val r = c.modelle()
                a.runOnUiThread { if (!a.isDestroyed) fertig(r) }
            }
        }) { m, fertig ->
            thread(name = "auftrag-modell") {
                val r = c.modell(k.id, m)
                a.runOnUiThread {
                    if (a.isDestroyed) return@runOnUiThread
                    fertig(r)
                    if (r is Antwort.Ok) a.laden()
                }
            }
        }.dialog.show()
    }

    /** While the worker runs: „Qwen 4 arbeitet …“ at the thread's end, breathing; while the household model writes
     *  its answer in the Besprechung „Homes antwortet …“ (its name as the thread has it, else the box assistant's). */
    private fun liveZeile(v: Verlauf) {
        val k = v.karte
        val satz = when {
            k.art != Brett.AUFTRAG -> return
            k.antwortet -> a.getString(R.string.auftraege_antwortet, Ansicht.hausmodell(v) ?: Assistent.name(a))
            Ansicht.bewegt(k.stand) && k.arbeiter != null -> a.getString(R.string.auftraege_arbeitet, ModellChip.name(a, k))
            else -> return
        }
        val t = Ansicht.klein(a, satz)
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
