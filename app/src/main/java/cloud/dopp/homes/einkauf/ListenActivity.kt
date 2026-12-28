package cloud.dopp.homes.einkauf

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.FrageJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.ListenTun
import cloud.dopp.homes.ui.FrageBlatt
import cloud.dopp.homes.ui.KartenBlatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONArray
import org.json.JSONObject

/** „Listen verwalten“ (owner 2026-12-27: „Auch gerne direkt“): the lists there are, a deleted one back, and under the thumb a new one. */
class ListenActivity : KartenBlatt(R.string.einkauf_verwalten, HomesPages.EINKAUF, Napi.LISTEN, Napi.LISTEN_TUN) {
    override val vorrat = "listen"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_einkauf, R.color.bereich_einkauf)
    }

    /** The new list's sheet; a refusal is said there. */
    private var neu: FrageBlatt? = null

    override fun abgelehnt(satz: String) = neu?.takeIf { it.dialog.isShowing }?.abgelehnt(satz) ?: super.abgelehnt(satz)

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        karten(o, inhalt)
        layoutInflater.inflate(R.layout.liste_neu, findViewById(R.id.blatt_rand))
        findViewById<View>(R.id.liste_neu).setOnClickListener { fragen() }
    }

    /** Its name and who sees it. */
    private fun fragen() {
        fun wahl(wert: String, wort: Int) = JSONObject().put(FrageJson.WERT, wert).put(FrageJson.WORT, getString(wort)).put(FrageJson.AN, wert == ListenTun.HAUSHALT)
        val felder = JSONArray()
            .put(JSONObject().put(FrageJson.NAME, FuerDichJson.NAME).put(FrageJson.HINWEIS, getString(R.string.liste_bsp)))
            .put(JSONObject().put(FrageJson.NAME, ListenTun.WERT).put(FrageJson.WAHL, JSONArray().put(wahl(ListenTun.HAUSHALT, R.string.liste_haushalt)).put(wahl(ListenTun.MICH, R.string.liste_mich))))
        neu = FrageBlatt(this, getString(R.string.liste_neu), JSONObject().put(FrageJson.WORT, getString(R.string.liste_los)).put(FrageJson.FELDER, felder)) { mit ->
            fun erstes(key: String) = mit.optJSONArray(key)?.optString(0).orEmpty()
            anlegen(neu!!, erstes(FuerDichJson.NAME), erstes(ListenTun.WERT).ifEmpty { ListenTun.HAUSHALT })
        }.also { it.dialog.show() }
    }

    /** Refused: the name stays in the field, and why stands under it. */
    private fun anlegen(blatt: FrageBlatt, name: String, wer: String) {
        if (name.isEmpty()) return blatt.abgelehnt(getString(R.string.liste_wie))
        val body = JSONObject().put(FuerDichJson.TUN, ListenTun.NEU).put(FuerDichJson.NAME, name).put(ListenTun.WERT, wer)
        tun(Napi.LISTEN_TUN, body, null, R.string.wort_moment) { o ->
            o ?: return@tun
            blatt.dialog.dismiss()
            getan(JSONObject(), o)
        }
    }
}
