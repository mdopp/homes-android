package cloud.dopp.homes.ui

import android.content.Context
import androidx.core.content.edit
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.zeile.Weg

/**
 * „Jetzt“ on the start screen (the owner, 2026-11-27: „nothing hidden; every
 * area speaks only as loud as it matters now“): at most two hints, only while
 * something wants attention, each with × — dismissed until it changes — and
 * each also reachable in its own area. Today a device whose own words say it
 * wants care (a printer's „Papier leer“, a lost device) and a backup part
 * gone quiet for more than two days. No hint: the section is not there.
 * What a device needs is Homes' word for it (its card's `achtung`).
 *
 * Pure but for the dismissed store: what wants attention is decided from what
 * the app already has, the favourites and the backup's own memory.
 */
object Jetzt {

    /** One hint: its [id] (stable per thing), [stand] (what it says now: a new one shows again), its line, where it leads. */
    data class Hinweis(val id: String, val stand: String, val text: String, val ziel: Ziel)

    /** Where a hint leads: a device's page on Homes, the backup's screen, or asking to change contacts. */
    sealed class Ziel {
        data class Seite(val page: String?) : Ziel()
        object Sicherung : Ziel()
        object KontakteErlauben : Ziel()
        object Zuhause : Ziel()
    }

    /** A device's hints: put away by their words, for the notification too ([Weg]). */
    private const val GERAET = "geraet:"

    /** How many hints at most. */
    private const val HOECHSTENS = 2

    /** A backup part quiet longer than this is overdue. */
    private const val UEBERFAELLIG_MS = 2L * 24 * 60 * 60 * 1000

    /** Wants attention: Homes says why (its card's `achtung`, homes-android#290). */
    private fun achtung(card: Card): Boolean = card.achtung != null

    /** The favourites as the start screen orders them: what wants attention, then what is on, then the rest; each group in Homes' order. */
    fun ordnen(cards: List<Card>): List<Card> = cards.sortedBy { c ->
        when {
            achtung(c) -> 0
            c.isOn -> 1
            else -> 2
        }
    }

    /** A device's hint: its name and its words. */
    fun geraet(card: Card): Hinweis? {
        if (!achtung(card)) return null
        val was = card.achtung ?: return null
        return Hinweis(GERAET + card.entityId, was, "${card.name}: $was", Ziel.Seite(card.page))
    }

    /** A backup part's hint: configured, last sent at [zuletzt], quiet for more than two days before [jetzt]. */
    fun sicherung(quelle: Quelle, name: String, zuletzt: Long?, jetzt: Long): Hinweis? {
        val z = zuletzt ?: return null
        if (jetzt - z <= UEBERFAELLIG_MS) return null
        val tage = ((jetzt - z) / (24L * 60 * 60 * 1000)).toInt()
        return Hinweis("sicherung:" + quelle.wire, z.toString(), "$name: zuletzt vor $tage Tagen gesichert", Ziel.Sicherung)
    }

    /**
     * Taken corrections that cannot be written for want of the contacts' permission (field bug
     * 2026-11-29): one line whose tap asks for it; [n] of them, a new count shows again.
     */
    fun korrekturen(n: Int, text: String): Hinweis? =
        if (n > 0) Hinweis("korrektur:erlaubnis", n.toString(), text, Ziel.KontakteErlauben) else null

    /** „Meine Dateien zu Hause“ came on by itself (owner 2026-12-22): one line, once, that leads to its switch. */
    fun zuhause(neu: Boolean, text: String): Hinweis? = if (neu) Hinweis("zuhause", "neu", text, Ziel.Zuhause) else null

    /** The hints to show: not dismissed in what they say now, at most [HOECHSTENS], devices first. */
    fun zeigen(alle: List<Hinweis>, weg: Map<String, String>): List<Hinweis> =
        alle.filter { weg[it.id] != it.stand }.take(HOECHSTENS)

    // --- the dismissed ones ---------------------------------------------------------------

    private const val PREFS = "start_jetzt"

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** What was dismissed: each hint's id with what it said then; the devices' are [Weg]'s. */
    fun weg(ctx: Context): Map<String, String> = p(ctx).all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.filterNot { it.first.startsWith(GERAET) }.toMap()

    /** × on [h]: gone until it says something else. */
    fun wegtun(ctx: Context, h: Hinweis) = if (h.id.startsWith(GERAET)) Weg.tun(ctx, h.text) else p(ctx).edit { putString(h.id, h.stand) }

}
