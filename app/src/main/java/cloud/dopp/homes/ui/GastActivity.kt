package cloud.dopp.homes.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.data.Napi.GastMusikJson
import cloud.dopp.homes.data.Napi.GastNeu
import cloud.dopp.homes.data.Napi.GastSpieltJson
import cloud.dopp.homes.data.Napi.RaeumeJson
import cloud.dopp.homes.hoeren.player.Bilder
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * „Zu Gast“ (owner 2026-12-26: „ja“ to the app for guests; homes ADR 0007 §9): who visits scans the QR code of their hosts,
 * says a name, waits for a yes and then has the family's start page with less on it (the same day: „die selbe mit weniger
 * Funktionen“): its head, what plays, the device tiles the invitation names, the covers of the music; the player is the
 * family's too ([GastSpielerActivity]). Homes' page behind the link ([Gast]), asked for as data: it decides every tap, only in
 * the house's Wi-Fi.
 */
class GastActivity : Blatt(R.string.gast, "gast", null) {
    init { delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES } // as the family's start page

    /** What plays, as the family's card for it. */
    private val laeuft by lazy {
        findViewById<View>(R.id.laeuft).apply {
            (parent as ViewGroup).removeView(this)
            setBackgroundResource(R.drawable.card_homes)
            clipToOutline = true
            setOnClickListener { startActivity(GastSpielerActivity.intent(this@GastActivity)) }
        }
    }

    override val stumm = R.string.gast_stumm

    override val http: OkHttpClient by lazy { Gast.http(this) }

