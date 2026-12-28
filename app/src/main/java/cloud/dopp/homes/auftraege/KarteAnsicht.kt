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
 * ([Ansicht.schluessel]): a poll touches only the lines that are new or changed ([Ansicht.behalten]), so it neither
 * repeats a line nor moves the scroll — within a line of the end it follows, further up it stays and „↓ Neu“ offers
 * the way down; the live line and the head folding above never move what he reads (field report 2026-12-07). His own line shows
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
    private val scroll: ObenBlende = a.findViewById(R.id.auftraege_scroll)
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

    /** „At the end“ is within one line of it (field report 2026-12-07). */
    private val schwelle = Ansicht.klein(a, "").apply { setTextAppearance(R.style.Text_Homes_Body) }.lineHeight

    /** Where he read last ([ObenBlende]'s scroll, his hand's or ours, not a layout's clamp) and where the thread's top was. */
    private var gelesenY = 0
    private var obenWar: Pair<Int, Int>? = null
    private var leer = true
    private val bilder = LinkedHashMap<String, Datei>()
    private var live: ObjectAnimator? = null

    init {
        listOf(brett, wartend, liveZeile).forEach(liste::addView)
        titel.setOnClickListener { titel.maxLines = if (titel.maxLines == 1) TITEL_GANZ else 1 }
        neue.setOnClickListener { nachUnten() }
        scroll.addOnLayoutChangeListener { _, _, oben, _, unten, _, altOben, _, altUnten -> umgelegt(unten - oben != altUnten - altOben) }
        // the thread grew or shrank (a line, the live line, a picture, his line on its way): at its end it stays at its end
        liste.addOnLayoutChangeListener { _, _, oben, _, unten, _, altOben, _, altUnten ->
            if (unten - oben != altUnten - altOben && amEnde && !scroll.beruehrt) scroll.post { nachUnten() }
        }
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            if (scroll.imLayout) return@setOnScrollChangeListener // a layout's clamp, not where he read (umgelegt puts it back)
            gelesenY = y
            val ende = Ansicht.amEnde(liste.height, y, scroll.height, schwelle)
            if (ende) neue.visibility = View.GONE
            if (ende != amEnde) {
                amEnde = ende
                liveHalten()
                kopf()
            }
        }
    }

    /**
     * The thread was laid out again. At its end it stays at its end (the keyboard, a growing field, the live line).
     * Further up, what he reads stays where it is: the head folding above ([kopf]) moves the thread's top, so the text
     * moves back by as much — else the window's own clamp took him to the end and the brief unfolding again pushed
     * him there for good (the field report 2026-12-07: „springt … ganz nach unten“).
     */
    private fun umgelegt(hoeher: Boolean) {
        val oben = IntArray(2).also(scroll::getLocationInWindow)[1]
        val war = obenWar
        val verschoben = if (war != null && war.second == oben + scroll.height) oben - war.first else 0 // the top moved, the bottom stayed
        obenWar = oben to oben + scroll.height
        when {
            amEnde -> if (hoeher) scroll.post { nachUnten() }
            verschoben != 0 || scroll.scrollY != gelesenY -> scroll.scrollTo(0, gelesenY + verschoben)
        }
    }

    /** Another card: nothing of the last one stays on screen. */
    fun leeren() {
        gezeigt = null
        gezeichnet = emptyList()
        ausstehend.clear()
        amEnde = true
        obenWar = null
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

    /** The brief under the head, unless the keyboard is open or he reads further up; at the end to the end. */
    fun kopf() {
        briefSichtbar()
        if (amEnde && !scroll.beruehrt) scroll.post { nachUnten() }
    }

    private fun briefSichtbar() {
        val k = gezeigt?.karte
        brief.sichtbar(leer || k == null || Ansicht.kopfKlein(a.tastatur, amEnde))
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
        val vorher = if (andere) emptyList() else gezeichnet
        val geaendert = eintraege != vorher
        if (geaendert) verlaufZeichnen(v.karte.id, vorher, eintraege)
        val neu = eintraege.map(Ansicht::schluessel).minus(vorher.map(Ansicht::schluessel).toSet()).size
        gezeichnet = eintraege
        if (ausstehend.removeAll { !it.sendet && it.fehler == null && Ansicht.angekommen(it, eintraege) }) wartendZeichnen()
        liveZeigen(v)
        liveHalten()
        uebernehmenZeichnen(v.karte, eintraege)
        eingabe.wahl(Ansicht.wahl(Verlauf(v.karte, eintraege)))
        eingabe.los(v.karte)
        eingabe.karte(v.karte)
        eingabeZeigen()
        briefSichtbar()
        folgen(andere, geaendert, neu > 0 && !andere)
    }

    /** The thread's bubbles as [neu] says: a line as it was stays the same view, untouched; only a new or changed one
     *  is drawn, in its place, and one gone is taken out. Nothing changed: nothing is touched. */
    private fun verlaufZeichnen(id: String, alt: List<Eintrag>, neu: List<Eintrag>) {
        val views = (0 until brett.childCount).map(brett::getChildAt)
        val soll = Ansicht.behalten(alt, neu).mapIndexed { i, j -> j?.let(views::getOrNull) ?: blase(id, neu, i) }
        soll.forEachIndexed { i, v ->
            if (brett.getChildAt(i) === v) return@forEachIndexed
            brett.removeView(v)
            brett.addView(v, i)
        }
        while (brett.childCount > soll.size) brett.removeViewAt(soll.size)
    }

    /** After drawing: a card just opened, or the thread changed while he is at its end (or his hand is not on it): to the
     *  end. Further up — or while he scrolls — he stays, „↓ Neu“ for new lines. The live line alone moves nothing. */
    private fun folgen(andere: Boolean, geaendert: Boolean, neueZeilen: Boolean) {
        val y = zielY
        zielY = null
        when {
            y != null -> scroll.post { scroll.scrollTo(0, y) }
            andere -> kopf()
            !geaendert -> Unit
            amEnde && !scroll.beruehrt -> scroll.post { nachUnten() }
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
                        tippbar(a.getString(R.string.wort_nochmal_senden)) {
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
        }, anleitungen = k.anleitungen) { m, fertig ->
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

    /** The live line gone while he reads further up: its room stays until he is at the end, so nothing under him moves. */
    private fun liveHalten() {
        if (!liveZeile.isVisible) liveZeile.visibility = if (amEnde) View.GONE else View.INVISIBLE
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
        val breite = blasenBreite()
        val v = blaseView(e, Ansicht.wechsel(alle, i), breite)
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

/** The thread's scroller: it fades at its top only, so the last line (the live line, over the keyboard) stays whole.
 *  It says whether his hand is on it ([beruehrt]) and whether a scroll comes from its own layout ([imLayout]: the clamp
 *  when the window grows), which is not where he reads. */
class ObenBlende @JvmOverloads constructor(ctx: android.content.Context, attrs: android.util.AttributeSet? = null) : ScrollView(ctx, attrs) {
    var imLayout = false
        private set
    var beruehrt = false
        private set

    public override fun getBottomFadingEdgeStrength(): Float = 0f

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = alsLayout { super.onLayout(changed, l, t, r, b) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = alsLayout { super.onSizeChanged(w, h, oldw, oldh) }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val m = ev.actionMasked
        beruehrt = m != android.view.MotionEvent.ACTION_UP && m != android.view.MotionEvent.ACTION_CANCEL
        return super.dispatchTouchEvent(ev)
    }

    private fun alsLayout(tun: () -> Unit) {
        imLayout = true
        try {
            tun()
        } finally {
            imLayout = false
        }
    }
}
