package cloud.dopp.homes.auftraege

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort

/** One file of a share, read when it is sent; [bild] counts it among the pictures for the sheet's line. */
class Teil(val name: String, val bild: Boolean, val lesen: () -> Eingabe.Gelesen?)

/** What one share puts on a card: the title of a new card, its files, and the line that ends it. */
class Paket(val titel: String, val teile: List<Teil>, val zeile: String, val was: String? = null) {
    val bilder: Int get() = teile.count { it.bild }
}

/**
 * Sends one share onto a card (Teilen → Homes, owner 2026-12-08): a new card filed still (`POST /napi/auftraege`
 * `still`, mdopp/homes#476: no answer before the page is on it) or the chosen one, then every file, then the line —
 * last, so the worker or the household model it wakes finds the page there, and a blocked card goes on. A run that
 * failed goes on where it stopped when sent again: no second card, no file twice. Blocking; off the main thread.
 */
class Sendung(private val ctx: Context, private val client: AuftraegeClient, val paket: Paket) {

    /** Where the run is: making the card, the [nr]th of the files, the line. */
    sealed class Stufe {
        object Anlegen : Stufe()
        class Datei(val teil: Teil, val nr: Int, val bildNr: Int) : Stufe()
        object Zeile : Stufe()
    }

    /** The card, once there is one: fixed from then on. */
    var id: String? = null
        private set
    private var gesendet = 0

    fun senden(ziel: String?, stufe: (Stufe) -> Unit): Antwort<String> {
        val karte = id ?: ziel ?: neu(stufe).let { if (it is Antwort.Ok) it.wert else return it }
        id = karte
        while (gesendet < paket.teile.size) {
            val t = paket.teile[gesendet]
            stufe(Stufe.Datei(t, gesendet + 1, paket.teile.take(gesendet + 1).count { it.bild }))
            val g = t.lesen()
            val r = when {
                g == null -> Antwort.Nein(0, ctx.getString(R.string.auftraege_anhang_unlesbar))
                g.bytes.size > Eingabe.MAX_ANHANG -> Antwort.Nein(0, ctx.getString(R.string.auftraege_anhang_zu_gross))
                else -> client.anhaengen(karte, g.name, g.typ, g.bytes)
            }
            if (r !is Antwort.Ok) return r.dann { Antwort.Ok(karte) } // the refusal as it is
            gesendet++
        }
        stufe(Stufe.Zeile)
        return client.nachricht(karte, paket.zeile, null).dann { Antwort.Ok(karte) }
    }

    private fun neu(stufe: (Stufe) -> Unit): Antwort<String> {
        stufe(Stufe.Anlegen)
        return client.neu(paket.titel, paket.zeile, still = true)
    }
}
