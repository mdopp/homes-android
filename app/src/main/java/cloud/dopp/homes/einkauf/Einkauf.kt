package cloud.dopp.homes.einkauf

import java.util.UUID

/** One line of a list. */
data class Zeile(val id: String, val text: String, val herkunft: String? = null, val erledigt: Boolean = false)

/** One list the person may see; [meine]: their own, nobody else sees it. */
data class Zettel(val id: String, val name: String, val meine: Boolean, val zeilen: List<Zeile>)

/** The lists as Homes sent them, the household's first; [rezepte] is Homes' page of the recipes, where the box has them; [gesagt]: it understands what is said for a list. */
data class Einkauf(val zettel: List<Zettel>, val rezepte: String?, val gesagt: Boolean = false) {

    /** With the changes still [warten]: what the person sees is always what they did. */
    fun mit(warten: List<Aenderung>): Einkauf =
        copy(zettel = zettel.map { z -> warten.filter { it.liste == z.id }.fold(z.zeilen) { l, a -> a.auf(l) }.let { z.copy(zeilen = it) } })
}

/** What a change wants, by Homes' word; never „the other way round“, so it may be sent twice. */
enum class Was(val wire: String) { DAZU("dazu"), HAKEN("haken"), OFFEN("offen"), WEG("weg") }

/**
 * One change the person made. Its [id], and a new line's [zeile], are made here on the phone: Homes does an id once
 * however often it is sent, and writes a new line under this very [zeile].
 */
data class Aenderung(
    val liste: String,
    val was: Was,
    val zeile: String,
    val text: String? = null,
    val herkunft: String? = null,
    val id: String = kennung(),
) {
    /** [zeilen] after this change; one that is there or gone already changes nothing. */
    fun auf(zeilen: List<Zeile>): List<Zeile> = when (was) {
        Was.DAZU -> if (zeilen.any { it.id == zeile }) zeilen else zeilen + Zeile(zeile, text.orEmpty(), herkunft)
        Was.WEG -> zeilen.filter { it.id != zeile }
        Was.HAKEN, Was.OFFEN -> zeilen.map { if (it.id == zeile) it.copy(erledigt = was == Was.HAKEN) else it }
    }

    companion object {
        private val HOMES_NIMMT = Regex("[A-Za-z0-9-]{8,80}")

        /** The time first, so lines written within one second keep their order on Homes. */
        fun kennung(): String = "${System.currentTimeMillis()}-${UUID.randomUUID()}"

        /** What brings the deleted [z] back as it was: under its own id where Homes takes it, ticked if it was. */
        fun zurueck(liste: String, z: Zeile): List<Aenderung> {
            val id = if (HOMES_NIMMT.matches(z.id)) z.id else kennung()
            val dazu = Aenderung(liste, Was.DAZU, id, z.text, z.herkunft)
            return if (z.erledigt) listOf(dazu, Aenderung(liste, Was.HAKEN, id)) else listOf(dazu)
        }
    }
}
