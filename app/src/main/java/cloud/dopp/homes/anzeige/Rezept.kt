package cloud.dopp.homes.anzeige

import cloud.dopp.homes.anzeige.Lage.Companion.alle
import cloud.dopp.homes.anzeige.Lage.Companion.texte
import cloud.dopp.homes.data.Napi.AnzeigeRezeptJson
import org.json.JSONObject

/** A recipe as a display shows it, whole. */
class Rezept(val titel: String, val portionen: Int, val zutaten: List<String>, val schritte: List<String>) {
    /** The minutes its steps name, each once: „30 bis 40 Minuten“ is 30, one looks earlier rather than too late. */
    val minuten: List<Int> = schritte.flatMap { s ->
        DAUER.findAll(s).map { m -> (m.groupValues[1].toIntOrNull() ?: 0) * if (m.groupValues[2].startsWith("St", ignoreCase = true)) STUNDE else 1 }
    }.filter { it in 1..TAG }.distinct()

    companion object {
        private const val STUNDE = 60
        private const val TAG = 24 * 60
        private val DAUER = Regex("""(?<![\d,./])(\d{1,4})(?:\s*(?:-|–|bis)\s*\d+)?\s*(Minuten?|Min\b|Stunden?|Std\b)""", RegexOption.IGNORE_CASE)

        fun alle(o: JSONObject?): List<Rezept>? = o?.optJSONArray(AnzeigeRezeptJson.REZEPTE)?.alle {
            Rezept(it.optString(AnzeigeRezeptJson.TITEL), it.optInt(AnzeigeRezeptJson.PORTIONEN), it.optJSONArray(AnzeigeRezeptJson.ZUTATEN).texte(), it.optJSONArray(AnzeigeRezeptJson.SCHRITTE).texte())
        }
    }
}
