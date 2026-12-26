package cloud.dopp.homes.hoeren

import android.os.Bundle
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.GesehenJson
import cloud.dopp.homes.data.Napi.WunschWort
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Sehen“ (owner 2026-12-25: „Ich würde "sehen" herauslösen und separat aufführen.“): what this phone's person watched
 * last, theirs only, and the films and series the household wishes for ([Wuensche]). A service that does not answer
 * keeps the entries it had.
 */
class SehenActivity : Blatt(R.string.gesehen_titel, HomesPages.GESEHEN, Napi.GESEHEN) {
    private lateinit var wuensche: Wuensche

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            bereich(R.drawable.ic_modul_filme, R.color.bereich_sehen)
            gross = Kopf.vonAussen(this@SehenActivity, savedInstanceState)
        }
        wuensche = Wuensche(this, { it != WunschWort.MUSIK && it != WunschWort.BUCH }, { body, warte, fertig -> tun(Napi.WUENSCHE, body, null, warte, fertig) }, { satz, zurueck -> leiste.sagen(satz, zurueck) }, ::oeffnen)
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        objekte(o, GesehenJson.KARTEN).forEach { dienst(inhalt, it) }
        wuensche.zeichnen(o, unten)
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
        Wuensche.ergaenzen(neu, alt)
        val vorher = objekte(alt, GesehenJson.KARTEN).associateBy { it.optString(BlattJson.TITEL) }
        objekte(neu, GesehenJson.KARTEN).filter { it.optBoolean(GesehenJson.STUMM) }.forEach { d ->
            vorher[d.optString(BlattJson.TITEL)]?.optJSONArray(BlattJson.ZEILEN)?.let { d.put(BlattJson.ZEILEN, it) }
        }
    }
}
