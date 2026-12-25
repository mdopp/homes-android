package cloud.dopp.homes.hoeren.musik

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import cloud.dopp.homes.data.Napi.LiedJson
import cloud.dopp.homes.data.Napi.SammlungJson
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Liste
import cloud.dopp.homes.hoeren.player.Ordnung
import cloud.dopp.homes.hoeren.player.objekte
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet

/** A song of the household's collection as this person has it; [am] when they last heard it, [mal] how often. */
data class Lied(
    val id: String, val titel: String, val von: String, val band: String, val album: String, val albumId: String,
    val cd: Int, val nr: Int, val jahr: Int, val genre: String, val dauer: Double, val groesse: Long, val dazu: Long,
    val mal: Int, val am: Long, val herz: Boolean, val bandId: String = "",
)

data class Playlist(val id: String, val name: String, val lieder: List<String>, val eigen: Boolean) {
    /** One the person changes; Homes' own are made anew by Homes. */
    val meine: Boolean get() = eigen && !name.startsWith(VON_HOMES)

    companion object {
        const val VON_HOMES = "Homes:"
    }
}

/** An album: its songs in their order. */
data class Album(val id: String, val name: String, val band: String, val jahr: Int, val lieder: List<Lied>)

/** The songs in the player, which one plays and where in it: after the app's end it goes on there. */
data class Schlange(val lieder: List<String>, val index: Int, val ms: Long)

/** What a word finds. */
data class Treffer(val lieder: List<Lied>, val baender: List<String>, val alben: List<Album>)

/**
 * The household's music on the phone (owner 2026-12-25): the whole list as Homes sent it (`musik.json`), so searching and
 * browsing need no net; and what the person did that Homes does not have yet, plays and hearts (`musik-stand.json`).
 * One per process; a change is written before the call returns and told to [hoeren].
 */
class Sammlung internal constructor(private val ordner: File) {
    @get:Synchronized var lieder: List<Lied> = emptyList()
        private set

    @get:Synchronized var playlists: List<Playlist> = emptyList()
        private set

    /** The playlist „Dein Mix“, when the person has one. */
    @get:Synchronized var mix: String? = null
        private set

    /** What Homes called the list it sent last; asked with it, it sends only a changed one. */
    @get:Synchronized var marke: String? = null
        private set
    private var nachId: Map<String, Lied> = emptyMap()
    private val herzAlben = HashSet<String>()

    /** Heard and not yet counted by Homes: the song and when. */
    private val gehoert = ArrayList<Pair<String, Long>>()

    /** Hearts set or taken here that Homes does not know yet. */
    private val herzen = LinkedHashMap<String, Boolean>()

    /** What played last, for the headset's button and „Weiterhören“. */
    @get:Synchronized var schlange: Schlange? = null
        private set

    /** The pages whose songs the person wants on the phone, the first wanted first; and how much room music may take, in GB. */
    @get:Synchronized var fest: List<MOrt> = emptyList()
        private set

    @get:Synchronized var grenze = GRENZE
        private set

    @get:Synchronized var ordnung = Ordnung.NAME
        private set

    @Volatile private var zu = false
    val hoeren = CopyOnWriteArraySet<() -> Unit>()

    init {
        lesen(STAND)?.let { o ->
            o.optJSONArray(GEHOERT).objekte().forEach { gehoert += it.getString(LiedJson.ID) to it.getLong(AM) }
            o.optJSONArray(HERZEN).objekte().forEach { herzen[it.getString(LiedJson.ID)] = it.getBoolean(LiedJson.HERZ) }
            marke = o.optString(MARKE).ifEmpty { null }
            schlange = o.optJSONObject(SCHLANGE)?.let { Schlange(it.optJSONArray(SammlungJson.LIEDER).worte(), it.optInt(INDEX), it.optLong(MS)) }
            fest = o.optJSONArray(FEST).objekte().map { MOrt(Art.valueOf(it.getString(ART)), it.getString(LiedJson.ID)) }
            grenze = o.optInt(PLATZ, GRENZE)
            ordnung = Ordnung.entries[o.optInt(ORDNUNG)]
        }
        lesen(LISTE)?.let(::aufnehmen) ?: run { marke = null }
    }

    /** The list as Homes sent it, called [wie]. */
    @Synchronized
    fun vonHomes(o: JSONObject, wie: String?) {
        aufnehmen(o)
        marke = wie.takeIf { schreiben(LISTE, o) }
        merken()
    }

    private fun aufnehmen(o: JSONObject) {
        lieder = o.optJSONArray(SammlungJson.LIEDER).objekte().map(::lied)
        nachId = lieder.associateBy { it.id }
        playlists = o.optJSONArray(SammlungJson.PLAYLISTS).objekte().map { Playlist(it.getString(LiedJson.ID), it.optString(SammlungJson.NAME), it.optJSONArray(SammlungJson.LIEDER).worte(), it.optBoolean(SammlungJson.EIGEN)) }
        mix = o.optString(SammlungJson.MIX).ifEmpty { null }
        herzAlben.clear()
        herzAlben += o.optJSONArray(SammlungJson.HERZ_ALBEN).worte()
    }

