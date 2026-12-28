package cloud.dopp.homes.hoeren.player

import android.app.Activity
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.hoeren.musik.LiedBlatt
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import java.util.concurrent.ExecutorService

/**
 * „Wo soll es spielen?“ for [s]: this phone (as [handy] calls it; null: not to be chosen), the speakers with what would
 * give way there, and for an admin the party below them (owner 2026-12-27). It plays on [dort] now; [wahl] hears what
 * else was chosen, null for the phone.
 */
class BoxenBlatt(
    private val a: Activity, private val wiedergabe: Wiedergabe, private val s: Stueck, private val dort: Box?,
    private val handy: String? = a.getString(R.string.dieses_handy), private val hinten: ExecutorService? = null, private val wahl: (Box?) -> Unit,
) {
    /** It plays on the phone already, not nowhere yet. */
    private val schonHier = dort == null && handy == a.getString(R.string.dieses_handy)
    private val blatt = LiedBlatt(a, a.getString(R.string.boxen_wo), a.getString(R.string.boxen_sucht))

    init {
        val bekannt = wiedergabe.bekannte(s)
        zeigen(bekannt.ifEmpty { listOfNotNull(dort) }) // what is known, and the way back to the phone, do not wait for the list
        if (bekannt.isNotEmpty()) blatt.sagen(s.titel)
        blatt.dialog.show()
        wiedergabe.boxen(s) { r ->
            if (!blatt.dialog.isShowing) return@boxen
            if (r is Antwort.Ok && r.wert != bekannt) zeigen(r.wert) // no row moves under a finger
            blatt.sagen(
                when {
                    r !is Antwort.Ok -> Abgleich.warum(a, r)
                    r.wert.isEmpty() -> a.getString(R.string.hoeren_keine_box)
                    else -> s.titel
                },
            )
        }
    }

    private fun zeigen(boxen: List<Box>) {
        val hier = a.getString(R.string.boxen_hier)
        blatt.leeren()
        handy?.let { h -> blatt.mit(R.drawable.ic_handy, h, hier.takeIf { schonHier }) { if (!schonHier) wahl(null) } }
        boxen.forEach { b ->
            val weicht = Haus.raum(b.id)?.takeIf { it.spielt && b.id != dort?.id }
            blatt.mit(R.drawable.ic_lautsprecher, if (weicht == null) b.name else a.getString(R.string.boxen_ersetzt, b.name, weicht.titel), if (b.id == dort?.id) hier else a.getString(R.string.boxen_weg).takeIf { b.weg }) { if (b.id != dort?.id) wahl(b) }
        }
        if (hinten != null && KannStore.kann(a)?.nennt(Liste.MEHR, KannKey.PARTY) == true) blatt.mit(R.layout.item_party, { PartyBlatt(a, dort, hinten) })
    }
}
