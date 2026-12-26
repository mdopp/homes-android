package cloud.dopp.homes.energie

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.EnergieJson
import cloud.dopp.homes.data.Napi.NotizJson
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * The house's power (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): where it flows now, a day to a year as bars
 * of which one says what it was made of, and what that compares to. Numbers and words are Homes'.
 */
class EnergieActivity : Blatt(R.string.energie_titel, HomesPages.ENERGIE, Napi.ENERGIE) {
    private var zeitraum = "tag"

    /** The bar touched; −1: Homes' choice. */
    private var gewaehlt = -1

    override val vorrat get() = "energie-$zeitraum"

    override fun pfad(e: Napi.Endpoint): String = e.target(zeitraum)

    override fun wartet(o: JSONObject): Boolean = o.has(EnergieJson.JETZT)

    override fun onCreate(savedInstanceState: Bundle?) {
        zeitraum = savedInstanceState?.getString(ZEITRAUM) ?: zeitraum
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_bolt, R.color.bereich_haus)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(ZEITRAUM, zeitraum)
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        o.optJSONObject(EnergieJson.JETZT)?.let { fluss(it, karte(inhalt, it.optString(BlattJson.TITEL))) }
        val dieser = o.optString(EnergieJson.ZEITRAUM) == zeitraum
        if (o.has(EnergieJson.BALKEN) || o.has(EnergieJson.VERGLEICH) || gewechselt) reiter(inhalt)
        HomesHttp.text(o, NotizJson.HINWEIS)?.let { zeile(inhalt, null, it) }
        if (!dieser) return zeile(inhalt, null, getString(R.string.blatt_laedt)).let { }
        if (o.has(EnergieJson.BALKEN)) verlauf(o, inhalt)
        o.optJSONObject(EnergieJson.SUMME)?.let { summe(it, inhalt) }
        objekte(o, EnergieJson.VERGLEICH).forEach { vergleich(it, inhalt) }
    }

    private fun fluss(f: JSONObject, ziel: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.energie_fluss, ziel, false) as FlussAnsicht
        v.zeigen(
            objekte(f, EnergieJson.KNOTEN).map { k ->
                val voll = k.optDouble(EnergieJson.VOLL).takeIf { !it.isNaN() }
                val mehr = HomesHttp.text(k, EnergieJson.MEHR) ?: voll?.let { getString(R.string.energie_voll, Math.round(it).toInt()) }
                FlussAnsicht.Knoten(k.optString(EnergieJson.ID), HomesHttp.text(k, EnergieJson.ZAHL).orEmpty(), k.optString(BlattJson.TEXT), mehr)
            },
            objekte(f, EnergieJson.WEGE).map { FlussAnsicht.Weg(it.optString(EnergieJson.VON), it.optString(EnergieJson.NACH), it.optDouble(EnergieJson.TEIL, 0.0).toFloat()) },
        )
        ziel.addView(v)
    }

    /** What it came to over the time shown, in numbers. */
    private fun summe(f: JSONObject, inhalt: ViewGroup) {
        val k = karte(inhalt, f.optString(BlattJson.TITEL))
        objekte(f, EnergieJson.KNOTEN).forEach { n -> zahl(k, n.optString(BlattJson.TEXT), HomesHttp.text(n, EnergieJson.MEHR), HomesHttp.text(n, EnergieJson.ZAHL).orEmpty(), R.color.gestaltung_ink) }
        HomesHttp.text(f, EnergieJson.AUTARKIE)?.let { zeile(k, null, getString(R.string.energie_autarkie, it)) }
    }

    /** A row with its number at the end. */
    private fun zahl(ziel: ViewGroup, titel: String, text: String?, wert: String, @ColorRes farbe: Int) =
        zeile(ziel, titel, text).findViewById<TextView>(R.id.zeile_wort).run {
            this.text = wert
            setTextColor(getColor(farbe))
        }

    // --- a day, a week, a month, a year ----------------------------------------------------

    private var gewechselt = false

    private fun reiter(inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.energie_reiter, inhalt, false)
        listOf(R.id.energie_tag to "tag", R.id.energie_woche to "woche", R.id.energie_monat to "monat", R.id.energie_jahr to "jahr").forEach { (id, was) ->
            v.findViewById<View>(id).apply {
                isSelected = was == zeitraum
                setOnClickListener { if (was != zeitraum) wechseln(was) }
            }
        }
        inhalt.addView(v)
    }

    private fun wechseln(was: String) {
        zeitraum = was
        gewechselt = true
        gewaehlt = -1
        ausVorrat()
        nochmalZeichnen()
        holen()
    }

    private fun verlauf(o: JSONObject, inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.energie_verlauf, inhalt, false)
        val alle = objekte(o, EnergieJson.BALKEN)
        val balken = v.findViewById<BalkenAnsicht>(R.id.energie_balken)
        val worte = { i: Int ->
            val b = alle[i]
            v.findViewById<TextView>(R.id.energie_wann).text = b.optString(EnergieJson.LANG)
            v.findViewById<TextView>(R.id.energie_haus).text = b.optString(EnergieJson.HAUS)
            v.findViewById<TextView>(R.id.energie_dinge).run {
                text = HomesHttp.text(b, EnergieJson.DINGE)
                isVisible = !text.isNullOrEmpty()
            }
            balken.contentDescription = listOf(b.optString(EnergieJson.LANG), b.optString(EnergieJson.HAUS)).joinToString(", ")
        }
        v.findViewById<TextView>(R.id.energie_wovon).text = o.optString(BlattJson.TITEL)
        val wahl = (if (gewaehlt in alle.indices) gewaehlt else o.optInt(EnergieJson.WAHL)).coerceIn(alle.indices)
        balken.zeigen(alle.map(::saeule), wahl, o.optDouble(EnergieJson.HEUTE, -1.0).toFloat()) { i ->
            gewaehlt = i
            worte(i)
        }
        worte(wahl)
        val dazu = listOfNotNull(
            getString(R.string.energie_geschaetzt).takeIf { alle.any { it.has(EnergieJson.GESCHAETZT) } },
            getString(R.string.energie_vorjahr).takeIf { alle.any { it.has(EnergieJson.VORJAHR) } },
        )
        v.findViewById<TextView>(R.id.energie_dazu).run {
            text = dazu.joinToString(" · ")
            isVisible = dazu.isNotEmpty()
        }
        inhalt.addView(v)
    }

    private fun saeule(b: JSONObject): BalkenAnsicht.Saeule {
        val da = b.optJSONObject(EnergieJson.KWH) ?: JSONObject()
        val dazu = b.optJSONObject(EnergieJson.GESCHAETZT) ?: JSONObject()
        fun JSONObject.kwh(was: String) = optDouble(was, 0.0).toFloat()
        return BalkenAnsicht.Saeule(
            HomesHttp.text(b, EnergieJson.KURZ).orEmpty(), da.kwh(EnergieJson.SOLAR), da.kwh(EnergieJson.BEZUG), da.kwh(EnergieJson.EINSP),
            dazu.kwh(EnergieJson.SOLAR) + dazu.kwh(EnergieJson.BEZUG), b.optDouble(EnergieJson.VORJAHR).toFloat().takeIf { !it.isNaN() },
        )
    }

    private fun vergleich(c: JSONObject, inhalt: ViewGroup) {
        val k = karte(inhalt, c.optString(BlattJson.TITEL))
        objekte(c, BlattJson.ZEILEN).forEach { z ->
            val unter = listOfNotNull(HomesHttp.text(z, EnergieJson.GEGEN), HomesHttp.text(z, BlattJson.TEXT)).joinToString("\n")
            zahl(k, z.optString(EnergieJson.NAME), unter.ifEmpty { null }, z.optString(EnergieJson.ZAHL), ton(z))
        }
        HomesHttp.text(c, BlattJson.TEXT)?.let { zeile(k, null, it) }
    }

    /** Better, worse or neither; the words say it too. */
    @ColorRes
    private fun ton(z: JSONObject): Int = when {
        !z.has(EnergieJson.GUT) -> R.color.gestaltung_ink
        z.optBoolean(EnergieJson.GUT) -> R.color.gestaltung_ok
        else -> R.color.gestaltung_warn
    }

    private companion object {
        const val ZEITRAUM = "zeitraum"
    }
}
