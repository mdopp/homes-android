package cloud.dopp.homes.hoeren.player

import android.content.Context
import cloud.dopp.homes.R
import java.text.Collator
import java.text.DateFormat
import java.text.Normalizer
import java.util.Date
import java.util.Locale

/** What a piece's sign says and does; one that is here ([DA]) plays, and pauses while it is heard ([SPIELT]). */
enum class Tat { LADEN, NOCHMAL, STOPPEN, DA, SPIELT }

/** The parts of „Hören“; it opens with what the person probably wants now. */
enum class Reiter {
    ALLES, MUSIK, PODCASTS, BUECHER, RADIO;

    companion object {
        /** Where one looks for the piece [id]. */
        fun von(id: String?) = if (Stueck.istMusik(id)) MUSIK else if (Stueck.istRadio(id)) RADIO else ALLES
    }
}

/** How the books are sorted. */
enum class Ordnung(val wort: Int) { NAME(R.string.hoeren_nach_name), GEHOERT(R.string.hoeren_nach_gehoert), DAZU(R.string.hoeren_nach_dazu) }

/** Where one is: a part, or the page of one podcast or of one author, the one to add and delete stations ([sender]), or all that was heard ([gehoert]). */
data class Ort(val reiter: Reiter = Reiter.ALLES, val feed: String? = null, val autor: String? = null, val sender: Boolean = false, val gehoert: Boolean = false) {
    val teil: Boolean get() = feed == null && autor == null && !sender && !gehoert
}

/** One line about podcasts, books and stations. */
sealed class Zeile {
    data class Kopf(val text: String) : Zeile()
    data class Satz(val text: String) : Zeile()

    /**
     * A piece: a tap plays it; [prozent] while it loads; [blass]: without a net not to be heard now; [bild] where its
     * picture may be, [text] what it is about (on its podcast's own page); [weglegen]: it can be put out of „Weiter“.
     */
    data class Reihe(val stueck: Stueck, val unten: String, val tat: Tat, val prozent: Int?, val blass: Boolean, val bild: List<String> = emptyList(), val text: String = "", val weglegen: Boolean = false) : Zeile()

    /** A podcast or an author's books; a tap opens [ort]. */
    data class Gruppe(val titel: String, val unten: String, val bild: List<String>, val ort: Ort) : Zeile()
    object Neu : Zeile()
    object Aendern : Zeile()

    /** A station on its page: found, to be added ([da]: already in the list), or one of the house's ([eigen]), to be deleted. */
    data class Sender(val stueck: Stueck, val eigen: Boolean, val da: Boolean = false) : Zeile()
    data class Sortiert(val nach: Ordnung) : Zeile()

    /** A podcast's own two: the switch and the end of the subscription. */
    data class Abo(val podcast: Podcast, val immer: Boolean) : Zeile()
}

/** The screen's lines from what the phone knows; [spielt]: what is heard now. Asks the cache, so not on the main thread. */
class Liste(private val ctx: Context, private val ablage: Ablage, private val speicher: Speicher, private val ohneNetz: Boolean, private val spielt: String? = null) {

    /** What is to be seen at [ort]; with words in [suche] only what has them all, anywhere or on the page one is on. */
    fun zeilen(ort: Ort, suche: String = ""): List<Zeile> {
        val worte = flach(suche).split(' ').filter { it.isNotEmpty() }
        val podcast = ablage.podcasts.firstOrNull { it.feed == ort.feed }
        return when {
            podcast != null -> podcast(podcast, worte)
            ort.autor != null -> gefunden(sortiert(ablage.buecher.filter { it.von == ort.autor && passt(worte, it.titel) }).map { reihe(it, vonWem = false) })
            ort.reiter == Reiter.PODCASTS -> neue() + abschnitt(R.string.hoeren_podcasts, ablage.podcasts.map(::gruppe)) + Zeile.Neu
            ort.reiter == Reiter.BUECHER -> buecher()
            else -> radio()
        }
    }

