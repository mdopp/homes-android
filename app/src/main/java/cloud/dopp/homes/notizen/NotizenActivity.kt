package cloud.dopp.homes.notizen

import android.os.Bundle
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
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
        if (sucht) zeile(k, null, getString(R.string.suche_sucht))
    }

    private fun geloescht(korb: String) = leiste.sagen(getString(R.string.notiz_geloescht)) {
        tun(Napi.NOTIZ_TUN, NotizActivity.zurueck(korb), null, R.string.notiz_holt) { a -> HomesHttp.text(a, BlattJson.SATZ)?.let { leiste.sagen(it) } }
    }
}
