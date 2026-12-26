package cloud.dopp.homes.kontakte

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.LeuteJson
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.fragen.KontaktWahl
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * Somebody of Kontakte (owner 2026-12-26): what is known, a tap calls, writes or shows the way; „Daten prüfen lassen“ asks the
 * person themselves. It is the list's answer, so it is there at once and without a net. Changing stays on Homes' page.
 */
class KontaktActivity : Blatt(R.string.kontakt, HomesPages.KONTAKTE, Napi.KONTAKTE_LISTE) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_kontakte, R.color.bereich_menschen)
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val teil = objekte(o, LeuteJson.TEILE).firstOrNull { it.optString(LeuteJson.TITEL) == intent.getStringExtra(TEIL) }
        val uid = intent.getStringExtra(UID).orEmpty()
        val k = teil?.let { objekte(it, LeuteJson.KONTAKTE) }.orEmpty().firstOrNull {
            it.optString(LeuteJson.UID) == uid && (uid.isNotEmpty() || it.optString(LeuteJson.NAME) == intent.getStringExtra(NAME))
        }
        if (teil == null || k == null) {
            zeile(inhalt, null, getString(R.string.kontakt_weg))
            return
        }
        val name = k.optString(LeuteJson.NAME)
        layoutInflater.inflate(R.layout.kontakt_kopf, inhalt)
        inhalt.findViewById<TextView>(R.id.kontakt_kreis).text = KontaktFragenActivity.initialen(name)
        inhalt.findViewById<TextView>(R.id.kontakt_name).text = name
        val was = karte(inhalt, null)
        val zeilen = objekte(k, LeuteJson.ZEILEN)
        zeilen.forEach { z ->
            val wert = z.optString(LeuteJson.WERT)
            tippen(zeile(was, wert, z.optString(LeuteJson.TEXT)), ziel(z.optString(LeuteJson.ART), wert))
        }
        if (zeilen.isEmpty()) zeile(was, null, getString(R.string.kontakt_leer))
        if (teil.optBoolean(LeuteJson.FRAGEN) && uid.isNotEmpty()) {
            layoutInflater.inflate(R.layout.kontakt_pruefen, unten).findViewById<View>(R.id.kontakt_pruefen).setOnClickListener {
                if (!KontaktWahl.fragen(this, name, uid)) leiste.sagen(getString(R.string.link_aus))
            }
        }
        HomesHttp.text(k, LeuteJson.SEITE)?.let { seite ->
            zeile(unten, getString(R.string.kontakt_bearbeiten), getString(R.string.kontakt_bearbeiten_was)).apply {
                findViewById<View>(R.id.zeile_weiter).isVisible = true
                setOnClickListener { HomesPages.page(seite)?.let(::oeffnen) }
            }
        }
    }

    private fun tippen(v: View, i: Intent?) {
        v.findViewById<View>(R.id.zeile_weiter).isVisible = i != null
        i ?: return
        v.setOnClickListener {
            try {
                startActivity(i)
            } catch (ignored: ActivityNotFoundException) {
                leiste.sagen(getString(R.string.kontakt_keine_app))
            }
        }
    }

    private fun ziel(art: String, wert: String): Intent? = when (art) {
        KontakteActivity.TELEFON -> Intent(Intent.ACTION_DIAL, "tel:$wert".toUri())
        MAIL -> Intent(Intent.ACTION_SENDTO, "mailto:$wert".toUri())
        ADRESSE -> Intent(Intent.ACTION_VIEW, "geo:0,0?q=${Uri.encode(wert)}".toUri())
        else -> null
    }

    companion object {
        private const val TEIL = "teil"
        private const val NAME = "name"
        private const val UID = "uid"
        private const val MAIL = "mail"
        private const val ADRESSE = "adresse"

        /** The page of [k] of the part [teil]. */
        fun intent(ctx: Context, teil: String, k: JSONObject): Intent = Intent(ctx, KontaktActivity::class.java)
            .putExtra(TEIL, teil).putExtra(UID, k.optString(LeuteJson.UID)).putExtra(NAME, k.optString(LeuteJson.NAME))
    }
}