    @Synchronized
    fun lied(id: String): Lied? = nachId[id]

    @Synchronized
    fun playlist(id: String?): Playlist? = playlists.firstOrNull { it.id == id }

    /** The songs of [ids] that are still in the collection. */
    @Synchronized
    fun lieder(ids: List<String>): List<Lied> = ids.mapNotNull(nachId::get)

    /** What the person did here stands before what Homes said. */
    @Synchronized
    fun herz(id: String): Boolean = herzen[id] ?: (nachId[id]?.herz == true || id in herzAlben)

    @Synchronized
    fun lieblinge(): List<Lied> = lieder.filter { herz(it.id) }

    /** One album per id; a song without one stands in none. */
    fun alben(aus: List<Lied> = lieder): List<Album> = aus.filter { it.albumId.isNotEmpty() }.groupBy { it.albumId }.map { (id, ls) ->
        val erst = ls.first()
        Album(id, erst.album, erst.band, ls.maxOf { it.jahr }, ls.sortedWith(compareBy({ it.cd }, { it.nr }, { it.titel })))
    }

    fun album(id: String): Album? = alben(lieder.filter { it.albumId == id }).firstOrNull()

    /** The songs [o] is about; of a page without songs of its own, none. */
    fun lieder(o: MOrt): List<Lied> = when (o.art) {
        Art.ALBUM -> album(o.was)?.lieder.orEmpty()
        Art.BAND -> lieder.filter { it.band == o.was }
        Art.GENRE -> lieder.filter { it.genre == o.was }
        Art.PLAYLIST -> lieder(playlist(o.was)?.lieder.orEmpty())
        Art.LIEBLINGE -> lieblinge()
        Art.LIED -> listOfNotNull(lied(o.was))
        else -> emptyList()
    }

    fun baender(): List<String> = lieder.map { it.band }.filter { it.isNotEmpty() }.distinct().sortedBy(::sortiert)

    fun genres(): List<String> = lieder.map { it.genre }.filter { it.isNotEmpty() }.distinct().sortedBy(::sortiert)

    /** The albums heard last, the latest first; a play not yet counted by Homes counts here at once. */
    @Synchronized
    fun zuletzt(wieViele: Int): List<Album> {
        val hier = gehoert.groupBy({ it.first }, { it.second }).mapValues { it.value.max() }
        return alben().map { a -> a to a.lieder.maxOf { maxOf(it.am, hier[it.id] ?: 0) } }.filter { it.second > 0 }.sortedByDescending { it.second }.take(wieViele).map { it.first }
    }

    /** Every word must be in the title, the band or the album; what begins with the first comes first, then what is heard most. */
    fun suchen(was: String): Treffer {
        val worte = Liste.flach(was).split(' ').filter { it.isNotEmpty() }
        if (worte.isEmpty()) return Treffer(emptyList(), emptyList(), emptyList())
        fun passt(text: String) = Liste.flach(text).let { t -> worte.all { it in t } }
        fun vorn(text: String) = if (Liste.flach(text).startsWith(worte[0])) 0 else 1
        return Treffer(
            lieder.filter { passt("${it.titel} ${it.von} ${it.album}") }.sortedWith(compareBy<Lied> { vorn(it.titel) }.thenByDescending { it.mal }).take(HOECHSTENS),
            baender().filter(::passt).sortedBy(::vorn).take(HOECHSTENS),
            alben().filter { passt("${it.name} ${it.band}") }.sortedBy { vorn(it.name) }.take(HOECHSTENS),
        )
    }

    // --- what the person does ---

    @Synchronized
    fun mitFest(o: MOrt, an: Boolean) {
        fest = if (an) fest + o else fest - o
        merken()
    }

    @Synchronized
    fun mitGrenze(gb: Int) {
        grenze = gb
        merken()
    }

    @Synchronized
    fun mitOrdnung(nach: Ordnung) {
        ordnung = nach
        merken()
    }

    /** Another song is on the phone, or one less. */
    fun neu() = MAIN.post { hoeren.forEach { it() } }

    @Synchronized
    fun mitHerz(id: String, an: Boolean) {
        herzen[id] = an
        merken()
    }

    /** Homes has the heart of [id] as [an]; one tapped again meanwhile is still to be sent. */
    @Synchronized
    fun herzDa(id: String, an: Boolean) {
        if (herzen[id] != an) return
        herzen.remove(id)
        if (id in nachId) {
            lieder = lieder.map { if (it.id == id) it.copy(herz = an) else it }
            nachId = lieder.associateBy { it.id }
        } else if (an) {
            herzAlben += id
        } else {
            herzAlben -= id
        }
        marke = null // the list on the phone is older than this: asked for whole next time
        merken()
    }

