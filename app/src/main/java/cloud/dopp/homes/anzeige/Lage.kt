package cloud.dopp.homes.anzeige

import android.content.Context
import androidx.core.content.edit
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.AnzeigeFolgeJson
import cloud.dopp.homes.data.Napi.AnzeigeHoerenJson
import cloud.dopp.homes.data.Napi.AnzeigeJson
import org.json.JSONArray
import org.json.JSONObject

/** What a display shows, as Homes said it at [am] (`SystemClock.elapsedRealtime`): its timers count on by themselves, also without a net. */
class Lage(o: JSONObject, private val am: Long) {
    class Termin(val text: String, val wann: String)
    class Ding(val id: String, val text: String)
    /** [hier]: on this room's speaker, which the display steers; [cover] changes with its picture; [wartet]: only just asked for, [von] says how it stands. */
    class Laeuft(o: JSONObject) {
        val raum: String = o.optString(AnzeigeJson.RAUM)
        val titel: String = o.optString(AnzeigeJson.TITEL)
        val von = HomesHttp.text(o, AnzeigeJson.VON)
        /** The station whose song it is, and the speaker. */
        val sender = HomesHttp.text(o, AnzeigeJson.SENDER)
        val box = HomesHttp.text(o, AnzeigeJson.BOX)
        val unter = listOfNotNull(von, sender).joinToString(" · ").ifEmpty { null }
        /** How loud, in percent. */
        val stufe = o.zahl(AnzeigeJson.STUFE)?.toInt()
        val spielt = o.optBoolean(AnzeigeJson.SPIELT)
        val hier = o.optBoolean(AnzeigeJson.HIER)
        val vor = o.optBoolean(AnzeigeJson.VOR)
        val laut = o.optBoolean(AnzeigeJson.LAUT)
        val wartet = o.optBoolean(AnzeigeJson.WARTET)
        /** The television's, or another app's, and no music: no radio beside it. */
        val film = o.optBoolean(AnzeigeJson.FILM)
        val cover = HomesHttp.text(o, AnzeigeJson.BILD)
        /** Its chapters or songs can be asked for ([Folge]). */
        val folge = o.optBoolean(AnzeigeJson.FOLGE)
    }

    /** One kind of what a person has to hear. */
    class Art(val id: String, val text: String, val dinge: List<Ding>)

    /** The stations of the household, on a person's own display all that is theirs ([listen]), and the room's speaker for it; [boxen] where there is a choice. */
    class Hoeren(o: JSONObject) {
        val box = HomesHttp.text(o, AnzeigeHoerenJson.BOX)
        val boxen = dinge(o, AnzeigeHoerenJson.BOXEN)
        val listen: List<Art> = o.optJSONArray(AnzeigeHoerenJson.LISTEN).alle { Art(it.optString(AnzeigeHoerenJson.ID), it.optString(AnzeigeHoerenJson.TEXT), dinge(it, AnzeigeHoerenJson.DINGE)) }
        val sender = dinge(o, AnzeigeHoerenJson.SENDER)
        val leer get() = sender.isEmpty() && listen.isEmpty()

        private fun dinge(o: JSONObject, was: String): List<Ding> = o.optJSONArray(was).alle { Ding(it.optString(AnzeigeHoerenJson.ID), it.optString(AnzeigeHoerenJson.TEXT)) }

        /** Homes reached not everything: never the same as nothing there. */
        val stumm = o.optJSONArray(AnzeigeHoerenJson.STUMM).texte().isNotEmpty()
    }

    /** The rough weather; [heute] and [morgen] in Homes' words, „2 bis 7°, Regen“. */
    class Wetter(val grad: Int?, val art: String?, val wort: String?, val heute: String?, val morgen: String?)
    class Strom(val sonne: Double?, val haus: Double?, val netz: Double?, val akku: Double?)
    /** [stimme]: the room's voice device keeps it and rings, not the display; [stoppt]: „Weg“ ends its ringing, else only a word there. */
    class Timer(val id: String, val name: String?, val rest: Long, val steht: Boolean, val stimme: Boolean, val stoppt: Boolean)

