package cloud.dopp.homes.hoeren.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs

/** Why the phone keeps a piece: somebody wants it now, on any net, or it came by itself, on Wi-Fi only. */
enum class Wunsch { JETZT, WLAN }

/**
 * What the phone knows of the person's listening, so that the screen stands at once and without a net: podcasts with
 * their episodes and the box's books (`regal.json`), and where they stopped, what is to be kept here, what plays, the
 * speed (`stand.json`). One per process; every change is written before the call returns and told to [hoeren].
 */
class Ablage internal constructor(private val ordner: File) {

    @get:Synchronized var podcasts: List<Podcast> = emptyList()
        private set

    @get:Synchronized var buecher: List<Stueck> = emptyList()
        private set

    /** The house's radio stations; null: this Homes has none to give. */
    @get:Synchronized var sender: List<Stueck>? = null
        private set

    @get:Synchronized var tempo: Float = 1f
        private set

    /** What was played last: the player's screen and a headset's button go on with it. */
    @get:Synchronized var zuletzt: String? = null
        private set

    /** How the person wants the books sorted. */
    @get:Synchronized var ordnung: Ordnung = Ordnung.NAME
        private set

    /** What plays on which speaker, so that it can be steered after the app was closed. */
    @get:Synchronized var auf: Pair<String, Box>? = null
        private set
    private val stellen = HashMap<String, Stelle>()

    /** Put away by the person: not under „Weiter“ until it is played again. */
    private val weg = HashSet<String>()
    private val wuensche = LinkedHashMap<String, Wunsch>()
    private val neueste = HashSet<String>()

    /** The pairing ended: whoever still holds this one writes nothing back. */
    @Volatile private var zu = false

    /** Told on the main thread that something changed. */
    val hoeren = CopyOnWriteArraySet<() -> Unit>()

    init {
        lesen(REGAL)?.let { o ->
            podcasts = o.optJSONArray(PODCASTS).objekte().map { p ->
                val folgen = p.optJSONArray(FOLGEN).objekte().map(Stueck::aus)
                Podcast(p.getString(FEED), p.getString(TITEL), folgen, p.optString(BILD).ifEmpty { null }, p.optString(SEITE).ifEmpty { null }, p.optString(TEXT))
            }
            buecher = o.optJSONArray(BUECHER).objekte().map(Stueck::aus)
            sender = o.optJSONArray(SENDER)?.objekte()?.map(Stueck::aus)
        }
        lesen(STAND)?.let { o ->
            o.optJSONArray(STELLEN).objekte().forEach { s ->
                stellen[s.getString(ID)] = Stelle(s.getDouble(SEKUNDEN), s.getDouble(DAUER), s.getBoolean(FERTIG), s.getLong(AM), s.getBoolean(OFFEN))
            }
            o.optJSONArray(WUENSCHE).objekte().forEach { w -> wuensche[w.getString(ID)] = if (w.getBoolean(WLAN)) Wunsch.WLAN else Wunsch.JETZT }
            o.optJSONArray(WEG)?.let { a -> (0 until a.length()).mapTo(weg) { a.getString(it) } }
            o.optJSONArray(NEUESTE)?.let { a -> (0 until a.length()).mapTo(neueste) { a.getString(it) } }
            tempo = o.optDouble(TEMPO, 1.0).toFloat()
            zuletzt = o.optString(ZULETZT).ifEmpty { null }
            ordnung = Ordnung.entries.firstOrNull { it.name == o.optString(ORDNUNG) } ?: Ordnung.NAME
            auf = o.optJSONObject(AUF)?.let { it.getString(ID) to Box(it.getString(BOX), it.getString(TITEL), it.optBoolean(GOOGLE, true)) }
        }
    }

    @Synchronized
    fun stueck(id: String): Stueck? = (buecher + sender.orEmpty()).firstOrNull { it.id == id } ?: podcasts.firstNotNullOfOrNull { p -> p.folgen.firstOrNull { it.id == id } }

