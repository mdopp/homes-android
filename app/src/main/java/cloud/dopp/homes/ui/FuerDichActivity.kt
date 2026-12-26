package cloud.dopp.homes.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Für dich“ (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): what waits for this person, below it what
 * can be done another day. A tap on a row opens the one place it leads to, or brings its answers from below, where the
 * thumb is. Words, order and buttons are Homes'.
 */
class FuerDichActivity : Blatt(R.string.fuer_dich, HomesPages.FUER_DICH, Napi.FUER_DICH) {

    /** „Weggelegt“ was opened. */
    private var auf = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            bereich(R.drawable.ic_check, R.color.bereich_haus)
            gross = Kopf.vonAussen(this@FuerDichActivity, savedInstanceState)
        }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        worte(o, FuerDichJson.STUMM).forEach { zeile(inhalt, null, it) }
        objekte(o, FuerDichJson.KARTEN).forEach { k ->
            val zeilen = objekte(k, BlattJson.ZEILEN)
            val titel = HomesHttp.text(k, BlattJson.TITEL)
            val zu = k.optBoolean(FuerDichJson.ZU)
            val karte = karte(inhalt, if (zu) getString(R.string.fuer_dich_zu, titel, zeilen.size) else titel)
            zeilen.forEach { eintrag(karte, it) }
            if (zu) {
                karte.isVisible = auf
                (karte.parent as View).setOnClickListener {
                    auf = !auf
                    karte.isVisible = auf
                }
            }
        }
    }

    private fun eintrag(karte: ViewGroup, z: JSONObject) {
        val v = zeile(karte, HomesHttp.text(z, BlattJson.TITEL), HomesHttp.text(z, BlattJson.TEXT))
        val knoepfe = objekte(z, FuerDichJson.KNOEPFE)
        if (knoepfe.isEmpty()) return
        v.findViewById<View>(R.id.zeile_weiter).isVisible = true
        val einer = knoepfe.singleOrNull()?.takeIf { it.has(FuerDichJson.LINK) }
        v.setOnClickListener { if (einer != null) druecken(einer) else antworten(z, knoepfe) }
    }

    /** Everything one can answer to [z], the fitting one filled. */
    private fun antworten(z: JSONObject, knoepfe: List<JSONObject>) {
        val worte = listOfNotNull(HomesHttp.text(z, BlattJson.TEXT), HomesHttp.text(z, FuerDichJson.MEHR)).joinToString("\n\n")
        fragen(z.optString(BlattJson.TITEL), worte, knoepfe) { k ->
            val frage = HomesHttp.text(k, FuerDichJson.FRAGE)
            if (frage == null) druecken(k) else fragen(k.optString(FuerDichJson.WORT), frage, listOf(k), ::druecken)
        }
    }

    private fun fragen(titel: String, text: String, knoepfe: List<JSONObject>, gewaehlt: (JSONObject) -> Unit) {
        val items = knoepfe.map {
            val ton = if (it.optBoolean(FuerDichJson.HAUPT) || knoepfe.size == 1) ActionTone.PRIMARY else ActionTone.NORMAL
            ActionItem(0, ton, icon = bild(it.optString(FuerDichJson.TUN)), wort = it.optString(FuerDichJson.WORT))
        }
        ActionDialog.show(this, titel, text, ActionSheet(items), { gewaehlt(knoepfe[it]) }, {}, paintScrim = false)
    }

    private fun druecken(k: JSONObject) {
        val link = HomesHttp.text(k, FuerDichJson.LINK)
        if (link != null) return Abschnitte.oeffnen(this, link.toUri())
        val body = JSONObject()
        listOf(FuerDichJson.TUN, FuerDichJson.ID, FuerDichJson.NAME).forEach { body.putOpt(it, k.opt(it)) }
        tun(Napi.FUER_DICH_TUN, body, null, R.string.fuer_dich_moment) { o -> HomesHttp.text(o, BlattJson.SATZ)?.let { leiste.sagen(it) } }
    }

    @DrawableRes
    private fun bild(tun: String): Int = when (tun) {
        "weiter", "zurueck" -> R.drawable.ic_refresh
        "beenden" -> R.drawable.ic_stopp
        "spaeter" -> R.drawable.ic_mond
        "nicht" -> R.drawable.ic_nicht
        "erledigt" -> R.drawable.ic_check
        else -> R.drawable.ic_weiter_pfeil
    }
}
