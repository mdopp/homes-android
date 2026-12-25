package cloud.dopp.homes.hoeren.musik

import android.content.Context
import androidx.annotation.DrawableRes
import cloud.dopp.homes.R
import cloud.dopp.homes.hoeren.player.Liste

/** A page of the music; [START] is where „Musik“ opens. */
enum class Art { START, ALBUM, BAND, GENRE, PLAYLIST, LIEBLINGE, SAMMLUNG, PLAYLISTS }

/** Where one is: the page and what it is of (an id, a name, for [Art.SAMMLUNG] a [Teilung]). */
data class MOrt(val art: Art, val was: String = "")

/** How the collection is looked through. */
enum class Teilung(val wort: Int) { BAENDER(R.string.musik_baender), ALBEN(R.string.musik_alben), GENRES(R.string.musik_genres) }

/** One line of a page. */
sealed class MZeile {
    data class Kopf(val text: String) : MZeile()
    data class Satz(val text: String) : MZeile()
    data class Mix(val bilder: List<String>, val unten: String, val ids: List<String>, val ort: MOrt) : MZeile()
    data class Kacheln(val alben: List<Eintrag>) : MZeile()
    data class Punkt(@DrawableRes val bild: Int, val name: String, val zahl: Int?, val ort: MOrt?) : MZeile()

    /** The head of an album, a band or a playlist; [band]: tapped, it leads there; [herz] of [herzId], null: has none. */
    data class Gross(val bild: String?, val titel: String, val band: String?, val unten: String, val ids: List<String>, val herzId: String? = null, val herz: Boolean = false, val playlist: Playlist? = null) : MZeile()

    /** A song among [ids], at [index]; [nr] in its album, else with its cover; [griff]: it can be moved and swiped out. */
    data class Reihe(val lied: Lied, val ids: List<String>, val index: Int, val spielt: Boolean, val nr: Int? = null, val griff: Boolean = false) : MZeile()
    data class Eintrag(val titel: String, val unten: String, val bild: String?, val ort: MOrt) : MZeile()
    data class Wunsch(val was: String) : MZeile()
    object NeuePlaylist : MZeile()
}

/** The lines of the pages, from the collection on the phone; [spielt]: the song that is heard now. */
class Seiten(private val ctx: Context, private val s: Sammlung, private val spielt: String?) {

    fun zeilen(o: MOrt, suche: String = ""): List<MZeile> = when {
        suche.isNotBlank() -> suchen(suche.trim())
        o.art == Art.START -> start()
        o.art == Art.ALBUM -> s.album(o.was)?.let(::album).orEmpty()
        o.art == Art.BAND -> band(o.was)
        o.art == Art.GENRE -> s.lieder.filter { it.genre == o.was }.let { gross(o.was, it) + mitBild(it) }
        o.art == Art.PLAYLIST -> s.playlist(o.was)?.let(::playlist).orEmpty()
        o.art == Art.LIEBLINGE -> lieblinge()
        o.art == Art.PLAYLISTS -> playlists().map(::eintrag) + MZeile.NeuePlaylist
        else -> sammlung(Teilung.valueOf(o.was))
    }

    private fun start(): List<MZeile> {
        if (s.lieder.isEmpty()) return emptyList()
        val mix = s.playlist(s.mix)?.let { p -> s.lieder(p.lieder) }.orEmpty()
        val zuletzt = s.zuletzt(NEBENEINANDER)
        return buildList {
            if (mix.isNotEmpty()) add(MZeile.Mix(mix.map { it.albumId }.distinct().take(VIER).map(Lieder::bild), zahl(R.plurals.musik_mix_lieder, mix.size), mix.map { it.id }, MOrt(Art.PLAYLIST, s.mix.orEmpty())))
            if (zuletzt.isNotEmpty()) {
                add(MZeile.Kopf(ctx.getString(R.string.musik_zuletzt)))
                add(MZeile.Kacheln(zuletzt.map(::eintrag)))
            }
            add(MZeile.Kopf(ctx.getString(R.string.musik_sammlung)))
            add(MZeile.Punkt(R.drawable.ic_herz, ctx.getString(R.string.musik_lieblinge), s.lieblinge().size, MOrt(Art.LIEBLINGE)))
            add(MZeile.Punkt(R.drawable.ic_band, ctx.getString(R.string.musik_baender_alben), s.baender().size, MOrt(Art.SAMMLUNG, Teilung.BAENDER.name)))
            add(MZeile.Punkt(R.drawable.ic_playlist, ctx.getString(R.string.musik_playlists), playlists().size, MOrt(Art.PLAYLISTS)))
            add(MZeile.Punkt(R.drawable.ic_ctl_plus, ctx.getString(R.string.musik_entdecken), null, null))
        }
    }