    /** One of the room's own things a tap turns over. */
    class Geraet(val id: String, val name: String, val wort: String, val an: Boolean)

    val raum: String? = HomesHttp.text(o, AnzeigeJson.RAUM)
    /** Degrees in the room, where it has a thermometer. */
    val drinnen = o.zahl(AnzeigeJson.DRINNEN)?.toInt()
    val raeume: List<String> = o.optJSONArray(AnzeigeJson.RAEUME).texte()
    val heute = o.optJSONArray(AnzeigeJson.HEUTE).alle(::termin)
    val morgen = o.optJSONArray(AnzeigeJson.MORGEN).alle(::termin)
    val einkauf = o.optJSONArray(AnzeigeJson.EINKAUF).alle { Ding(it.optString(AnzeigeJson.ID), it.optString(AnzeigeJson.TEXT)) }
    val laeuft = o.optJSONObject(AnzeigeJson.LAEUFT)?.let(::Laeuft)
    val wetter = o.optJSONObject(AnzeigeJson.WETTER)?.let {
        fun t(key: String) = HomesHttp.text(it, key)
        Wetter(it.zahl(AnzeigeJson.GRAD)?.toInt(), t(AnzeigeJson.ART), t(AnzeigeJson.WORT), t(AnzeigeJson.HEUTE), t(AnzeigeJson.MORGEN))
    }
    val strom = o.optJSONObject(AnzeigeJson.STROM)?.let {
        Strom(it.zahl(AnzeigeJson.SONNE), it.zahl(AnzeigeJson.HAUS), it.zahl(AnzeigeJson.NETZ), it.zahl(AnzeigeJson.AKKU))
    }
    val an: List<String> = o.optJSONArray(AnzeigeJson.AN).texte()

    /** Somebody is in the room; null when it has no sensor for it. */
    val jemand: Boolean? = if (o.has(AnzeigeJson.JEMAND)) o.optBoolean(AnzeigeJson.JEMAND) else null

    /** A lamp of the room is on: whoever sits still there is still there (owner 2026-12-28). */
    val licht: Boolean = o.optBoolean(AnzeigeJson.LICHT)

    /** Until when ([am]'s clock) the weather is to be seen because somebody asked for it by voice; 0: nobody did. */
    val wetterBis: Long = o.optJSONObject(AnzeigeJson.ZEIGEN)?.takeIf { it.optString(AnzeigeJson.WAS) == AnzeigeJson.WETTER }?.let { am + it.optLong(AnzeigeJson.REST) } ?: 0

    /** The app's newest version, as Homes knows it. */
    val app: String? = HomesHttp.text(o, AnzeigeJson.APP)
    private val stumm = o.optJSONArray(AnzeigeJson.STUMM).texte()
    private val timer = o.optJSONArray(AnzeigeJson.TIMER).alle {
        Timer(it.optString(AnzeigeJson.ID), HomesHttp.text(it, AnzeigeJson.NAME), it.optLong(AnzeigeJson.REST), it.optBoolean(AnzeigeJson.STEHT), it.optBoolean(AnzeigeJson.STIMME), it.optBoolean(AnzeigeJson.STOPPT))
    }
    val geraete = o.optJSONArray(AnzeigeJson.GERAETE).alle { Geraet(it.optString(AnzeigeJson.ID), it.optString(AnzeigeJson.NAME), it.optString(AnzeigeJson.WORT), it.optBoolean(AnzeigeJson.AN)) }

    /** Homes did not reach [was]: never the same as nothing there. */
    fun fehlt(was: String) = was in stumm

    /** The timers with what is left at [jetzt]; below zero one rings. */
    fun timer(jetzt: Long): List<Timer> = timer.map { if (it.steht) it else Timer(it.id, it.name, it.rest - (jetzt - am), false, it.stimme, it.stoppt) }.sortedBy { if (it.steht) Long.MAX_VALUE else it.rest }

