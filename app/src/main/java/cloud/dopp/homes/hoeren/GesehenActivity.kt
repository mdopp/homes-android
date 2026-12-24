package cloud.dopp.homes.hoeren

import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.GesehenJson
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Gesehen & Gehört“ (owner 2026-12-24: „Die Übersichtsseite gesehen & gehört auch in die App.“): what this phone's person
 * watched and listened to last, theirs only. What they wish for is on
 * „Hören & Sehen“ ([Wuensche]). A service that does not answer keeps the entries it had.
 */
class GesehenActivity : Blatt(R.string.gesehen_titel, HomesPages.GESEHEN, Napi.GESEHEN) {

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        objekte(o, GesehenJson.KARTEN).forEach { dienst(inhalt, it) }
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
        val vorher = objekte(alt, GesehenJson.KARTEN).associateBy { it.optString(BlattJson.TITEL) }
        objekte(neu, GesehenJson.KARTEN).filter { it.optBoolean(GesehenJson.STUMM) }.forEach { d ->
            vorher[d.optString(BlattJson.TITEL)]?.optJSONArray(BlattJson.ZEILEN)?.let { d.put(BlattJson.ZEILEN, it) }
        }
    }
}
