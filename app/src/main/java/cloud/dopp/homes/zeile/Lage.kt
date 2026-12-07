package cloud.dopp.homes.zeile

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.LageJson
import cloud.dopp.homes.verbindung.Zustand
import cloud.dopp.homes.widget.DeviceShortcuts
import org.json.JSONArray
import org.json.JSONObject

/**
 * What matters now for the phone's person, as Homes says it (`GET /napi/jetzt`; the owner, 2026-12-07, on the
 * permanent notification: „Das kann mehr oder?“): what is broken ([kaputt]), what waits for an admin ([wartet]; null
 * for everyone else, who never sees the Inbox nor the Aufträge), today's facts ([fakten]), and the first favourite a
 * tap switches ([schalter]). [Was] decides from it what the notification says; pure but for the words.
 */
data class Lage(
    val gut: Boolean,
    val kaputt: List<Zeile>,
    val wartet: Wartet?,
    val fakten: List<Zeile>,
    val schalter: Schalter?,
) {
    /** One line: its kind (geraet, box, muell, kalender, auftrag, energie), its words, the Homes page or the card a tap opens. */
    data class Zeile(val art: String, val text: String, val seite: String?, val id: String?)

    /** What waits for an admin: Laib's Inbox entries, the cards that ask, the Inbox's address. */
    data class Wartet(val entscheidungen: Int, val fragen: Int, val inbox: String?) {
        val zahl: Int get() = entscheidungen + fragen
    }

    /** A lamp or a switch of the person's favourites, and whether it is on. */
    data class Schalter(val entityId: String, val name: String, val an: Boolean)

    companion object {
        /** Before Homes answered once: nothing known, nothing claimed. */
        val LEER = Lage(gut = false, kaputt = emptyList(), wartet = null, fakten = emptyList(), schalter = null)

        /** Homes' answer, or null for one that is no answer. Never throws. */
        @Suppress("SwallowedException", "TooGenericExceptionCaught") // a broken answer is none
        fun aus(json: String?): Lage? = try {
            val o = JSONObject(json.orEmpty())
            Lage(
                gut = o.optBoolean(LageJson.GUT),
                kaputt = zeilen(o.optJSONArray(LageJson.KAPUTT)),
                wartet = o.optJSONObject(LageJson.WARTET)?.let {
                    Wartet(it.optInt(LageJson.ENTSCHEIDUNGEN), it.optInt(LageJson.FRAGEN), it.optString(LageJson.INBOX).ifBlank { null })
                },
                fakten = zeilen(o.optJSONArray(LageJson.FAKTEN)),
                schalter = o.optJSONObject(LageJson.SCHALTER)?.let {
                    val id = it.optString(LageJson.ENTITY_ID)
                    if (id.isBlank()) null else Schalter(id, it.optString(LageJson.NAME).ifBlank { id }, it.optBoolean(LageJson.AN))
                },
            )
        } catch (e: Exception) {
            null
        }

        private fun zeilen(a: JSONArray?): List<Zeile> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            val z = a?.optJSONObject(i) ?: return@mapNotNull null
            val text = z.optString(LageJson.TEXT).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Zeile(z.optString(LageJson.ART), text, z.optString(LageJson.SEITE).ifBlank { null }, z.optString(LageJson.ID).ifBlank { null })
        }
    }
}

/**
 * What the notification says, from a [Lage] and the line to Homes ([Zustand]): the title is the most important thing
 * now — the line broken, then something broken, then what waits for him, else the claim („Deinem Zuhause geht es
 * gut.“ only while Homes says so); the text one or two of the [zeilen], the expanded view up to four; the tap leads to
 * the title's place ([ziel]); at most three [Knopf]s; the [zahl] on the icon; and the lock screen's [oeffentlich] line.
 */
class Was(private val ctx: Context, private val lage: Lage, private val zustand: Zustand?, private val sprechen: Boolean) {

    /** Where a tap leads. */
    sealed class Ziel {
        object App : Ziel()
        data class Seite(val seite: String) : Ziel()
        data class Inbox(val url: String) : Ziel()
        data class Auftraege(val id: String?) : Ziel()
    }

