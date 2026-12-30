package cloud.dopp.homes.anzeige

import android.app.Activity
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnzeigenJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.data.json
import cloud.dopp.homes.fragen.Weitergeben
import cloud.dopp.homes.teilen.codeBlatt
import cloud.dopp.homes.ui.UntenBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import org.json.JSONArray
import org.json.JSONObject

/**
 * The household's displays as rows on an admin's phone (homes#637), beside the guests (owner 2026-12-30: „Evtl auch Gast und
 * Displays zusammen legen“): where each stands, the plug it charges on, away with it, and how an old tablet or e-reader
 * becomes one. [tun] asks Homes, [holen] looks again.
 */
internal class DisplayReihen(private val a: Activity, private val tun: (JSONObject, (JSONObject?) -> Unit) -> Unit, private val holen: () -> Unit) {
    private var code: UntenBlatt? = null
    private val gefragt = mutableSetOf<String>()
    private val wemGefragt = mutableSetOf<String>()

    /** Those of [o] that fit [worte], under their word; false when a search left none. */
    fun liste(o: JSONObject, inhalt: ViewGroup, worte: List<String>): Boolean {
        val alle = objekte(o, AnzeigenJson.ANZEIGEN)
        val da = alle.filter { worte.isEmpty() || Suche.passt(worte, raum(it) + "\n" + stand(o, it)) }
        if (worte.isNotEmpty() && da.isEmpty()) return false
        val k = a.karte(inhalt, a.getString(R.string.anzeigen))
        if (da.isEmpty()) a.zeile(k, a.getString(R.string.anzeigen_keins), a.getString(R.string.anzeigen_was))
        da.forEach { d ->
            a.zeile(k, raum(d), stand(o, d)).run {
                findViewById<View>(R.id.zeile_weiter).isVisible = true
                setOnClickListener { eins(o, d) }
            }
        }
        nachfragen(o, alle)
        return true
    }

    /** Until a new display has its room, chosen on the display itself, the phone looks again. */
    fun wartet(o: JSONObject) = code?.isShowing == true || objekte(o, AnzeigenJson.ANZEIGEN).any { HomesHttp.text(it, AnzeigenJson.RAUM) == null }

    /** Its room is known and its plug is not: whose it is and then the plug, each asked once, by itself (owner 2026-12-28, 2026-12-29). */
    private fun nachfragen(o: JSONObject, alle: List<JSONObject>) {
        val d = alle.firstOrNull { it.optBoolean(AnzeigenJson.FRAGEN) && it.optString(AnzeigenJson.ID) !in gefragt } ?: return
        code?.dismiss()
        if (o.has(AnzeigenJson.LEUTE) && wemGefragt.add(d.optString(AnzeigenJson.ID))) return gehoert(o, d)
        gefragt += d.optString(AnzeigenJson.ID)
        dose(o, d)
    }

    /** Everybody's, the admin's own, or somebody's without an account: a child, whose player a parent fills. */
    private fun gehoert(o: JSONObject, d: JSONObject) {
        val alle = listOf("" to a.getString(R.string.anzeigen_allen)) + objekte(o, AnzeigenJson.LEUTE).map { it.optString(AnzeigenJson.ID) to it.optString(AnzeigenJson.TEXT) }
        Frage.wahl(a, R.string.anzeigen_wem_frage, alle.map { it.second } + a.getString(R.string.anzeigen_wem_kind), alle.indexOfFirst { it.first == d.optString(AnzeigenJson.GEHOERT) }) { i ->
            if (i < alle.size) return@wahl geben(d, alle[i].first)
            Frage.wort(a, a.getString(R.string.anzeigen_wem_kind), Frage.Feld(R.string.austausch_feld_vorname, art = InputType.TYPE_TEXT_FLAG_CAP_WORDS), ActionItem(R.string.wort_fertig, icon = R.drawable.ic_check)) { name ->
                geben(d, OHNE + name)
            }
        }
    }

    private fun geben(d: JSONObject, wem: String) {
        val id = d.optString(AnzeigenJson.ID)
        tun("gehoert", id, wem) { o ->
            if (o != null && wem.startsWith(OHNE) && !d.has(Napi.KinderJson.KINDER)) a.startActivity(KinderActivity.fuer(a, id))
        }
    }

    /** The plugs of its room first, then the others. */
    private fun dose(o: JSONObject, d: JSONObject) {
        val hier = objekte(o, AnzeigenJson.DOSEN).filter { it.optString(AnzeigenJson.RAUM) == d.optString(AnzeigenJson.RAUM) }.map { it.optString(AnzeigenJson.ID) }
        val alle = dosen(o).sortedBy { it.first !in hier } + ("" to a.getString(R.string.anzeigen_dose_ohne))
        val jetzt = if (d.optBoolean(AnzeigenJson.FRAGEN)) -1 else alle.indexOfFirst { it.first == d.optString(AnzeigenJson.DOSE) }
        Frage.wahl(a, R.string.anzeigen_dose_frage, alle.map { it.second }, jetzt) { i ->
            val (dose, name) = alle[i]
            val nimm = { tun("dose", d.optString(AnzeigenJson.ID), dose) }
            if (dose.isEmpty()) return@wahl nimm()
            tun("pruefen", null, dose) { was ->
                val satz = was?.let { HomesHttp.text(it, AnzeigenJson.VORSICHT) }
                if (satz != null) Frage.ja(a, name, satz, ActionItem(R.string.anzeigen_dose_trotzdem, icon = R.drawable.ic_laden)) { nimm() } else if (was != null) nimm()
            }
        }
    }