    private fun radio() = ablage.sender.orEmpty().map(::reihe).ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.radio_leer))) } + Zeile.Aendern

    /** The page to add and delete stations: what was [gefunden], else the house's own. */
    fun senderSeite(gefunden: List<Pair<Stueck, Boolean>>?): List<Zeile> {
        if (gefunden != null) return gefunden(gefunden.map { (s, da) -> Zeile.Sender(s, eigen = false, da = da || ablage.stueck(s.id) != null) })
        return listOf(Zeile.Satz(ctx.getString(R.string.radio_wie))) + abschnitt(R.string.radio_eure, ablage.sender.orEmpty().map { Zeile.Sender(it, eigen = true) })
    }

    /** Of every podcast its newest episode, unless begun or heard. */
    private fun neue() = abschnitt(R.string.hoeren_neue, ablage.podcasts.mapNotNull { it.folgen.firstOrNull() }.filter { ablage.neu(it.id) }.sortedByDescending { it.am }.map { reihe(it).copy(weglegen = true) })

    /** A piece that was heard; [offen]: begun, and to be put out of „Weiter“. */
    fun gehoert(s: Stueck, offen: Boolean) = reihe(s).copy(weglegen = offen)

    private fun podcast(p: Podcast, worte: List<String>): List<Zeile> {
        val folgen = p.folgen.filter { passt(worte, it.titel, it.text) }.map { reihe(it, vonWem = false).copy(text = it.text) }
        return if (worte.isEmpty()) listOf(Zeile.Abo(p, ablage.immerNeueste(p.feed))) + folgen.ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.hoeren_keine_folgen))) } else gefunden(folgen)
    }

    private fun gruppe(p: Podcast): Zeile.Gruppe {
        val seit = System.currentTimeMillis() - NEU_MS
        val neu = p.folgen.count { it.am > seit && ablage.neu(it.id) }
        val unten = if (neu > 0) ctx.resources.getQuantityString(R.plurals.hoeren_neu, neu, neu) else p.folgen.firstOrNull()?.let { ctx.getString(R.string.hoeren_zuletzt, tag(it.am)) }.orEmpty()
        return Zeile.Gruppe(p.titel, unten, Bilder.quellen(p), Ort(feed = p.feed))
    }

    /** An author with several books is one line; the others stand below on their own. */
    private fun buecher(): List<Zeile> {
        if (ablage.buecher.isEmpty()) return listOf(Zeile.Satz(ctx.getString(R.string.hoeren_keine_buecher)))
        val (viele, einzelne) = sortiert(ablage.buecher).groupBy { it.von }.entries.partition { (von, b) -> von.isNotEmpty() && b.size > 1 }
        val gruppen = (if (ablage.ordnung == Ordnung.NAME) viele.sortedWith(compareBy(DEUTSCH) { it.key }) else viele).map { (von, b) -> autor(von, b) }
        return listOf(Zeile.Sortiert(ablage.ordnung)) + gruppen +
            sortiert(einzelne.flatMap { it.value }).map(::reihe).let { if (gruppen.isEmpty()) it else abschnitt(R.string.hoeren_einzelne, it) }
    }

    private fun autor(von: String, b: List<Stueck>) =
        Zeile.Gruppe(von, ctx.resources.getQuantityString(R.plurals.hoeren_buecher_zahl, b.size, b.size), Bilder.quellen(ablage, b.first()), Ort(autor = von))

    private fun sortiert(b: List<Stueck>): List<Stueck> {
        val nachName = b.sortedWith(compareBy(DEUTSCH) { ZAHL.replace(it.titel) { z -> z.value.padStart(ZIFFERN, '0') } })
        return when (ablage.ordnung) {
            Ordnung.NAME -> nachName
            Ordnung.GEHOERT -> nachName.sortedByDescending { ablage.stelle(it.id)?.am ?: 0 }
            Ordnung.DAZU -> nachName.sortedByDescending { it.am }
        }
    }

    /** What has every word of [was], anywhere; empty when nothing has. */
    fun suchen(was: String): List<Zeile> {
        val worte = flach(was).split(' ').filter { it.isNotEmpty() }
        val podcasts = ablage.podcasts.filter { passt(worte, it.titel) }.map(::gruppe)
        val autoren = ablage.buecher.groupBy { it.von }.filter { (von, b) -> von.isNotEmpty() && b.size > 1 && passt(worte, von) }
        val buecher = sortiert(ablage.buecher.filter { it.von !in autoren && passt(worte, it.titel, it.von) }).take(TREFFER).map(::reihe)
        val folgen = ablage.podcasts.flatMap { it.folgen }.filter { passt(worte, it.titel, it.text) }.sortedByDescending { it.am }.take(TREFFER).map(::reihe)
        val sender = ablage.sender.orEmpty().filter { passt(worte, it.titel, it.von) }.map(::reihe)
        return abschnitt(R.string.radio, sender) + abschnitt(R.string.hoeren_podcasts, podcasts) + abschnitt(R.string.hoeren_buecher, autoren.map { (von, b) -> autor(von, b) } + buecher) + abschnitt(R.string.hoeren_folgen, folgen)
    }

    private fun gefunden(z: List<Zeile>): List<Zeile> = z.ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.hoeren_nichts_gefunden))) }

    private fun abschnitt(kopf: Int, zeilen: List<Zeile>): List<Zeile> = if (zeilen.isEmpty()) emptyList() else listOf(Zeile.Kopf(ctx.getString(kopf))) + zeilen

    private fun reihe(s: Stueck): Zeile.Reihe = reihe(s, vonWem = true)

    private fun sender(s: Stueck): Zeile.Reihe {
        val unten = listOf(s.sagtRadio, if (s.nurBox) ctx.getString(R.string.radio_nur_box) else "").filter { it.isNotEmpty() }.joinToString(" · ")
        return Zeile.Reihe(s, unten, if (s.id == spielt) Tat.SPIELT else Tat.DA, null, ohneNetz, Bilder.quellen(ablage, s))
    }

    private fun reihe(s: Stueck, vonWem: Boolean): Zeile.Reihe {
        if (s.radio != null) return sender(s)
        val fehler = Laden.fehler[s.id]
        val wunsch = ablage.gewuenscht(s.id)
        val tat = when {
            s.id == spielt -> Tat.SPIELT
            speicher.ganz(s) -> Tat.DA
            fehler != null -> Tat.NOCHMAL
            wunsch != null -> Tat.STOPPEN
            else -> Tat.LADEN
        }
        val prozent = Laden.laeuft[s.id].takeIf { tat == Tat.STOPPEN }
        val wartet = if (tat == Tat.STOPPEN && prozent == null && wunsch == Wunsch.WLAN) ctx.getString(R.string.hoeren_wartet_wlan) else null
        val unten = fehler ?: listOfNotNull(wartet, unten(ctx, ablage, s, vonWem)).joinToString(" · ")
        return Zeile.Reihe(s, unten, tat, prozent, ohneNetz && tat != Tat.DA && tat != Tat.SPIELT, Bilder.quellen(ablage, s))
    }

    companion object {
        private const val TREFFER = 50
        private const val STUNDE = 3600
        private const val ZIFFERN = 6
        private const val NEU_MS = 14 * 24 * 3600 * 1000L
        private val ZAHL = Regex("\\d+")
        private val AKZENTE = Regex("\\p{Mn}+")
        private val DEUTSCH: Comparator<Any> = Collator.getInstance(Locale.GERMANY)

        /** Lower case and without dots and accents: „Bücher“ is found by „bucher“. */
        internal fun flach(t: String) = AKZENTE.replace(Normalizer.normalize(t, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

        private fun passt(worte: List<String>, vararg texte: String): Boolean {
            if (worte.isEmpty()) return true
            val t = flach(texte.joinToString(" "))
            return worte.all { it in t }
        }

        private fun tag(am: Long): String = DateFormat.getDateInstance(DateFormat.SHORT, Locale.GERMANY).format(Date(am))

        /** Whose it is, when it came out, and how long. */
        fun unten(ctx: Context, ablage: Ablage, s: Stueck, vonWem: Boolean = true): String =
            listOfNotNull(s.von.takeIf { vonWem && it.isNotEmpty() }, if (s.feed != null && s.am > 0) tag(s.am) else null, dauer(ctx, ablage, s)).joinToString(" · ")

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
