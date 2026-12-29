package cloud.dopp.homes.anzeige

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnzeigenJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.teilen.codeBlatt
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.UntenBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import org.json.JSONObject

/** The household's displays on an admin's phone (homes#637), behind the gear: a new one's code, where each stands, the plug it charges on, and away with it. */
class AnzeigenActivity : Blatt(R.string.anzeigen, "anzeigen", Napi.ANZEIGEN) {
    private var code: UntenBlatt? = null
    private val gefragt = mutableSetOf<String>()

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, AnzeigenJson.ANZEIGEN)
        val k = karte(inhalt, null)
        if (alle.isEmpty()) zeile(k, getString(R.string.anzeigen_keins), getString(R.string.anzeigen_was))
        alle.forEach { d ->
            zeile(k, raum(d), stand(o, d)).run {
                findViewById<View>(R.id.zeile_weiter).isVisible = true
                setOnClickListener { eins(o, d) }
            }
        }
        randKnopf(R.string.anzeigen_neu, ::neu)
        nachfragen(o, alle)
    }

    /** Until a new display has its room, chosen on the display itself, the phone looks again. */
    override fun wartet(o: JSONObject) = code?.isShowing == true || objekte(o, AnzeigenJson.ANZEIGEN).any { HomesHttp.text(it, AnzeigenJson.RAUM) == null }

    /** Its room is known and its plug is not: asked once, by itself (owner 2026-12-28). */
    private fun nachfragen(o: JSONObject, alle: List<JSONObject>) {
        val d = alle.firstOrNull { it.optBoolean(AnzeigenJson.FRAGEN) && it.optString(AnzeigenJson.ID) !in gefragt } ?: return
        gefragt += d.optString(AnzeigenJson.ID)
        code?.dismiss()
        dose(o, d)
    }

    /** The plugs of its room first, then the others. */
    private fun dose(o: JSONObject, d: JSONObject) {
        val hier = objekte(o, AnzeigenJson.DOSEN).filter { it.optString(AnzeigenJson.RAUM) == d.optString(AnzeigenJson.RAUM) }.map { it.optString(AnzeigenJson.ID) }
        val alle = dosen(o).sortedBy { it.first !in hier } + ("" to getString(R.string.anzeigen_dose_ohne))
        val jetzt = if (d.optBoolean(AnzeigenJson.FRAGEN)) -1 else alle.indexOfFirst { it.first == d.optString(AnzeigenJson.DOSE) }
        Frage.wahl(this, R.string.anzeigen_dose_frage, alle.map { it.second }, jetzt) { i ->
            val (dose, name) = alle[i]
            val nimm = { tun("dose", d.optString(AnzeigenJson.ID), dose) }
            if (dose.isEmpty()) return@wahl nimm()
            tun(Napi.ANZEIGEN_TUN, Napi.ANZEIGEN_TUN.json("pruefen", null, dose, null).asBody(), null, R.string.wort_moment) { a ->
                val satz = a?.let { HomesHttp.text(it, AnzeigenJson.VORSICHT) }
                if (satz != null) Frage.ja(this, name, satz, ActionItem(R.string.anzeigen_dose_trotzdem, icon = R.drawable.ic_laden)) { nimm() } else if (a != null) nimm()
            }
        }
    }

    /** The room pairs a voice device with the display: choosing one moves it there (owner 2026-12-29). */
    private fun stimme(o: JSONObject, d: JSONObject) {
        val hier = raum(d)
        val alle = objekte(o, AnzeigenJson.STIMMEN)
        val worte = alle.map {
            val name = it.optString(AnzeigenJson.NAME)
            HomesHttp.text(it, AnzeigenJson.RAUM)?.let { r -> getString(R.string.anzeigen_stimme_in, name, r) } ?: getString(R.string.anzeigen_stimme_ohne_raum, name)
        }
        val jetzt = alle.indexOfFirst { it.optString(AnzeigenJson.RAUM) == hier }
        Frage.wahl(this, R.string.anzeigen_stimme_frage, worte, jetzt) { i ->
            val name = alle[i].optString(AnzeigenJson.NAME)
            if (alle[i].optString(AnzeigenJson.RAUM) == hier) return@wahl
            Frage.ja(this, name, getString(R.string.anzeigen_stimme_umziehen, name, hier), ActionItem(R.string.wort_koppeln, icon = R.drawable.ic_mikro)) {
                tun("stimme", d.optString(AnzeigenJson.ID), alle[i].optString(AnzeigenJson.ID))
            }
        }
    }

    private fun raum(d: JSONObject) = HomesHttp.text(d, AnzeigenJson.RAUM) ?: getString(R.string.anzeigen_ohne_raum)

    private fun stand(o: JSONObject, d: JSONObject): String = listOfNotNull(
        if (d.has(AnzeigenJson.AKKU)) getString(R.string.anzeigen_akku, d.optInt(AnzeigenJson.AKKU)) else null,
        objekte(o, AnzeigenJson.STIMMEN).firstOrNull { d.optString(AnzeigenJson.RAUM).isNotEmpty() && it.optString(AnzeigenJson.RAUM) == d.optString(AnzeigenJson.RAUM) }
            ?.let { getString(R.string.anzeigen_stimme_hier, it.optString(AnzeigenJson.NAME)) },
        HomesHttp.text(d, AnzeigenJson.DOSE)?.let { id -> getString(R.string.anzeigen_laedt_an, dosen(o).firstOrNull { it.first == id }?.second ?: id) },
    ).joinToString(" · ").ifEmpty { getString(R.string.anzeigen_dose_keine) }

    private fun dosen(o: JSONObject) = objekte(o, AnzeigenJson.DOSEN).map { it.optString(AnzeigenJson.ID) to it.optString(AnzeigenJson.NAME) }

    private fun eins(o: JSONObject, d: JSONObject) {
        val id = d.optString(AnzeigenJson.ID)
        Frage.menue(
            this, getString(R.string.anzeigen_eins, raum(d)), stand(o, d),
            listOf(
                ActionItem(R.string.anzeigen_raum, icon = R.drawable.ic_modul_geraete) to {
                    val r = worte(o, AnzeigenJson.RAEUME)
                    Frage.wahl(this, R.string.anzeigen_raum, r, r.indexOf(d.optString(AnzeigenJson.RAUM))) { tun("raum", id, r[it]) }
                },
                ActionItem(R.string.kinder, icon = R.drawable.ic_modul_podcasts, unter = R.string.kinder_unter) to {
                    startActivity(KinderActivity.fuer(this, id))
                },
            ) + listOfNotNull(
                (ActionItem(R.string.anzeigen_stimme, icon = R.drawable.ic_mikro, unter = R.string.anzeigen_stimme_unter) to { stimme(o, d) })
                    .takeIf { HomesHttp.text(d, AnzeigenJson.RAUM) != null && objekte(o, AnzeigenJson.STIMMEN).isNotEmpty() },
            ) + listOf(
                ActionItem(R.string.anzeigen_dose, icon = R.drawable.ic_laden) to {
                    dose(o, d)
                },
                ActionItem(R.string.anzeige_abmelden, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht) to {
                    Frage.weg(this, raum(d), R.string.anzeigen_weg_frage, R.string.anzeige_abmelden) { tun("weg", id, null) }
                },
            ),
        )
    }

    private fun tun(tun: String, id: String, name: String?) =
        tun(Napi.ANZEIGEN_TUN, Napi.ANZEIGEN_TUN.json(tun, id, name, null).asBody(), null, R.string.wort_moment) {}

    /** A new one's code; good once, for ten minutes. */
    private fun neu(knopf: TextView) = tun(Napi.ANZEIGEN_TUN, Napi.ANZEIGEN_TUN.json("neu", null, null, null).asBody(), knopf, R.string.wort_moment) { o ->
        val link = o?.let { HomesHttp.text(it, AnzeigenJson.SEITE) } ?: return@tun
        val d = codeBlatt(this, link)
        d.findViewById<TextView>(R.id.gast_qr_was)?.setText(R.string.anzeigen_code_was)
        d.findViewById<TextView>(R.id.gast_qr_link)?.run { // the way to the app without a camera; the code itself nobody types
            text = link.substringAfter("://").substringBefore('#')
            isVisible = true
        }
        HomesHttp.text(o, AnzeigenJson.ZAHL)?.let { z ->
            d.findViewById<TextView>(R.id.gast_qr_zahl)?.run {
                text = getString(R.string.anzeigen_code_zahl, z.chunked(3).joinToString("\u00a0"))
                isVisible = true
            }
        }
        listOf(R.id.gast_schicken, R.id.gast_nfc).forEach { d.findViewById<View>(it)?.isVisible = false }
        d.setOnDismissListener { holen() }
        d.show()
        code = d
        holen()
    }
}
