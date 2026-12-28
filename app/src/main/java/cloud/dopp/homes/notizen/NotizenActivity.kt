package cloud.dopp.homes.notizen

import cloud.dopp.homes.ui.objekte
import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.NotizJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.SuchBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * The household's notes (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): the newest, or what the field finds,
 * also inside them. A tap opens one to read and to write in ([NotizActivity]); the plus begins one with what was typed.
 */
class NotizenActivity : SuchBlatt(R.string.notizen_titel, HomesPages.NOTIZEN, Napi.NOTIZEN_LISTE, R.string.notizen_feld, R.string.notizen_neu) {

    private val notiz = registerForActivityResult(NotizActivity.Oeffnen()) { korb -> korb?.let(::geloescht) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_notizen, R.color.bereich_papier)
    }

    override fun pfad(e: Napi.Endpoint): String = e.target(gesucht.takeIf { it.isNotEmpty() })

    override fun neu() {
        val titel = gesucht
        feld.setText("")
        notiz.launch(NotizActivity.Ziel(null, titel))
    }

    override fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup) {
        val k = karte(inhalt, null)
        val da = objekte(o, NotizJson.NOTIZEN).filter { Suche.passt(worte, it.optString(BlattJson.TITEL), it.optString(BlattJson.TEXT)) }
        if (!sucht) HomesHttp.text(o, NotizJson.HINWEIS)?.let { zeile(k, null, it) }
        da.forEach { n -> reihe(k, n.optString(BlattJson.TITEL), n.optString(BlattJson.TEXT)) { notiz.launch(NotizActivity.Ziel(n.optString(NotizJson.NAME))) } }
        if (sucht) zeile(k, null, getString(R.string.wort_sucht))
        if (gesucht.isEmpty()) dazu(o, inhalt)
    }

    /** Below the newest: the subjects, a tap looks for one; and what was deleted, a tap brings it back. */
    private fun dazu(o: JSONObject, inhalt: ViewGroup) {
        val themen = worte(o, NotizJson.TAGS)
        if (themen.isNotEmpty()) karte(inhalt, getString(R.string.notiz_themen)).let { k ->
            themen.map { getString(R.string.notiz_thema, it) }.forEach { w -> reihe(k, w, null) { feld.setText(w) } }
        }
        val weg = objekte(o, NotizJson.WEG)
        if (weg.isNotEmpty()) karte(inhalt, getString(R.string.notiz_geloescht)).let { k -> weg.forEach { w -> verschwunden(k, w) } }
    }

    private fun verschwunden(k: ViewGroup, w: JSONObject) {
        val wort = zeile(k, w.optString(BlattJson.TITEL), w.optString(BlattJson.TEXT)).also { z -> z.setOnClickListener { zurueck(w.optString(FuerDichJson.ID)) } }
        wort.findViewById<TextView>(R.id.zeile_wort).setText(R.string.wort_zurueckholen)
    }

    private fun geloescht(korb: String) = leiste.sagen(getString(R.string.notiz_geloescht)) { zurueck(korb) }

    private fun zurueck(korb: String) = tun(Napi.NOTIZ_TUN, NotizActivity.zurueck(korb), null, R.string.notiz_holt) { a ->
        HomesHttp.text(a, BlattJson.SATZ)?.let { leiste.sagen(it) }
    }
}
