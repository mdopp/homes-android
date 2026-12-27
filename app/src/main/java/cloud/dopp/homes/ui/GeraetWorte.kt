package cloud.dopp.homes.ui

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.ausloeser.Ausloeser
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * The words of a robot vacuum's tile and sheet (owner 2026-12-15), as Homes' page says them. Pure but for
 * the string lookups: JVM-testable.
 */
object GeraetWorte {

    /** One of the sheet's buttons: its service, its label, its words while it runs. */
    data class Taste(val service: String, val label: Int, val laeuft: Int)

    val TASTEN = listOf(
        Taste("vacuum.start", R.string.sauger_saugen, R.string.sauger_startet),
        Taste("vacuum.pause", R.string.wort_pause, R.string.sauger_haelt_an),
        Taste("vacuum.return_to_base", R.string.sauger_zur_station, R.string.sauger_kommt_heim),
        Taste("vacuum.locate", R.string.sauger_finden, R.string.sauger_piept),
    )

    /**
     * A vacuum's tile buttons (owner 2026-12-16: „Die Karte hier sollte Knöpfe haben damit man sieht was man
     * auslöst.“): the ones Homes names by its state, in its order — Saugen, Pause, Zur Station, never Finden;
     * none for anything else or out of reach.
     */
    fun knoepfe(card: Card, now: Long = System.currentTimeMillis()): List<Taste> =
        if (card.domain != VACUUM || stumm(card, now)) emptyList() else card.saugerKnoepfe.mapNotNull { s -> TASTEN.firstOrNull { it.service == s && s != FINDEN } }

    /**
     * Whether a vacuum says nothing at [now] (owner 2026-12-17: Robert showed „lädt, 85 %“ while he stood in
     * another room): Homes said so, or the time Homes gave passed on this phone's clock, for a card not read again.
     */
    fun stumm(card: Card, now: Long = System.currentTimeMillis()): Boolean =
        card.domain == VACUUM && (card.saugerStumm || card.saugerStummAbMs?.let { now >= it } == true)

    /** Its words while it says nothing: „keine Antwort seit 10:15“, the date before today; Homes' own without a time. */
    fun stummText(ctx: Context, card: Card, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): String =
        card.saugerGemeldetMs?.let { ctx.getString(R.string.sauger_stumm_seit, seit(it, now, zone)) } ?: StartDevices.stateText(card)

    /** Since when, as Homes says it: „10:15“ today, „16.12.“ before. */
    fun seit(ms: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        fun tag(t: Long) = Calendar.getInstance(zone, Locale.GERMANY).apply { timeInMillis = t }
        val d = tag(ms)
        val n = tag(now)
        return if (d.get(Calendar.YEAR) == n.get(Calendar.YEAR) && d.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)) {
            String.format(Locale.GERMANY, "%02d:%02d", d.get(Calendar.HOUR_OF_DAY), d.get(Calendar.MINUTE))
        } else {
            String.format(Locale.GERMANY, "%02d.%02d.", d.get(Calendar.DAY_OF_MONTH), d.get(Calendar.MONTH) + 1)
        }
    }

    /** What is left of an offer, counting down: „1:30“. */
    fun rest(ms: Long): String {
        val s = (ms + 999) / 1_000
        return String.format(Locale.GERMANY, "%d:%02d", s / 60, s % 60)
    }

    /** How long until the next of [cards] turns silent at [now]; null when none will. */
    fun naechsteStille(cards: List<Card>, now: Long): Long? =
        cards.filter { it.domain == VACUUM && !stumm(it, now) }.mapNotNull { it.saugerStummAbMs?.minus(now) }.minOrNull()

    private const val FINDEN = "vacuum.locate"
    private const val VACUUM = "vacuum"

    /** When: „heute 07:30“, „gestern 21:30“, else „14.12., 09:00“, as the triggers say it (works from API 23). */
    fun wann(ms: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String = Ausloeser.wann(ms, now, zone)

    /** An automation's line under its name: „ausgeschaltet · zuletzt heute 07:30“, „noch nie gelaufen“, „nicht erreichbar“. */
    fun detail(ctx: Context, a: Automation, now: Long): String {
        if (a.weg) return ctx.getString(R.string.wort_nicht_erreichbar)
        val lief = a.zuletztMs?.let { ctx.getString(R.string.auto_zuletzt, wann(it, now)) } ?: ctx.getString(R.string.auto_nie)
        return if (a.an) lief else ctx.getString(R.string.wort_ausgeschaltet) + " · " + lief
    }
}