    private fun suchen(was: String): List<MZeile> {
        val t = s.suchen(was)
        val weitere = t.baender.map(::bandEintrag).map { it.copy(unten = ctx.getString(R.string.musik_art_band, it.unten)) } + t.alben.map(::eintrag).map { it.copy(unten = ctx.getString(R.string.musik_art_album, it.unten)) } + playlists().filter { Liste.flach(was) in Liste.flach(it.name) }.map(::eintrag)
        return buildList {
            if (t.lieder.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_lieder)))
            addAll(mitBild(t.lieder))
            if (weitere.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_baender_alben)))
            addAll(weitere)
            add(MZeile.Kopf(ctx.getString(R.string.musik_nicht_dabei)))
            add(MZeile.Wunsch(was))
        }
    }

    private fun album(a: Album): List<MZeile> {
        val ids = a.lieder.map { it.id }
        val unten = listOfNotNull(a.jahr.takeIf { it > 0 }?.toString(), lang(a.lieder)).joinToString("") { "· $it " }.trim()
        return listOf(MZeile.Gross(Lieder.bild(a.id), a.name, a.band, unten, ids, a.id, s.herz(a.id))) + a.lieder.mapIndexed { i, l -> MZeile.Reihe(l, ids, i, l.id == spielt, nr = i + 1) }
    }

    private fun band(name: String): List<MZeile> {
        val lieder = s.lieder.filter { it.band == name }
        val alben = s.alben(lieder).sortedByDescending { it.jahr }
        return gross(name, alben.flatMap { it.lieder }, zahl(R.plurals.musik_alben_zahl, alben.size)) +
            MZeile.Kopf(ctx.getString(R.string.musik_alben)) + alben.map { eintrag(it).copy(unten = listOfNotNull(it.jahr.takeIf { j -> j > 0 }?.toString(), zahl(R.plurals.musik_lieder_zahl, it.lieder.size)).joinToString(" · ")) } +
            MZeile.Kopf(ctx.getString(R.string.musik_oft)) + mitBild(lieder.sortedByDescending { it.mal }.take(OFT))
    }

    private fun lieblinge(): List<MZeile> {
        val lieder = s.lieblinge().sortedBy { Sammlung.sortiert(it.titel) }
        val alben = s.alben().filter { s.herz(it.id) }
        if (lieder.isEmpty() && alben.isEmpty()) return listOf(MZeile.Satz(ctx.getString(R.string.musik_lieblinge_leer)))
        return buildList {
            if (lieder.isNotEmpty()) addAll(gross(ctx.getString(R.string.musik_lieblinge), lieder) + mitBild(lieder))
            if (alben.isNotEmpty()) add(MZeile.Kopf(ctx.getString(R.string.musik_alben)))
            addAll(alben.map(::eintrag))
        }
    }

    private fun playlist(p: Playlist): List<MZeile> {
        val lieder = s.lieder(p.lieder)
        return gross(name(p), lieder).map { if (it is MZeile.Gross) it.copy(playlist = p.takeIf(Playlist::meine)) else it } +
            (if (lieder.isEmpty()) listOf(MZeile.Satz(ctx.getString(R.string.musik_playlist_leer))) else mitBild(lieder, p.meine))
    }

    private fun sammlung(t: Teilung): List<MZeile> = when (t) {
        Teilung.BAENDER -> s.baender().map(::bandEintrag)
        Teilung.ALBEN -> s.alben().sortedBy { Sammlung.sortiert(it.name) }.map(::eintrag)
        Teilung.GENRES -> s.genres().map { g -> s.lieder.filter { it.genre == g }.let { MZeile.Eintrag(g, zahl(R.plurals.musik_lieder_zahl, it.size), Lieder.bild(it.first().albumId), MOrt(Art.GENRE, g)) } }
    }

    private fun gross(titel: String, lieder: List<Lied>, davor: String = zahl(R.plurals.musik_lieder_zahl, lieder.size)) =
        listOf(MZeile.Gross(lieder.firstOrNull()?.let { Lieder.bild(it.albumId) }, titel, null, "$davor · ${lang(lieder)}", lieder.map { it.id }))

    private fun mitBild(lieder: List<Lied>, griff: Boolean = false): List<MZeile> = lieder.map { it.id }.let { ids -> lieder.mapIndexed { i, l -> MZeile.Reihe(l, ids, i, l.id == spielt, griff = griff) } }

    private fun playlists() = s.playlists.sortedBy { Sammlung.sortiert(name(it)) }

    /** „Homes: Dein Mix“ is „Dein Mix“ here, where everything is Homes'. */
    private fun name(p: Playlist) = p.name.removePrefix(Playlist.VON_HOMES).trim()

    private fun eintrag(p: Playlist) = MZeile.Eintrag(name(p), ctx.getString(R.string.musik_playlist_zahl, zahl(R.plurals.musik_lieder_zahl, p.lieder.size)), s.lieder(p.lieder.take(1)).firstOrNull()?.let { Lieder.bild(it.albumId) }, MOrt(Art.PLAYLIST, p.id))

    private fun eintrag(a: Album) = MZeile.Eintrag(a.name, a.band, Lieder.bild(a.id), MOrt(Art.ALBUM, a.id))

    private fun bandEintrag(b: String): MZeile.Eintrag {
        val alben = s.alben(s.lieder.filter { it.band == b })
        return MZeile.Eintrag(b, zahl(R.plurals.musik_alben_zahl, alben.size), alben.maxByOrNull { it.jahr }?.let { Lieder.bild(it.id) }, MOrt(Art.BAND, b))
    }

    private fun lang(lieder: List<Lied>) = Liste.lang(ctx, lieder.sumOf { it.dauer })

    private fun zahl(wort: Int, n: Int) = ctx.resources.getQuantityString(wort, n, n)

    private companion object {
        const val NEBENEINANDER = 3
        const val VIER = 4
        const val OFT = 10
    }
}
