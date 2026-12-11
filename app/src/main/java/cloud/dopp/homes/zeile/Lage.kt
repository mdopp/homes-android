package cloud.dopp.homes.zeile

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.LageJson
import cloud.dopp.homes.verbindung.Zustand
import org.json.JSONArray
import org.json.JSONObject

/**
 * What matters now for the phone's person, as Homes says it (`GET /napi/jetzt`; the owner, 2026-12-10: „Da sollte
 * doch auch schon lange … etwas anderes stehen“): at most three lines Homes has ranked ([zeilen]) — das Wichtigste,
 * what the Werkstatt does, the house — and what waits for an admin ([wartet]; null for everyone else, who never sees
 * the Inbox nor the Aufträge). Never the calendar („es ist kein Kalender!“). [Was] decides from it what the
 * notification says; pure but for the words. [bekannt] is false before Homes answered once.
 */
data class Lage(
    val gut: Boolean,
    val zeilen: List<Zeile>,
    val wartet: Wartet?,
    val bekannt: Boolean = true,
) {
    /** One line: its kind (geraet, offen, box, wartet, auftrag, an), its words, the page or address a tap opens, a card's id. */
    data class Zeile(val art: String, val text: String, val seite: String?, val id: String?) {
        /** Something needs a look: a device, a window open, the box. */
        val wichtig: Boolean get() = art in WICHTIG
    }

    /**
     * What waits for an admin, Homes' one count (homes internal/warten; owner 2026-12-11: „Ein Frontend muss immer
     * konsistent sein!“): [anzahl] the badge's number, [satz] its parts in words, [liste] Homes' page with exactly those
     * items. A Homes before it sends only [entscheidungen] and [fragen]: their sum is the number then.
     */
    data class Wartet(
        val entscheidungen: Int,
        val fragen: Int,
        val inbox: String?,
        val anzahl: Int? = null,
        val satz: String? = null,
        val liste: String? = null,
    ) {
        val zahl: Int get() = anzahl ?: (entscheidungen + fragen)
    }

    companion object {
        /** Before Homes answered once: nothing known, nothing claimed. */
        val LEER = Lage(gut = false, zeilen = emptyList(), wartet = null, bekannt = false)

        private val WICHTIG = setOf("geraet", "offen", "box")

        /** At most this many lines, as Homes sends them. */
        private const val HOECHSTENS = 3

        /** Homes' answer, or null for one that is no answer (an older Homes' shape without zeilen too). Never throws. */
        @Suppress("SwallowedException", "TooGenericExceptionCaught") // a broken answer is none
        fun aus(json: String?): Lage? = try {
            val o = JSONObject(json.orEmpty())
            Lage(
                gut = o.optBoolean(LageJson.GUT),
                zeilen = zeilen(o.getJSONArray(LageJson.ZEILEN)),
                wartet = o.optJSONObject(LageJson.WARTET)?.let {
                    Wartet(
                        it.optInt(LageJson.ENTSCHEIDUNGEN), it.optInt(LageJson.FRAGEN), it.optString(LageJson.INBOX).ifBlank { null },
                        anzahl = if (it.has(LageJson.ANZAHL)) it.optInt(LageJson.ANZAHL) else null,
                        satz = it.optString(LageJson.SATZ).ifBlank { null },
                        liste = it.optString(LageJson.LISTE).takeIf { l -> l.startsWith("/") },
                    )
                },
            )
        } catch (e: Exception) {
            null
        }

        private fun zeilen(a: JSONArray): List<Zeile> = (0 until a.length()).mapNotNull { i ->
            val z = a.optJSONObject(i) ?: return@mapNotNull null
            val text = z.optString(LageJson.TEXT).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Zeile(z.optString(LageJson.ART), text, z.optString(LageJson.SEITE).ifBlank { null }, z.optString(LageJson.ID).ifBlank { null })
        }.take(HOECHSTENS)
    }
}

/**
 * What the notification says, from a [Lage] and the line to Homes ([Zustand]): the title is Homes' first line — or the
 * line to Homes while it is broken —, the text the others, one under the other when expanded; „Alles ruhig“ while
 * nothing matters, never filler. The tap leads to the title's place ([ziel]), the [zahl] goes on the icon, and the
 * lock screen gets [oeffentlich], which names nothing private.
 */
class Was(private val ctx: Context, private val lage: Lage, private val zustand: Zustand?) {

    /** Where a tap leads. */
    sealed class Ziel {
        object App : Ziel()
        data class Seite(val seite: String) : Ziel()
        data class Inbox(val url: String) : Ziel()
        data class Auftraege(val id: String?) : Ziel()
    }

    private val leitung: Zustand? = zustand?.takeIf { it.alt }

    /** The badge's number: what waits for him; 0 hides it. */
    val zahl: Int get() = lage.wartet?.zahl ?: 0

    val titel: String
        get() = when {
            leitung != null -> ctx.getString(leitung.text)
            !lage.bekannt -> ctx.getString(R.string.home_claim)
            else -> lage.zeilen.firstOrNull()?.text ?: ctx.getString(R.string.zeile_ruhig)
        }

    /** The lines under the title: Homes' others; all of them while the line to Homes is the title. */
    val zeilen: List<String>
        get() = lage.zeilen.drop(if (leitung == null) 1 else 0).map { it.text }

    /** The collapsed text: the lines on one; null while nothing more is known than the line to Homes says. */
    val text: String?
        get() = zeilen.joinToString(" · ").ifEmpty {
            zustand?.takeIf { it != Zustand.LIVE && it != leitung }?.let { ctx.getString(it.text) }
        }

    /** The tap: the first line's place — a page, Laib's Inbox, the Aufträge or a card — else the app. */
    val ziel: Ziel
        get() {
            val z = lage.zeilen.firstOrNull()
            return when {
                leitung != null || z == null -> Ziel.App
                z.art == ART_AUFTRAG -> Ziel.Auftraege(z.id)
                z.seite?.startsWith("https://") == true -> Ziel.Inbox(z.seite)
                z.seite != null -> Ziel.Seite(z.seite)
                z.art == ART_WARTET -> Ziel.Auftraege(null)
                else -> Ziel.App
            }
        }

    /** The badge's tap: Homes' list of exactly what it counts; from a Homes before it, the Inbox or the Aufträge. */
    val zahlZiel: Ziel
        get() {
            val w = lage.wartet
            val inbox = w?.inbox
            return when {
                w?.liste != null -> Ziel.Seite(w.liste)
                w != null && w.entscheidungen > 0 && inbox != null -> Ziel.Inbox(inbox)
                else -> Ziel.Auftraege(null)
            }
        }

    /** The lock screen's line, nothing private: that something needs a look, how many wait, else calm. */
    val oeffentlich: String
        get() = when {
            leitung != null || lage.zeilen.any { it.wichtig } -> ctx.getString(R.string.zeile_blick)
            zahl > 0 -> ctx.resources.getQuantityString(R.plurals.zeile_warten, zahl, zahl)
            lage.bekannt && lage.zeilen.isEmpty() -> ctx.getString(R.string.zeile_ruhig)
            else -> ctx.getString(R.string.home_claim)
        }

    private companion object {
        const val ART_AUFTRAG = "auftrag"
        const val ART_WARTET = "wartet"
    }
}
