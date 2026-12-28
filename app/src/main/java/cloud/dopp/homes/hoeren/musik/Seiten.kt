package cloud.dopp.homes.hoeren.musik

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.hoeren.player.Liste
import cloud.dopp.homes.hoeren.player.Ordnung
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.hoeren.player.Ueber
import cloud.dopp.homes.hoeren.player.Wer
import cloud.dopp.homes.hoeren.player.Zeile

/** A page of the music; [START] is the part „Musik“ of „Hören“, which opens those from [ZULETZT] on itself. An icon holds the place in the row: new ones go last. */
enum class Art { START, ALBUM, BAND, GENRE, PLAYLIST, LIEBLINGE, SAMMLUNG, PLAYLISTS, HANDY, LIED, ZULETZT, GEHOERT, RADIO, WUENSCHE, DATEIEN, PODCASTS, BUECHER, PODCAST }

/** Where one is: the page and what it is of (an id, a name, for [Art.SAMMLUNG] a [Teilung]). */
data class MOrt(val art: Art, val was: String = "")

/** How the collection is looked through. */
enum class Teilung(val wort: Int) { BAENDER(R.string.musik_baender), ALBEN(R.string.musik_alben), GENRES(R.string.musik_genres) }

/** The songs of a page in their order, compared by one number: every row carries them all, and a genre has thousands. */
class Folge(alle: List<String>) : List<String> by alle {
    private val nummer = alle.hashCode()
    override fun hashCode() = nummer
    override fun equals(other: Any?) = other is Folge && other.nummer == nummer && other.size == size
}

/** One line of a page. */
sealed class MZeile {
    /** [ort]: tapped, the whole list. */
    data class Kopf(val text: String, val ort: MOrt? = null) : MZeile()
    data class Satz(val text: String) : MZeile()
    data class Mix(val bild: String?, val unten: String, val ids: List<String>, val ort: MOrt) : MZeile()
    /** Side by side, to be pushed along; a song among them plays, and [ids] after it. */
    data class Kacheln(val alben: List<Eintrag>, val ids: List<String> = emptyList()) : MZeile()
    data class Punkt(@DrawableRes val bild: Int, val name: String, val zahl: Int?, val ort: MOrt?) : MZeile()

    /** The head of an album, a band or a playlist; [band]: tapped, it leads there; [herz] of [herzId], null: has none; [laden]: what can be put on the phone, and stays there ([fest]). */
    data class Gross(val bild: String?, val titel: String, val band: String?, val unten: String, val ids: List<String>, val herzId: String? = null, val herz: Boolean = false, val playlist: Playlist? = null, val laden: MOrt? = null, val fest: Boolean = false) : MZeile()

    /** A song among [ids], at [index]; [nr] in its album, else with its cover; [griff]: it can be moved and swiped out. */
    data class Reihe(val lied: Lied, val ids: List<String>, val index: Int, val spielt: Boolean, val nr: Int? = null, val griff: Boolean = false) : MZeile()
    /** What opens [ort], or plays: a song, an episode, a book, a station. */
    data class Eintrag(val titel: String, val unten: String, val bild: List<String>, val ort: MOrt, val lied: Lied? = null, val stueck: Stueck? = null) : MZeile()

    /** A line of the podcasts, the books and the radio. */
    data class Andere(val zeile: Zeile) : MZeile()
    /** Who the band is. */
    data class Wer(val ueber: Ueber) : MZeile()
    data class Platz(val text: String) : MZeile()
    data class Wunsch(val was: String) : MZeile()
    object NeuePlaylist : MZeile()
}

/** The lines of the pages, from the collection on the phone; [spielt]: the song that is heard now, [da]: the songs whose sound is here, and their bytes. */
class Seiten(private val ctx: Context, private val s: Sammlung, private val spielt: String?, private val da: Map<String, Long> = emptyMap(), private val ohneNetz: Boolean = false) {

    /** A guest has no hearts and keeps nothing on the phone; the playlists they make are theirs, at Homes until they leave. */
    private val gast = ServerStore.zuGast(ctx)

    fun zeilen(o: MOrt): List<MZeile> {
        val alle = nurHier(seite(if (o.art == Art.PLAYLIST && o.was.isEmpty()) o.copy(was = s.mix.orEmpty()) else o))
        return if (ohneNetz && alle.isNotEmpty() && o.art == Art.START) listOf(MZeile.Satz(ctx.getString(R.string.musik_ohne_netz))) + alle else alle
    }

    private fun nurHier(alle: List<MZeile>): List<MZeile> {
        if (!ohneNetz) return alle
        val hier = alle.mapNotNull(::hier)
        return hier.filterIndexed { i, z -> z !is MZeile.Kopf || hier.getOrNull(i + 1).let { it != null && it !is MZeile.Kopf } }
    }

