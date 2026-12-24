package cloud.dopp.homes.hoeren

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.WunschJson
import cloud.dopp.homes.data.Napi.WunschWort
import cloud.dopp.homes.data.json
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Was wir uns wünschen“ on Hören & Sehen (owner 2026-12-24: „Einkaufen und Musik und Rezepte passen für mich noch nicht
 * intuitiv zusammen“): music, films, series and books on one list, the household's. A tap ticks a wish off, with
 * „Rückgängig“; › on a piece of music is Homes' page of where to get it. [tun] sends to Homes ([Blatt.tun]).
 */
internal class Wuensche(
    private val a: HoerenActivity,
    private val tun: (JSONObject, Int, (JSONObject?) -> Unit) -> Unit,
    private val sagen: (String, (() -> Unit)?) -> Unit,
    private val oeffnen: (String) -> Unit,
) {
    private val fest: ViewGroup = a.findViewById(R.id.blatt_fest)
    private val feld: EditText
    private var art: String? = null

    init {
        a.layoutInflater.inflate(R.layout.wunsch_form, fest) // not drawn again with the rest: what is being typed stays
        fest.isVisible = false
        feld = fest.findViewById(R.id.wunsch_feld)
        feld.setOnEditorActionListener { _, _, _ -> wuenschen(); true }
        fest.findViewById<View>(R.id.wunsch_los).setOnClickListener { wuenschen() }
    }

    fun zeichnen(arten: List<String>, zeilen: List<JSONObject>, stumm: Boolean, ziel: ViewGroup) {
        fest.isVisible = arten.isNotEmpty()
        if (arten.isEmpty()) return
        if (art !in arten) art = arten.first()
        auswahl(arten)
        zeilen.forEach { zeile(ziel, it) }
        if (stumm) a.zeile(ziel, null, a.getString(R.string.gesehen_stumm_zuletzt))
    }

    private fun zeile(ziel: ViewGroup, w: JSONObject) {
        val v = a.layoutInflater.inflate(R.layout.item_einkauf_zeile, ziel, false)
        val titel = w.optString(BlattJson.TITEL)
        v.findViewById<TextView>(R.id.zeile_text).text = titel
        v.findViewById<TextView>(R.id.zeile_herkunft).text = w.optString(BlattJson.TEXT)
        val pfad = HomesPages.page(HomesHttp.text(w, WunschJson.PFAD))
        v.findViewById<TextView>(R.id.zeile_weg).apply {
            isVisible = pfad != null
            setText(R.string.wunsch_weiter)
            contentDescription = a.getString(R.string.wunsch_wo, titel)
            setOnClickListener { pfad?.let(oeffnen) }
        }
        v.setOnClickListener {
            haken(w, WunschWort.HAKEN) { sagen(a.getString(R.string.wunsch_abgehakt, titel)) { haken(w, WunschWort.OFFEN) {} } }
        }
        ziel.addView(v)
    }

    private fun haken(w: JSONObject, was: String, fertig: () -> Unit) =
        ruf(Napi.WUENSCHE.json(was, null, null, w.optString(WunschJson.LISTE), w.optString(WunschJson.ID)), R.string.blatt_moment) { fertig() }

    private fun ruf(body: JSONObject, @StringRes warte: Int, fertig: (JSONObject) -> Unit) = tun(body, warte) { o -> o?.let(fertig) }

    private fun auswahl(arten: List<String>) {
        val gruppe = fest.findViewById<ViewGroup>(R.id.wunsch_arten)
        gruppe.removeAllViews()
        arten.forEach { x ->
            val v = a.layoutInflater.inflate(R.layout.item_einkauf_zettel, gruppe, false) as TextView
            v.text = x
            v.isSelected = x == art
            v.setOnClickListener {
                art = x
                auswahl(arten)
            }
            gruppe.addView(v)
        }
    }

    private fun wuenschen() {
        val titel = feld.text.toString().trim()
        if (titel.isEmpty()) {
            feld.requestFocus()
            return sagen(a.getString(R.string.gesehen_welcher), null)
        }
        ruf(Napi.WUENSCHE.json(WunschWort.DAZU, titel, art, null, null), R.string.gesehen_wunsch_laeuft) { o -> // refused: the title stays in the field
            if (feld.text.toString().trim() == titel) feld.setText("")
            HomesHttp.text(o, BlattJson.SATZ)?.let { sagen(it, null) }
        }
    }
}