    @Synchronized
    fun herzenOffen(): Map<String, Boolean> = LinkedHashMap(herzen)

    /** The songs of [id] as the person just put them; Homes' next list stands again. */
    @Synchronized
    fun mitPlaylist(id: String, neu: List<String>) {
        playlists = playlists.map { if (it.id == id) it.copy(lieder = neu) else it }
        merken()
    }

    @Synchronized
    fun gehoert(id: String, am: Long) {
        gehoert += id to am
        merken()
    }

    /** Written every few seconds while it plays; nobody is told, nothing on a screen changes by it. */
    @Synchronized
    fun mitSchlange(s: Schlange) {
        schlange = s
        stand()
    }

    @Synchronized
    fun gehoertOffen(): List<Pair<String, Long>> = gehoert.toList()

    /** Homes counted the first [n]. */
    @Synchronized
    fun gezaehlt(n: Int) {
        gehoert.subList(0, n.coerceIn(0, gehoert.size)).clear()
        merken()
    }

    private fun merken() {
        stand()
        neu()
    }

    private fun stand() {
        schreiben(
            STAND,
            JSONObject().putOpt(MARKE, marke)
                .putOpt(SCHLANGE, schlange?.let { JSONObject().put(SammlungJson.LIEDER, JSONArray(it.lieder)).put(INDEX, it.index).put(MS, it.ms) })
                .put(FEST, JSONArray(fest.map { JSONObject().put(ART, it.art.name).put(LiedJson.ID, it.was) })).put(PLATZ, grenze).put(ORDNUNG, ordnung.ordinal)
                .put(GEHOERT, JSONArray(gehoert.map { (id, am) -> JSONObject().put(LiedJson.ID, id).put(AM, am) }))
                .put(HERZEN, JSONArray(herzen.map { (id, an) -> JSONObject().put(LiedJson.ID, id).put(LiedJson.HERZ, an) })),
        )
    }

    private fun lesen(name: String): JSONObject? = try {
        JSONObject(AtomicFile(File(ordner, name)).readFully().toString(Charsets.UTF_8))
    } catch (ignored: IOException) {
        null
    } catch (ignored: JSONException) {
        null
    }

    private fun schreiben(name: String, o: JSONObject): Boolean {
        if (zu) return false
        ordner.mkdirs()
        val f = AtomicFile(File(ordner, name))
        val s = try {
            f.startWrite()
        } catch (ignored: IOException) {
            return false
        }
        return try {
            s.write(o.toString().toByteArray())
            f.finishWrite(s)
            true
        } catch (ignored: IOException) {
            f.failWrite(s)
            false
        }
    }

    companion object {
        private const val LISTE = "musik.json"
        private const val STAND = "musik-stand.json"
        private const val GEHOERT = "gehoert"
        private const val HERZEN = "herzen"
        private const val MARKE = "marke"
        private const val SCHLANGE = "schlange"
        private const val INDEX = "index"
        private const val MS = "ms"
        private const val AM = "am"
        private const val FEST = "fest"
        private const val ART = "art"
        private const val PLATZ = "platz"
        private const val ORDNUNG = "ordnung"
        private const val GRENZE = 5
        private const val HOECHSTENS = 50
        private val MAIN = Handler(Looper.getMainLooper())
        private val ARTIKEL = Regex("^(the|die|der|das) ")

        /** „The Beatles“ stands under B. */
        fun sortiert(s: String): String = Liste.flach(s).replace(ARTIKEL, "")

        private fun JSONArray?.worte(): List<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

        private fun lied(o: JSONObject) = Lied(
            o.getString(LiedJson.ID), o.optString(LiedJson.TITEL), o.optString(LiedJson.VON), o.optString(LiedJson.BAND), o.optString(LiedJson.ALBUM), o.optString(LiedJson.ALBUM_ID),
            o.optInt(LiedJson.CD), o.optInt(LiedJson.NR), o.optInt(LiedJson.JAHR), o.optString(LiedJson.GENRE), o.optDouble(LiedJson.DAUER, 0.0), o.optLong(LiedJson.GROESSE),
            o.optLong(LiedJson.DAZU), o.optInt(LiedJson.MAL), o.optLong(LiedJson.ZULETZT), o.optBoolean(LiedJson.HERZ), o.optString(LiedJson.BAND_ID),
        )

        private var eine: Sammlung? = null

        fun von(ctx: Context): Sammlung = synchronized(this) { Ablage.ordner(ctx).let { o -> eine?.takeIf { it.ordner == o } ?: Sammlung(o).also { eine = it } } }

        /** The pairing ends: nothing of this person stays. */
        fun vergessen(ctx: Context) = synchronized(this) {
            von(ctx).zu = true
            eine = null
            listOf(LISTE, STAND).forEach { File(Ablage.ordner(ctx), it).delete() }
        }
    }
}
