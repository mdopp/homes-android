package cloud.dopp.homes.kontakte

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BeendenJson
import cloud.dopp.homes.data.Napi.MitbewohnerJson
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONArray
import org.json.JSONObject

/**
 * Who lives here, on an admin's phone (owner 2026-12-29: „Entfernen sollte dann auch über Homes laufen“): the list, and with
 * [LOGIN] one of them, their phones, and last of all the end of their access. That only asks: a card waits in the box's
 * Inbox, and nothing changes before it is approved there.
 */
class MitbewohnerActivity : MenschenBlatt(R.string.mitbewohner, "mitbewohner", Napi.MITBEWOHNER) {
    private val login get() = intent.getStringExtra(LOGIN)
    override val kopfGross get() = login == null

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, MitbewohnerJson.LEUTE)
        login?.let { wer -> return alle.firstOrNull { it.optString(MitbewohnerJson.LOGIN) == wer }?.let { eine(it, o, inhalt, unten) } ?: run { zeile(inhalt, null, getString(R.string.mitbewohner_weg)) } }
        HomesHttp.text(o, MitbewohnerJson.STUMM)?.let { zeile(inhalt, null, it) }
        val k = karte(inhalt, null)
        alle.forEach { p ->
            val stand = HomesHttp.text(p, MitbewohnerJson.WARTET)?.let { getString(R.string.mitbewohner_endet) } ?: p.optString(MitbewohnerJson.TEXT)
            weiter(zeile(k, p.optString(MitbewohnerJson.NAME), stand)) { startActivity(Intent(this, javaClass).putExtra(LOGIN, p.optString(MitbewohnerJson.LOGIN))) }
        }
        randKnopf(R.string.mitbewohner_neu) { oeffnen(HomesPages.PERSONEN) }
    }

    private fun weiter(v: View, los: () -> Unit) {
        v.findViewById<View>(R.id.zeile_weiter).isVisible = true
        v.setOnClickListener { los() }
    }

    private fun eine(p: JSONObject, o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val name = p.optString(MitbewohnerJson.NAME)
        wer(inhalt, name, p.optString(MitbewohnerJson.TEXT)).isVisible = false
        p.optJSONObject(MitbewohnerJson.KIND)?.let { zugang(karte(inhalt, getString(R.string.zugang_titel)), p, it, worte(o, MitbewohnerJson.RAEUME)) }
        val k = karte(inhalt, getString(R.string.mitbewohner_geraete))
        val zeilen = objekte(p, MitbewohnerJson.ZEILEN)
        zeilen.forEach { zeile(k, it.optString(MitbewohnerJson.TITEL), it.optString(MitbewohnerJson.TEXT)) }
        if (zeilen.isEmpty()) zeile(k, null, getString(R.string.mitbewohner_kein_geraet))
        val ende = karte(unten, null)
        HomesHttp.text(p, MitbewohnerJson.WARUM)?.let { zeile(ende, null, it) }
        HomesHttp.text(p, MitbewohnerJson.WARTET)?.let {
            val z = zeile(ende, getString(R.string.mitbewohner_endet), it)
            HomesHttp.text(o, MitbewohnerJson.INBOX)?.let { url -> weiter(z) { Abschnitte.oeffnen(this, "$url/inbox".toUri()) } }
        }
        p.optJSONObject(MitbewohnerJson.BEENDEN)?.let { b ->
            zeile(ende, b.optString(BeendenJson.WORT), getString(R.string.mitbewohner_fragt)).run {
                findViewById<TextView>(R.id.zeile_titel).setTextColor(getColor(R.color.gestaltung_bad))
                setOnClickListener { fragen(p, b) }
            }
        }
    }

    /** Familie, or Kind with its rooms (homes ADR 0015). Every tap is kept at once; Homes answers with what holds now. */
    private fun zugang(ziel: ViewGroup, p: JSONObject, hat: JSONObject, alle: List<String>) {
        val v = layoutInflater.inflate(R.layout.mitbewohner_zugang, ziel, false)
        val kind = hat.optBoolean(MitbewohnerJson.KIND)
        val seine = worte(hat, MitbewohnerJson.RAEUME).toSet()
        v.findViewById<RadioGroup>(R.id.zugang_wer).apply {
            check(if (kind) R.id.zugang_kind else R.id.zugang_familie)
            setOnCheckedChangeListener { _, id -> setzen(p, id == R.id.zugang_kind, seine) }
        }
        if (kind) raeume(v.findViewById(R.id.zugang_raeume), p, seine, alle)
        ziel.addView(v)
    }

    private fun raeume(ziel: ViewGroup, p: JSONObject, seine: Set<String>, alle: List<String>) {
        zeile(ziel, null, getString(if (alle.isEmpty()) R.string.zugang_keine else R.string.zugang_raeume))
        alle.forEach { raum ->
            val h = layoutInflater.inflate(R.layout.einladen_haken, ziel, false) as CompoundButton
            h.text = raum
            h.isChecked = raum in seine
            h.setOnCheckedChangeListener { _, ja -> setzen(p, true, if (ja) seine + raum else seine - raum) }
            ziel.addView(h)
        }
    }

    private fun setzen(p: JSONObject, kind: Boolean, raeume: Set<String>) {
        val wahl = JSONObject().put(MitbewohnerJson.KIND, kind).put(MitbewohnerJson.RAEUME, JSONArray(raeume.sorted()))
        tun(Napi.MITBEWOHNER_ENDE, JSONObject().put(MitbewohnerJson.LOGIN, p.optString(MitbewohnerJson.LOGIN)).put(MitbewohnerJson.KIND, wahl), null, R.string.wort_moment) {}
    }

    /** What ends and what stays, before the yes. */
    private fun fragen(p: JSONObject, b: JSONObject) {
        val was = worte(b, BeendenJson.WEG).map { "✕  $it" } + worte(b, BeendenJson.BLEIBT).map { "✓  $it" }
        val text = was.joinToString("\n") + "\n\n" + b.optString(BeendenJson.DAZU)
        Frage.ja(this, b.optString(BeendenJson.FRAGE), text, ActionItem(R.string.mitbewohner, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht, wort = b.optString(BeendenJson.WORT), unter = R.string.mitbewohner_danach)) {
            tun(Napi.MITBEWOHNER_ENDE, JSONObject().put(MitbewohnerJson.LOGIN, p.optString(MitbewohnerJson.LOGIN)), null, R.string.wort_moment) { o -> if (o != null) leiste.sagen(getString(R.string.mitbewohner_liegt)) }
        }
    }

    internal companion object {
        private const val LOGIN = "login"
        fun intent(c: Context) = Intent(c, MitbewohnerActivity::class.java)
    }
}