    override fun anfrage(e: Napi.Endpoint?, body: RequestBody?): Request? = Gast.anfrage(this, body)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<View>(R.id.blatt_oben).isVisible = false
        laeuft
    }

    /** The yes comes, a lamp is switched elsewhere: asked again while this is open. */
    override fun wartet(o: JSONObject): Boolean = o.optString(STAND) in setOf("wartet", DRIN)

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        Gast.zuletzt = o
        val stand = o.optString(STAND)
        layoutInflater.inflate(R.layout.gast_kopf, inhalt)
        inhalt.findViewById<TextView>(R.id.home_claim).text = listOfNotNull(HomesHttp.text(o, BlattJson.TITEL), HomesHttp.text(o, BlattJson.TEXT)).joinToString("\n")
        if (stand == "name") name(inhalt)
        if (stand != DRIN) return
        HomesHttp.text(o, BlattJson.FEHLER)?.let { zeile(inhalt, null, it) }
        spielt(o, inhalt)
        val alle = objekte(o, RaeumeJson.RAEUME).flatMap { objekte(it, RaeumeJson.CARDS) }.map(ApiClient::parseCardJson)
        if (alle.isNotEmpty()) {
            val v = layoutInflater.inflate(R.layout.gast_geraete, inhalt, false).also(inhalt::addView)
            ansicht().kacheln(v.findViewById(R.id.devices_group), alle)
        }
        o.optJSONObject(GastNeu.MUSIK)?.let { musik(it, inhalt) }
    }

    private fun spielt(o: JSONObject, inhalt: ViewGroup) {
        val s = Gast.spielt(o)
        laeuft.isVisible = s != null
        s ?: return
        val z = Gast.stand(s, 0)
        inhalt.addView(laeuft, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = resources.getDimensionPixelSize(R.dimen.space_md) })
        LaeuftGerade.zeigen(laeuft, z)
        val steuern = { was: String -> schalten(s.optString(GastSpieltJson.BOX), Gast.STEUERN, was, R.string.blatt_moment) }
        laeuft.findViewById<View>(R.id.laeuft_pause).setOnClickListener { steuern(if (z.spielt) "pause" else "weiter") }
        laeuft.findViewById<View>(R.id.laeuft_vor).setOnClickListener { steuern("vor") }
    }

    // --- the things ----------------------------------------------------------------------

    /** The family's tiles; a guest has no page behind one and no level to set. */
    private fun ansicht() = FavoritenAnsicht(
        this,
        stale = { false },
        tap = { c, schaltet -> tippen(c)?.let { schaltet(); schalten(c.entityId, it) } },
        longPress = {},
        openLevel = { _, _, _, _ -> },
        send = { c, b, schaltet -> schaltet(); schalten(c.entityId, b.service) },
    )

    /** What a tap on [c] does; null: it does not answer. */
    private fun tippen(c: Card): String? = when (c.state) {
        "on" -> "${c.domain}.turn_off"
        "off" -> "${c.domain}.turn_on".takeIf { c.domain != "media_player" }
        "open" -> "cover.close_cover"
        "closed" -> "cover.open_cover"
        "playing" -> "media_player.media_pause"
        "paused" -> "media_player.media_play"
        else -> null
    }

    private fun schalten(id: String, was: String, wert: String = "", warte: Int = R.string.gast_schaltet, dann: () -> Unit = {}) {
        tun(null, Gast.tipp(id, was, wert), null, warte) { o ->
            o?.let { HomesHttp.text(it, BlattJson.FEHLER) }?.let { leiste.sagen(it) }
            nochmalZeichnen() // a tile that said „schaltet …“ says how it is
            if (o != null && Gast.spielt(o) != null) dann()
        }
    }

    // --- the music -----------------------------------------------------------------------

    private fun musik(m: JSONObject, inhalt: ViewGroup) {
        val boxen = objekte(m, GastMusikJson.BOXEN)
        val karte = karte(inhalt, getString(R.string.gast_musik))
        TextViewCompat.setTextAppearance((karte.parent as View).findViewById(R.id.karte_titel), R.style.Text_Homes_Title) // as „Deine Geräte“
        val reihe = layoutInflater.inflate(R.layout.item_musik_kacheln, karte)
        val kacheln = reihe.findViewById<ViewGroup>(R.id.musik_kacheln)
        objekte(m, GastMusikJson.WAHL).forEach { s ->
            val v = layoutInflater.inflate(R.layout.item_musik_kachel, kacheln, false)
            bild(v.findViewById(R.id.musik_bild), s)
            v.findViewById<TextView>(R.id.musik_titel).text = s.optString(FuerDichJson.NAME)
            v.findViewById<TextView>(R.id.musik_unten).text = HomesHttp.text(s, BlattJson.TEXT).orEmpty()
            v.setOnClickListener { spielen(s, boxen) }
            kacheln.addView(v)
        }
    }

    private fun bild(v: ImageView, s: JSONObject) {
        val b = Gast.bilder(s)
        Bilder.zeigen(v, if (b.size < 4) b else listOf(Bilder.vier(b)), if (s.optString(FuerDichJson.TUN) == Gast.LISTE) R.drawable.ic_playlist else R.drawable.ic_modul_podcasts)
    }

    /** On the only speaker, else on the one that is chosen. */
    private fun spielen(s: JSONObject, boxen: List<JSONObject>) {
        val los = { b: JSONObject ->
            schalten(b.optString(FuerDichJson.ID), s.optString(FuerDichJson.TUN), s.optString(GaesteJson.WERT), R.string.gast_startet) { startActivity(GastSpielerActivity.intent(this)) }
        }
        boxen.singleOrNull()?.let { return los(it) }
        val items = boxen.map { ActionItem(0, if (it.optBoolean(GastMusikJson.SPIELT)) ActionTone.PRIMARY else ActionTone.NORMAL, icon = R.drawable.ic_lautsprecher, wort = it.optString(FuerDichJson.NAME)) }
        ActionDialog.show(this, s.optString(FuerDichJson.NAME), getString(R.string.gast_wo), ActionSheet(items), { los(boxen[it]) }, {}, paintScrim = false)
    }

    private fun name(inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.gast_name, inhalt)
        val feld = v.findViewById<EditText>(R.id.gast_name)
        v.findViewById<Button>(R.id.gast_los).setOnClickListener {
            tun(null, FormBody.Builder().add(FuerDichJson.NAME, feld.text.toString().trim()).build(), it as TextView, R.string.blatt_moment) { o -> o?.let { HomesHttp.text(it, BlattJson.FEHLER) }?.let { leiste.sagen(it) } }
        }
    }

    companion object {
        private const val STAND = "stand"
        private const val DRIN = "drin"

        fun intent(ctx: Context) = Intent(ctx, GastActivity::class.java)
    }
}
