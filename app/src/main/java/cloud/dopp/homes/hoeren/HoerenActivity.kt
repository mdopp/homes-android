package cloud.dopp.homes.hoeren

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.Napi.MusikDateiJson
import cloud.dopp.homes.data.Napi.MusikSeiteJson
import cloud.dopp.homes.data.Napi.MusikWort
import cloud.dopp.homes.data.Napi.WunschJson
import cloud.dopp.homes.data.json
import cloud.dopp.homes.einrichtung.Bilder
import cloud.dopp.homes.hoeren.player.HoerenWidget
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.hoeren.player.PlayerListeActivity
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.ZuhauseActivity
import cloud.dopp.homes.ui.StartAngebot
import cloud.dopp.homes.ui.Ueberblick
import cloud.dopp.homes.ui.reihe
import cloud.dopp.homes.widget.HomesPages
import cloud.dopp.homes.widget.WidgetPin
import org.json.JSONObject

/**
 * „Hören & Sehen“ (owner 2026-12-23: „Podcasts, Musik, Gesehen & Gehört → Hören & Sehen“): the areas Homes puts under it;
 * then the music files sent to the box, each with where it stands, one not taken with „Noch einmal einsortieren“ and, where
 * the person may, „Löschen“ with „Rückgängig“; the wishes ([Wuensche]); last how music, a podcast, a book and the widget get in. There is no page
 * „Musik“ below it (owner 2026-12-24: „Ist das überhaupt noch etwas in Musik? Oder ziehen wir das ein Level höher?“).
 * While a file is being sorted in the screen asks again every ten seconds.
 */
class HoerenActivity : Blatt(R.string.hoeren_titel, HomesPages.MUSIK, Napi.MUSIK_SEITE) {

