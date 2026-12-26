package cloud.dopp.homes.einkauf

import android.app.Activity
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.Leiste
import kotlin.concurrent.thread

/**
 * A recipe's ingredients and the household's list: each a line of its own that names the recipe, at once and also without
 * a net ([EinkaufStore]), with „Rückgängig“.
 */
class Zutaten(private val a: Activity, private val titel: String, private val zutaten: List<String>) {
    private val liste = EinkaufStore.einkauf(a)?.zettel?.firstOrNull()

    /** There is something to put, and where. */
    val geht get() = zutaten.isNotEmpty() && liste != null

    /** One of them is still open there. */
    val drauf = liste?.zeilen.orEmpty().any { z -> !z.erledigt && z.herkunft.orEmpty().let { titel == it || titel in it.split(", ") } }

    fun draufsetzen(leiste: Leiste, danach: () -> Unit) {
        val l = liste ?: return
        val neu = zutaten.map { Aenderung(l.id, Was.DAZU, Aenderung.kennung(), it.take(ZEILE_MAX), titel) }
        aendern(neu, danach)
        leiste.sagen(a.getString(R.string.rezepte_gesetzt, titel)) { aendern(neu.map { Aenderung(l.id, Was.WEG, it.zeile) }, danach) }
    }

    private fun aendern(neu: List<Aenderung>, danach: () -> Unit) {
        EinkaufStore.aendern(a, neu)
        Nachtrag.anstossen(a.applicationContext)
        danach()
        thread(name = "einkauf") { Nachtrag.abgleichen(a.applicationContext) }
    }

    private companion object {
        const val ZEILE_MAX = 200 // the longest line Homes takes
    }
}