    private fun termin(o: JSONObject) = Termin(o.optString(AnzeigeJson.TEXT), o.optString(AnzeigeJson.WANN))

    companion object {
        private const val MINUTE = 60
        private const val SEKUNDE_MS = 1000L

        /** „4:05“, „1:04:05“; a begun second counts, so the last one shown is 0:01. */
        fun uhr(ms: Long): String {
            val s = ((ms.coerceAtLeast(0) + SEKUNDE_MS - 1) / SEKUNDE_MS).toInt()
            val std = s / (MINUTE * MINUTE)
            val rest = "%02d".format(s % MINUTE)
            return if (std > 0) "$std:%02d:$rest".format(s / MINUTE % MINUTE) else "${s / MINUTE}:$rest"
        }

        private fun JSONObject.zahl(key: String): Double? = optDouble(key).takeIf { !it.isNaN() }
        internal fun JSONArray?.texte(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }.filter { it.isNotBlank() }
        internal fun <T> JSONArray?.alle(f: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { optJSONObject(it) }.filterNotNull().map(f)
    }
}

/** What plays in parts, a book's chapters or a playlist's songs; the one at [an] is on. */
class Folge(o: JSONObject) {
    data class Stueck(val id: String, val text: String, val minuten: Int)

    val kapitel = o.optString(AnzeigeFolgeJson.ART) == KAPITEL
    val an = o.optInt(AnzeigeFolgeJson.AN)
    val stuecke = with(Lage) {
        o.optJSONArray(AnzeigeFolgeJson.ZEILEN).alle {
            Stueck(it.optString(AnzeigeFolgeJson.ID), listOfNotNull(it.optString(AnzeigeFolgeJson.TEXT), HomesHttp.text(it, AnzeigeFolgeJson.VON)).joinToString(" · "), (it.optInt(AnzeigeFolgeJson.LANG) + MINUTE - 1) / MINUTE)
        }
    }

    fun gleich(f: Folge?) = f != null && f.an == an && f.stuecke == stuecke

    private companion object {
        const val KAPITEL = "kapitel"
        const val MINUTE = 60
    }
}

/** How large everything on a display is written: one often stands further away (owner 2026-12-28). */
enum class Schrift(val mal: Float) {
    NORMAL(1f), GROSS(1.25f), SEHR_GROSS(1.5f);

    fun merken(ctx: Context) = ctx.getSharedPreferences(WO, Context.MODE_PRIVATE).edit { putInt(WO, ordinal) }

    companion object {
        private const val WO = "anzeige_schrift"
        fun lesen(ctx: Context): Schrift = entries.getOrElse(ctx.getSharedPreferences(WO, Context.MODE_PRIVATE).getInt(WO, 0)) { NORMAL }
    }
}

/** How bright a display is (owner 2026-12-28: „Helligkeit über Präsenz und Uhrzeit“): [NACHT] is a dark clock and nothing else. */
enum class Licht(val wert: Float) {
    HELL(0.8f), ABEND(0.2f), NACHT(0.01f);

    companion object {
        private const val MORGENS = 6
        private const val ABENDS = 20
        private const val NACHTS = 22

        /**
         * Without a sensor in the room ([jemand] null) only the hour counts, and its [lampe]: one that is on stands for somebody,
         * and in the evening the room is not dark. A touch or a timer ([wach]) makes it bright.
         */
        fun jetzt(stunde: Int, jemand: Boolean?, lampe: Boolean, wach: Boolean): Licht {
            val nacht = stunde !in MORGENS until NACHTS
            return when {
                wach -> HELL
                jemand == false && !lampe -> NACHT
                nacht -> if (jemand == true || lampe) ABEND else NACHT
                stunde >= ABENDS && !lampe -> ABEND
                else -> HELL
            }
        }
    }
}