    /** A button of the notification. */
    sealed class Knopf {
        object Sprechen : Knopf()
        data class Inbox(val url: String) : Knopf()
        object Auftraege : Knopf()
        data class Schalten(val s: Lage.Schalter) : Knopf()
    }

    private val leitung: Zustand? = zustand?.takeIf { it.alt }
    private val wartet: Lage.Wartet? = lage.wartet?.takeIf { it.zahl > 0 }

    /** The badge's number: what waits for him; 0 hides it. */
    val zahl: Int get() = lage.wartet?.zahl ?: 0

    val titel: String
        get() = when {
            leitung != null -> ctx.getString(leitung.text)
            lage.kaputt.isNotEmpty() -> lage.kaputt.first().text
            wartet != null -> wartetSatz(wartet)
            else -> ctx.getString(if (lage.gut) R.string.home_claim_gut else R.string.home_claim)
        }

    /** The lines under the title, most important first: what else is broken, what waits (unless it is the title), the facts. */
    val zeilen: List<String>
        get() {
            val kaputt = lage.kaputt.drop(if (leitung == null) 1 else 0).map { it.text }
            val warten = listOfNotNull(wartet?.takeIf { leitung != null || lage.kaputt.isNotEmpty() }?.let(::wartetSatz))
            return (kaputt + warten + lage.fakten.map { it.text }).take(HOECHSTENS)
        }

    /** The collapsed text: one or two lines; null while nothing more is known than the line to Homes says. */
    val text: String?
        get() = zeilen.take(KURZ).joinToString(" · ").ifEmpty {
            zustand?.takeIf { it != Zustand.LIVE && it != leitung }?.let { ctx.getString(it.text) }
        }

    /** The tap: the broken thing's page, the Inbox, the Aufträge, else the app. */
    val ziel: Ziel
        get() {
            val erst = lage.kaputt.firstOrNull()
            return when {
                leitung != null -> Ziel.App
                erst != null -> erst.seite?.let { Ziel.Seite(it) } ?: Ziel.App
                wartet != null && wartet.entscheidungen > 0 && wartet.inbox != null -> Ziel.Inbox(wartet.inbox)
                wartet != null -> Ziel.Auftraege(null)
                else -> Ziel.App
            }
        }

    /** At most three: Sprechen while Homes offers it, then the Inbox and the Aufträge while they wait, else his first lamp. */
    val knoepfe: List<Knopf>
        get() {
            val out = mutableListOf<Knopf>()
            if (sprechen) out += Knopf.Sprechen
            val inbox = wartet?.inbox
            if (wartet != null && wartet.entscheidungen > 0 && inbox != null) out += Knopf.Inbox(inbox)
            if (wartet != null && wartet.fragen > 0) out += Knopf.Auftraege
            val s = lage.schalter
            if (wartet == null && s != null && DeviceShortcuts.actsDirectly(DeviceShortcuts.domainOf(s.entityId))) out += Knopf.Schalten(s)
            return out.take(KNOEPFE)
        }

    /** The lock screen's line, nothing private: how many wait, that something needs a look, else the claim. */
    val oeffentlich: String
        get() = when {
            zahl > 0 -> ctx.resources.getQuantityString(R.plurals.zeile_warten, zahl, zahl)
            leitung != null || lage.kaputt.isNotEmpty() -> ctx.getString(R.string.zeile_blick)
            else -> ctx.getString(if (lage.gut) R.string.home_claim_gut else R.string.home_claim)
        }

    /** A lamp's button: „Küche aus“ while it is on, „Küche an“ while it is off. */
    fun schaltenWort(s: Lage.Schalter): String = ctx.getString(if (s.an) R.string.zeile_schalter_aus else R.string.zeile_schalter_an, s.name)

    /** „2 Entscheidungen · 1 Auftrag fragt dich“. */
    private fun wartetSatz(w: Lage.Wartet): String = listOfNotNull(
        w.entscheidungen.takeIf { it > 0 }?.let { ctx.resources.getQuantityString(R.plurals.zeile_entscheidungen, it, it) },
        w.fragen.takeIf { it > 0 }?.let { ctx.resources.getQuantityString(R.plurals.zeile_fragen, it, it) },
    ).joinToString(" · ")

    companion object {
        private const val HOECHSTENS = 4
        private const val KURZ = 2
        private const val KNOEPFE = 3
    }
}