    /** Without a net: what of [z] plays all the same. */
    private fun hier(z: MZeile): MZeile? {
        fun ids(alle: List<String>) = alle.filter(da::containsKey)
        fun hat(o: MOrt) = s.lieder(o).any { it.id in da }
        return when (z) {
            is MZeile.Mix -> ids(z.ids).takeIf { it.isNotEmpty() }?.let { z.copy(ids = it, unten = zahl(R.plurals.musik_mix_lieder, it.size)) }
            is MZeile.Kacheln -> z.copy(z.alben.filter { hat(it.ort) }, ids(z.ids)).takeIf { it.alben.isNotEmpty() }
            is MZeile.Gross -> z.copy(ids = ids(z.ids), playlist = null, laden = null)
            is MZeile.Reihe -> if (z.lied.id in da) ids(z.ids).let { z.copy(ids = it, index = it.indexOf(z.lied.id), griff = false) } else null
            is MZeile.Eintrag -> z.takeIf { hat(it.ort) }
            is MZeile.Punkt -> z.takeIf { it.ort != null }?.copy(zahl = null)
            is MZeile.Wunsch, MZeile.NeuePlaylist -> null
            else -> z
        }
    }

    private fun seite(o: MOrt): List<MZeile> = when {
        o.art == Art.START -> start()
        o.art == Art.ALBUM -> aufsHandy(o, s.album(o.was)?.let(::album).orEmpty())
        o.art == Art.BAND -> aufsHandy(o, band(o.was))
        o.art == Art.GENRE -> aufsHandy(o, s.lieder(o).let { gross(o.was, it) + mitBild(it) })
        o.art == Art.PLAYLIST -> aufsHandy(o, s.playlist(o.was)?.let(::playlist).orEmpty())
        o.art == Art.HANDY -> handy()
        o.art == Art.LIEBLINGE -> lieblinge()
        o.art == Art.ZULETZT -> s.zuletzt(ZULETZT).map { eintrag(it.first) }
        o.art == Art.PLAYLISTS -> playlists().map(::eintrag) + MZeile.NeuePlaylist
        else -> sammlung(Teilung.valueOf(o.was))
    }

    /** The head says how much of the page is on the phone and offers it; „Dein Mix“ comes by itself. */
    private fun aufsHandy(o: MOrt, zeilen: List<MZeile>) = zeilen.map { z ->
        if (z !is MZeile.Gross) return@map z
        val n = z.ids.count(da::containsKey)
        val wort = when (n) {
            0 -> null
            z.ids.size -> ctx.getString(R.string.musik_ganz_da)
            else -> ctx.getString(R.string.musik_teils_da, n.toString(), z.ids.size.toString())
        }
        z.copy(unten = listOfNotNull(z.unten, wort).joinToString(" · "), herzId = z.herzId.takeUnless { gast }, laden = o.takeIf { it.was != s.mix && z.ids.isNotEmpty() && !gast }, fest = o in s.fest)
    }

    /** What plays without a net, and the room it takes. */
    private fun handy(): List<MZeile> {
        val lieder = s.lieder.filter { it.id in da }.sortedBy { Sammlung.sortiert(it.titel) }
        val platz = MZeile.Platz(ctx.getString(R.string.musik_platz, da.values.sum().toDouble() / Vorrat.GB, s.grenze))
        return listOf(platz) + if (lieder.isEmpty()) listOf(MZeile.Satz(ctx.getString(R.string.musik_handy_leer))) else gross(ctx.getString(R.string.musik_auf_dem_handy), lieder) + mitBild(lieder)
    }

    /** „Dein Mix“; without a net what of it is here. */
    fun mix(): MZeile? {
        val mix = s.playlist(s.mix)?.let { p -> s.lieder(p.lieder) }.orEmpty().ifEmpty { return null }
        return nurHier(listOf(MZeile.Mix(Lieder.bild(mix), zahl(R.plurals.musik_mix_lieder, mix.size), mix.map { it.id }, MOrt(Art.PLAYLIST, s.mix.orEmpty())))).firstOrNull()
    }