    @Synchronized
    fun stelle(id: String): Stelle? = stellen[id]

    /** Where to begin [id]: where it was left; a heard one from the start. */
    fun beginn(id: String): Double = stelle(id)?.takeUnless { it.fertig }?.sekunden ?: 0.0

    /** Begun and not heard to the end, last heard first. */
    @Synchronized
    fun begonnen(): List<Stueck> = stellen.filter { (id, s) -> !s.fertig && s.sekunden > 0 && id !in weg }.entries.sortedByDescending { it.value.am }.mapNotNull { stueck(it.key) }

    /** Everything ever heard and when, the last first. */
    @Synchronized
    fun gehoert(): List<Pair<Stueck, Long>> = stellen.entries.sortedByDescending { it.value.am }.mapNotNull { (id, s) -> stueck(id)?.let { it to s.am } }

    /** Neither begun, heard nor put away. */
    @Synchronized
    fun neu(id: String): Boolean = id !in stellen && id !in weg

    /** Out of „Weiter“; where it was left stays known, its sound need not stay here. The answer takes it back. */
    fun weglegen(id: String): () -> Unit = aendern(STAND) {
        val wunsch = wuensche.remove(id)
        val letztes = zuletzt
        weg += id
        if (zuletzt == id) zuletzt = null
        return@aendern {
            aendern(STAND) {
                weg -= id
                wunsch?.let { wuensche[id] = it }
                zuletzt = letztes
            }
        }
    }

    /** What Homes does not have yet. */
    @Synchronized
    fun offen(): List<Pair<Stueck, Stelle>> = stellen.filterValues { it.offen }.mapNotNull { (id, st) -> stueck(id)?.let { it to st } }

    /** The later of the two stands; what is heard to the end need not stay here. True: [neu] stands. */
    fun merken(id: String, neu: Stelle): Boolean = !Stueck.istRadio(id) && aendern(STAND) {
        val alt = stellen[id]
        val gilt = alt == null || neu.am > alt.am || (neu.am == alt.am && alt.offen)
        if (gilt) {
            stellen[id] = neu
            if (neu.fertig) wuensche.remove(id)
        }
        gilt
    }

    /** What Homes said: subscriptions without their episodes, which the phone keeps, and where the person stopped. */
    fun podcastsVonHomes(w: Wissen) {
        aendern(REGAL) {
            val bekannt = podcasts.associateBy { it.feed }
            podcasts = w.podcasts.map { bekannt[it.feed]?.copy(titel = it.titel) ?: it }
            neueste.retainAll(podcasts.map { it.feed }.toSet())
        }
        w.stellen.forEach { (id, s) -> merken(id, s) }
        aufraeumen()
    }

    fun buecherVonHomes(w: Wissen) {
        aendern(REGAL) {
            val bekannt = buecher.associateBy { it.id }
            // another length: the box's files changed, they are asked for afresh
            buecher = w.buecher.map { b -> bekannt[b.id]?.takeIf { abs(it.dauer - b.dauer) < 1 }?.let { b.copy(teile = it.teile, kapitel = it.kapitel) } ?: b }
        }
        w.stellen.forEach { (id, s) -> merken(id, s) }
        aufraeumen()
    }

    /** The web page of a station, or of the podcast [s] belongs to. */
    fun seite(s: Stueck): String? = s.web ?: podcasts.firstOrNull { it.feed == s.feed }?.seite

    fun senderVonHomes(s: List<Stueck>?) = aendern(REGAL) { sender = s }

    /** A feed as just read; the episodes begun or kept here stay although it no longer has them. */
    fun folgen(frisch: Podcast) = aendern(REGAL) {
        podcasts = podcasts.map { p ->
            if (p.feed != frisch.feed) return@map p
            val da = frisch.folgen.map { it.id }.toSet()
            val bleibt = p.folgen.filter { it.id !in da && (it.id in wuensche || stellen[it.id]?.fertig == false) }
            val kapitel = p.folgen.associate { it.id to it.kapitel }
            frisch.copy(titel = p.titel, folgen = (frisch.folgen.map { it.copy(kapitel = kapitel[it.id]) } + bleibt).sortedByDescending { it.am })
        }
    }