    override val ohne = JSONObject()
    private lateinit var wuensche: Wuensche

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LaeuftGerade(this)
        wuensche = Wuensche(this, { body, warte, fertig -> tun(Napi.WUENSCHE, body, null, warte, fertig) }, { satz, zurueck -> leiste.sagen(satz, zurueck) }, ::oeffnen)
    }

    override fun wartet(o: JSONObject) = objekte(o, BlattJson.ZEILEN).any { it.optString(MusikSeiteJson.STAND) == MusikWort.WARTET }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = Ueberblick.bereiche(this, Ueberblick.HOEREN)
        val (musik, rest) = alle.partition { it.id == KannKey.MUSIK }
        val bereiche = rest.filterNot { it.id == KannKey.DISCOGS && rest.any { r -> r.id == KannKey.PLATTE } } // connected where records are taken in
        if (bereiche.isNotEmpty()) {
            val k = karte(inhalt, null)
            bereiche.forEach { b -> k.addView(reihe(k, StartAngebot.Zeile("", b.bild, b.name, b.tap), b.stand)) }
        }
        if (musik.isNotEmpty()) musik(o, inhalt)
        val w = o.optJSONObject(WunschJson.WUENSCHE) ?: JSONObject()
        wuensche.zeichnen(worte(w, WunschJson.ARTEN), objekte(w, BlattJson.ZEILEN), w.optBoolean(WunschJson.STUMM), unten)
        dazu(o, unten, musik.isNotEmpty(), bereiche.any { it.id == KannKey.PODCASTS })
    }

    /** A part of the wishes that did not answer: they stay as they were. */
    override fun ergaenzen(neu: JSONObject, alt: JSONObject) {
        val w = neu.optJSONObject(WunschJson.WUENSCHE) ?: return
        if (w.optBoolean(WunschJson.STUMM)) alt.optJSONObject(WunschJson.WUENSCHE)?.optJSONArray(BlattJson.ZEILEN)?.let { w.put(BlattJson.ZEILEN, it) }
    }

    private fun musik(o: JSONObject, inhalt: ViewGroup) {
        val dateien = objekte(o, BlattJson.ZEILEN)
        val wuensche = objekte(o, MusikSeiteJson.LINKS).filter { !o.has(WunschJson.WUENSCHE) && it.optString(MusikSeiteJson.ART) == MusikWort.WUNSCHLISTE } // a Homes without the one wish list
        if (dateien.isEmpty() && wuensche.isEmpty()) return
        val k = karte(inhalt, getString(R.string.musik_titel))
        dateien.forEach { datei(k, it) }
        wuensche.forEach { l ->
            val r = StartAngebot.Zeile("", Bilder.fuer(KannKey.EINKAUF), l.optString(BlattJson.TITEL)) { HomesPages.page(l.optString(MusikSeiteJson.PFAD))?.let(::oeffnen) }
            k.addView(reihe(k, r, HomesHttp.text(l, BlattJson.TEXT)))
        }
    }

    /** How something gets in, and the widget: what one may tap does it at once. */
    private fun dazu(o: JSONObject, inhalt: ViewGroup, musik: Boolean, podcasts: Boolean) {
        val wie = worte(o, MusikSeiteJson.DAZU)
        if (!podcasts && (!musik || wie.isEmpty())) return
        val k = karte(inhalt, getString(R.string.hoeren_hinzufuegen))
        fun weg(@DrawableRes bild: Int, @StringRes was: Int, wie: String, tun: (() -> Unit)?) {
            val v = reihe(k, StartAngebot.Zeile("", bild, getString(was)) { tun?.invoke() }, wie)
            v.isClickable = tun != null
            k.addView(v)
        }
        if (podcasts) {
            weg(Bilder.fuer(KannKey.PODCASTS), R.string.hoeren_dazu_podcast, getString(R.string.hoeren_dazu_podcast_wie)) { startActivity(PlayerListeActivity.dazu(this)) }
            val ordner = Laufwerk.angeboten(KannStore.kann(this)) && Laufwerk.an(this)
            weg(R.drawable.ic_modul_netzlaufwerk, R.string.hoeren_dazu_buch, getString(R.string.hoeren_dazu_buch_wie), if (ordner) ({ ZuhauseActivity.oeffnen(this) }) else null)
        }
        if (musik && wie.isNotEmpty()) weg(Bilder.fuer(KannKey.MUSIK), R.string.musik_titel, wie.joinToString("\n"), null)
        if (podcasts) weg(R.drawable.ic_ctl_play, R.string.hoeren_dazu_widget, getString(R.string.hoeren_dazu_widget_wie), ::widget)
    }

    /** Android asks where to put it; a launcher that takes none from an app: how by hand. */
    private fun widget() {
        if (!WidgetPin.request(this, HoerenWidget::class.java)) leiste.sagen(getString(R.string.home_add_widget_manual))
    }

    private fun datei(karte: ViewGroup, d: JSONObject) {
        val v = zeile(karte, d.optString(MusikSeiteJson.NAME), HomesHttp.text(d, BlattJson.TEXT))
        val stand = d.optString(MusikSeiteJson.STAND)
        v.findViewById<View>(R.id.zeile_punkt).apply {
            isVisible = true
            backgroundTintList = ColorStateList.valueOf(
                getColor(if (stand == MusikWort.NICHT) R.color.gestaltung_bad else if (stand == MusikWort.WARTET) R.color.gestaltung_warn else R.color.gestaltung_ok),
            )
        }
        if (stand != MusikWort.NICHT) return
        knopf(v, R.id.zeile_nochmal, R.string.musik_nochmal_laeuft, d, MusikWort.NOCHMAL)
        if (d.optBoolean(MusikSeiteJson.LOESCHEN)) knopf(v, R.id.zeile_loeschen, R.string.musik_loeschen_laeuft, d, MusikWort.LOESCHEN)
    }

    private fun knopf(v: View, id: Int, @StringRes warte: Int, d: JSONObject, was: String) {
        v.findViewById<View>(R.id.zeile_tun).isVisible = true
        v.findViewById<TextView>(id).apply {
            isVisible = true
            setOnClickListener {
                datei(Napi.MUSIK_DATEI.json(was, d.optString(MusikSeiteJson.LAUF), d.optString(MusikSeiteJson.NAME), null), this, warte)
            }
        }
    }

    /** One file as [body] says; what was done in the bar, with the way back from a deletion. */
    private fun datei(body: JSONObject, knopf: TextView?, @StringRes warte: Int) {
        tun(Napi.MUSIK_DATEI, body, knopf, warte) { a ->
            val satz = HomesHttp.text(a, BlattJson.SATZ) ?: return@tun
            val id = HomesHttp.text(a, MusikDateiJson.ZURUECK) ?: return@tun leiste.sagen(satz)
            leiste.sagen(satz) { datei(Napi.MUSIK_DATEI.json(MusikWort.ZURUECKHOLEN, null, null, id), null, R.string.blatt_moment) }
        }
    }

    companion object {
        /** The app's own screen for a row, by Homes' key of the area; null: Homes' page of it. */
        fun bildschirm(id: String): Class<out Activity>? = when (id) {
            KannKey.MUSIK -> HoerenActivity::class.java
            "gesehen" -> GesehenActivity::class.java
            KannKey.PLATTE, KannKey.DISCOGS -> PlatteActivity::class.java
            KannKey.PODCASTS -> PlayerListeActivity::class.java
            else -> null
        }
    }
}

/** A card in [ziel] under [titel]; what is returned takes its rows. */
internal fun Activity.karte(ziel: ViewGroup, titel: String?): ViewGroup {
    val v = layoutInflater.inflate(R.layout.blatt_karte, ziel, false)
    v.findViewById<TextView>(R.id.karte_titel).apply {
        text = titel
        isVisible = titel != null
    }
    ziel.addView(v)
    return v.findViewById(R.id.karte_zeilen)
}

/** A row in [karte]: [titel], and quieter [text]; either may be missing. */
internal fun Activity.zeile(karte: ViewGroup, titel: String?, text: String?): View {
    val v = layoutInflater.inflate(R.layout.item_blatt_zeile, karte, false)
    listOf(R.id.zeile_titel to titel, R.id.zeile_unter to text).forEach { (id, was) ->
        v.findViewById<TextView>(id).apply {
            this.text = was
            isVisible = was != null
        }
    }
    karte.addView(v)
    return v
}
