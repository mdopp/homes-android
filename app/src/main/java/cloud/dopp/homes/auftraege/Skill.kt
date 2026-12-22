package cloud.dopp.homes.auftraege

import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.SkillArt
import cloud.dopp.homes.data.Napi.SkillJson
import cloud.dopp.homes.data.Napi.SkillMarkeJson
import org.json.JSONObject
import java.util.Locale

/**
 * One skill of the box, as Homes says it (laib ADR 0039 §6; homes `GET /napi/skills`): Laib's Pflichten, the box's
 * own, the Werkstatt's Grundsätze. Every word is Homes': [ausloeser] („samstags 10:00“), [kopf] („Pflicht · samstags
 * 10:00 · Hand: ops“), [zuletzt] and [naechstes] (empty when Homes knows none). [text] is the instruction, Markdown.
 */
data class Skill(
    val name: String,
    val titel: String,
    val beschreibung: String,
    val art: String,
    val quelle: String = "",
    val hand: String = "",
    val ausloeser: String = "",
    val kopf: String = "",
    val werkzeuge: List<String> = emptyList(),
    val text: String = "",
    val status: String = "",
    val zuletzt: String = "",
    val naechstes: String = "",
)

/** What a card made from a skill says of it: which skill, and whether it is a trial („Probe“, nothing it proposes applies). */
data class SkillMarke(val name: String, val titel: String, val probe: Boolean)

/**
 * The Skills tab's rules (the owner's sketch, 2026-12-06), plain so a test holds them: the search, the groups, and
 * one action's states. What a skill is and does is Laib's; the app shows it, and an edit or a trial is a card.
 */
object Skills {

    /** The groups in their order; a skill of an [art] Homes adds later comes after them, under its own word. */
    val ARTEN = listOf(SkillArt.PFLICHT, SkillArt.GRUNDSATZ, SkillArt.WISSEN)

    /** Does [s] match what he typed: every word of [suche] in its title, name or description, any case. */
    fun passt(s: Skill, suche: String): Boolean {
        val worte = suche.lowercase(Locale.GERMANY).split(' ').filter { it.isNotBlank() }
        val heu = "${s.titel} ${s.name} ${s.beschreibung}".lowercase(Locale.GERMANY)
        return worte.all { heu.contains(it) }
    }

    /** The list as the tab draws it: the skills matching [suche], by [art][ARTEN] in Homes' order, empty groups left out. */
    fun gruppen(skills: List<Skill>, suche: String): List<Pair<String, List<Skill>>> {
        val treffer = skills.filter { passt(it, suche) }
        val arten = ARTEN + treffer.map { it.art }.filter { it !in ARTEN }.distinct()
        return arten.map { art -> art to treffer.filter { it.art == art } }.filter { it.second.isNotEmpty() }
    }

    /** The row's first line: the title, and for a Pflicht when it runs. */
    fun zeile(s: Skill): Pair<String, String?> = s.titel to s.ausloeser.takeIf { s.art == SkillArt.PFLICHT && it.isNotBlank() }

    /** The selected skill, if the list (after a reload) still has it. */
    fun gewaehlt(skills: List<Skill>?, name: String?): Skill? = skills?.firstOrNull { it.name == name }

    /** „samstags 10:00“ → „Samstags 10:00“, the detail's Auslöser. */
    fun gross(s: String): String = s.replaceFirstChar { it.titlecase(Locale.GERMANY) }

    /** A skill Laib does not run now says so in its detail: the string's id, null while it runs. */
    fun stillSatz(s: Skill): Int? = when (s.status) {
        Napi.SKILL_RUHT -> R.string.skills_ruht
        VERWEIGERT -> R.string.skills_verweigert
        else -> null
    }

    private const val VERWEIGERT = "verweigert"

    /** A trial's card offers „Was davon in den Skill übernehmen?“ once its worker has said something. */
    fun uebernehmenZeigen(k: Karte?, eintraege: List<Eintrag>): Boolean =
        k?.skill?.probe == true && eintraege.any { it.von != Ansicht.VON_DU && it.text.isNotBlank() }

    /**
     * One button's way (Bearbeiten, Ausprobieren, Neuer Skill, Übernehmen): idle, running („läuft …“ on the button,
     * no second tap), then done (the new card's id: it opens) or failed — Homes' sentence or the timeout's, said
     * under the button, which is free again.
     */
    class Aktion {
        /** The button that runs now; null when idle. */
        var laeuft: String? = null
            private set

        /** Why the last one did not work, in words; null when it worked or nothing ran. */
        var fehler: String? = null
            private set

        /** Start [was]; false while another runs (the tap is not taken twice). */
        fun starte(was: String): Boolean {
            if (laeuft != null) return false
            laeuft = was
            fehler = null
            return true
        }

        /** What came back: the card's id to open, or null with [fehler] said in [satz]'s words. */
        fun ende(r: Antwort<String>, satz: (Antwort<*>) -> String): String? {
            laeuft = null
            return when (r) {
                is Antwort.Ok -> r.wert
                else -> {
                    fehler = satz(r)
                    null
                }
            }
        }
    }

    /** `{skills: […]}`: a skill without a name is left out; any other field missing is empty. */
    fun skillsAus(o: JSONObject?): List<Skill>? {
        val list = o?.optJSONArray(SkillJson.SKILLS) ?: return null
        return (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::skillAus) }
    }

    private fun skillAus(o: JSONObject): Skill? {
        val name = HomesHttp.text(o, SkillJson.NAME) ?: return null
        val werkzeuge = o.optJSONArray(SkillJson.WERKZEUGE)
        fun t(key: String) = HomesHttp.text(o, key).orEmpty()
        return Skill(
            name = name,
            titel = HomesHttp.text(o, SkillJson.TITEL) ?: gross(name),
            beschreibung = t(SkillJson.BESCHREIBUNG),
            art = HomesHttp.text(o, SkillJson.ART) ?: SkillArt.PFLICHT,
            quelle = t(SkillJson.QUELLE),
            hand = t(SkillJson.HAND),
            ausloeser = t(SkillJson.AUSLOESER),
            kopf = t(SkillJson.KOPF),
            werkzeuge = werkzeuge?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
            text = t(SkillJson.TEXT),
            status = t(SkillJson.STATUS),
            zuletzt = t(SkillJson.ZULETZT),
            naechstes = t(SkillJson.NAECHSTES),
        )
    }

    /** A card's `skill`; none without a name. */
    fun markeAus(o: JSONObject?): SkillMarke? {
        val name = o?.let { HomesHttp.text(it, SkillMarkeJson.NAME) } ?: return null
        return SkillMarke(name, HomesHttp.text(o, SkillMarkeJson.TITEL) ?: gross(name), o.optBoolean(SkillMarkeJson.PROBE, false))
    }
}
