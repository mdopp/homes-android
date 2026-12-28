package cloud.dopp.homes.fotos

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.ZertifikateJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.teilen.codeBlatt
import cloud.dopp.homes.fragen.Weitergeben
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

/**
 * The devices that open Immich from anywhere (homes ADR 0013), on an admin's phone behind the gear: a new one's link and
 * password, when each last came, and away with it. Homes says the password once; it is drawn, never kept or sent along.
 */
class GeraeteActivity : Blatt(R.string.foto_geraete, "zertifikate", Napi.ZERTIFIKATE) {
    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, ZertifikateJson.GERAETE)
        val k = karte(inhalt, null)
        zeile(k, getString(R.string.foto_geraete_adresse), o.optString(ZertifikateJson.ADRESSE))
        if (alle.isEmpty()) zeile(k, getString(R.string.foto_geraete_keins), getString(R.string.foto_geraete_was))
        alle.forEach { g ->
            zeile(k, g.optString(ZertifikateJson.NAME), stand(g)).run {
                findViewById<View>(R.id.zeile_weiter).isVisible = true
                setOnClickListener { eins(g) }
            }
        }
        randKnopf(R.string.foto_geraete_neu, ::neu)
    }

    private fun tag(g: JSONObject, key: String) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(g.optLong(key)))

    private fun stand(g: JSONObject): String = when {
        g.optBoolean(ZertifikateJson.WARTET) -> getString(R.string.foto_geraete_wartet)
        g.has(ZertifikateJson.GESEHEN) -> getString(R.string.foto_geraete_zuletzt, tag(g, ZertifikateJson.GESEHEN))
        else -> getString(R.string.foto_geraete_nie)
    }

    private fun eins(g: JSONObject) {
        val name = g.optString(ZertifikateJson.NAME)
        Frage.menue(
            this, name, getString(R.string.foto_geraete_bis, stand(g), tag(g, ZertifikateJson.BIS)),
            listOf(
                ActionItem(R.string.finger_sperren, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht) to {
                    Frage.weg(this, name, R.string.foto_geraete_sperren_frage, R.string.finger_sperren) {
                        tun(Napi.ZERTIFIKATE_TUN, Napi.ZERTIFIKATE_TUN.json("sperren", g.optString(ZertifikateJson.ID), null).asBody(), null, R.string.wort_moment) {}
                    }
                },
            ),
        )
    }

    private fun neu(knopf: Button) =
        Frage.wort(this, getString(R.string.foto_geraete_neu), Frage.Feld(R.string.foto_geraete_name), ActionItem(R.string.foto_geraete_anlegen, icon = R.drawable.ic_check)) { name ->
            tun(Napi.ZERTIFIKATE_TUN, Napi.ZERTIFIKATE_TUN.json("neu", null, name).asBody(), knopf, R.string.wort_moment) { o ->
                val link = o?.let { HomesHttp.text(it, ZertifikateJson.LINK) } ?: return@tun
                zeigen(link, o.optString(ZertifikateJson.PASSWORT))
            }
        }

    /** Scanned by a phone, sent to a PC; the password stays on this screen, to be told. */
    private fun zeigen(link: String, passwort: String) = codeBlatt(this, link).run {
        findViewById<TextView>(R.id.gast_qr_link)!!.run {
            text = getString(R.string.inhalt_passwort, passwort)
            isVisible = true
        }
        findViewById<TextView>(R.id.gast_qr_was)!!.setText(R.string.foto_geraete_code_was)
        findViewById<View>(R.id.gast_nfc)!!.isVisible = false
        findViewById<View>(R.id.gast_schicken)!!.setOnClickListener { startActivity(Weitergeben.anders(link, getString(R.string.einladen_schicken))) }
        show()
    }
}
