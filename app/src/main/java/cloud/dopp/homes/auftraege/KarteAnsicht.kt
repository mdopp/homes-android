package cloud.dopp.homes.auftraege

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.Napi.Brett
import kotlin.concurrent.thread

/**
 * The open card (laib ADR 0038 §4; the owner's redesign 2026-12-04 and 2026-12-05, his field test 2026-12-06). Its
 * head is one line — the back arrow, the title (a tap shows it whole; it ellipsizes first) and the model chip
 * ([ModellChip]: the card's model, its ground filled as far as the context is used — the one context indicator; a
 * tap opens [ModellAuswahl]) — and under it the brief folded ([BriefBlock]) while the keyboard is shut and he reads
 * at the end. No state line and no second gauge: the working indicator is the thread's live line („Qwen 4
 * arbeitet …“), and stopping is the field's round button ([Eingabe.Knopf.ANHALTEN]). The thread is a chat: his
 * words right, the others' left (their Markdown drawn, [Markdown]), who and when only where the speaker changes,
 * pictures inline at the bubble's width, a tap to zoom. Each line is drawn once, by its stable id
 * ([Ansicht.schluessel]): a poll only appends what is new, so it neither repeats a line nor moves the scroll — at the
 * end it follows the new line, further up it stays and „Neue Nachricht ↓“ offers the way down. His own line shows
 * at once („wird gesendet …“), and stays: refused, it says why and offers „Nochmal senden“. A question's choices
 * are chips above the [Eingabe].
 */
class KarteAnsicht(private val a: AuftraegeActivity) {

    private val titel: TextView = a.findViewById(R.id.auftraege_karte_titel)
    private val chip: TextView = a.findViewById(R.id.auftraege_modell)
    private val probe: TextView = a.findViewById(R.id.auftraege_probe)
    private val wegKnopf: android.widget.ImageButton = a.findViewById<android.widget.ImageButton>(R.id.auftraege_wegraeumen).apply {
        imageTintList = ContextCompat.getColorStateList(a, R.color.gestaltung_ink) // the archive box is drawn white (Mehr's tile)
    }
    private val liste: LinearLayout = a.findViewById(R.id.auftraege_verlauf)
    private val scroll: ScrollView = a.findViewById(R.id.auftraege_scroll)
    private val neue: TextView = a.findViewById(R.id.auftraege_neue)
    private val wurzelEingabe: View = a.findViewById(R.id.auftraege_antwort)
    private val eingabe = Eingabe(a, wurzelEingabe, this)
    private val brief = BriefBlock(a)
    private val brett = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val wartend = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val liveZeile = Ansicht.klein(a, "").apply {
        setPadding(0, a.resources.getDimensionPixelSize(R.dimen.space_xs), 0, 0)
        visibility = View.GONE
        maxLines = 1 // the step changes at each look: one line that never pushes the thread
        ellipsize = TextUtils.TruncateAt.END
    }
    /** A trial's „Was davon in den Skill übernehmen?“ at the thread's end, and why it did not work. */
    private val uebernehmen = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private var uebernehmenFehler: String? = null
    private var gezeigt: Verlauf? = null
    private var gezeichnet: List<Eintrag> = emptyList()
    private val ausstehend = mutableListOf<Ansicht.Ausstehend>()

    /** Does the thread show its end now? Kept across a recreate ([merken], [wieder]). */
    var amEnde = true
        private set
    private var zielY: Int? = null
    private val schwelle = a.resources.getDimensionPixelSize(R.dimen.auftrag_knopf)
    private var leer = true
    private val bilder = LinkedHashMap<String, Datei>()
    private var live: ObjectAnimator? = null

    init {
        listOf(brett, wartend, liveZeile).forEach(liste::addView)
        titel.setOnClickListener { titel.maxLines = if (titel.maxLines == 1) TITEL_GANZ else 1 }
        neue.setOnClickListener { nachUnten() }
        // the keyboard or a growing field makes the thread shorter: at its end it stays at its end (the live line whole)
        scroll.addOnLayoutChangeListener { _, _, oben, _, unten, _, altOben, _, altUnten ->
            if (altUnten - altOben != unten - oben && amEnde) scroll.post { nachUnten() }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            val ende = Ansicht.amEnde(liste.height, scroll.scrollY, scroll.height, schwelle)
            if (ende) neue.visibility = View.GONE
            if (ende != amEnde) {
                amEnde = ende
                kopf()
            }
        }
    }

