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
import cloud.dopp.homes.hoeren.musik.MusikActivity
import cloud.dopp.homes.hoeren.player.LaeuftGerade
import cloud.dopp.homes.hoeren.player.Ablage
import cloud.dopp.homes.hoeren.player.PlayerListeActivity
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.laufwerk.ZuhauseActivity
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.KachelIcon
import cloud.dopp.homes.ui.StartAngebot
import cloud.dopp.homes.ui.Ueberblick
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.reihe
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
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
            bereiche.forEach { b ->
                val hoeren = b.id == KannKey.PODCASTS
                val name = if (hoeren) getString(R.string.player_titel) else if (b.id == KannKey.MUSIK_FUER_DICH) getString(R.string.musik) else b.name
                val v = reihe(k, StartAngebot.Zeile("", b.bild, name, b.tap), b.stand)
                if (b.id == KannKey.MUSIK_FUER_DICH) KachelIcon.halten(v) { KachelIcon.musik(this, b, name) } else KachelIcon.halten(v, b, if (hoeren) getString(R.string.hoeren_widget) else name)
                k.addView(v)
            }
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
        if (dateien.isEmpty()) return
        val k = karte(inhalt, getString(R.string.musik_titel))
        dateien.forEach { datei(k, it) }
    }

    /** How something gets in: what one may tap does it at once. */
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
            if (Ablage.von(this).sender != null) weg(R.drawable.ic_lautsprecher, R.string.radio_dazu, getString(R.string.radio_dazu_wie)) { startActivity(PlayerListeActivity.sender(this)) }
            val ordner = Laufwerk.angeboten(KannStore.kann(this)) && Laufwerk.an(this)
            weg(R.drawable.ic_modul_netzlaufwerk, R.string.hoeren_dazu_buch, getString(R.string.hoeren_dazu_buch_wie), if (ordner) ({ ZuhauseActivity.oeffnen(this) }) else null)
        }
        if (musik && wie.isNotEmpty()) weg(Bilder.fuer(KannKey.MUSIK), R.string.musik_titel, wie.joinToString("\n"), null)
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
            KannKey.MUSIK_FUER_DICH -> MusikActivity::class.java
            else -> null
        }
    }
}
