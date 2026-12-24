package cloud.dopp.homes.hoeren

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.GesehenJson
import cloud.dopp.homes.data.json
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Gesehen & Gehört“ (owner 2026-12-24: „Die Übersichtsseite gesehen & gehört auch in die App.“): what this phone's person
 * watched and listened to last, theirs only; „Was als Nächstes?“ puts a film, a series or a book on the household's
 * wish list below it. A service that does not answer keeps the entries it had.
 */
class GesehenActivity : Blatt(R.string.gesehen_titel, HomesPages.GESEHEN, Napi.GESEHEN) {

    private lateinit var feld: EditText
    private var art: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fest = findViewById<ViewGroup>(R.id.blatt_fest)
        layoutInflater.inflate(R.layout.gesehen_wunsch, fest) // not drawn again with the rest: what is being typed stays
        fest.isVisible = false
        feld = findViewById(R.id.wunsch_feld)
        feld.setOnEditorActionListener { _, _, _ -> wuenschen(); true }
        findViewById<View>(R.id.wunsch_los).setOnClickListener { wuenschen() }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        objekte(o, GesehenJson.KARTEN).forEach { dienst(inhalt, it) }
        val arten = worte(o, GesehenJson.ARTEN)
        findViewById<View>(R.id.blatt_fest).isVisible = arten.isNotEmpty()
        findViewById<TextView>(R.id.wunsch_hinweis).text = HomesHttp.text(o, GesehenJson.HINWEIS)
        art = art ?: arten.firstOrNull()
        auswahl(arten)
        o.optJSONObject(GesehenJson.WUNSCHLISTE)?.let { dienst(unten, it) }
    }

    private fun dienst(ziel: ViewGroup, d: JSONObject) {
        val k = karte(ziel, d.optString(BlattJson.TITEL))
        val zeilen = objekte(d, BlattJson.ZEILEN)
        zeilen.forEach { zeile(k, it.optString(BlattJson.TITEL), HomesHttp.text(it, BlattJson.TEXT)) }
        val satz = when {
            !d.optBoolean(GesehenJson.STUMM) -> HomesHttp.text(d, BlattJson.SATZ)
            zeilen.isEmpty() -> getString(R.string.gesehen_stumm)
            else -> getString(R.string.gesehen_stumm_zuletzt)
        }
        if (satz != null) zeile(k, null, satz)
    }

    override fun ergaenzen(neu: JSONObject, alt: JSONObject) {
        val vorher = alle(alt).associateBy { it.optString(BlattJson.TITEL) }
        alle(neu).filter { it.optBoolean(GesehenJson.STUMM) }.forEach { d ->
            vorher[d.optString(BlattJson.TITEL)]?.optJSONArray(BlattJson.ZEILEN)?.let { d.put(BlattJson.ZEILEN, it) }
        }
    }

    private fun alle(o: JSONObject) = objekte(o, GesehenJson.KARTEN) + listOfNotNull(o.optJSONObject(GesehenJson.WUNSCHLISTE))

    private fun auswahl(arten: List<String>) {
        val gruppe = findViewById<ViewGroup>(R.id.wunsch_arten)
        gruppe.removeAllViews()
        arten.forEach { a ->
            val v = layoutInflater.inflate(R.layout.item_einkauf_zettel, gruppe, false) as TextView
            v.text = a
            v.isSelected = a == art
            v.setOnClickListener {
                art = a
                auswahl(arten)
            }
            gruppe.addView(v)
        }
    }

    private fun wuenschen() {
        val titel = feld.text.toString().trim()
        if (titel.isEmpty()) {
            feld.requestFocus()
            return leiste.sagen(getString(R.string.gesehen_welcher))
        }
        val los = findViewById<TextView>(R.id.wunsch_los)
        tun(Napi.GESEHEN_WUNSCH, Napi.GESEHEN_WUNSCH.json(titel, art), los, R.string.gesehen_wunsch_laeuft) { a ->
            los.setText(R.string.gesehen_wunsch)
            val satz = HomesHttp.text(a, BlattJson.SATZ) ?: return@tun // refused: the title stays in the field
            if (feld.text.toString().trim() == titel) feld.setText("")
            leiste.sagen(satz)
        }
    }
}
