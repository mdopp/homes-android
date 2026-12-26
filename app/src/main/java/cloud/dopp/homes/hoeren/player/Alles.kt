package cloud.dopp.homes.hoeren.player

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.MusikSeiteJson
import cloud.dopp.homes.data.Napi.MusikWort
import cloud.dopp.homes.data.Napi.WunschJson
import cloud.dopp.homes.data.Napi.WunschWort
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.hoeren.Wuensche
import cloud.dopp.homes.hoeren.musik.Art
import cloud.dopp.homes.hoeren.musik.MOrt
import cloud.dopp.homes.hoeren.musik.MZeile
import cloud.dopp.homes.hoeren.musik.Sammlung
import cloud.dopp.homes.hoeren.musik.Seiten
import org.json.JSONObject
import java.util.Calendar

/** The lines of „Hören“: the music's ([seiten]) and the podcasts', books' and stations' ([liste]) on one page. Reads files, so not on the main thread. */
class Alles(private val ctx: Context, private val ablage: Ablage, private val sammlung: Sammlung, private val liste: Liste, private val seiten: Seiten) {

    fun zeilen(o: Ort, suche: String = ""): List<MZeile> = when {
        o.gehoert -> gehoert()
        !o.teil -> andere(liste.zeilen(o, suche))
        suche.isNotBlank() -> suchen(suche.trim())
        o.reiter == Reiter.ALLES -> uebersicht()
        o.reiter == Reiter.MUSIK -> musik()
        o.reiter == Reiter.BUECHER -> andere(liste.zeilen(o)) + wuensche(WunschWort.BUCH)
        else -> andere(liste.zeilen(o))
    }

    private fun andere(z: List<Zeile>) = z.map(MZeile::Andere)

    private fun satz(wort: Int) = listOf(MZeile.Satz(ctx.getString(wort)))

    /** What one goes on with, the mix, then each part's own: a tap plays, a podcast opens. After the mix a few albums only, or they push the book out. */
    private fun uebersicht(): List<MZeile> {
        val stuecke = ablage.begonnen().take(BEGONNEN).map { (ablage.stelle(it.id)?.am ?: 0) to kachel(it, Liste.dauer(ctx, ablage, it) ?: it.von) }
        val alben = sammlung.zuletzt(ALBEN).map { (a, am) -> am to seiten.eintrag(a) }
        val weiter = (stuecke + alben).sortedByDescending { it.first }.map { it.second }
        val sender = ablage.sender.orEmpty().map { kachel(it, it.sagtRadio) }
        return (nebeneinander(R.string.hoeren_reiter_weiter, Art.GEHOERT, weiter) + listOfNotNull(seiten.mix()) + nebeneinander(R.string.hoeren_podcasts, Art.PODCASTS, podcasts()) +
            nebeneinander(R.string.hoeren_reiter_buecher, Art.BUECHER, buecher()) + nebeneinander(R.string.radio, Art.RADIO, sender)).ifEmpty { satz(R.string.hoeren_nichts_begonnen) }
    }

    /** The one with the newest episode first. */
    private fun podcasts() = ablage.podcasts.sortedByDescending { it.folgen.firstOrNull()?.am ?: 0 }.map(liste::gruppe).map { MZeile.Eintrag(it.titel, it.unten, it.bild, MOrt(Art.PODCAST, it.ort.feed.orEmpty())) }

    /** The newest not begun yet; a begun one stands in „Weiter“. */
    private fun buecher() = ablage.buecher.filter { ablage.neu(it.id) }.sortedByDescending { it.am }.take(BUECHER).map { kachel(it, it.von) }

    private fun kachel(s: Stueck, unten: String) = MZeile.Eintrag(s.titel, unten, Bilder.quellen(ablage, s), MOrt(Art.LIED, s.id), stueck = s)

    private fun nebeneinander(kopf: Int, ort: Art, was: List<MZeile.Eintrag>) = if (was.isEmpty()) emptyList() else listOf(MZeile.Kopf(ctx.getString(kopf), MOrt(ort)), MZeile.Kacheln(was))

    /** Pieces, stations and albums on one list, by day. */
    private fun gehoert(): List<MZeile> {
        val offen = ablage.begonnen().map { it.id }.toSet()
        val alle = ablage.gehoert().take(ZEIGEN).map { (s, am) -> am to MZeile.Andere(liste.gehoert(s, s.id in offen)) } + sammlung.zuletzt(ZEIGEN).map { (a, am) -> am to seiten.eintrag(a) }
        return alle.sortedByDescending { it.first }.take(ZEIGEN).groupBy({ tag(it.first) }, { it.second }).flatMap { (kopf, z) -> listOf(MZeile.Kopf(ctx.getString(kopf))) + z }.ifEmpty { satz(R.string.hoeren_nichts_begonnen) }
    }

    private fun tag(am: Long): Int {
        val heute = Calendar.getInstance().apply { listOf(Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND, Calendar.MILLISECOND).forEach { set(it, 0) } }.timeInMillis
        return when {
            am >= heute -> R.string.gehoert_heute
            am >= heute - TAG -> R.string.gehoert_gestern
            am >= heute - 6 * TAG -> R.string.gehoert_woche
            else -> R.string.gehoert_frueher
        }
    }

    private fun musik(): List<MZeile> {
        val offen = BlattJson.ZEILEN.let { Wuensche.objekte(seite(), it) }.count { it.optString(MusikSeiteJson.STAND) in setOf(MusikWort.WARTET, MusikWort.NICHT) }
        val dateien = if (offen == 0) emptyList() else listOf(MZeile.Punkt(R.drawable.ic_modul_musik, ctx.getString(R.string.musik_dateien), offen, MOrt(Art.DATEIEN)))
        return dateien + seiten.zeilen(MOrt(Art.START)).ifEmpty { satz(if (sammlung.hat) R.string.musik_leer else R.string.musik_holt) } + wuensche(WunschWort.MUSIK)
    }

    /** The way to what the household wishes of [art], where this box keeps wishes. */
    private fun wuensche(art: String): List<MZeile> {
        val w = seite().optJSONObject(WunschJson.WUENSCHE) ?: return emptyList()
        return listOf(MZeile.Punkt(R.drawable.ic_wunsch, ctx.getString(R.string.wunsch_titel), Wuensche.objekte(w, BlattJson.ZEILEN).count { Wuensche.art(it) == art }, MOrt(Art.WUENSCHE, art)))
    }

    private fun seite(): JSONObject = HomesHttp.json(Vorrat.lies(ctx, SEITE)) ?: JSONObject()

    private fun suchen(was: String): List<MZeile> = (seiten.suchen(was) + andere(liste.suchen(was))).ifEmpty { listOf(MZeile.Satz(ctx.getString(R.string.suche_nichts, was))) } +
        if (seite().has(WunschJson.WUENSCHE)) listOf(MZeile.Kopf(ctx.getString(R.string.musik_nicht_dabei)), MZeile.Wunsch(was)) else emptyList()

    companion object {
        private const val BEGONNEN = 6
        private const val ALBEN = 3
        private const val BUECHER = 12
        private const val ZEIGEN = 100
        private const val TAG = 86_400_000L

        /** Where the phone keeps `GET /napi/musik`, as its own screens do ([cloud.dopp.homes.ui.Blatt]). */
        const val SEITE = "musik"
    }
}
