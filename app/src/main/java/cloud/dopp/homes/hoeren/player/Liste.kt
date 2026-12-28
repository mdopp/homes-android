package cloud.dopp.homes.hoeren.player

import android.content.Context
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.Suche
import java.text.Collator
import java.text.DateFormat
import java.text.SimpleDateFormat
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
enum class Ordnung(val wort: Int) { NAME(R.string.hoeren_nach_name), GEHOERT(R.string.wort_zuletzt_gehoert), DAZU(R.string.hoeren_nach_dazu) }

/** Where one is: a part, or the page of one podcast or of one author, the one to add and delete stations ([sender]), or all that was heard ([gehoert]). */
data class Ort(val reiter: Reiter = Reiter.ALLES, val feed: String? = null, val autor: String? = null, val dazu: Reiter? = null, val gehoert: Boolean = false) {
    val teil: Boolean get() = feed == null && autor == null && dazu == null && !gehoert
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
    data class Gruppe(val titel: String, val unten: String, val bild: List<String>, val ort: Ort) : Zeile() {
        val zeichen: Int get() = if (ort.autor != null) R.drawable.ic_buch else R.drawable.ic_modul_podcasts
    }
    /** Who the author is. */
    data class Wer(val ueber: Ueber) : Zeile()

    /** Found, to be added: a station ([sender]) or a podcast by its feed or a link ([podcast]); [da]: it is here already. */
    data class Fund(val titel: String, val unten: String, val bild: List<String>, val da: Boolean, val sender: Stueck? = null, val podcast: String = "") : Zeile()

    /** A podcast's own two: the switch and the end of the subscription. */
    data class Abo(val podcast: Podcast, val immer: Boolean) : Zeile()
}

/** The screen's lines from what the phone knows; [spielt]: what is heard now. Asks the cache, so not on the main thread. */
class Liste(private val ctx: Context, private val ablage: Ablage, private val speicher: Speicher, private val ohneNetz: Boolean, private val spielt: String? = null) {
    private val gast = ServerStore.zuGast(ctx)