    /** How many episodes came to the podcasts of [vorher]; one just subscribed to is not news. */
    fun neuSeit(vorher: List<Podcast>): Int {
        val bekannt = vorher.filter { it.folgen.isNotEmpty() }.associate { p -> p.feed to p.folgen.map { it.id }.toSet() }
        return podcasts.sumOf { p -> bekannt[p.feed]?.let { b -> p.folgen.count { it.id !in b } } ?: 0 }
    }

    /** An episode's chapters, looked for once. */
    fun kapitel(id: String, ks: List<Kapitel>) = aendern(REGAL) {
        podcasts = podcasts.map { p -> if (p.folgen.none { it.id == id }) p else p.copy(folgen = p.folgen.map { if (it.id == id) it.copy(kapitel = ks) else it }) }
    }

    /** A book with its files. */
    fun buch(b: Stueck) = aendern(REGAL) { buecher = buecher.map { if (it.id == b.id) b else it } }

    @Synchronized
    fun immerNeueste(feed: String): Boolean = feed in neueste

    fun immerNeueste(feed: String, an: Boolean) = aendern(STAND) { if (an) neueste.add(feed) else neueste.remove(feed) }

    /** The newest episode of every podcast whose switch is on, unless it was heard. */
    @Synchronized
    fun neuesteFolgen(): List<Stueck> = podcasts.filter { it.feed in neueste }.mapNotNull { it.folgen.firstOrNull() }.filter { stellen[it.id]?.fertig != true && it.id !in weg }

    @Synchronized
    fun irgendeineNeueste(): Boolean = neueste.isNotEmpty()

    @Synchronized
    fun gewuenscht(id: String): Wunsch? = wuensche[id]

    /** What is to be kept here, the person's own wishes first. */
    @Synchronized
    fun wuensche(): Map<String, Wunsch> = wuensche.entries.sortedBy { it.value }.associate { it.key to it.value }

    /** Keep [id] here; a wish of the person's own is never turned into one that waits for Wi-Fi. */
    fun wuenschen(id: String, w: Wunsch) = aendern(STAND) { if (wuensche[id] != Wunsch.JETZT) wuensche[id] = w }

    fun nichtMehr(id: String) = aendern(STAND) { wuensche.remove(id) }

    fun spielt(id: String) = aendern(STAND) {
        zuletzt = id
        weg -= id
        if (Stueck.istRadio(id)) stellen[id] = Stelle(0.0, 0.0, false, System.currentTimeMillis()) // only when
    }

    fun ordnen(o: Ordnung) = aendern(STAND) { ordnung = o }

    /** Which piece plays on which speaker; null: none. */
    fun aufBox(wo: Pair<String, Box>?) = aendern(STAND) { auf = wo }

    fun mitTempo(t: Float) = aendern(STAND) { tempo = t }

    /** No wish and no switch for what is not there any more. */
    private fun aufraeumen() = aendern(STAND) { (wuensche.keys + weg).filter { stueck(it) == null }.forEach { wuensche.remove(it); weg.remove(it) } }

    @Synchronized
    private fun <T> aendern(datei: String, was: () -> T): T {
        val vorher = Triple(podcasts, buecher, sender)
        val t = was()
        if (datei == STAND || vorher != Triple(podcasts, buecher, sender)) schreiben(datei, if (datei == REGAL) regal() else stand())
        MAIN.post { hoeren.forEach { it() } }
        return t
    }

