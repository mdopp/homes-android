package cloud.dopp.homes.ui

import android.app.Dialog
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FrageJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import org.json.JSONObject

/**
 * A page of parts whose rows can be answered („Für dich“, „Einladen“): a tap on a row opens the one place it leads to, or
 * brings its answers from below, where the thumb is; what cannot be undone asks first. Words, order and buttons are
 * Homes'; a button goes back by [senden].
 */
abstract class KartenBlatt(@StringRes titel: Int, seite: String, lesen: Napi.Endpoint, private val senden: Napi.Endpoint) : Blatt(titel, seite, lesen) {

    /** The folded part was opened. */
    private var auf = false

    /** The row whose answers are asked for: a form's title. */
    private var wovon: String? = null

    /** The form that is open; a refusal is said there. */
    private var blatt: FrageBlatt? = null

    /** What the button [k] did, said; [k] says itself what undoes it. */
    protected open fun getan(k: JSONObject, o: JSONObject) {
        val rueck = k.optJSONObject(FrageJson.RUECK)
        HomesHttp.text(o, BlattJson.SATZ)?.let { s -> leiste.sagen(s, rueck?.let { r -> { senden(JSONObject(), r) } }) }
    }

    /** What the button [k] sends; [mit]: its own words, with what was filled in. */
    protected open fun auftrag(k: JSONObject, mit: JSONObject): JSONObject {
        val body = JSONObject()
        listOf(FuerDichJson.TUN, FuerDichJson.ID, FuerDichJson.NAME).forEach { body.putOpt(it, k.opt(it)) }
        return body
    }

    override fun abgelehnt(satz: String) = blatt?.takeIf { it.dialog.isShowing }?.abgelehnt(satz) ?: super.abgelehnt(satz)

    override fun wartet(o: JSONObject): Boolean = objekte(o, FuerDichJson.KARTEN).any { it.optBoolean(FuerDichJson.WARTET) }

