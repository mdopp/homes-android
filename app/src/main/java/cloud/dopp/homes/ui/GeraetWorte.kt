package cloud.dopp.homes.ui

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.data.Card
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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

    /** What a tap on [card]'s tile calls: a vacuum's Homes-named service; null for anything else, or out of reach. */
    fun tippen(card: Card): String? = card.saugerTippen?.takeIf { card.domain == "vacuum" && it in TASTEN.map(Taste::service) }

    /** The tile's words while its tap runs: „startet …“, „fährt heim …“, or the lamps' „schaltet …“. */
    fun laeuft(card: Card): Int = TASTEN.firstOrNull { it.service == tippen(card) }?.laeuft ?: R.string.home_device_switching

    /** When, as Homes says it: „heute 07:30“, „gestern 21:30“, else „14.12. 09:00“. */
    fun wann(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(ms).atZone(zone)
        val tag = LocalDate.ofInstant(Instant.ofEpochMilli(now), zone)
        val uhr = at.format(DateTimeFormatter.ofPattern("HH:mm"))
        return when (at.toLocalDate()) {
            tag -> "heute $uhr"
            tag.minusDays(1) -> "gestern $uhr"
            else -> at.format(DateTimeFormatter.ofPattern("dd.MM.")) + " " + uhr
        }
    }

    /** An automation's line under its name: „ausgeschaltet · zuletzt heute 07:30“, „noch nie gelaufen“, „nicht erreichbar“. */
    fun detail(ctx: Context, a: Automation, now: Long): String {
        if (a.weg) return ctx.getString(R.string.auto_weg)
        val lief = a.zuletztMs?.let { ctx.getString(R.string.auto_zuletzt, wann(it, now)) } ?: ctx.getString(R.string.auto_nie)
        return if (a.an) lief else ctx.getString(R.string.auto_aus) + " · " + lief
    }
}
