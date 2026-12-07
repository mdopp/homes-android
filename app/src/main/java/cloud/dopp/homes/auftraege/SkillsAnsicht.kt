package cloud.dopp.homes.auftraege

import android.graphics.Typeface
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.SkillArt
import com.google.android.material.chip.ChipGroup
import kotlin.concurrent.thread

/**
 * The Skills tab of the Aufträge screen (laib ADR 0039 §6; the owner's sketch 2026-12-06, which he liked): the
 * search, the skills by Pflichten, Grundsätze and Wissen, one compact row each, and „Neuer Skill“ at the end; a tap
 * opens the skill where a card opens (beside the list unfolded, the whole screen folded — never unfolded in place).
 * The detail ends in two buttons, „Bearbeiten“ and „Ausprobieren“: each lays a card on the Auftragsbrett through
 * Homes and opens its chat. Homes and the app decide nothing: a change is a proposal in the Inbox.
 */
class SkillsAnsicht(private val a: AuftraegeActivity) {

    /** The skills as Homes said them last; null before the first answer. */
    var skills: List<Skill>? = null
        private set
    private var fehler: String? = null
    private var laedt = false
    private var geladenUm = 0L
    private val aktion = Skills.Aktion()

    private val suche: EditText = a.findViewById(R.id.skills_suche)
    private val status: TextView = a.findViewById(R.id.skills_status)
    private val liste: LinearLayout = a.findViewById(R.id.skills_liste)
    private val titel: TextView = a.findViewById(R.id.skill_titel)
    private val kopf: TextView = a.findViewById(R.id.skill_kopf)
    private val inhalt: LinearLayout = a.findViewById(R.id.skill_inhalt)
    private val detailFehler: TextView = a.findViewById(R.id.skill_fehler)
    private val bearbeiten: TextView = a.findViewById(R.id.skill_bearbeiten)
    private val ausprobieren: TextView = a.findViewById(R.id.skill_ausprobieren)
    private var neuFehler: String? = null

    init {
        suche.doAfterTextChanged { listeZeichnen() }
        status.setOnClickListener { if (fehler != null) laden(immer = true) }
        a.findViewById<View>(R.id.skill_zurueck).setOnClickListener { a.waehleSkill(null) }
        bearbeiten.setOnClickListener { gewaehlt()?.let { s -> los(bearbeiten, detailFehler, BEARBEITEN) { it.skillBearbeiten(s.name, null) } } }
        ausprobieren.setOnClickListener { gewaehlt()?.let { s -> los(ausprobieren, detailFehler, AUSPROBIEREN) { it.skillAusprobieren(s.name) } } }
    }

    /** Is a trial's „übernehmen“ on its way now (its chip, drawn again by a poll, still says „läuft …“)? */
    val uebernimmt: Boolean get() = aktion.laeuft == UEBERNEHMEN

    private fun gewaehlt(): Skill? = Skills.gewaehlt(skills, a.skillWahl)

