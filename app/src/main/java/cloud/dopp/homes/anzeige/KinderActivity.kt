package cloud.dopp.homes.anzeige

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnzeigenJson
import cloud.dopp.homes.data.Napi.KinderJson
import cloud.dopp.homes.data.json
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.Frage
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a child hears with a display (homes#647): on which speaker, how loud at most, and the podcasts and audiobooks
 * of the parent who chooses. Every tap is kept at once; without a speaker there is nothing to keep, so it is asked first.
 */
class KinderActivity : Blatt(R.string.kinder, "anzeigen/kinder", Napi.ANZEIGEN) {
    private val id by lazy { intent.getStringExtra(ID).orEmpty() }
    private var gefragt = false

    /** What was tapped and Homes does not have yet: ticks come faster than answers, and none is lost. */
    private var offen: JSONObject? = null
    private var sendet = false
    override val kopfGross = false

    override fun ergaenzen(neu: JSONObject, alt: JSONObject) {
        if (!neu.has(KinderJson.AUSWAHL)) alt.optJSONObject(KinderJson.AUSWAHL)?.let { neu.put(KinderJson.AUSWAHL, it) }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        if (!gefragt) { // what there is to choose from now; drawn meanwhile with what the phone kept
            gefragt = true
            inhalt.post { sende("auswahl", null) }
        }
        val wahl = o.optJSONObject(KinderJson.AUSWAHL) ?: return
        val d = objekte(o, AnzeigenJson.ANZEIGEN).firstOrNull { it.optString(AnzeigenJson.ID) == id } ?: return finish()
        val k = offen ?: d.optJSONObject(KinderJson.KINDER)
        val boxen = objekte(wahl, KinderJson.BOXEN).sortedBy { it.optString(AnzeigenJson.RAUM) != d.optString(AnzeigenJson.RAUM) }
        val stumm = worte(wahl, KinderJson.STUMM)

        val wo = karte(inhalt, null)
        val box = k?.optString(KinderJson.BOX)
        knopf(wo, R.string.hoeren_lautsprecher, boxen.firstOrNull { it.optString(AnzeigenJson.ID) == box }?.optString(AnzeigenJson.NAME) ?: getString(if (KinderJson.BOXEN in stumm) R.string.kinder_box_stumm else R.string.kinder_box_fehlt)) {
            Frage.wahl(this, R.string.hoeren_lautsprecher, boxen.map { it.optString(AnzeigenJson.NAME) }, boxen.indexOfFirst { it.optString(AnzeigenJson.ID) == box }) {
                merke(k) { put(KinderJson.BOX, boxen[it].optString(AnzeigenJson.ID)) }
            }
        }
        if (k == null) {
            zeile(wo, null, getString(R.string.kinder_was))
            return
        }
        val laut = k.optInt(KinderJson.LAUT)
        knopf(wo, R.string.kinder_laut, getString(R.string.wort_prozent, laut)) {
            Frage.wahl(this, R.string.kinder_laut, STUFEN.map { getString(R.string.wort_prozent, it) }, STUFEN.indexOf(laut)) { merke(k) { put(KinderJson.LAUT, STUFEN[it]) } }
        }

        val hat = dinge(k).map(::marke)
        val alle = (objekte(wahl, KinderJson.DINGE) + dinge(k)).distinctBy(::marke)
        liste(inhalt, R.string.hoeren_podcasts, alle.filter { it.optString(KinderJson.ART) == Napi.ART_PODCAST }, hat, k, R.string.kinder_podcasts_keine.takeUnless { PODCASTS in stumm } ?: R.string.kinder_stumm)
        liste(inhalt, R.string.hoeren_buecher, alle.filter { it.optString(KinderJson.ART) != Napi.ART_PODCAST }, hat, k, R.string.kinder_buecher_keine.takeUnless { BUECHER in stumm } ?: R.string.kinder_stumm)

        val weg = layoutInflater.inflate(R.layout.gaeste_knopf, unten, false) as Button
        weg.setBackgroundResource(R.drawable.btn_homes_ruhig) // it takes away: not the loudest thing here
        weg.setTextColor(getColor(R.color.gestaltung_ink))
        weg.setText(R.string.kinder_ende)
        weg.setOnClickListener { Frage.weg(this, getString(R.string.kinder), R.string.kinder_ende_frage, R.string.kinder_ende) { sende(KinderJson.KINDER, null) } }
        unten.addView(weg)
    }

    private fun knopf(k: ViewGroup, @StringRes titel: Int, text: String, los: () -> Unit) = zeile(k, getString(titel), text).run {
        findViewById<View>(R.id.zeile_weiter).isVisible = true
        setOnClickListener { los() }
    }

    private fun liste(ziel: ViewGroup, @StringRes titel: Int, dinge: List<JSONObject>, hat: List<String>, k: JSONObject, @StringRes keine: Int) {
        val karte = karte(ziel, getString(titel))
        if (dinge.isEmpty()) zeile(karte, null, getString(keine))
        dinge.forEach { d ->
            val v = layoutInflater.inflate(R.layout.einladen_haken, karte, false) as CompoundButton
            v.text = d.optString(KinderJson.TITEL)
            v.isChecked = marke(d) in hat
            v.setOnClickListener {
                merke(k) { put(KinderJson.DINGE, JSONArray(dinge(this).filter { marke(it) != marke(d) } + if (v.isChecked) listOf(d) else emptyList())) }
            }
            karte.addView(v)
        }
    }

    private fun dinge(k: JSONObject?) = k?.let { objekte(it, KinderJson.DINGE) }.orEmpty()

    private fun marke(d: JSONObject) = d.optString(KinderJson.ART) + ":" + d.optString(AnzeigenJson.ID)

    /** [k], or what was tapped since, with one thing [anders]. */
    private fun merke(k: JSONObject?, anders: JSONObject.() -> Unit) {
        val leer = JSONObject().put(KinderJson.LAUT, LAUT).put(KinderJson.DINGE, JSONArray())
        offen = JSONObject((offen ?: k ?: leer).toString()).apply(anders)
        if (!sendet) sende(KinderJson.KINDER, offen)
    }

    private fun sende(tun: String, kinder: JSONObject?) {
        sendet = true
        tun(Napi.ANZEIGEN_TUN, Napi.ANZEIGEN_TUN.json(tun, id, null, kinder), null, R.string.wort_moment) { a ->
            sendet = false
            val neuer = offen.takeIf { it !== kinder && a != null }
            if (neuer != null) return@tun sende(KinderJson.KINDER, neuer)
            offen = null
            nochmalZeichnen()
        }
    }

    companion object {
        private const val ID = "id"
        private const val LAUT = 40

        // which of the two did not answer, as the box calls them
        private const val PODCASTS = "podcasts"
        private const val BUECHER = "buecher"
        private val STUFEN = listOf(20, 30, 40, 50, 60, 70, 80, 100)

        fun fuer(ctx: Context, id: String): Intent = Intent(ctx, KinderActivity::class.java).putExtra(ID, id)
    }
}