    /** Another card: nothing of the last one stays on screen. */
    fun leeren() {
        gezeigt = null
        gezeichnet = emptyList()
        ausstehend.clear()
        amEnde = true
        neue.visibility = View.GONE
        titel.text = null
        titel.maxLines = 1
        chip.visibility = View.GONE
        probe.visibility = View.GONE
        wegKnopf.visibility = View.GONE
        uebernehmen.removeAllViews()
        liste.removeView(uebernehmen)
        uebernehmenFehler = null
        brett.removeAllViews()
        wartend.removeAllViews()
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

    /** Where he read, for a recreate: null at the end (the end again then), else the scroll position. */
    fun merken(): Int? = if (amEnde) null else scroll.scrollY

    /** Back where he read ([merken]) once the thread is drawn again. */
    fun wieder(y: Int?) {
        zielY = y
        amEnde = y == null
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

    /** The brief under the head, unless the keyboard is open or he reads further up. */
    fun kopf() {
        val k = gezeigt?.karte
        brief.sichtbar(leer || k == null || Ansicht.kopfKlein(a.tastatur, amEnde))
        if (amEnde) scroll.post { nachUnten() }
    }

    private fun nachUnten() {
        neue.visibility = View.GONE
        scroll.scrollTo(0, liste.height)
    }

    /** What the board said of the open card. */
    fun zeigen(v: Antwort<Verlauf>) {
        when (v) {
            is Antwort.Ok -> if (v.wert != gezeigt) zeichnen(v.wert) else liveZeigen(v.wert) // the same: its minutes, or silence
            else -> if (gezeigt == null) eingabe.sage(AuftraegeActivity.satz(a, v))
        }
    }

    private fun zeichnen(v: Verlauf) {
        val andere = gezeigt?.karte?.id != v.karte.id
        gezeigt = v
        kopfZeichnen(v.karte)
        val eintraege = Ansicht.eindeutig(v.eintraege)
        val ab = if (andere) null else Ansicht.anhangAb(gezeichnet.map(Ansicht::schluessel), eintraege.map(Ansicht::schluessel))
        val neu = when (ab) {
            null -> {
                brett.removeAllViews()
                for (i in eintraege.indices) brett.addView(blase(v.karte.id, eintraege, i))
                if (andere) 0 else eintraege.size
            }
            else -> {
                for (i in ab until eintraege.size) brett.addView(blase(v.karte.id, eintraege, i))
                eintraege.size - ab
            }
        }
        gezeichnet = eintraege
        if (ausstehend.removeAll { !it.sendet && it.fehler == null && Ansicht.angekommen(it, eintraege) }) wartendZeichnen()
        liveZeigen(v)
        uebernehmenZeichnen(v.karte, eintraege)
        eingabe.wahl(Ansicht.wahl(Verlauf(v.karte, eintraege)))
        eingabe.los(v.karte)
        eingabe.karte(v.karte)
        eingabeZeigen()
        folgen(neu > 0 && !andere)
    }

    /** After drawing: at the end (or a card just opened) to the end; further up he stays, „Neue Nachricht ↓“ for new lines. */
    private fun folgen(neueZeilen: Boolean) {
        val y = zielY
        zielY = null
        when {
            y != null -> scroll.post { scroll.scrollTo(0, y) }
            amEnde -> kopf()
            neueZeilen -> neue.visibility = View.VISIBLE
        }
    }

    private fun kopfZeichnen(k: Karte) {
        titel.text = k.titel
        titel.contentDescription = k.titel
        chipZeichnen(k)
        probe.visibility = if (k.skill?.probe == true) View.VISIBLE else View.GONE
        wegKnopf.visibility = if (Ansicht.wegraeumbar(k)) View.VISIBLE else View.GONE
        wegKnopf.setOnClickListener { a.weg.raeumen(k) }
        brief.zeigen(k)
    }

    /** On a trial's card, once its worker spoke: the chip that opens a „Bearbeiten“ card with this trial linked. */
    private fun uebernehmenZeichnen(k: Karte, eintraege: List<Eintrag>) {
        uebernehmen.removeAllViews()
        liste.removeView(uebernehmen) // in the thread only while it shows: a card's thread is its three parts otherwise
        if (!Skills.uebernehmenZeigen(k, eintraege)) return
        liste.addView(uebernehmen)
        val luft = a.resources.getDimensionPixelSize(R.dimen.space_xs)
        val wort = if (a.skills.uebernimmt) R.string.skills_laeuft else R.string.skills_uebernehmen
        val knopf = Ansicht.einzeilig(a, a.getString(wort), R.style.Text_Homes_Body).apply {
            isEnabled = !a.skills.uebernimmt
            setTextColor(farbe(R.color.gestaltung_ink))
            setBackgroundResource(R.drawable.uebernehmen_chip)
            setPadding(luft * 2, luft, luft * 2, luft)
            minHeight = a.resources.getDimensionPixelSize(R.dimen.auftrag_knopf)
            gravity = Gravity.CENTER_VERTICAL
        }
        knopf.setOnClickListener {
            a.skills.uebernehmen(k, knopf) { satz ->
                uebernehmenFehler = satz
                gezeigt?.let { v -> uebernehmenZeichnen(v.karte, gezeichnet) }
            }
        }
        uebernehmen.setPadding(0, luft, 0, luft)
        uebernehmen.addView(knopf, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        uebernehmenFehler?.let { uebernehmen.addView(Ansicht.klein(a, it).apply { setTextColor(farbe(R.color.gestaltung_bad)) }) }
    }

    /** His line, shown at once and sent: [wahl] a tapped choice. It stays; refused, it says why and offers again. */
    fun senden(text: String, wahl: Boolean) {
        val id = a.offen ?: return
        val c = a.client ?: return eingabe.sage(a.getString(R.string.auftraege_nicht_gekoppelt))
        val p = Ansicht.Ausstehend(text, wahl, Ansicht.wieOft(text, gezeichnet))
        ausstehend += p
        wartendZeichnen()
        nachUnten()
        amEnde = true
        thread(name = "auftrag-nachricht") {
            val r = if (wahl) c.nachricht(id, null, text) else c.nachricht(id, text, null)
            a.runOnUiThread {
                if (a.isDestroyed || a.offen != id || p !in ausstehend) return@runOnUiThread
                p.sendet = false
                if (r is Antwort.Ok) {
                    a.laden()
                } else {
                    p.fehler = AuftraegeActivity.satz(a, r)
                    if (!wahl) eingabe.zurueck(text)
                }
                wartendZeichnen()
            }
        }
    }

    /** His lines on their way, under the board's: „wird gesendet …“, or why not with „Nochmal senden“. */
    private fun wartendZeichnen() {
        wartend.removeAllViews()
        val breite = blasenBreite()
        ausstehend.forEach { p ->
            val v = blaseView(Eintrag(Ansicht.VON_DU, "", "", p.text, emptyList(), null), wechsel = false, breite = breite)
            val f = p.fehler
            when {
                p.sendet -> v.addView(Ansicht.klein(a, a.getString(R.string.auftraege_wird_gesendet)))
                f != null -> {
                    v.addView(Ansicht.klein(a, a.getString(R.string.auftraege_nicht_gesendet, f)).apply { setTextColor(farbe(R.color.gestaltung_bad)) })
                    v.addView(
                        tippbar(a.getString(R.string.auftraege_nochmal)) {
                            ausstehend.remove(p)
                            eingabe.vergessen(p.text)
                            senden(p.text, p.wahl)
                        },
                    )
                }
            }
            wartend.addView(v)
        }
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
        setTextColor(farbe(R.color.gestaltung_accent))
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

    /** At its worker: „Qwen 4 arbeitet · liest die Logs · 6 min“ at the thread's end, breathing, its step and minutes
     *  new at each look ([Ansicht.arbeitet]: „Wartet auf Qwen 4 …“ while it waits, still when silent); while the household model writes
     *  its answer in the Besprechung „Homes antwortet …“ (its name as the thread has it, else the box assistant's). */
    private fun liveZeigen(v: Verlauf) {
        val k = v.karte
        val satz = when {
            k.art != Brett.AUFTRAG -> null
            k.antwortet -> a.getString(R.string.auftraege_antwortet, Ansicht.hausmodell(v) ?: Assistent.name(a))
            Ansicht.bewegt(k.stand) && k.arbeiter != null -> Ansicht.arbeitet(a, ModellChip.name(a, k), k, System.currentTimeMillis())
            else -> null
        }
        if (satz == liveZeile.text.toString().takeIf { liveZeile.isVisible }) return
        val still = Ansicht.still(k, System.currentTimeMillis()) != null // silent: said, not breathing
        if (satz != null && live != null && !still) {
            liveZeile.text = satz // a new step: the same line, its breath goes on
            return
        }
        stillLive()
        liveZeile.text = satz
        liveZeile.isVisible = satz != null
        if (satz == null || still) return
        live = ObjectAnimator.ofFloat(liveZeile, View.ALPHA, 1f, LEISE).apply {
            duration = TAKT_MS
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stillLive() {
        live?.cancel()
        live = null
        liveZeile.alpha = 1f
    }

    private fun blasenBreite(): Int = ((if (scroll.width > 0) scroll.width else a.resources.displayMetrics.widthPixels) * BLASE).toInt()

    /** Entry [i] of [alle] with who and when where the speaker changes, and its files. */
    private fun blase(id: String, alle: List<Eintrag>, i: Int): View {
        val e = alle[i]
        val vorher = alle.getOrNull(i - 1)
        val breite = blasenBreite()
        val v = blaseView(e, vorher == null || vorher.von != e.von || vorher.name != e.name, breite)
        val box = v.findViewById<LinearLayout>(R.id.blase_box)
        e.anhaenge.forEach { box.addView(anhang(id, it, breite)) }
        return v
    }

    /** One entry (`auftrag_blase.xml`): who and when where the speaker changes ([wechsel]), the bubble with its text —
     *  the others' Markdown drawn, his words as he typed them. */
    private fun blaseView(e: Eintrag, wechsel: Boolean, breite: Int): LinearLayout {
        val du = e.von == Ansicht.VON_DU
        val v = LayoutInflater.from(a).inflate(R.layout.auftrag_blase, liste, false) as LinearLayout
        v.gravity = if (du) Gravity.END else Gravity.START
        v.setPadding(0, a.resources.getDimensionPixelSize(if (wechsel) R.dimen.space_sm else R.dimen.bereich_abstand), 0, 0)
        val wer = listOf(e.name.ifBlank { e.von }, Ansicht.ms(e.zeit)?.let { Ansicht.zeit(it, System.currentTimeMillis()) }.orEmpty())
        v.findViewById<TextView>(R.id.blase_wer).apply { text = wer.filter { it.isNotBlank() }.joinToString(TRENNER); visibility = if (wechsel) View.VISIBLE else View.GONE }
        v.findViewById<LinearLayout>(R.id.blase_box).setBackgroundResource(if (du) R.drawable.blase_du else R.drawable.blase_andere)
        v.findViewById<TextView>(R.id.blase_text).apply {
            text = if (du) e.text else Markdown.spans(e.text, farbe(R.color.gestaltung_edge), a.resources.getDimensionPixelSize(R.dimen.space_md))
            if (!du) movementMethod = LinkMovementMethod.getInstance()
            maxWidth = breite
            visibility = if (e.text.isBlank()) View.GONE else View.VISIBLE
        }
        return v
    }

    /** A picture fetched after the thread (cached by its id), at the bubble's width; another file a line a tap opens ([Oeffnen]). */
    private fun anhang(id: String, an: Anhang, breite: Int): View {
        if (!Bild.istBild(an.typ, an.name)) return Oeffnen.knopf(a, id, an)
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
                    bildMerken(an.id, d.wert)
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

    private fun bildMerken(aid: String, d: Datei) {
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
