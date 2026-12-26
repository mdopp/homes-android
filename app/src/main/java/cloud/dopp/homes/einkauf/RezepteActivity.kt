package cloud.dopp.homes.einkauf

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.RezeptJson
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Einkauf's second half (owner 2026-12-24, „Ja beides“): what we could cook. „Auf die Liste“ puts a recipe's ingredients on
 * the household's list, each a line of its own that names the recipe, at once and also without a net ([EinkaufStore]), with
 * „Rückgängig“; „Auf der Liste“ while one of them is still open there. A tap on the recipe opens it.
 */
class RezepteActivity : Blatt(R.string.einkauf_titel, HomesPages.REZEPTE, Napi.REZEPTE) {

    private lateinit var feld: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<View>(R.id.blatt_titel).visibility = View.GONE // the two halves say it
        val fest = findViewById<ViewGroup>(R.id.blatt_fest)
        (fest.parent as ViewGroup).apply { // above the recipes, and not drawn again with them
            removeView(fest)
            addView(fest, 1)
        }
        layoutInflater.inflate(R.layout.rezepte_kopf, fest)
        findViewById<View>(R.id.einkauf_reiter_rezepte).isSelected = true
        findViewById<View>(R.id.einkauf_reiter_liste).setOnClickListener { finish() }
        feld = findViewById(R.id.rezepte_feld)
        feld.doAfterTextChanged { nochmalZeichnen() }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, RezeptJson.REZEPTE)
        val q = feld.text.toString().trim()
        val zeigen = alle.filter { it.optString(RezeptJson.TITEL).contains(q, ignoreCase = true) }
        val k = karte(inhalt, null)
        if (zeigen.isEmpty()) {
            layoutInflater.inflate(R.layout.item_rezept, k, false).also(k::addView).apply {
                findViewById<TextView>(R.id.rezept_titel).text = if (alle.isEmpty()) getString(R.string.rezepte_keine) else getString(R.string.rezepte_nichts, q)
                findViewById<View>(R.id.rezept_drauf).isVisible = false
            }
        }
        val liste = EinkaufStore.einkauf(this)?.zettel?.firstOrNull()
        val drauf = liste?.zeilen.orEmpty().filter { !it.erledigt }.flatMap { z -> z.herkunft.orEmpty().let { it.split(", ") + it } }.toSet()
        zeigen.forEach { k.addView(rezept(k, it, liste, it.optString(RezeptJson.TITEL) in drauf)) }
    }

    private fun rezept(k: ViewGroup, r: JSONObject, liste: Zettel?, drauf: Boolean): View {
        val v = layoutInflater.inflate(R.layout.item_rezept, k, false)
        val zutaten = worte(r, RezeptJson.ZUTATEN)
        val wie = resources.getQuantityString(R.plurals.rezepte_zutaten, zutaten.size, zutaten.size)
        val fuer = r.optInt(RezeptJson.PORTIONEN)
        v.findViewById<TextView>(R.id.rezept_titel).text = r.optString(RezeptJson.TITEL)
        v.findViewById<TextView>(R.id.rezept_unter).text = if (zutaten.isEmpty()) getString(R.string.rezepte_ohne) else if (fuer > 0) getString(R.string.rezepte_fuer, wie, fuer) else wie
        HomesPages.page(HomesHttp.text(r, RezeptJson.PFAD))?.let { p -> v.setOnClickListener { oeffnen(p) } }
        v.findViewById<TextView>(R.id.rezept_drauf).apply {
            isVisible = zutaten.isNotEmpty() && liste != null
            isEnabled = !drauf
            if (drauf) {
                setText(R.string.rezepte_steht)
                setTextColor(getColor(R.color.gestaltung_muted))
            }
            setOnClickListener { liste?.let { draufsetzen(it.id, r.optString(RezeptJson.TITEL), zutaten) } }
        }
        return v
    }

    private fun draufsetzen(liste: String, titel: String, zutaten: List<String>) {
        val neu = zutaten.map { Aenderung(liste, Was.DAZU, Aenderung.kennung(), it.take(ZEILE_MAX), titel) }
        aendern(neu)
        leiste.sagen(getString(R.string.rezepte_gesetzt, titel)) { aendern(neu.map { Aenderung(liste, Was.WEG, it.zeile) }) }
    }

    private fun aendern(neu: List<Aenderung>) {
        EinkaufStore.aendern(this, neu)
        Nachtrag.anstossen(applicationContext)
        nochmalZeichnen()
        thread(name = "einkauf") { Nachtrag.abgleichen(applicationContext) }
    }

    companion object {
        private const val ZEILE_MAX = 200 // the longest line Homes takes

        fun oeffnen(von: EinkaufActivity) = von.startActivity(Intent(von, RezepteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
    }
}
