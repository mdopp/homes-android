package cloud.dopp.homes.ui

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * A page of parts whose rows can be answered („Für dich“, „Einladen“): a tap on a row opens the one place it leads to, or
 * brings its answers from below, where the thumb is; what cannot be undone asks first. Words, order and buttons are
 * Homes'; a button goes back by [senden].
 */
abstract class KartenBlatt(@StringRes titel: Int, seite: String, lesen: Napi.Endpoint?, private val senden: Napi.Endpoint?) : Blatt(titel, seite, lesen) {

    /** The folded part was opened. */
    private var auf = false

    /** A row's only button is pressed by a tap on the row. */
    protected open val direkt = false

    /** What a button did, said. */
    protected open fun getan(o: JSONObject) {
        HomesHttp.text(o, BlattJson.SATZ)?.let { leiste.sagen(it) }
    }

    protected fun karten(o: JSONObject, inhalt: ViewGroup) {
        worte(o, FuerDichJson.STUMM).forEach { zeile(inhalt, null, it) }
        objekte(o, FuerDichJson.KARTEN).forEach { k ->
            val zeilen = objekte(k, BlattJson.ZEILEN)
            val titel = HomesHttp.text(k, BlattJson.TITEL)
            val zu = k.optBoolean(FuerDichJson.ZU)
            val karte = karte(inhalt, if (zu) getString(R.string.fuer_dich_zu, titel, zeilen.size) else titel)
            zeilen.forEach { eintrag(karte, it, titel) }
            if (zu) {
                karte.isVisible = auf
                (karte.parent as View).setOnClickListener {
                    auf = !auf
                    karte.isVisible = auf
                }
            }
        }
    }

    private fun eintrag(karte: ViewGroup, z: JSONObject, teil: String?) {
        val v = zeile(karte, HomesHttp.text(z, BlattJson.TITEL), HomesHttp.text(z, BlattJson.TEXT))
        val knoepfe = objekte(z, FuerDichJson.KNOEPFE)
        if (knoepfe.isEmpty()) return
        val einer = knoepfe.singleOrNull()?.takeIf { direkt || it.has(FuerDichJson.LINK) }
        val los = einer?.takeIf { direkt } // its word says what the tap does
        v.findViewById<View>(R.id.zeile_weiter).isVisible = los == null
        v.findViewById<TextView>(R.id.zeile_wort).text = los?.optString(FuerDichJson.WORT).orEmpty()
        v.setOnClickListener { if (einer != null) druecken(einer) else antworten(z, knoepfe, teil) }
    }

    /** Everything one can answer to [z] of the part [teil], the fitting one filled. */
    private fun antworten(z: JSONObject, knoepfe: List<JSONObject>, teil: String?) {
        val worte = listOfNotNull(HomesHttp.text(z, BlattJson.TEXT), HomesHttp.text(z, FuerDichJson.MEHR)).joinToString("\n\n")
        fragen(HomesHttp.text(z, BlattJson.TITEL) ?: teil.orEmpty(), worte, knoepfe) { k ->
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
        tun(senden, koerper(k), null, R.string.fuer_dich_moment) { o -> o?.let(::getan) }
    }

    /** The button [k] as Homes wants it back. */
    protected open fun koerper(k: JSONObject): RequestBody {
        val body = JSONObject()
        listOf(FuerDichJson.TUN, FuerDichJson.ID, FuerDichJson.NAME).forEach { body.putOpt(it, k.opt(it)) }
        return body.asBody()
    }

    @DrawableRes
    private fun bild(tun: String): Int = when (tun) {
        "weiter", "zurueck", "neuer" -> R.drawable.ic_refresh
        "beenden", "cover.stop_cover" -> R.drawable.ic_stopp
        "musik.sender" -> R.drawable.ic_lautsprecher
        "musik.liste" -> R.drawable.ic_playlist
        "media_player.media_pause" -> R.drawable.ic_ctl_pause
        "media_player.media_play" -> R.drawable.ic_ctl_play
        "spaeter" -> R.drawable.ic_mond
        "nicht", "hinaus" -> R.drawable.ic_nicht
        "erledigt", "herein" -> R.drawable.ic_check
        else -> R.drawable.ic_weiter_pfeil
    }
}
