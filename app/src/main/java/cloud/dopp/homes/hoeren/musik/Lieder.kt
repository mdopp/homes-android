package cloud.dopp.homes.hoeren.musik

import android.content.Context
import android.net.ConnectivityManager
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.hoeren.player.Teil

/** Songs as the player knows them. */
object Lieder {
    private const val TON = "musik/"
    private const val KLEIN = ".klein"

    /** The song's file as it is. */
    fun teil(l: Lied) = Teil(TON + l.id, Napi.MUSIK_LIED.with(l.id).path, l.dauer, l.groesse)

    /** The small file of the song whose own [t] is; null for anything else. */
    fun klein(t: Teil): Teil? = if (istTon(t.key) && !t.key.endsWith(KLEIN)) Teil(klein(t.key), Napi.MUSIK_LIED.with(t.key.removePrefix(TON)).target("1"), t.dauer, 0) else null

    fun klein(key: String) = key + KLEIN

    /** The key of the whole file beside [key]. */
    fun ganzes(key: String) = key.removeSuffix(KLEIN)

    /** The song whose sound is kept under [key]. */
    fun id(key: String) = ganzes(key).removePrefix(TON)

    fun stueck(l: Lied) = Stueck(Stueck.musikId(l.id), l.titel, l.von, l.dauer, 0, listOf(teil(l)), bild = bild(l.albumId))

    /** Null for a song that stands in no album. */
    fun bild(album: String): String? = album.ifEmpty { null }?.let { Napi.MUSIK_BILD.with(it).path }

    /** One picture for [lieder]: their album's, or four of them (a few more, should one have none). */
    fun bild(lieder: List<Lied>): String? = lieder.asSequence().map { it.albumId }.distinct().mapNotNull(::bild).take(8).toList().let { if (it.size < 4) it.firstOrNull() else Bilder.vier(it) }

    /** Whether the sound under [key] is a song's: the podcasts' cleanup leaves it alone. */
    fun istTon(key: String) = key.startsWith(TON)

    /** The piece [id] names: a song, or what the podcasts' and books' record has. */
    fun finden(ctx: Context, id: String): Stueck? =
        if (Stueck.istMusik(id)) Sammlung.von(ctx).lied(id.removePrefix(Stueck.musikId("")))?.let(::stueck) else Ablage.von(ctx).stueck(id)

    fun ohneNetz(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null

    fun teuer(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
}
