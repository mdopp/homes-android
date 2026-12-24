package cloud.dopp.homes.hoeren

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
import cloud.dopp.homes.data.json
import cloud.dopp.homes.einrichtung.Bilder
import cloud.dopp.homes.ui.StartAngebot
import cloud.dopp.homes.ui.reihe
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Musik“ (owner 2026-12-24: „Das bisschen was da ist sollte in die App.“): the files sent to the box and where they stand,
 * one not taken with „Noch einmal einsortieren“ and, where the person may, „Löschen“ with „Rückgängig“; how music gets in;
 * the records' ways on, Homes' pages. While a file is being sorted in the screen asks again every ten seconds.
 */
class MusikActivity : Blatt(R.string.musik_titel, HomesPages.MUSIK, Napi.MUSIK_SEITE) {

    override fun wartet(o: JSONObject) = objekte(o, BlattJson.ZEILEN).any { it.optString(MusikSeiteJson.STAND) == MusikWort.WARTET }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val dateien = objekte(o, BlattJson.ZEILEN)
        if (dateien.isNotEmpty()) {
            val k = karte(inhalt, getString(R.string.musik_dateien))
            dateien.forEach { datei(k, it) }
        }
        val dazu = karte(inhalt, getString(R.string.musik_dazu))
        worte(o, MusikSeiteJson.DAZU).forEach { zeile(dazu, null, it) }
        val links = objekte(o, MusikSeiteJson.LINKS)
        if (links.isEmpty()) return
        val platten = karte(inhalt, getString(R.string.musik_platten))
        links.forEach { l ->
            val bild = Bilder.fuer(if (l.optString(MusikSeiteJson.ART) == MusikWort.WUNSCHLISTE) KannKey.EINKAUF else KannKey.MUSIK)
            val r = StartAngebot.Zeile("", bild, l.optString(BlattJson.TITEL)) { HomesPages.page(l.optString(MusikSeiteJson.PFAD))?.let(::oeffnen) }
            platten.addView(reihe(platten, r, HomesHttp.text(l, BlattJson.TEXT)))
        }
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
}
