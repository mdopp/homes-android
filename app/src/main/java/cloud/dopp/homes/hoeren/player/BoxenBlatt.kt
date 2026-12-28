package cloud.dopp.homes.hoeren.player

import android.app.Activity
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.hoeren.musik.LiedBlatt
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import java.util.concurrent.ExecutorService

/** „Wo soll es spielen?“: this phone, the speakers, and for an admin the party below them (owner 2026-12-27). */
class BoxenBlatt(private val a: Activity, private val wiedergabe: Wiedergabe, private val s: Stueck, private val hinten: ExecutorService) {
    private val blatt = LiedBlatt(a, a.getString(R.string.boxen_wo), a.getString(R.string.boxen_sucht))
    private val dort = wiedergabe.stand(s).box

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
        blatt.mit(R.drawable.ic_handy, a.getString(R.string.dieses_handy), hier.takeIf { dort == null }) { if (dort != null) wiedergabe.hierWeiter(s) }
        boxen.forEach { b -> blatt.mit(R.drawable.ic_lautsprecher, b.name, hier.takeIf { b.id == dort?.id }) { wiedergabe.dorthin(s, b) } }
        if (KannStore.kann(a)?.nennt(Liste.MEHR, KannKey.PARTY) == true) blatt.mit(R.layout.item_party) { PartyBlatt(a, dort, hinten) }
    }
}