    /** Ask Homes for the skills: when the tab first shows, after a failure on a tap, or when the list is old. */
    fun laden(immer: Boolean = false) {
        val c = a.client ?: return zeigeFehler(a.getString(R.string.auftraege_nicht_gekoppelt))
        val frisch = skills != null && SystemClock.elapsedRealtime() - geladenUm < FRISCH_MS
        if (laedt || (!immer && frisch)) return
        laedt = true
        if (skills == null) {
            fehler = null
            listeZeichnen()
        }
        thread(name = "skills") {
            val r = c.skills()
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                laedt = false
                when (r) {
                    is Antwort.Ok -> {
                        skills = r.wert
                        fehler = null
                        geladenUm = SystemClock.elapsedRealtime()
                    }
                    else -> fehler = AuftraegeActivity.satz(a, r, R.string.skills_homes_alt)
                }
                if (a.skillWahl != null && skills != null && gewaehlt() == null) a.waehleSkill(null) else a.skillsGezeigt()
            }
        }
    }

    /** The list kept from the last time ([cloud.dopp.homes.data.Vorrat]), drawn at once while Homes is asked. */
    fun ausVorrat(list: List<Skill>) {
        if (skills != null) return
        skills = list
        a.skillsGezeigt()
    }

    private fun zeigeFehler(satz: String) {
        fehler = satz
        listeZeichnen()
    }

    /** The list: its state line (loading, Homes' sentence with a retry, empty, nothing found), the groups, „Neuer Skill“. */
    fun listeZeichnen() {
        liste.removeAllViews()
        val alle = skills
        val q = suche.text?.toString().orEmpty().trim()
        val gruppen = alle?.let { Skills.gruppen(it, q) }.orEmpty()
        status.text = when {
            alle == null && fehler != null -> fehler + "\n" + a.getString(R.string.skills_nochmal)
            fehler != null -> a.getString(R.string.vorrat_alt, fehler) + "\n" + a.getString(R.string.skills_nochmal)
            alle == null -> a.getString(R.string.auftraege_laedt)
            alle.isEmpty() -> a.getString(R.string.skills_leer)
            gruppen.isEmpty() -> a.getString(R.string.skills_nichts_gefunden, q)
            else -> null
        }
        status.visibility = if (status.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        gruppen.forEach { (art, reihe) ->
            liste.addView(gruppe(art, reihe.size))
            reihe.forEach { liste.addView(zeile(it)) }
        }
        if (alle != null) liste.addView(neuZeile())
        neuFehler?.let { liste.addView(fehlerZeile(it)) }
    }

    private fun gruppe(art: String, n: Int): TextView {
        val s = when (art) {
            SkillArt.PFLICHT -> a.getString(R.string.skills_gruppe_pflicht, n)
            SkillArt.GRUNDSATZ -> a.getString(R.string.skills_gruppe_grundsatz, n)
            SkillArt.WISSEN -> a.getString(R.string.skills_gruppe_wissen, n)
            else -> a.getString(R.string.skills_gruppe_andere, Skills.gross(art), n)
        }
        return Ansicht.klein(a, s).apply {
            setTextColor(farbe(R.color.gestaltung_faint))
            val pad = a.resources.getDimensionPixelSize(R.dimen.space_xs)
            setPadding(pad, pad * 2, pad, pad / 2)
        }
    }

    /** A row (`auftrag_zeile.xml`): the title, for a Pflicht „· samstags 10:00“ quiet beside it, one line of what it does. */
    private fun zeile(s: Skill): View = LayoutInflater.from(a).inflate(R.layout.auftrag_zeile, liste, false).apply {
        val (name, wann) = Skills.zeile(s)
        val t = SpannableStringBuilder(name)
        if (wann != null) {
            val ab = t.length
            t.append(TRENNER + wann)
            t.setSpan(ForegroundColorSpan(farbe(R.color.gestaltung_muted)), ab, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            t.setSpan(RelativeSizeSpan(KLEINER), ab, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findViewById<TextView>(R.id.zeile_titel).text = t
        findViewById<TextView>(R.id.zeile_meta).text = s.beschreibung
        setBackgroundResource(if (s.name == a.skillWahl) R.drawable.row_current else Ansicht.ripple(a))
        contentDescription = s.titel
        setOnClickListener { a.waehleSkill(s.name) }
    }

    /** „+ Neuer Skill“ at the list's end: a card for the guided interview, which ends in one proposal. */
    private fun neuZeile(): TextView = Ansicht.einzeilig(a, a.getString(if (aktion.laeuft == NEU) R.string.skills_laeuft else R.string.skills_neu), R.style.Text_Homes_Body).apply {
        setTextColor(farbe(R.color.gestaltung_accent))
        val pad = a.resources.getDimensionPixelSize(R.dimen.space_xs)
        setPadding(pad, pad * 2, pad, pad * 2)
        minHeight = a.resources.getDimensionPixelSize(R.dimen.auftrag_knopf)
        setBackgroundResource(Ansicht.ripple(a))
        isEnabled = aktion.laeuft == null
        setOnClickListener { _ ->
            los(this, null, NEU) { it.skillNeu() }
        }
    }

    private fun fehlerZeile(satz: String): TextView = Ansicht.klein(a, satz).apply {
        setTextColor(farbe(R.color.gestaltung_bad))
        val pad = a.resources.getDimensionPixelSize(R.dimen.space_xs)
        setPadding(pad, 0, pad, pad)
    }

    /** The detail of the chosen skill; nothing when none is (or the list lost it). */
    fun detailZeichnen() {
        val s = gewaehlt() ?: return
        titel.text = s.titel
        kopf.text = s.kopf
        kopf.visibility = if (s.kopf.isBlank()) View.GONE else View.VISIBLE
        inhalt.removeAllViews()
        if (s.beschreibung.isNotBlank()) inhalt.addView(text(s.beschreibung, R.color.gestaltung_ink))
        Skills.stillSatz(s)?.let { inhalt.addView(text(a.getString(it), R.color.gestaltung_bad)) }
        if (s.ausloeser.isNotBlank()) {
            inhalt.addView(feld(R.string.skills_ausloeser))
            inhalt.addView(text(Skills.gross(s.ausloeser), R.color.gestaltung_ink))
        }
        inhalt.addView(feld(R.string.skills_werkzeuge))
        inhalt.addView(if (s.werkzeuge.isEmpty()) text(a.getString(R.string.skills_werkzeuge_keine), R.color.gestaltung_muted) else werkzeuge(s.werkzeuge))
        listOf(s.zuletzt, s.naechstes).filter { it.isNotBlank() }.forEach { inhalt.addView(Ansicht.klein(a, it).apply { setPadding(0, luft(), 0, 0) }) }
        if (s.text.isNotBlank()) {
            inhalt.addView(feld(R.string.skills_anweisung))
            inhalt.addView(
                text("", R.color.gestaltung_ink).apply {
                    text = Markdown.spans(s.text, farbe(R.color.gestaltung_edge), a.resources.getDimensionPixelSize(R.dimen.space_md))
                    movementMethod = LinkMovementMethod.getInstance()
                },
            )
        }
        knoepfe()
    }

    /** The two buttons and the sentence under them as the action stands: „läuft …“ on the one that runs, both held. */
    private fun knoepfe() {
        bearbeiten.text = a.getString(if (aktion.laeuft == BEARBEITEN) R.string.skills_laeuft else R.string.skills_bearbeiten)
        ausprobieren.text = a.getString(if (aktion.laeuft == AUSPROBIEREN) R.string.skills_laeuft else R.string.skills_ausprobieren)
        bearbeiten.isEnabled = aktion.laeuft == null
        ausprobieren.isEnabled = aktion.laeuft == null
        detailFehler.text = aktion.fehler?.takeIf { aktion.laeuft == null && detailFehlerSichtbar }
        detailFehler.visibility = if (detailFehler.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private var detailFehlerSichtbar = false

    /** Another skill chosen: an old refusal is not said under its buttons. */
    fun vergessen() {
        detailFehlerSichtbar = false
        neuFehler = null
    }

    /**
     * Run one button's call ([was]: which one): „läuft …“ on it at once, the others held; the new card's chat opens when
     * Homes answers, or Homes' sentence (or the timeout's) stays under it and the button is free again.
     */
    private fun los(knopf: TextView, unter: TextView?, was: String, ruf: (AuftraegeClient) -> Antwort<String>) {
        val c = a.client ?: return
        if (!aktion.starte(was)) return
        knopf.text = a.getString(R.string.skills_laeuft)
        knopf.isEnabled = false
        if (unter != null) knoepfe()
        thread(name = "skill-$was") {
            val r = ruf(c)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                val id = aktion.ende(r) { AuftraegeActivity.satz(a, it, R.string.skills_homes_alt) }
                detailFehlerSichtbar = unter != null && id == null
                neuFehler = if (unter == null) aktion.fehler else null
                knoepfe()
                listeZeichnen()
                if (id != null) a.oeffne(id)
            }
        }
    }

    /**
     * A trial's „Was davon in den Skill übernehmen?“ (under its thread, [KarteAnsicht]): a „Bearbeiten“ card with the
     * trial linked; [fertig] gets the sentence why not, null when the new card opens.
     */
    fun uebernehmen(k: Karte, knopf: TextView, fertig: (String?) -> Unit) {
        val m = k.skill ?: return
        val c = a.client ?: return
        if (!aktion.starte(UEBERNEHMEN)) return
        knopf.text = a.getString(R.string.skills_laeuft)
        knopf.isEnabled = false
        thread(name = "skill-uebernehmen") {
            val r = c.skillBearbeiten(m.name, k.id)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                val id = aktion.ende(r) { AuftraegeActivity.satz(a, it, R.string.skills_homes_alt) }
                knopf.text = a.getString(R.string.skills_uebernehmen)
                knopf.isEnabled = true
                fertig(aktion.fehler.takeIf { id == null })
                if (id != null) a.oeffne(id)
            }
        }
    }

    private fun feld(id: Int): TextView = Ansicht.klein(a, a.getString(id)).apply {
        setTextColor(farbe(R.color.gestaltung_faint))
        setPadding(0, luft() * 2, 0, 0)
    }

    private fun text(s: String, farbe: Int): TextView = TextView(a).apply {
        setTextAppearance(R.style.Text_Homes_Body)
        setTextColor(farbe(farbe))
        text = s
        setPadding(0, luft() / 2, 0, 0)
    }

    /** The allowed tools as quiet pills that wrap. */
    private fun werkzeuge(liste: List<String>): View = ChipGroup(ContextThemeWrapper(a, R.style.ThemeOverlay_Homes_Material)).apply {
        chipSpacingHorizontal = luft()
        chipSpacingVertical = luft()
        setPadding(0, luft(), 0, 0)
        liste.forEach { w ->
            addView(
                Ansicht.klein(a, w).apply {
                    typeface = Typeface.MONOSPACE
                    setTextColor(farbe(R.color.gestaltung_muted))
                    setBackgroundResource(R.drawable.werkzeug_chip)
                    setPadding(luft() + luft() / 2, luft() / 4, luft() + luft() / 2, luft() / 4)
                },
            )
        }
    }

    private fun luft() = a.resources.getDimensionPixelSize(R.dimen.bereich_abstand)

    private fun farbe(id: Int) = ContextCompat.getColor(a, id)

    private companion object {
        const val FRISCH_MS = 5L * 60 * 1000
        const val TRENNER = " · "
        const val KLEINER = 0.85f
        const val BEARBEITEN = "bearbeiten"
        const val AUSPROBIEREN = "ausprobieren"
        const val NEU = "neu"
        const val UEBERNEHMEN = "uebernehmen"
    }
}