    private fun start(): List<MZeile> {
        if (s.lieder.isEmpty()) return emptyList()
        val listen = s.playlists.filter { it.lieder.isNotEmpty() }.sortedByDescending { p -> if (p.id == s.mix) Long.MAX_VALUE else s.lieder(p.lieder).maxOfOrNull { it.am } ?: 0 }
        val lieblinge = s.lieblinge().sortedByDescending { it.am }
        return buildList {
            mix()?.let(::add)
            nebeneinander(R.string.wort_zuletzt_gehoert, Art.ZULETZT, s.zuletzt(NEBENEINANDER).map { eintrag(it.first) })
            nebeneinander(R.string.musik_playlists, Art.PLAYLISTS, listen.take(NEBENEINANDER).map { eintrag(it).copy(unten = zahl(R.plurals.musik_lieder_zahl, it.lieder.size)) })
            nebeneinander(R.string.musik_lieblinge, Art.LIEBLINGE, lieblinge.take(NEBENEINANDER).map { MZeile.Eintrag(it.titel, it.band, listOfNotNull(Lieder.bild(it.albumId)), MOrt(Art.LIED, it.id), it) }, lieblinge.map { it.id })
            add(MZeile.Kopf(ctx.getString(R.string.musik_sammlung)))
            if (lieblinge.isEmpty() && !gast) add(MZeile.Punkt(R.drawable.ic_stern, ctx.getString(R.string.musik_lieblinge), null, MOrt(Art.LIEBLINGE)))
            add(MZeile.Punkt(R.drawable.ic_band, ctx.getString(R.string.musik_baender_alben), s.baender().size, MOrt(Art.SAMMLUNG, Teilung.BAENDER.name)))
            if (listen.isEmpty()) add(MZeile.Punkt(R.drawable.ic_playlist, ctx.getString(R.string.musik_playlists), null, MOrt(Art.PLAYLISTS)))
            if (gast) return@buildList
            add(MZeile.Punkt(R.drawable.ic_laden, ctx.getString(R.string.musik_auf_dem_handy), da.size, MOrt(Art.HANDY)))
            add(MZeile.Punkt(R.drawable.ic_ctl_plus, ctx.getString(R.string.musik_entdecken), null, null))
        }
    }

    /** Owner 2026-12-25: „mehr die horizontal scrollbar sind … Click auf die Überschrift öffnet dann die Liste“. */
    private fun MutableList<MZeile>.nebeneinander(@StringRes kopf: Int, art: Art, was: List<MZeile.Eintrag>, ids: List<String> = emptyList()) {
        if (was.isNotEmpty()) addAll(listOf(MZeile.Kopf(ctx.getString(kopf), MOrt(art)), MZeile.Kacheln(was, ids)))
    }

