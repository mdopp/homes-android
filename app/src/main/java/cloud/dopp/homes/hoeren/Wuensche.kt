package cloud.dopp.homes.hoeren

import android.app.Activity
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
import cloud.dopp.homes.hoeren.player.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Was wir uns wünschen“ (owner 2026-12-24: „Einkaufen und Musik und Rezepte passen für mich noch nicht intuitiv
 * zusammen“): the household's list, of it the kinds this screen is for ([darf]): films and series on „Sehen“, the rest on
 * a page of „Hören“. A tap ticks a wish off, with „Rückgängig“; the arrow on a piece of music is Homes' page of where to get it.
 * [tun] sends to Homes ([cloud.dopp.homes.ui.Blatt.tun]).
 */
internal class Wuensche(
    private val a: Activity,
    private val darf: (String) -> Boolean,
    private val tun: (JSONObject, Int, (JSONObject?) -> Unit) -> Unit,
    private val sagen: (String, (() -> Unit)?) -> Unit,
    private val oeffnen: (String) -> Unit,
) {
    private val fest: ViewGroup = a.findViewById(R.id.blatt_fest)
    val feld: EditText
    private var art: String? = null

    init {
        a.layoutInflater.inflate(R.layout.wunsch_form, fest) // not drawn again with the rest: what is being typed stays
        fest.isVisible = false
        feld = fest.findViewById(R.id.wunsch_feld)
        feld.setOnEditorActionListener { _, _, _ -> wuenschen(); true }
        fest.findViewById<View>(R.id.wunsch_los).setOnClickListener { wuenschen() }
    }

    /** From [o], an answer with [WunschJson.WUENSCHE]; without them nothing is here. */
    fun zeichnen(o: JSONObject, ziel: ViewGroup) {
        val w = o.optJSONObject(WunschJson.WUENSCHE) ?: JSONObject()
        val arten = w.optJSONArray(WunschJson.ARTEN)?.let { l -> (0 until l.length()).map(l::getString) }.orEmpty().filter(darf)
        fest.isVisible = arten.isNotEmpty()
        if (arten.isEmpty()) return
        if (art !in arten) art = arten.first()
        auswahl(arten)
        objekte(w, BlattJson.ZEILEN).filter { darf(art(it)) }.forEach { zeile(ziel, it) }
        if (w.optBoolean(WunschJson.STUMM)) a.zeile(ziel, null, a.getString(R.string.gesehen_stumm_zuletzt))
    }

    private fun zeile(ziel: ViewGroup, w: JSONObject) {
        val v = a.layoutInflater.inflate(R.layout.item_einkauf_zeile, ziel, false)
        val titel = w.optString(BlattJson.TITEL)
        v.findViewById<TextView>(R.id.zeile_text).text = titel
        v.findViewById<TextView>(R.id.zeile_herkunft).text = w.optString(BlattJson.TEXT)
        val pfad = HomesPages.page(HomesHttp.text(w, WunschJson.PFAD))
        v.findViewById<View>(R.id.zeile_weg).isVisible = false
        v.findViewById<View>(R.id.zeile_weiter).apply {
            isVisible = pfad != null
            contentDescription = a.getString(R.string.wunsch_wo, titel)
            setOnClickListener {
                if (w.optString(WunschJson.LISTE) == WunschWort.MUSIKLISTE) a.startActivity(WunschActivity.intent(a, w.optString(WunschJson.ID))) else pfad?.let(oeffnen)
            }
        }
        v.setOnClickListener {
            haken(w, WunschWort.HAKEN) { sagen(a.getString(R.string.wunsch_abgehakt, titel)) { haken(w, WunschWort.OFFEN) {} } }
        }
        ziel.addView(v)
    }

    private fun haken(w: JSONObject, was: String, fertig: () -> Unit) =
        ruf(Napi.WUENSCHE.json(was, null, null, w.optString(WunschJson.LISTE), w.optString(WunschJson.ID)), R.string.wort_moment) { fertig() }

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
        ruf(Napi.WUENSCHE.json(WunschWort.DAZU, titel, art, null, null), R.string.wort_sucht) { o -> // refused: the title stays in the field
            if (feld.text.toString().trim() == titel) feld.setText("")
            HomesHttp.text(o, BlattJson.SATZ)?.let { sagen(it, null) }
        }
    }

    companion object {
        /** What a wish is of: „Film“ of „Film · von ben“. */
        fun art(w: JSONObject): String = w.optString(BlattJson.TEXT).substringBefore(" · ")

        fun objekte(o: JSONObject, key: String): List<JSONObject> = o.optJSONArray(key).objekte()

        /** A part of the wishes that did not answer: they stay as they were. */
        fun ergaenzen(neu: JSONObject, alt: JSONObject) {
            val w = neu.optJSONObject(WunschJson.WUENSCHE) ?: return
            if (w.optBoolean(WunschJson.STUMM)) alt.optJSONObject(WunschJson.WUENSCHE)?.optJSONArray(BlattJson.ZEILEN)?.let { w.put(BlattJson.ZEILEN, it) }
        }
    }
}
