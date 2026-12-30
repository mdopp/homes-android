package cloud.dopp.homes.teilen

import android.os.Bundle
import android.view.ViewGroup
import cloud.dopp.homes.R
import cloud.dopp.homes.anzeige.DisplayReihen
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnzeigenJson
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.SuchBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * Gäste & Displays (owner 2026-12-28: „Gäste sollten eine eigene Kachel sein“, 2026-12-30: „Evtl auch Gast und Displays
 * zusammen legen“), an admin's: who waits for a yes, who is invited, who is in ([GastReihen]), and what shows the house
 * ([DisplayReihen]). A tap opens one, the plus asks who or what comes.
 */
class GaesteActivity : SuchBlatt(R.string.gaeste, HomesPages.GAESTE, Napi.GAESTE, R.string.gaeste_feld, R.string.gaeste_dazu) {
    private val gaeste = GastReihen(this, ::antworten)
    private val displays = DisplayReihen(this, { body, fertig -> tun(Napi.ANZEIGEN_TUN, body, null, R.string.wort_moment, fertig) }, ::holen)

    /** Homes' answer as last drawn; its displays are null where the box has none. */
    private var da: JSONObject? = null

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

    override fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup) {
        da = o.optJSONObject(GaesteJson.DISPLAYS)
        val gaesteDa = gaeste.liste(o, inhalt, worte)
        val displaysDa = da?.let { displays.liste(it, inhalt, worte) } == true
        if (!gaesteDa && !displaysDa) zeile(karte(inhalt, null), null, getString(R.string.gaeste_nicht_gefunden))
    }

    override fun wartet(o: JSONObject) = o.optJSONObject(GaesteJson.DISPLAYS)?.let(displays::wartet) == true

    /** What was done to a display is answered with the displays alone. */
    override fun einfuegen(ganz: JSONObject, antwort: JSONObject) {
        if (antwort.has(AnzeigenJson.ANZEIGEN)) ganz.put(GaesteJson.DISPLAYS, antwort) else super.einfuegen(ganz, antwort)
    }

    override fun neu() {
        val gast = { startActivity(EinladenActivity.intent(this)) }
        val o = da ?: return gast()
        Frage.menue(
            this, getString(R.string.dazu_frage), getString(R.string.dazu_schublade),
            listOf(ActionItem(R.string.dazu_gast, icon = R.drawable.ic_modul_gaeste, unter = R.string.dazu_gast_was) to gast) + displays.wege(o),
        )
    }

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
