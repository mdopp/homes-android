package cloud.dopp.homes.hoeren.musik

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import cloud.dopp.homes.data.Napi.LiedJson
import cloud.dopp.homes.data.Napi.SammlungJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.Ordnung
import cloud.dopp.homes.hoeren.player.objekte
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.FutureTask

/** A song of the household's collection as this person has it; [am] when they last heard it, [mal] how often. */
data class Lied(
    val id: String, val titel: String, val von: String, val band: String, val album: String, val albumId: String,
    val cd: Int, val nr: Int, val jahr: Int, val genre: String, val dauer: Double, val dazu: Long,
    val mal: Int, val am: Long, val herz: Boolean, val bandId: String = "", val db: Double = 0.0,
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
    /** What the phone kept, read beside the rest: it is large, and most who open the app want something else. */
    private val erst = FutureTask { File(ordner, LISTE).takeIf(File::exists)?.let { f -> f.inputStream().use(Inhalt::lesen) } }
    private var neuer: Inhalt? = null

    /** Waits for [erst]: not on the main thread, unless a page of it is shown already. */
    private val da: Inhalt get() = neuer ?: (erst.get() ?: Inhalt.LEER).also { neuer = it }

    val lieder: List<Lied> @Synchronized get() = da.lieder
    val playlists: List<Playlist> @Synchronized get() = da.playlists

    /** The playlist „Dein Mix“, when the person has one. */
    val mix: String? @Synchronized get() = da.mix

    /** Whether a list ever came. */
    val hat: Boolean get() = File(ordner, LISTE).exists()

    /** What Homes called the list it sent last; asked with it, it sends only a changed one. */
    var marke: String? = null
        @Synchronized get() = field.takeIf { da !== Inhalt.LEER }
        private set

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
        Thread(erst, "musik-liste").start()
    }

    /** The list as Homes sent it, called [wie], kept as it comes; false: it was none, and the one before stands. */
    fun vonHomes(aus: InputStream, wie: String?): Boolean {
        val kommt = File(ordner.apply { mkdirs() }, "$LISTE.neu")
        kommt.outputStream().use(aus::copyTo)
        val i = kommt.inputStream().use(Inhalt::lesen)
        synchronized(this) {
            if (i == null || zu) return false.also { kommt.delete() }
            neuer = i
            marke = wie.takeIf { kommt.renameTo(File(ordner, LISTE)) }
            merken()
        }
        return true
    }

    @Synchronized
    fun lied(id: String): Lied? = da.lied(id)

    /** The song a speaker names; of several one by [von], who may be written another way. */
    @Synchronized
    fun finden(titel: String, von: String): Lied? = da.lieder.filter { it.titel.equals(titel, ignoreCase = true) }.let { l ->
        l.firstOrNull { it.von.equals(von, ignoreCase = true) || it.band.equals(von, ignoreCase = true) } ?: l.firstOrNull { it.band.isNotEmpty() && (von.contains(it.band, ignoreCase = true) || it.von.contains(von, ignoreCase = true)) }
    }

    @Synchronized
    fun playlist(id: String?): Playlist? = playlists.firstOrNull { it.id == id }

    /** The songs of [ids] that are still in the collection. */
    @Synchronized
    fun lieder(ids: List<String>): List<Lied> = ids.mapNotNull(da::lied)

    /** What the person did here stands before what Homes said. */
    @Synchronized
    fun herz(id: String): Boolean = herzen[id] ?: (da.lied(id)?.herz == true || id in da.herzAlben)

    @Synchronized
    fun lieblinge(): List<Lied> = lieder.filter { herz(it.id) }

    @Synchronized
    fun alben(): List<Album> = da.alben

    @Synchronized
    fun album(id: String): Album? = da.album(id)

    /** The songs [o] is about; of a page without songs of its own, none. */
    @Synchronized
    fun lieder(o: MOrt): List<Lied> = when (o.art) {
        Art.ALBUM -> album(o.was)?.lieder.orEmpty()
        Art.BAND -> da.band(o.was)
        Art.GENRE -> da.genre(o.was)
        Art.PLAYLIST -> lieder(playlist(o.was)?.lieder.orEmpty())
        Art.LIEBLINGE -> lieblinge()
        Art.LIED -> listOfNotNull(lied(o.was))
        else -> emptyList()
    }

    @Synchronized
    fun baender(): List<String> = da.baender

    @Synchronized
    fun genres(): List<String> = da.genres

    /** The albums heard last and when, the latest first; a play not yet counted by Homes counts here at once. */
    @Synchronized
    fun zuletzt(wieViele: Int): List<Pair<Album, Long>> {
        val hier = gehoert.groupBy({ it.first }, { it.second }).mapValues { it.value.max() }
        return alben().map { a -> a to a.lieder.maxOf { maxOf(it.am, hier[it.id] ?: 0) } }.filter { it.second > 0 }.sortedByDescending { it.second }.take(wieViele)
    }

    /** Every word must be in the title, the band or the album; what begins with the first comes first, then what is heard most. */
    fun suchen(was: String): Treffer {
        val worte = Suche.worte(was)
        if (worte.isEmpty()) return Treffer(emptyList(), emptyList(), emptyList())
        fun vorn(text: String) = if (Suche.flach(text).startsWith(worte[0])) 0 else 1
        return Treffer(
            synchronized(this) { da.worte }.filter { (_, t) -> worte.all { it in t } }.map { it.first }.sortedWith(compareBy<Lied> { vorn(it.titel) }.thenByDescending { it.mal }).take(HOECHSTENS),
            baender().filter { Suche.passt(worte, it) }.sortedBy(::vorn).take(HOECHSTENS),
            alben().filter { Suche.passt(worte, it.name, it.band) }.sortedBy { vorn(it.name) }.take(HOECHSTENS),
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
        neuer = if (da.lied(id) == null) da.mit(herzAlben = if (an) da.herzAlben + id else da.herzAlben - id) else da.mit(lieder = da.lieder.map { if (it.id == id) it.copy(herz = an) else it })
        marke = null // the list on the phone is older than this: asked for whole next time
        merken()
    }

    @Synchronized
    fun herzenOffen(): Map<String, Boolean> = LinkedHashMap(herzen)

    /** The songs of [id] as the person just put them; Homes' next list stands again. */
    @Synchronized
    fun mitPlaylist(id: String, neu: List<String>) {
        neuer = da.mit(playlists = da.playlists.map { if (it.id == id) it.copy(lieder = neu) else it })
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
        fun sortiert(s: String): String = Suche.flach(s).replace(ARTIKEL, "")

        private fun JSONArray?.worte(): List<String> = this?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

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
