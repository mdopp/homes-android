package cloud.dopp.homes.hoeren.player

import android.content.Context
import cloud.dopp.homes.R
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** What a piece's button does, by where its sound is. */
enum class Tat { LADEN, NICHT_LADEN, ENTFERNEN }

/** One line of the screen „Podcasts und Hörbücher“. */
sealed class Zeile {
    data class Kopf(val text: String) : Zeile()
    data class Satz(val text: String) : Zeile()

    /**
     * A piece: a tap plays it; [knopf] is its button's word, [tat] what that does; [blass]: without a net not to be heard now;
     * [bild] where its picture may be, [text] what it is about (on its podcast's own page).
     */
    data class Reihe(val stueck: Stueck, val unten: String, val knopf: String, val tat: Tat, val blass: Boolean, val bild: List<String> = emptyList(), val text: String = "") : Zeile()
    data class PodcastReihe(val podcast: Podcast, val unten: String) : Zeile()
    data class AlleBuecher(val text: String) : Zeile()

    /** The field for a podcast's link. */
    object Neu : Zeile()

    /** A podcast's own two: the switch and the end of the subscription. */
    data class Abo(val podcast: Podcast, val immer: Boolean) : Zeile()
}

/** The screen's lines from what the phone knows. Asks the cache, so not on the main thread. */
class Liste(private val ctx: Context, private val ablage: Ablage, private val speicher: Speicher, private val ohneNetz: Boolean) {

    /** On top what is begun, then the newest episodes, the podcasts, the books. */
    fun alles(alleBuecher: Boolean): List<Zeile> {
        val begonnen = ablage.begonnen()
        val neu = ablage.podcasts.flatMap { it.folgen }.filter { ablage.stelle(it.id) == null }.sortedByDescending { it.am }.take(NEUE)
        val rest = ablage.buecher.filter { it !in begonnen }
        val buecher = if (alleBuecher) rest else rest.take(BUECHER)
        return abschnitt(R.string.hoeren_weiter, begonnen.take(BEGONNEN).map(::reihe)) +
            abschnitt(R.string.hoeren_neue, neu.map(::reihe)) +
            Zeile.Kopf(ctx.getString(R.string.hoeren_podcasts)) +
            ablage.podcasts.map { p -> Zeile.PodcastReihe(p, ctx.resources.getQuantityString(R.plurals.hoeren_folgen, p.folgen.size, p.folgen.size)) } +
            Zeile.Neu +
            abschnitt(R.string.hoeren_buecher, buecher.map(::reihe)) +
            listOfNotNull(if (rest.size > buecher.size) Zeile.AlleBuecher(ctx.getString(R.string.hoeren_alle_buecher, rest.size)) else null)
    }

    /** One podcast with all its episodes. */
    fun podcast(p: Podcast): List<Zeile> = listOf(Zeile.Abo(p, ablage.immerNeueste(p.feed))) +
        p.folgen.map { reihe(it).copy(text = it.text) }.ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.hoeren_keine_folgen))) }

    private fun abschnitt(kopf: Int, zeilen: List<Zeile>): List<Zeile> = if (zeilen.isEmpty()) emptyList() else listOf(Zeile.Kopf(ctx.getString(kopf))) + zeilen

    private fun reihe(s: Stueck): Zeile.Reihe {
        val da = speicher.ganz(s)
        val fehler = Laden.fehler[s.id]
        val wunsch = ablage.gewuenscht(s.id)
        val (knopf, tat) = when {
            da -> ctx.getString(R.string.hoeren_da) to Tat.ENTFERNEN
            fehler != null -> ctx.getString(R.string.hoeren_nochmal) to Tat.LADEN
            wunsch != null -> laedt(s, wunsch) to Tat.NICHT_LADEN
            else -> ctx.getString(R.string.hoeren_laden) to Tat.LADEN
        }
        return Zeile.Reihe(s, fehler ?: unten(ctx, ablage, s), knopf, tat, ohneNetz && !da, Bilder.quellen(ablage, s))
    }

    private fun laedt(s: Stueck, w: Wunsch): String {
        val prozent = Laden.laeuft[s.id]
        return when {
            prozent != null -> ctx.getString(R.string.hoeren_prozent, prozent)
            w == Wunsch.WLAN -> ctx.getString(R.string.hoeren_wartet_wlan)
            else -> ctx.getString(R.string.hoeren_wartet)
        }
    }

    companion object {
        private const val BEGONNEN = 5
        private const val NEUE = 10
        private const val BUECHER = 20
        private const val STUNDE = 3600

        /** Whose it is, when it came out, and how long. */
        fun unten(ctx: Context, ablage: Ablage, s: Stueck): String {
            val tag = if (s.am > 0) DateFormat.getDateInstance(DateFormat.SHORT, Locale.GERMANY).format(Date(s.am)) else null
            return listOfNotNull(s.von.ifEmpty { null }, tag, dauer(ctx, ablage, s)).joinToString(" · ")
        }

        /** How long it is, „noch 25 Min.“ of a begun one; null when nobody says. */
        fun dauer(ctx: Context, ablage: Ablage, s: Stueck): String? {
            val st = ablage.stelle(s.id)
            return when {
                st?.fertig == true -> ctx.getString(R.string.hoeren_gehoert)
                st != null && st.dauer > 0 -> ctx.getString(R.string.hoeren_noch, lang(ctx, st.dauer - st.sekunden))
                s.dauer > 0 -> lang(ctx, s.dauer)
                else -> null
            }
        }

        /** „25 Min.“, „1 Std. 5 Min.“ */
        fun lang(ctx: Context, sekunden: Double): String {
            val s = sekunden.toInt().coerceAtLeast(0)
            val min = (s % STUNDE + 59) / 60
            val std = s / STUNDE + min / 60
            return if (std == 0) ctx.getString(R.string.hoeren_min, min) else ctx.getString(R.string.hoeren_std, std, min % 60)
        }

        /** 3:07, 1:02:03. */
        fun uhr(sekunden: Double): String {
            val s = sekunden.toInt().coerceAtLeast(0)
            return if (s < STUNDE) {
                String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
            } else {
                String.format(Locale.ROOT, "%d:%02d:%02d", s / STUNDE, s % STUNDE / 60, s % 60)
            }
        }
    }
}
