package cloud.dopp.homes.anzeige

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import androidx.annotation.StringRes
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.text.scale
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnzeigenJson
import cloud.dopp.homes.data.Napi.KinderJson
import cloud.dopp.homes.data.json
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.objekte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.Frage
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a child hears with a display (homes#647): on which speaker, how loud at most, and the podcasts and audiobooks
 * of the parent who chooses. Every tap is kept at once; without a speaker there is nothing to keep, so it is asked first.
 */
class KinderActivity : Blatt(R.string.kinder, "anzeigen/kinder", Napi.ANZEIGEN) {
    private val id by lazy { intent.getStringExtra(ID).orEmpty() }
    private var gefragt = false

    /** The words searched for last, and the series whose volumes are shown one by one. */
    private var gesucht: String? = null
    private var reihe: String? = null

    /** What was tapped and Homes does not have yet: ticks come faster than answers, and none is lost. */
    private var offen: JSONObject? = null
    private var suche: String? = null
    private var sendet = false
    override val kopfGross = false

    override fun ergaenzen(neu: JSONObject, alt: JSONObject) {
        if (!neu.has(KinderJson.AUSWAHL)) alt.optJSONObject(KinderJson.AUSWAHL)?.let { neu.put(KinderJson.AUSWAHL, it) }
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        if (!gefragt) { // what there is to choose from now; drawn meanwhile with what the phone kept
            gefragt = true
            inhalt.post { sende("auswahl", null) }
        }
        val wahl = o.optJSONObject(KinderJson.AUSWAHL) ?: return
        val d = objekte(o, AnzeigenJson.ANZEIGEN).firstOrNull { it.optString(AnzeigenJson.ID) == id } ?: return finish()
        val k = offen ?: d.optJSONObject(KinderJson.KINDER)
        val boxen = objekte(wahl, KinderJson.BOXEN).sortedBy { it.optString(AnzeigenJson.RAUM) != d.optString(AnzeigenJson.RAUM) }
        val stumm = worte(wahl, KinderJson.STUMM)

        val wo = karte(inhalt, null)
        val box = k?.optString(KinderJson.BOX)
        knopf(wo, R.string.hoeren_lautsprecher, boxen.firstOrNull { it.optString(AnzeigenJson.ID) == box }?.optString(AnzeigenJson.NAME) ?: getString(if (KinderJson.BOXEN in stumm) R.string.kinder_box_stumm else R.string.kinder_box_fehlt)) {
            Frage.wahl(this, R.string.hoeren_lautsprecher, boxen.map { it.optString(AnzeigenJson.NAME) }, boxen.indexOfFirst { it.optString(AnzeigenJson.ID) == box }) {
                merke(k) { put(KinderJson.BOX, boxen[it].optString(AnzeigenJson.ID)) }
            }
        }
        if (k == null) {
            zeile(wo, null, getString(R.string.kinder_was))
            return
        }
        val laut = k.optInt(KinderJson.LAUT)
        knopf(wo, R.string.kinder_laut, getString(R.string.wort_prozent, laut)) {
            Frage.wahl(this, R.string.kinder_laut, STUFEN.map { getString(R.string.wort_prozent, it) }, STUFEN.indexOf(laut)) { merke(k) { put(KinderJson.LAUT, STUFEN[it]) } }
        }

        podcasts(inhalt, wahl, k, stumm)
        buecher(inhalt, wahl, k, stumm)

        val weg = layoutInflater.inflate(R.layout.gaeste_knopf, unten, false) as Button
        weg.setBackgroundResource(R.drawable.btn_homes_ruhig) // it takes away: not the loudest thing here
        weg.setTextColor(getColor(R.color.gestaltung_ink))
        weg.setText(R.string.kinder_ende)
        weg.setOnClickListener { Frage.weg(this, getString(R.string.kinder), R.string.kinder_ende_frage, R.string.kinder_ende) { sende(KinderJson.KINDER, null) } }
        unten.addView(weg)
    }

    private fun knopf(k: ViewGroup, @StringRes titel: Int, text: String, los: () -> Unit) = zeile(k, getString(titel), text).run {
        findViewById<View>(R.id.zeile_weiter).isVisible = true
        setOnClickListener { los() }
    }

    /** The parent's own and what was found, then the free series for children (owner 2026-12-30). */
    private fun podcasts(ziel: ViewGroup, wahl: JSONObject, k: JSONObject, stumm: List<String>) {
        val alle = (objekte(wahl, KinderJson.DINGE) + dinge(k)).distinctBy(::marke).filter { it.optString(KinderJson.ART) == Napi.ART_PODCAST }
        val nach = alle.groupBy { it.optString(KinderJson.GRUPPE) }
        val karte = karte(ziel, getString(R.string.hoeren_podcasts))
        zeile(karte, getString(R.string.kinder_suchen), getString(R.string.kinder_suchen_unter)).run {
            findViewById<View>(R.id.zeile_weiter).isVisible = true
            setOnClickListener { suchen() }
        }
        gesucht?.let { was ->
            val da = nach[SUCHE].orEmpty()
            val satz = when {
                da.isNotEmpty() -> getString(R.string.kinder_gefunden, was)
                SUCHE in stumm -> getString(R.string.kinder_stumm)
                else -> getString(R.string.kinder_gefunden_nichts, was)
            }
            zeile(karte, null, satz)
            haken(karte, da, k)
        }
        val eigene = nach[""].orEmpty()
        if (eigene.isNotEmpty()) zeile(karte, null, getString(R.string.kinder_deine))
        haken(karte, eigene, k)
        if (PODCASTS in stumm) zeile(karte, null, getString(R.string.kinder_stumm))
        nach[VORSCHLAG]?.let { haken(karte(ziel, getString(R.string.kinder_frei)), it, k) }
    }

    private fun suchen() = Frage.wort(this, getString(R.string.kinder_suchen), Frage.Feld(R.string.kinder_suchen_feld, gesucht.orEmpty()), ActionItem(R.string.wort_suchen, icon = R.drawable.ic_suche)) { was ->
        suche = was
        weiter()
    }

    /** Whole series, whose new volumes join by themselves; then the books of none, and those of one series somebody opened. */
    private fun buecher(ziel: ViewGroup, wahl: JSONObject, k: JSONObject, stumm: List<String>) {
        val hat = dinge(k).map(::marke)
        val alle = (objekte(wahl, KinderJson.DINGE) + dinge(k)).distinctBy(::marke).filter { it.optString(KinderJson.ART) != Napi.ART_PODCAST }
        val (reihen, einzeln) = alle.partition { it.optString(KinderJson.ART) == REIHE }
        if (reihen.isNotEmpty()) {
            val karte = karte(ziel, getString(R.string.kinder_reihen))
            haken(karte, reihen, k)
            zeile(karte, getString(R.string.kinder_einzelne), getString(R.string.kinder_einzelne_unter)).run {
                findViewById<View>(R.id.zeile_weiter).isVisible = true
                setOnClickListener {
                    Frage.wahl(this@KinderActivity, R.string.kinder_einzelne, reihen.map { it.optString(KinderJson.TITEL) }) {
                        reihe = reihen[it].optString(AnzeigenJson.ID)
                        nochmalZeichnen()
                    }
                }
            }
        }
        reihen.firstOrNull { it.optString(AnzeigenJson.ID) == reihe }?.let { r ->
            haken(karte(ziel, r.optString(KinderJson.TITEL)), einzeln.filter { it.optString(KinderJson.REIHE) == reihe }, k)
        }
        val rest = einzeln.filter { b -> b.optString(KinderJson.REIHE).let { it.isEmpty() || it != reihe && marke(b) in hat } }
        if (rest.isEmpty() && reihen.isNotEmpty()) return
        val karte = karte(ziel, getString(R.string.hoeren_buecher))
        if (rest.isEmpty()) zeile(karte, null, getString(if (BUECHER in stumm) R.string.kinder_stumm else R.string.kinder_buecher_keine))
        haken(karte, rest, k)
    }

    private fun haken(karte: ViewGroup, dinge: List<JSONObject>, k: JSONObject) {
        val hat = dinge(k).map(::marke)
        dinge.forEach { d ->
            val v = layoutInflater.inflate(R.layout.einladen_haken, karte, false) as CompoundButton
            v.text = buildSpannedString {
                append(d.optString(KinderJson.TITEL))
                val unter = d.optString(KinderJson.UNTER).ifEmpty { return@buildSpannedString }
                append('\n')
                scale(KLEINER) { color(getColor(R.color.gestaltung_muted)) { append(unter) } }
            }
            v.isChecked = marke(d) in hat
            v.setOnClickListener {
                merke(k) { put(KinderJson.DINGE, JSONArray(dinge(this).filter { marke(it) != marke(d) } + if (v.isChecked) listOf(d) else emptyList())) }
            }
            karte.addView(v)
        }
    }

    private fun dinge(k: JSONObject?) = k?.let { objekte(it, KinderJson.DINGE) }.orEmpty()

    private fun marke(d: JSONObject) = d.optString(KinderJson.ART) + ":" + d.optString(AnzeigenJson.ID)

    /** [k], or what was tapped since, with one thing [anders]. */
    private fun merke(k: JSONObject?, anders: JSONObject.() -> Unit) {
        val leer = JSONObject().put(KinderJson.LAUT, LAUT).put(KinderJson.DINGE, JSONArray())
        offen = JSONObject((offen ?: k ?: leer).toString()).apply(anders)
        weiter()
    }

    /** What waits, one after the other: the ticks, then the search. */
    private fun weiter() {
        if (sendet) return
        offen?.let { return sende(KinderJson.KINDER, it) }
        val was = suche ?: return
        suche = null
        sendet = true
        tun(Napi.ANZEIGEN_TUN, Napi.ANZEIGEN_TUN.json("auswahl", null, was, null), null, R.string.wort_sucht) { a ->
            sendet = false
            if (a != null) gesucht = was
            nochmalZeichnen()
            weiter()
        }
    }

    private fun sende(tun: String, kinder: JSONObject?) {
        if (sendet) return leiste.sagen(getString(R.string.wort_moment))
        sendet = true
        tun(Napi.ANZEIGEN_TUN, Napi.ANZEIGEN_TUN.json(tun, id, null, kinder), null, R.string.wort_moment) { a ->
            sendet = false
            offen = offen.takeIf { it !== kinder && a != null }
            if (offen == null) nochmalZeichnen()
            weiter()
        }
    }

    companion object {
        private const val ID = "id"
        private const val LAUT = 40

        // which of the two did not answer, as the box calls them
        private const val PODCASTS = "podcasts"
        private const val BUECHER = "buecher"
        private const val SUCHE = "suche"

        private const val VORSCHLAG = "vorschlag"
        private const val REIHE = "reihe"
        private const val KLEINER = 0.85f
        private val STUFEN = listOf(20, 30, 40, 50, 60, 70, 80, 100)

        fun fuer(ctx: Context, id: String): Intent = Intent(ctx, KinderActivity::class.java).putExtra(ID, id)
    }
}