    /** The room pairs a voice device with the display: choosing one moves it there (owner 2026-12-29). */
    private fun stimme(o: JSONObject, d: JSONObject) {
        val hier = raum(d)
        val alle = objekte(o, AnzeigenJson.STIMMEN)
        val worte = alle.map {
            val name = it.optString(AnzeigenJson.NAME)
            HomesHttp.text(it, AnzeigenJson.RAUM)?.let { r -> a.getString(R.string.anzeigen_stimme_in, name, r) } ?: a.getString(R.string.anzeigen_stimme_ohne_raum, name)
        }
        val jetzt = alle.indexOfFirst { it.optString(AnzeigenJson.RAUM) == hier }
        Frage.wahl(a, R.string.anzeigen_stimme_frage, worte, jetzt) { i ->
            val name = alle[i].optString(AnzeigenJson.NAME)
            if (alle[i].optString(AnzeigenJson.RAUM) == hier) return@wahl
            Frage.ja(a, name, a.getString(R.string.anzeigen_stimme_umziehen, name, hier), ActionItem(R.string.wort_koppeln, icon = R.drawable.ic_mikro)) {
                tun("stimme", d.optString(AnzeigenJson.ID), alle[i].optString(AnzeigenJson.ID))
            }
        }
    }

    private fun raum(d: JSONObject) = HomesHttp.text(d, AnzeigenJson.RAUM) ?: a.getString(R.string.anzeigen_ohne_raum)

    private fun stand(o: JSONObject, d: JSONObject): String = listOfNotNull(
        HomesHttp.text(d, AnzeigenJson.WEM)?.let { a.getString(R.string.anzeigen_wem_ist, it) },
        if (d.has(AnzeigenJson.AKKU)) a.getString(R.string.anzeigen_akku, d.optInt(AnzeigenJson.AKKU)) else null,
        objekte(o, AnzeigenJson.STIMMEN).firstOrNull { d.optString(AnzeigenJson.RAUM).isNotEmpty() && it.optString(AnzeigenJson.RAUM) == d.optString(AnzeigenJson.RAUM) }
            ?.let { a.getString(R.string.anzeigen_stimme_hier, it.optString(AnzeigenJson.NAME)) },
        HomesHttp.text(d, AnzeigenJson.DOSE)?.let { id -> a.getString(R.string.anzeigen_laedt_an, dosen(o).firstOrNull { it.first == id }?.second ?: id) },
    ).joinToString(" · ").ifEmpty { a.getString(R.string.anzeigen_dose_keine) }

    private fun dosen(o: JSONObject) = objekte(o, AnzeigenJson.DOSEN).map { it.optString(AnzeigenJson.ID) to it.optString(AnzeigenJson.NAME) }

    private fun eins(o: JSONObject, d: JSONObject) {
        val id = d.optString(AnzeigenJson.ID)
        Frage.menue(
            a, a.getString(R.string.anzeigen_eins, raum(d)), stand(o, d),
            listOf(
                ActionItem(R.string.anzeigen_raum, icon = R.drawable.ic_modul_geraete) to {
                    val r = (o.optJSONArray(AnzeigenJson.RAEUME) ?: JSONArray()).let { l -> List(l.length()) { l.optString(it) } }
                    Frage.wahl(a, R.string.anzeigen_raum, r, r.indexOf(d.optString(AnzeigenJson.RAUM))) { tun("raum", id, r[it]) }
                },
            ) + listOfNotNull(
                (ActionItem(R.string.anzeigen_wem, icon = R.drawable.ic_modul_kontakte, unter = R.string.anzeigen_wem_unter) to { gehoert(o, d) }).takeIf { o.has(AnzeigenJson.LEUTE) },
            ) + listOf(
                ActionItem(R.string.kinder, icon = R.drawable.ic_modul_podcasts, unter = R.string.kinder_unter) to {
                    a.startActivity(KinderActivity.fuer(a, id))
                },
            ) + listOfNotNull(
                (ActionItem(R.string.kinder_ende, icon = R.drawable.ic_modul_geraete, unter = R.string.kinder_ende_unter) to {
                    Frage.weg(a, raum(d), R.string.kinder_ende_frage, R.string.kinder_ende) { tun(Napi.KinderJson.KINDER, id, null) }
                }).takeIf { d.has(Napi.KinderJson.KINDER) },
                (ActionItem(R.string.anzeigen_stimme, icon = R.drawable.ic_mikro, unter = R.string.anzeigen_stimme_unter) to { stimme(o, d) })
                    .takeIf { HomesHttp.text(d, AnzeigenJson.RAUM) != null && objekte(o, AnzeigenJson.STIMMEN).isNotEmpty() },
            ) + listOf(
                ActionItem(R.string.anzeigen_dose, icon = R.drawable.ic_laden) to {
                    dose(o, d)
                },
                ActionItem(R.string.anzeige_abmelden, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht) to {
                    Frage.weg(a, raum(d), R.string.anzeigen_weg_frage, R.string.anzeige_abmelden) { tun("weg", id, null) }
                },
            ),
        )
    }