    fun suchen(was: String): List<MZeile> {
        val t = s.suchen(was)
        val weitere = t.baender.map(::bandEintrag).map { it.copy(unten = ctx.getString(R.string.musik_art_band, it.unten)) } + t.alben.map(::eintrag).map { it.copy(unten = ctx.getString(R.string.musik_art_album, it.unten)) } + playlists().filter { Suche.passt(Suche.worte(was), it.name) }.map(::eintrag)
        return nurHier(buildList {
            if (t.lieder.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_lieder)))
            addAll(mitBild(t.lieder))
            if (weitere.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_baender_alben)))
            addAll(weitere)
        })
    }

    private fun album(a: Album): List<MZeile> {
        val ids = Folge(a.lieder.map { it.id })
        val unten = listOfNotNull(a.jahr.takeIf { it > 0 }?.toString(), lang(a.lieder)).joinToString("") { "· $it " }.trim()
        return listOf(MZeile.Gross(Lieder.bild(a.id), a.name, a.band, unten, ids, a.id, s.herz(a.id))) + a.lieder.mapIndexed { i, l -> MZeile.Reihe(l, ids, i, l.id == spielt, nr = i + 1) }
    }

    private fun band(name: String): List<MZeile> {
        val lieder = s.lieder(MOrt(Art.BAND, name))
        val alben = Inhalt.alben(lieder).sortedByDescending { it.jahr }
        val id = lieder.firstOrNull()?.bandId?.ifEmpty { null }
        val kopf = gross(name, alben.flatMap { it.lieder }, zahl(R.plurals.musik_alben_zahl, alben.size)).map { it.copy(herzId = id, herz = id != null && s.herz(id)) }
        return kopf + listOfNotNull(Ueber.gemerkt(ctx, Wer.BAND, name)?.let(MZeile::Wer)) +
            MZeile.Kopf(ctx.getString(R.string.musik_alben)) + alben.map { eintrag(it).copy(unten = listOfNotNull(it.jahr.takeIf { j -> j > 0 }?.toString(), zahl(R.plurals.musik_lieder_zahl, it.lieder.size)).joinToString(" · ")) } +
            MZeile.Kopf(ctx.getString(R.string.musik_oft)) + mitBild(lieder.sortedByDescending { it.mal }.take(OFT))
    }

    private fun lieblinge(): List<MZeile> {
        val lieder = s.lieblinge().sortedBy { Sammlung.sortiert(it.titel) }
        val alben = s.alben().filter { s.herz(it.id) }
        val baender = s.lieder.filter { it.bandId.isNotEmpty() && s.herz(it.bandId) }.map { it.band }.distinct()
        if (lieder.isEmpty() && alben.isEmpty() && baender.isEmpty()) return listOf(MZeile.Satz(ctx.getString(R.string.musik_lieblinge_leer)))
        return buildList {
            if (lieder.isNotEmpty()) addAll(gross(ctx.getString(R.string.musik_lieblinge), lieder) + mitBild(lieder))
            if (alben.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_alben)))
            addAll(alben.map(::eintrag))
            if (baender.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_baender)))
            addAll(baender.map(::bandEintrag))
        }
    }

    private fun playlist(p: Playlist): List<MZeile> {
        val lieder = s.lieder(p.lieder)
        return gross(name(p), lieder).map { if (it is MZeile.Gross) it.copy(playlist = p.takeIf(Playlist::meine)) else it } +
            (if (lieder.isEmpty()) listOf(MZeile.Satz(ctx.getString(R.string.musik_playlist_leer))) else mitBild(lieder, p.meine))
    }

    private fun sammlung(t: Teilung): List<MZeile> = when (t) {
        Teilung.BAENDER -> geordnet(s.baender().map { b -> b to s.lieder(MOrt(Art.BAND, b)) }).map(::bandEintrag)
        Teilung.ALBEN -> geordnet(s.alben().sortedBy { Sammlung.sortiert(it.name) }.map { it to it.lieder }).map(::eintrag)
        Teilung.GENRES -> s.genres().map { g -> s.lieder(MOrt(Art.GENRE, g)).let { MZeile.Eintrag(g, zahl(R.plurals.musik_lieder_zahl, it.size), listOfNotNull(Lieder.bild(it.first().albumId)), MOrt(Art.GENRE, g)) } }
    }

    /** Both stand by name already; [Ordnung.NAME] leaves them. */
    private fun <T> geordnet(was: List<Pair<T, List<Lied>>>): List<T> = when (s.ordnung) {
        Ordnung.NAME -> was
        Ordnung.GEHOERT -> was.sortedByDescending { (_, l) -> l.maxOfOrNull { it.am } ?: 0 }
        Ordnung.DAZU -> was.sortedByDescending { (_, l) -> l.maxOfOrNull { it.dazu } ?: 0 }
    }.map { it.first }

    private fun gross(titel: String, lieder: List<Lied>, davor: String = zahl(R.plurals.musik_lieder_zahl, lieder.size)) =
        listOf(MZeile.Gross(Lieder.bild(lieder), titel, null, "$davor · ${lang(lieder)}", lieder.map { it.id }))

    private fun mitBild(lieder: List<Lied>, griff: Boolean = false): List<MZeile> = Folge(lieder.map { it.id }).let { ids -> lieder.mapIndexed { i, l -> MZeile.Reihe(l, ids, i, l.id == spielt, griff = griff) } }

    private fun playlists() = s.playlists.sortedBy { Sammlung.sortiert(name(it)) }

    /** „Homes: Dein Mix“ is „Dein Mix“ here, where everything is Homes'. */
    private fun name(p: Playlist) = p.name.removePrefix(Playlist.VON_HOMES).trim()

    private fun eintrag(p: Playlist) = MZeile.Eintrag(name(p), ctx.getString(R.string.musik_playlist_zahl, zahl(R.plurals.musik_lieder_zahl, p.lieder.size)), listOfNotNull(Lieder.bild(s.lieder(p.lieder))), MOrt(Art.PLAYLIST, p.id))

    fun eintrag(a: Album) = MZeile.Eintrag(a.name, a.band, listOfNotNull(Lieder.bild(a.id)), MOrt(Art.ALBUM, a.id))

    private fun bandEintrag(b: String): MZeile.Eintrag {
        val alben = Inhalt.alben(s.lieder(MOrt(Art.BAND, b)))
        return MZeile.Eintrag(b, zahl(R.plurals.musik_alben_zahl, alben.size), listOfNotNull(alben.maxByOrNull { it.jahr }?.let { Lieder.bild(it.id) }), MOrt(Art.BAND, b))
    }

    private fun lang(lieder: List<Lied>) = Liste.lang(ctx, lieder.sumOf { it.dauer })

    private fun zahl(wort: Int, n: Int) = ctx.resources.getQuantityString(wort, n, n)

    private companion object {
        const val NEBENEINANDER = 8
        const val ZULETZT = 60
        const val OFT = 10
    }
}
