package cloud.dopp.homes.teilen

import android.os.Bundle
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.SuchBlatt
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * Gäste (owner 2026-12-28: „Gäste sollten eine eigene Kachel sein“), an admin's: who waits for a yes, who is invited, who
 * is in ([GastReihen]). A tap opens an invitation, the plus makes one ([EinladenActivity]).
 */
class GaesteActivity : SuchBlatt(R.string.gaeste, HomesPages.GAESTE, Napi.GAESTE, R.string.gaeste_feld, R.string.gaeste_einladen) {
    private val gaeste = GastReihen(this, ::antworten)

    override val imTelefon = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_gaeste, R.color.bereich_menschen)
    }

    override fun onResume() {
        super.onResume()
        EinladenActivity.gesagt?.let { leiste.sagen(it) }
        EinladenActivity.gesagt = null
    }

    override fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup) = gaeste.liste(o, inhalt, worte)

    override fun neu() = startActivity(EinladenActivity.intent(this))

    /** A guest let in, or not; what cannot be undone asks first. */
    private fun antworten(k: JSONObject) {
        fun los() = tun(Napi.GAESTE_TUN, JSONObject().put(FuerDichJson.TUN, k.optString(FuerDichJson.TUN)).put(FuerDichJson.NAME, k.optString(FuerDichJson.NAME)), null, R.string.wort_moment) { o ->
            o?.let { HomesHttp.text(it, BlattJson.SATZ) }?.let { leiste.sagen(it) }
        }
        val frage = HomesHttp.text(k, FuerDichJson.FRAGE) ?: return los()
        val wort = k.optString(FuerDichJson.WORT)
        Frage.ja(this, wort, frage, ActionItem(0, ActionTone.PRIMARY, icon = R.drawable.ic_nicht, wort = wort), dann = ::los)
    }
}
