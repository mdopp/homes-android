package cloud.dopp.homes.hoeren.player

import androidx.annotation.DrawableRes
import cloud.dopp.homes.R
import org.json.JSONArray
import org.json.JSONObject

/** One audio file: its [key] on the phone, where it is loaded from ([uri]), seconds, and its size (0: not known). */
data class Teil(val key: String, val uri: String, val dauer: Double, val groesse: Long)

/** Where somebody stopped, in seconds over the whole; [offen]: Homes does not have it yet. */
data class Stelle(val sekunden: Double, val dauer: Double, val fertig: Boolean, val am: Long, val offen: Boolean = false)

/**
 * What one hears: an episode of [feed] by its own id [folge], or the book [buch] of the box. [von] is the podcast or
 * the author, or it is one of the house's radio stations ([radio]); [am] when an episode came out, [bild] and [text] its own picture and what it is about,
 * [kapitel] its chapters (null: not looked for yet), [kapitelVon] where the feed says they are, [marken] those its words name. A book's files ([teile]) are asked for when it is first wanted. [web]: a station's own website.
 */
data class Stueck(
    val id: String,
    val titel: String,
    val von: String,
    val dauer: Double,
    val am: Long,
    val teile: List<Teil>,
    val feed: String? = null,
    val bild: String? = null,
    val text: String = "",
    val kapitelVon: String? = null,
    val kapitel: List<Kapitel>? = null,
    val marken: List<Kapitel> = emptyList(),
    val web: String? = null,
) {
    val folge: String? get() = feed?.let { id.removePrefix(it + TRENNER) }
    val buch: String? get() = if (id.startsWith(BUCH)) id.removePrefix(BUCH) else null

    /** A station's address in the house's list; it runs live: no end, no place, nothing to keep. */
    val radio: String? get() = if (istRadio(id)) id.removePrefix(RADIO) else null

    /** A song of the household's collection ([cloud.dopp.homes.hoeren.musik.Sammlung]): it plays in a row with others, and keeps no place. */
    val musik: String? get() = if (istMusik(id)) id.removePrefix(MUSIK) else null

    /** What stands where it has no picture. */
    @get:DrawableRes
    val zeichen: Int get() = when {
        musik != null -> R.drawable.ic_modul_musik
        radio != null -> R.drawable.ic_radio
        buch != null -> R.drawable.ic_buch
        else -> R.drawable.ic_modul_podcasts
    }

    /** What a station plays, when somebody said so. */
    val sagtRadio: String get() = von.takeUnless { it == OHNE }.orEmpty()

    /** What a station sends of the song on air; its description where it says nothing of use. */
    fun aufSendung(sagt: String?): String = sagt?.trim()?.takeIf { it.any(Char::isLetter) && !it.equals(titel, ignoreCase = true) } ?: von

    /** What Homes tells a speaker to play: a book by its id, the box fetches it itself. */
    val adresse: String get() = if (buch != null) id else teile.first().uri

    /** A phone plays only a secure address, a speaker any. */
    val nurBox: Boolean get() = radio != null && teile.first().uri.startsWith("http:")

    fun json(): JSONObject = JSONObject()
        .put(ID, id).put(TITEL, titel).put(VON, von).put(DAUER, dauer).put(AM, am).putOpt(FEED, feed).putOpt(BILD, bild).put(TEXT, text).putOpt(KAPITEL_VON, kapitelVon).putOpt(WEB, web)
        .putOpt(KAPITEL, kapitel?.let { JSONArray(it.map(Kapitel::json)) })
        .putOpt(MARKEN, marken.ifEmpty { null }?.let { JSONArray(it.map(Kapitel::json)) })
        .put(TEILE, JSONArray(teile.map { JSONObject().put(ID, it.key).put(URI, it.uri).put(DAUER, it.dauer).put(GROESSE, it.groesse) }))

    companion object {
        private const val TRENNER = "\n"
        private const val BUCH = "buch:"
        private const val RADIO = "radio:"
        private const val MUSIK = "musik:"
        private const val OHNE = "Radio"
        private const val ID = "id"
        private const val TITEL = "titel"
        private const val VON = "von"
        private const val DAUER = "dauer"
        private const val AM = "am"
        private const val FEED = "feed"
        private const val BILD = "bild"
        private const val TEXT = "text"
        private const val KAPITEL_VON = "kapitel_von"
        private const val KAPITEL = "kapitel"
        private const val MARKEN = "marken"
        private const val TEILE = "teile"
        private const val URI = "uri"
        private const val WEB = "web"
        private const val GROESSE = "groesse"

        fun folgeId(feed: String, folge: String) = feed + TRENNER + folge
        fun buchId(buch: String) = BUCH + buch
        fun istRadio(id: String?) = id?.startsWith(RADIO) == true
        fun istMusik(id: String?) = id?.startsWith(MUSIK) == true
        fun musikId(lied: String) = MUSIK + lied

        /** A station; [strom]: its secure address, when it has one; [text]: what it plays and from where, its [von]. */
        fun radio(url: String, name: String, bild: String?, strom: String?, text: String? = null, web: String? = null) =
            Stueck(RADIO + url, name, text ?: OHNE, 0.0, 0, listOf(Teil(RADIO + url, strom ?: url, 0.0, 0)), bild = bild, web = web)

        fun aus(o: JSONObject) = Stueck(
            o.getString(ID), o.getString(TITEL), o.getString(VON), o.getDouble(DAUER), o.getLong(AM),
            o.getJSONArray(TEILE).objekte().map { Teil(it.getString(ID), it.getString(URI), it.getDouble(DAUER), it.getLong(GROESSE)) },
            o.optString(FEED).ifEmpty { null }, o.optString(BILD).ifEmpty { null }, o.optString(TEXT),
            o.optString(KAPITEL_VON).ifEmpty { null }, o.optJSONArray(KAPITEL)?.objekte()?.map(Kapitel::aus),
            o.optJSONArray(MARKEN).objekte().map(Kapitel::aus), o.optString(WEB).ifEmpty { null },
        )
    }
}

/** The objects of an array; none of a missing one. */
fun JSONArray?.objekte(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/**
 * One of the person's podcasts and what its feed had when last read: the episodes, newest first, its picture, its
 * website and what it is about.
 */
data class Podcast(val feed: String, val titel: String, val folgen: List<Stueck>, val bild: String? = null, val seite: String? = null, val text: String = "")