    private fun regal() = JSONObject()
        .put(
            PODCASTS,
            JSONArray(
                podcasts.map { p ->
                    JSONObject().put(FEED, p.feed).put(TITEL, p.titel).put(FOLGEN, JSONArray(p.folgen.map { it.json() }))
                        .putOpt(BILD, p.bild).putOpt(SEITE, p.seite).put(TEXT, p.text)
                },
            ),
        )
        .put(BUECHER, JSONArray(buecher.map { it.json() })).putOpt(SENDER, sender?.let { s -> JSONArray(s.map { it.json() }) })

    private fun stand() = JSONObject()
        .put(
            STELLEN,
            JSONArray(
                stellen.map { (id, s) ->
                    JSONObject().put(ID, id).put(SEKUNDEN, s.sekunden).put(DAUER, s.dauer).put(FERTIG, s.fertig).put(AM, s.am).put(OFFEN, s.offen)
                },
            ),
        )
        .put(WUENSCHE, JSONArray(wuensche.map { (id, w) -> JSONObject().put(ID, id).put(WLAN, w == Wunsch.WLAN) }))
        .put(NEUESTE, JSONArray(neueste.toList())).put(WEG, JSONArray(weg.toList())).put(TEMPO, tempo.toDouble()).putOpt(ZULETZT, zuletzt).put(ORDNUNG, ordnung.name)
        .putOpt(AUF, auf?.let { (id, b) -> JSONObject().put(ID, id).put(BOX, b.id).put(TITEL, b.name).put(GOOGLE, b.google) })

    /** null: never written, or not readable: Homes and the feeds fill it again. */
    private fun lesen(name: String): JSONObject? = try {
        JSONObject(AtomicFile(File(ordner, name)).readFully().toString(Charsets.UTF_8))
    } catch (ignored: FileNotFoundException) {
        null
    } catch (ignored: IOException) {
        null
    } catch (ignored: JSONException) {
        null
    }

    private fun schreiben(name: String, o: JSONObject) {
        if (zu) return
        ordner.mkdirs()
        val f = AtomicFile(File(ordner, name))
        val s = try {
            f.startWrite()
        } catch (ignored: IOException) {
            return // no room: what is in memory holds until the next change
        }
        try {
            s.write(o.toString().toByteArray())
            f.finishWrite(s)
        } catch (ignored: IOException) {
            f.failWrite(s)
        }
    }

    companion object {
        private const val REGAL = "regal.json"
        private const val STAND = "stand.json"
        private const val PODCASTS = "podcasts"
        private const val BUECHER = "buecher"
        private const val SENDER = "sender"
        private const val FOLGEN = "folgen"
        private const val FEED = "feed"
        private const val TITEL = "titel"
        private const val BILD = "bild"
        private const val SEITE = "seite"
        private const val TEXT = "text"
        private const val STELLEN = "stellen"
        private const val ID = "id"
        private const val SEKUNDEN = "sekunden"
        private const val DAUER = "dauer"
        private const val FERTIG = "fertig"
        private const val AM = "am"
        private const val OFFEN = "offen"
        private const val WUENSCHE = "wuensche"
        private const val WLAN = "wlan"
        private const val NEUESTE = "neueste"
        private const val WEG = "weg"
        private const val TEMPO = "tempo"
        private const val ZULETZT = "zuletzt"
        private const val ORDNUNG = "ordnung"
        private const val AUF = "auf"
        private const val BOX = "box"
        private const val GOOGLE = "google"
        private val MAIN = Handler(Looper.getMainLooper())

        /** The app's folder of the player: its record and the sound kept here. */
        fun ordner(ctx: Context) = File(ctx.applicationContext.filesDir, "hoeren")

        private var eine: Ablage? = null

        fun von(ctx: Context): Ablage = synchronized(this) { eine?.takeIf { it.ordner == ordner(ctx) } ?: Ablage(ordner(ctx)).also { eine = it } }

        /** The pairing ends: nothing of this person stays. */
        fun vergessen(ctx: Context) = synchronized(this) {
            von(ctx).zu = true
            eine = null
            File(ordner(ctx), REGAL).delete()
            File(ordner(ctx), STAND).delete()
        }
    }
}
