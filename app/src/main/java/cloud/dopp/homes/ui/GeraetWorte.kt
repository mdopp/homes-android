package cloud.dopp.homes.ui

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.ausloeser.Ausloeser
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
        Taste("vacuum.pause", R.string.sauger_pause, R.string.sauger_haelt_an),
        Taste("vacuum.return_to_base", R.string.sauger_zur_station, R.string.sauger_kommt_heim),
        Taste("vacuum.locate", R.string.sauger_finden, R.string.sauger_piept),
    )

    /**
     * A vacuum's tile buttons (owner 2026-12-16: „Die Karte hier sollte Knöpfe haben damit man sieht was man
     * auslöst.“): the ones Homes names by its state, in its order — Saugen, Pause, Zur Station, never Finden;
     * none for anything else or out of reach.
     */
    fun knoepfe(card: Card): List<Taste> =
        if (card.domain != "vacuum") emptyList() else card.saugerKnoepfe.mapNotNull { s -> TASTEN.firstOrNull { it.service == s && s != FINDEN } }

    private const val FINDEN = "vacuum.locate"

    /** When: „heute 07:30“, „gestern 21:30“, else „14.12., 09:00“, as the triggers say it (works from API 23). */
    fun wann(ms: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String = Ausloeser.wann(ms, now, zone)

    /** An automation's line under its name: „ausgeschaltet · zuletzt heute 07:30“, „noch nie gelaufen“, „nicht erreichbar“. */
    fun detail(ctx: Context, a: Automation, now: Long): String {
        if (a.weg) return ctx.getString(R.string.auto_weg)
        val lief = a.zuletztMs?.let { ctx.getString(R.string.auto_zuletzt, wann(it, now)) } ?: ctx.getString(R.string.auto_nie)
        return if (a.an) lief else ctx.getString(R.string.auto_aus) + " · " + lief
    }
}
