package cloud.dopp.homes.hoeren.musik

import android.util.JsonReader
import android.util.JsonToken
import cloud.dopp.homes.data.Napi.LiedJson
import cloud.dopp.homes.data.Napi.SammlungJson
import cloud.dopp.homes.hoeren.player.Liste
import java.io.IOException
import java.io.InputStream

/**
 * The collection as Homes sent it, never changed, only replaced. A household has tens of thousands of songs, so it is
 * read as a stream, a word that stands in many songs is kept once, and what the pages ask for again and again is found
 * without going through all of them.
 */
internal class Inhalt(val lieder: List<Lied>, val playlists: List<Playlist>, val mix: String?, val herzAlben: Set<String>) {
    private val nachId by lazy { lieder.associateBy { it.id } }
    private val nachBand by lazy { lieder.groupBy { it.band } }
    private val nachGenre by lazy { lieder.groupBy { it.genre } }
    private val nachAlbum by lazy { alben.associateBy { it.id } }
    val alben by lazy { alben(lieder) }
    val baender by lazy { nachBand.keys.filter { it.isNotEmpty() }.sortedBy(Sammlung::sortiert) }
    val genres by lazy { nachGenre.keys.filter { it.isNotEmpty() }.sortedBy(Sammlung::sortiert) }

    /** What a song is found by, as [Liste.flach] has it. */
    val worte by lazy { lieder.map { it to Liste.flach("${it.titel} ${it.von} ${it.album}") } }

    fun lied(id: String): Lied? = nachId[id]

    fun album(id: String): Album? = nachAlbum[id]

    fun band(name: String): List<Lied> = nachBand[name].orEmpty()

    fun genre(name: String): List<Lied> = nachGenre[name].orEmpty()

    fun mit(lieder: List<Lied> = this.lieder, playlists: List<Playlist> = this.playlists, herzAlben: Set<String> = this.herzAlben) = Inhalt(lieder, playlists, mix, herzAlben)

    companion object {
        val LEER = Inhalt(emptyList(), emptyList(), null, emptySet())

        /** One album per id; a song without one stands in none. */
        fun alben(aus: List<Lied>): List<Album> = aus.filter { it.albumId.isNotEmpty() }.groupBy { it.albumId }.map { (id, ls) ->
            val erst = ls.first()
            Album(id, erst.album, erst.band, ls.maxOf { it.jahr }, ls.sortedWith(compareBy({ it.cd }, { it.nr }, { it.titel })))
        }

        /** Null: it is no collection, or not whole. */
        fun lesen(aus: InputStream): Inhalt? = try {
            JsonReader(aus.bufferedReader()).use(::ausJson)
        } catch (ignored: IOException) {
            null
        } catch (ignored: IllegalStateException) { // another kind of value than Homes sends
            null
        }

        private fun ausJson(r: JsonReader): Inhalt? {
            val einmal = HashMap<String, String>()
            var lieder: List<Lied>? = null
            var playlists = emptyList<Playlist>()
            var mix = ""
            var herzen = emptySet<String>()
            r.objekt { name ->
                when (name) {
                    SammlungJson.LIEDER -> lieder = liste { lied { w -> einmal.getOrPut(w) { w } } }
                    SammlungJson.PLAYLISTS -> playlists = liste { playlist() }
                    SammlungJson.MIX -> mix = nextString()
                    SammlungJson.HERZ_ALBEN -> herzen = liste { nextString() }.toHashSet()
                    else -> skipValue()
                }
            }
            return lieder?.let { Inhalt(it, playlists, mix.ifEmpty { null }, herzen) }
        }

        private fun JsonReader.lied(einmal: (String) -> String): Lied {
            val worte = HashMap<String, String>()
            val zahlen = HashMap<String, Double>()
            var herz = false
            objekt { name ->
                when (peek()) {
                    JsonToken.STRING -> worte[name] = nextString()
                    JsonToken.NUMBER -> zahlen[name] = nextDouble()
                    JsonToken.BOOLEAN -> herz = nextBoolean() // the only one
                    else -> skipValue()
                }
            }
            fun wort(k: String) = worte[k].orEmpty()
            fun oft(k: String) = einmal(wort(k))
            fun zahl(k: String) = zahlen[k] ?: 0.0
            return Lied(
                wort(LiedJson.ID), wort(LiedJson.TITEL), oft(LiedJson.VON), oft(LiedJson.BAND), oft(LiedJson.ALBUM), oft(LiedJson.ALBUM_ID),
                zahl(LiedJson.CD).toInt(), zahl(LiedJson.NR).toInt(), zahl(LiedJson.JAHR).toInt(), oft(LiedJson.GENRE), zahl(LiedJson.DAUER), zahl(LiedJson.GROESSE).toLong(),
                zahl(LiedJson.DAZU).toLong(), zahl(LiedJson.MAL).toInt(), zahl(LiedJson.ZULETZT).toLong(), herz, oft(LiedJson.BAND_ID),
            )
        }

        private fun JsonReader.playlist(): Playlist {
            var p = Playlist("", "", emptyList(), false)
            objekt { name ->
                p = when (name) {
                    LiedJson.ID -> p.copy(id = nextString())
                    SammlungJson.NAME -> p.copy(name = nextString())
                    SammlungJson.LIEDER -> p.copy(lieder = liste { nextString() })
                    SammlungJson.EIGEN -> p.copy(eigen = nextBoolean())
                    else -> p.also { skipValue() }
                }
            }
            return p
        }

        private fun JsonReader.objekt(feld: JsonReader.(String) -> Unit) {
            beginObject()
            while (hasNext()) feld(nextName())
            endObject()
        }

        private fun <T> JsonReader.liste(eines: JsonReader.() -> T): List<T> = buildList {
            if (peek() == JsonToken.NULL) return@buildList nextNull()
            beginArray()
            while (hasNext()) add(eines())
            endArray()
        }
    }
}