    /** What is to be seen at [ort]; with words in [suche] only what has them all, anywhere or on the page one is on. */
    fun zeilen(ort: Ort, suche: String = ""): List<Zeile> {
        val worte = Suche.worte(suche)
        val podcast = ablage.podcasts.firstOrNull { it.feed == ort.feed }
        return when {
            podcast != null -> podcast(podcast, suche)
            ort.autor != null -> autor(ort.autor, worte.isEmpty()) + gefunden(sortiert(ablage.buecher.filter { it.von == ort.autor && Suche.passt(worte, it.titel) }).map { reihe(it, vonWem = false) }, suche)
            ort.reiter == Reiter.PODCASTS -> (neue() + abschnitt(R.string.hoeren_podcasts, ablage.podcasts.map(::gruppe)))
                .ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.hoeren_keine_folgen))) }
            ort.reiter == Reiter.BUECHER -> buecher()
            else -> radio()
        }
    }

    private fun autor(name: String, ganz: Boolean) = listOfNotNull(Ueber.gemerkt(ctx, Wer.AUTOR, name)?.takeIf { ganz }?.let(Zeile::Wer))

    private fun radio() = ablage.sender.orEmpty().map(::reihe).ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.radio_leer))) }

    /** The page where stations or podcasts are added: how, before something is typed; then what was found; a link can be added as it is. */
    fun dazuSeite(was: Reiter, gefunden: List<Zeile.Fund>?, suche: String = ""): List<Zeile> = when {
        was == Reiter.PODCASTS && istLink(suche) -> listOf(Zeile.Fund(ctx.getString(R.string.hoeren_dazu_link), suche.trim(), emptyList(), false, podcast = suche.trim()))
        gefunden != null && suche.isNotBlank() -> gefunden(gefunden, suche)
        suche.isNotBlank() -> emptyList()
        else -> listOf(Zeile.Satz(ctx.getString(if (was == Reiter.PODCASTS) R.string.hoeren_dazu_wie else R.string.radio_wie)))
    }

    fun fund(s: Stueck, da: Boolean) = (da || ablage.stueck(s.id) != null).let { Zeile.Fund(s.titel, if (it) ctx.getString(R.string.radio_schon) else s.sagtRadio, listOfNotNull(s.bild), it, sender = s) }

    /** Who makes it, how much there is, and when it has been quiet for long. */
    fun fund(p: PodcastFund): Zeile.Fund {
        val da = p.da || ablage.podcasts.any { it.feed == p.feed }
        val jahr = p.zuletzt.take(4).takeIf { it.isNotEmpty() && p.zuletzt < SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(System.currentTimeMillis() - JAHR_MS)) }
        val folgen = if (p.folgen > 0) ctx.resources.getQuantityString(R.plurals.hoeren_folgen_zahl, p.folgen, p.folgen) else ""
        val unten = listOf(p.von, folgen, jahr?.let { ctx.getString(R.string.wort_zuletzt, it) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
        return Zeile.Fund(p.titel, if (da) ctx.getString(R.string.hoeren_dazu_schon) else unten, listOfNotNull(p.bild), da, podcast = p.feed)
    }

    /** Of every podcast its newest episode, unless begun or heard. */
    private fun neue() = abschnitt(R.string.wort_neu_fuer_dich, ablage.podcasts.mapNotNull { it.folgen.firstOrNull() }.filter { ablage.neu(it.id) }.sortedByDescending { it.am }.map { reihe(it).copy(weglegen = true) })

    /** A piece that was heard; [offen]: begun, and to be put out of „Weiter“. */
    fun gehoert(s: Stueck, offen: Boolean) = reihe(s).copy(weglegen = offen)

    private fun podcast(p: Podcast, suche: String): List<Zeile> {
        val worte = Suche.worte(suche)
        val folgen = p.folgen.filter { Suche.passt(worte, it.titel, it.text) }.map { reihe(it, vonWem = false).copy(text = it.text) }
        return if (worte.isEmpty()) listOf(Zeile.Abo(p, ablage.immerNeueste(p.feed))) + folgen.ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.hoeren_keine_folgen))) } else gefunden(folgen, suche)
    }

    fun gruppe(p: Podcast): Zeile.Gruppe {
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
        return gruppen +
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
        val worte = Suche.worte(was)
        val podcasts = ablage.podcasts.filter { Suche.passt(worte, it.titel) }.map(::gruppe)
        val autoren = ablage.buecher.groupBy { it.von }.filter { (von, b) -> von.isNotEmpty() && b.size > 1 && Suche.passt(worte, von) }
        val buecher = sortiert(ablage.buecher.filter { it.von !in autoren && Suche.passt(worte, it.titel, it.von) }).take(TREFFER).map(::reihe)
        val folgen = ablage.podcasts.flatMap { it.folgen }.filter { Suche.passt(worte, it.titel, it.text) }.sortedByDescending { it.am }.take(TREFFER).map(::reihe)
        val sender = ablage.sender.orEmpty().filter { Suche.passt(worte, it.titel, it.von) }.map(::reihe)
        return abschnitt(R.string.radio, sender) + abschnitt(R.string.hoeren_podcasts, podcasts) + abschnitt(R.string.hoeren_buecher, autoren.map { (von, b) -> autor(von, b) } + buecher) + abschnitt(R.string.hoeren_folgen, folgen)
    }

    private fun gefunden(z: List<Zeile>, suche: String): List<Zeile> = z.ifEmpty { listOf(Zeile.Satz(ctx.getString(R.string.suche_nichts, suche.trim()))) }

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
        val hier = speicher.ganz(s)
        val tat = when {
            s.id == spielt -> Tat.SPIELT
            hier || gast -> Tat.DA // a guest loads nothing: it plays from the net
            fehler != null -> Tat.NOCHMAL
            wunsch != null -> Tat.STOPPEN
            else -> Tat.LADEN
        }
        val prozent = Laden.laeuft[s.id].takeIf { tat == Tat.STOPPEN }
        val wartet = if (tat == Tat.STOPPEN && prozent == null && wunsch == Wunsch.WLAN) ctx.getString(R.string.hoeren_wartet_wlan) else null
        val unten = fehler ?: listOfNotNull(wartet, unten(ctx, ablage, s, vonWem)).joinToString(" · ")
        return Zeile.Reihe(s, unten, tat, prozent, ohneNetz && !hier && tat != Tat.SPIELT, Bilder.quellen(ablage, s))
    }

    companion object {
        private const val TREFFER = 50
        private const val STUNDE = 3600
        private const val ZIFFERN = 6
        private const val NEU_MS = 14 * 24 * 3600 * 1000L
        private const val JAHR_MS = 365 * 24 * 60 * 60 * 1000L
        private val ZAHL = Regex("\\d+")
        private val DEUTSCH: Comparator<Any> = Collator.getInstance(Locale.GERMANY)

        /** A link, or something that is none: a name has spaces or no dot before a slash. */
        fun istLink(s: String) = Regex("""(https?://\S+|\S+\.\S+/\S*)""").containsMatchIn(s.trim())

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