    private fun tun(tun: String, id: String?, name: String?, fertig: (JSONObject?) -> Unit = {}) = tun(Napi.ANZEIGEN_TUN.json(tun, id, name, null), fertig)

    /** What can become a display, for the plus: which e-readers work so far stands there already (owner 2026-12-30). */
    fun wege(o: JSONObject): List<Pair<ActionItem, () -> Unit>> {
        val modelle = objekte(o, AnzeigenJson.MODELLE)
        val geht = modelle.filter { it.optBoolean(AnzeigenJson.GEHT) }.joinToString { it.optString(AnzeigenJson.NAME) }
        return listOfNotNull(
            ActionItem(R.string.dazu_tablet, icon = R.drawable.ic_modul_kalender, unter = R.string.dazu_tablet_was) to ::tablet,
            (ActionItem(R.string.dazu_leser, icon = R.drawable.ic_modul_podcasts, dazu = a.getString(R.string.dazu_leser_was, geht)) to { welcher(o, modelle) }).takeIf { modelle.isNotEmpty() },
        )
    }

    /** Which one it is, each with whether it works and how to tell it; one that does not yet says so and stays. */
    private fun welcher(o: JSONObject, modelle: List<JSONObject>): Unit = Frage.menue(
        a, a.getString(R.string.dazu_welcher), null,
        modelle.map { m ->
            val geht = m.optBoolean(AnzeigenJson.GEHT)
            ActionItem(0, icon = if (geht) R.drawable.ic_check else R.drawable.ic_nicht, wort = m.optString(AnzeigenJson.NAME), dazu = m.optString(AnzeigenJson.WORT) + " · " + m.optString(AnzeigenJson.WORAN)) to {
                if (geht) leser(o.optString(AnzeigenJson.PC)) else Frage.menue(a, m.optString(AnzeigenJson.NAME), m.optString(AnzeigenJson.SATZ), listOf(ActionItem(R.string.dazu_anderer, icon = R.drawable.ic_modul_geraete) to { welcher(o, modelle) }))
            }
        },
    )

    /** A new tablet's code; good once, for ten minutes. */
    private fun tablet() = tun("neu", null, null) { o ->
        val link = o?.let { HomesHttp.text(it, AnzeigenJson.SEITE) } ?: return@tun
        zeigen(codeBlatt(a, link), link.substringBefore('#'), R.string.anzeigen_code_was) // the way to the app without a camera; the code itself nobody types
    }

    /** An e-reader is set up at a computer: [seite] is what is typed there, and its number is made last, for it is good for ten minutes only. */
    private fun leser(seite: String) {
        val d = codeBlatt(a, seite)
        d.findViewById<View>(R.id.gast_qr)?.isVisible = false
        zeigen(d, seite, R.string.dazu_leser_wie)
        d.findViewById<View>(R.id.gast_schicken)?.run {
            isVisible = true
            setOnClickListener { a.startActivity(Weitergeben.anders(seite, a.getString(R.string.einladen_schicken))) }
        }
        d.findViewById<TextView>(R.id.gast_nfc)?.run {
            isVisible = true
            setText(R.string.dazu_zahl)
            setOnClickListener { knopf ->
                knopf.isEnabled = false
                tun("neu", null, null) { o ->
                    knopf.isEnabled = true
                    val z = o?.let { HomesHttp.text(it, AnzeigenJson.ZAHL) } ?: return@tun
                    d.findViewById<TextView>(R.id.gast_qr_zahl)?.run {
                        text = a.getString(R.string.anzeigen_code_zahl, z.chunked(3).joinToString("\u00a0"))
                        isVisible = true
                    }
                }
            }
        }
    }

    private fun zeigen(d: UntenBlatt, adresse: String, was: Int) {
        d.findViewById<TextView>(R.id.gast_qr_was)?.setText(was)
        d.findViewById<TextView>(R.id.gast_qr_link)?.run {
            text = adresse.substringAfter("://")
            isVisible = true
        }
        listOf(R.id.gast_schicken, R.id.gast_nfc).forEach { d.findViewById<View>(it)?.isVisible = false }
        d.setOnDismissListener { holen() }
        d.show()
        code = d
        holen()
    }

    private companion object {
        /** Begins somebody without an account, as Homes names them. */
        const val OHNE = "ohne:"
    }
}