    protected fun karten(o: JSONObject, inhalt: ViewGroup) {
        worte(o, FuerDichJson.STUMM).forEach { zeile(inhalt, null, it) }
        objekte(o, FuerDichJson.KARTEN).forEach { k ->
            if (k.optBoolean(FrageJson.DAZU)) return@forEach dazu(k)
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

    /** The ways something is added, behind one button under the thumb. */
    private fun dazu(k: JSONObject) {
        val rand = findViewById<ViewGroup>(R.id.blatt_rand)
        val b = layoutInflater.inflate(R.layout.gaeste_knopf, rand, false) as TextView
        val titel = k.optString(BlattJson.TITEL)
        b.text = titel
        val wege = objekte(k, BlattJson.ZEILEN).mapNotNull { z -> objekte(z, FuerDichJson.KNOEPFE).firstOrNull()?.let { z.optString(BlattJson.TITEL) to it } }
        fun los(weg: Pair<String, JSONObject>) {
            wovon = weg.first
            druecken(weg.second)
        }
        b.setOnClickListener {
            wege.singleOrNull()?.let(::los) ?: Frage.menue(this, titel, null, wege.map { w -> ActionItem(0, icon = R.drawable.ic_ctl_plus, wort = w.first) to { los(w) } })
        }
        rand.addView(b)
    }

    private fun eintrag(karte: ViewGroup, z: JSONObject, teil: String?) {
        val v = zeile(karte, HomesHttp.text(z, BlattJson.TITEL), HomesHttp.text(z, BlattJson.TEXT))
        bilder(z)?.let { (v as ViewGroup).addView(it, 0) }
        val knoepfe = objekte(z, FuerDichJson.KNOEPFE)
        if (knoepfe.isEmpty()) return
        val einer = knoepfe.singleOrNull()?.takeIf { it.has(FuerDichJson.LINK) || it.has(FrageJson.SEITE) || it.has(FrageJson.FELDER) }
        v.findViewById<View>(R.id.zeile_weiter).isVisible = true
        v.setOnClickListener {
            wovon = HomesHttp.text(z, BlattJson.TITEL)
            if (einer != null) druecken(einer) else antworten(z, knoepfe, teil)
        }
    }

    /** Everything one can answer to [z] of the part [teil], the fitting one filled. */
    private fun antworten(z: JSONObject, knoepfe: List<JSONObject>, teil: String?) {
        val worte = listOfNotNull(HomesHttp.text(z, BlattJson.TEXT), HomesHttp.text(z, FuerDichJson.MEHR)).joinToString("\n\n")
        val d = fragen(HomesHttp.text(z, BlattJson.TITEL) ?: teil.orEmpty(), worte, knoepfe, ::antworten)
        bilder(z)?.let { b -> d.findViewById<ViewGroup>(R.id.ad_items)?.addView(b, 0) } // the faces stay in sight while one decides
    }

    /** The faces of [z] side by side; null: none. */
    private fun bilder(z: JSONObject): View? {
        val da = worte(z, FrageJson.BILDER).mapNotNull { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }
        if (da.isEmpty()) return null
        val reihe = LinearLayout(this).apply { setPadding(0, 0, 0, resources.getDimensionPixelSize(R.dimen.space_xs)) }
        da.forEach { jpg -> (layoutInflater.inflate(R.layout.seite_bild, reihe, false) as ImageView).also { it.setImageBitmap(BitmapFactory.decodeByteArray(jpg, 0, jpg.size)) }.let(reihe::addView) }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(reihe)
        }
    }

    /** The answer [k]; what cannot be undone asks first. */
    protected fun antworten(k: JSONObject) {
        val frage = HomesHttp.text(k, FuerDichJson.FRAGE)
        if (frage == null) druecken(k) else fragen(k.optString(FuerDichJson.WORT), frage, listOf(k), ::druecken)
    }

    private fun fragen(titel: String, text: String, knoepfe: List<JSONObject>, gewaehlt: (JSONObject) -> Unit): Dialog {
        val items = knoepfe.map {
            val ton = if (it.optBoolean(FuerDichJson.HAUPT) || knoepfe.size == 1) ActionTone.PRIMARY else ActionTone.NORMAL
            ActionItem(0, ton, icon = bild(it), wort = it.optString(FuerDichJson.WORT))
        }
        return ActionDialog.show(this, titel, text, ActionSheet(items), { gewaehlt(knoepfe[it]) }, {}, paintScrim = false)
    }

    private fun druecken(k: JSONObject) {
        val link = HomesHttp.text(k, FuerDichJson.LINK)
        if (link != null) return Abschnitte.oeffnen(this, link.toUri())
        HomesHttp.text(k, FrageJson.SEITE)?.let { return startActivity(SeiteActivity.intent(this, it, k.optString(FuerDichJson.NAME), k.optString(FuerDichJson.WORT))) }
        val mit = k.optJSONObject(FrageJson.MIT) ?: JSONObject()
        if (!k.has(FrageJson.FELDER)) return senden(k, mit)
        blatt = FrageBlatt(this, wovon ?: k.optString(FuerDichJson.WORT), k) { senden(k, it) }.also { it.dialog.show() }
    }

    private fun senden(k: JSONObject, mit: JSONObject) = tun(senden, auftrag(k, mit), null, R.string.wort_moment) { o ->
        o ?: return@tun
        blatt?.dialog?.dismiss()
        getan(k, o)
    }

    @DrawableRes
    private fun bild(k: JSONObject): Int = when (k.optString(FuerDichJson.TUN)) {
        "weiter", "zurueck", "neuer", "zurueckholen", "suchen" -> R.drawable.ic_refresh
        "beenden" -> R.drawable.ic_stopp
        "spaeter" -> R.drawable.ic_mond
        "nicht", "hinaus", "loeschen" -> R.drawable.ic_nicht
        "erledigt", "herein", "haken", "datei", "platte" -> R.drawable.ic_check
        else -> when {
            !k.has(FrageJson.MIT) || k.has(FrageJson.FELDER) -> R.drawable.ic_weiter_pfeil
            k.optBoolean(FuerDichJson.HAUPT) -> R.drawable.ic_check
            else -> R.drawable.ic_nicht
        }
    }
}
