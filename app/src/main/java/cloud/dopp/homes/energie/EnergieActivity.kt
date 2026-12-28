package cloud.dopp.homes.energie

import cloud.dopp.homes.ui.objekte
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.text.scale
import androidx.core.view.ViewCompat
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.EnergieJson
import cloud.dopp.homes.data.Napi.NotizJson
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import com.google.android.material.appbar.AppBarLayout
import org.json.JSONObject

/**
 * The house's power (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“; the look 2026-12-28: „Ja bitte genau so
 * bauen!“): a sentence and a drawn house for now; below, a day to a year as one share, one row of bars and three numbers,
 * the day over yesterday's and the year over the last. Numbers and sentences are Homes'.
 */
class EnergieActivity : Blatt(R.string.energie_titel, HomesPages.ENERGIE, Napi.ENERGIE) {
    private var zeitraum = TAG

    /** The bar touched; −1: none, and the time itself is said. */
    private var gewaehlt = -1

    private val stift by lazy { Stift(this) }
    private var schein: Schein? = null
    private val oben by lazy { findViewById<AppBarLayout>(R.id.blatt_oben) }
    private val rolle by lazy { findViewById<View>(R.id.blatt_inhalt).parent.parent as NestedScrollView }

    override val vorrat get() = "energie-$zeitraum"

    override fun pfad(e: Napi.Endpoint): String = e.target(zeitraum)

    override fun wartet(o: JSONObject): Boolean = o.has(EnergieJson.JETZT)

    override fun onCreate(savedInstanceState: Bundle?) {
        zeitraum = savedInstanceState?.getString(EnergieJson.ZEITRAUM) ?: zeitraum
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_bolt, R.color.bereich_haus)
        rolle.setOnScrollChangeListener { _, _, _, _, _ -> mitgehen() }
        oben.addOnOffsetChangedListener { _, _ -> mitgehen() }
        oben.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> mitgehen() }
    }

    /** The light stays behind the house, below the large head and the small one. */
    private fun mitgehen() {
        schein?.weg = rolle.scrollY - (oben.bottom - findViewById<View>(R.id.blatt_titel).minimumHeight)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EnergieJson.ZEITRAUM, zeitraum)
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        o.optJSONObject(EnergieJson.JETZT)?.let { jetzt(it, inhalt) }
        val dieser = o.optString(EnergieJson.ZEITRAUM) == zeitraum
        val balken = o.has(EnergieJson.BALKEN)
        if (balken || o.has(EnergieJson.GEGEN) || gewechselt) reiter(inhalt)
        if (!dieser) return zeile(inhalt, null, getString(R.string.blatt_laedt)).let { }
        inhalt.minimumHeight = 0
        if (balken) verlauf(o, inhalt) else HomesHttp.text(o, NotizJson.HINWEIS)?.let { zeile(inhalt, null, it) }
        o.optJSONObject(EnergieJson.GEGEN)?.let { gegen(it, inhalt) }
    }

    // --- now -------------------------------------------------------------------------------

    private fun jetzt(f: JSONObject, inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.energie_jetzt, inhalt, false)
        v.findViewById<TextView>(R.id.energie_satz).run {
            sage(HomesHttp.text(f, BlattJson.SATZ))
            ViewCompat.setAccessibilityHeading(this, true)
        }
        val nacht = f.optBoolean(EnergieJson.NACHT)
        v.findViewById<HausAnsicht>(R.id.energie_haus).zeigen(
            objekte(f, EnergieJson.KNOTEN).associate { k ->
                k.optString(EnergieJson.ID) to HausAnsicht.Knoten(k.optString(EnergieJson.ZAHL), k.zahl(EnergieJson.WATT), k.optString(BlattJson.TEXT), k.zahl(EnergieJson.VOLL)?.toInt())
            },
            nacht,
        )
        inhalt.addView(v)
        listOf(v, inhalt, inhalt.parent).forEach { (it as ViewGroup).run { clipChildren = false; clipToPadding = false } } // the house takes the page's edge too
        schein = Schein(this, nacht).also {
            it.weg = schein?.weg ?: 0
            findViewById<View>(R.id.blatt_root).background = it
        }
    }

    // --- a day, a week, a month, a year ----------------------------------------------------

    private var gewechselt = false

    private fun reiter(inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.energie_reiter, inhalt, false)
        listOf(R.id.energie_tag to TAG, R.id.energie_woche to "woche", R.id.energie_monat to "monat", R.id.energie_jahr to JAHR).forEach { (id, was) ->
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
        findViewById<View>(R.id.blatt_inhalt).run { minimumHeight = height } // the page stays where it is while the new time comes
        ausVorrat()
        nochmalZeichnen()
        holen()
    }

    private fun verlauf(o: JSONObject, inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.energie_verlauf, inhalt, false)
        val heute = o.optJSONObject(EnergieJson.SUMME)
        val summe = heute ?: o.optJSONObject(EnergieJson.GESTERN) ?: JSONObject()
        eigen(v, summe, gestern = heute == null)
        balken(v, o, HomesHttp.text(summe, EnergieJson.DINGE))
        if (zeitraum == JAHR) v.findViewById<View>(R.id.energie_balken).updateLayoutParams { height = (JAHR_HOCH * stift.dp).toInt() }
        zahlen(v.findViewById(R.id.energie_zahlen), summe)
        v.findViewById<View>(R.id.energie_wessen).isVisible = heute == null && summe.has(EnergieJson.KWH)
        inhalt.addView(v)
    }

    private fun eigen(v: View, summe: JSONObject, gestern: Boolean) {
        val anteil = summe.zahl(EnergieJson.EIGEN)
        v.findViewById<View>(R.id.energie_eigen).isVisible = anteil != null
        if (anteil == null) return
        v.findViewById<TextView>(R.id.energie_anteil).text = getString(R.string.energie_prozent, anteil.toInt())
        v.findViewById<AnteilAnsicht>(R.id.energie_leiste).anteil = anteil.toFloat()
        val haus = summe.optJSONObject(EnergieJson.KWH)?.zahl(EnergieJson.HAUS)
        v.findViewById<TextView>(R.id.energie_verbraucht).sage(haus?.let { getString(if (gestern) R.string.energie_verbraucht_gestern else R.string.energie_verbraucht, Stift.zahl(it)) })
    }

    private fun balken(v: View, o: JSONObject, meiste: String?) {
        val alle = objekte(o, EnergieJson.BALKEN)
        val tag = zeitraum == TAG
        val ansicht = v.findViewById<BalkenAnsicht>(R.id.energie_balken)
        val worte = { i: Int ->
            val b = alle.getOrNull(i)
            v.findViewById<TextView>(R.id.energie_wann).sage(b?.let { HomesHttp.text(it, BlattJson.SATZ) })
            v.findViewById<TextView>(R.id.energie_woher).sage(b?.let { HomesHttp.text(it, EnergieJson.WOHER) })
            v.findViewById<TextView>(R.id.energie_dinge).sage((if (b != null) HomesHttp.text(b, EnergieJson.DINGE) else meiste?.let { getString(R.string.energie_meiste, it) })?.replace(" kWh", "\u00a0kWh"))
            ansicht.contentDescription = listOfNotNull(o.optString(BlattJson.TITEL), b?.let { HomesHttp.text(it, BlattJson.SATZ) }).joinToString(". ")
        }
        val nun = if (o.has(EnergieJson.HEUTE)) o.optDouble(EnergieJson.HEUTE) else -1.0
        ansicht.zeigen(alle.map(::saeule), gewaehlt, if (nun >= 0) nun.toInt() else -1, tag) { i ->
            gewaehlt = i
            worte(i)
        }
        worte(gewaehlt)
        legende(v, alle, o.optJSONObject(EnergieJson.GEGEN)?.optInt(EnergieJson.JAHR))
    }

    /** What the grey behind the bars and the hatching are; [jahr]: this one. */
    private fun legende(v: View, alle: List<JSONObject>, jahr: Int?) {
        val tag = zeitraum == TAG
        val vorher = if (tag) alle.any { it.has(EnergieJson.GESTERN) } else jahr != null && alle.any { it.has(EnergieJson.VORJAHR) }
        val muster = if (tag) stift.schraffur(getColor(R.color.gestaltung_muted)) else stift.flaeche(stift.grau(Stift.DAMALS))
        v.findViewById<TextView>(R.id.energie_vorher).run {
            sage(if (!vorher) null else if (tag) getString(R.string.energie_gestern) else jahr?.minus(1).toString())
            feld(muster)
        }
        v.findViewById<TextView>(R.id.energie_geschaetzt).run {
            isVisible = alle.any { it.has(EnergieJson.GESCHAETZT) }
            feld(stift.schraffur(getColor(R.color.gestaltung_muted)))
        }
    }

    private fun saeule(b: JSONObject): BalkenAnsicht.Saeule {
        fun menge(o: JSONObject?) = o?.run { BalkenAnsicht.Menge(kwh(EnergieJson.SOLAR), kwh(EnergieJson.BEZUG), kwh(EnergieJson.EINSP), kwh(EnergieJson.AKKU), kwh(EnergieJson.GELADEN)) }
        val nichts = BalkenAnsicht.Menge(0f, 0f, 0f)
        val vorher = menge(b.optJSONObject(EnergieJson.GESTERN)) ?: b.zahl(EnergieJson.VORJAHR)?.let { BalkenAnsicht.Menge(it.toFloat(), 0f, 0f) }
        return BalkenAnsicht.Saeule(b.optString(EnergieJson.KURZ), menge(b.optJSONObject(EnergieJson.KWH)) ?: nichts, menge(b.optJSONObject(EnergieJson.GESCHAETZT)) ?: nichts, vorher)
    }

    private fun zahlen(ziel: LinearLayout, summe: JSONObject) {
        val kwh = summe.optJSONObject(EnergieJson.KWH) ?: JSONObject()
        for (teile in listOf(ins, weg)) {
            val da = teile.filter { (id) -> kwh.has(id) }
            if (da.isEmpty()) continue
            val zeile = LinearLayout(this).apply { setPadding(0, if (ziel.isNotEmpty()) (ZEILE * stift.dp).toInt() else 0, 0, 0) }
            da.forEach { (id, wort) -> zahl(zeile, id, wort, kwh.optDouble(id)) }
            repeat(ins.size - da.size) { zeile.addView(Space(this), LinearLayout.LayoutParams(0, 0, 1f)) } // the columns stand below each other
            ziel.addView(zeile)
        }
        ziel.isVisible = ziel.isNotEmpty()
    }

    private fun zahl(ziel: LinearLayout, id: String, @StringRes wort: Int, kwh: Double) {
        val v = layoutInflater.inflate(R.layout.energie_zahl, ziel, false)
        v.findViewById<TextView>(R.id.zahl_wert).text = buildSpannedString {
            bold { append(Stift.zahl(kwh)) }
            append(" ")
            scale(EINHEIT) { color(getColor(R.color.gestaltung_muted)) { append(getString(R.string.energie_einheit)) } }
        }
        v.findViewById<TextView>(R.id.zahl_wort).run {
            text = getString(wort)
            feld(stift.reihe(id))
        }
        ziel.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    // --- against last year -------------------------------------------------------------------

    private fun gegen(c: JSONObject, inhalt: ViewGroup) {
        val kopf = layoutInflater.inflate(R.layout.energie_gegen_kopf, inhalt, false)
        ViewCompat.setAccessibilityHeading(kopf.findViewById(R.id.gegen_titel), true)
        inhalt.addView(kopf)
        val jahr = c.optInt(EnergieJson.JAHR)
        objekte(c, EnergieJson.ZEILEN).forEach { z ->
            val id = z.optString(EnergieJson.ID)
            val v = layoutInflater.inflate(R.layout.energie_gegen, inhalt, false)
            v.findViewById<TextView>(R.id.gegen_name).run {
                text = zaehler[id]?.let(::getString)
                feld(stift.reihe(id))
            }
            v.findViewById<TextView>(R.id.gegen_satz).run {
                sage(HomesHttp.text(z, BlattJson.SATZ))
                setTextColor(getColor(if (!z.has(EnergieJson.GUT)) R.color.gestaltung_ink else if (z.optBoolean(EnergieJson.GUT)) R.color.gestaltung_ok else R.color.gestaltung_warn))
            }
            val damals = z.zahl(EnergieJson.VORJAHR)?.let { GegenAnsicht.Reihe(jahr - 1, it, z.zahl(EnergieJson.VORJAHR_REST) ?: 0.0) }
            v.findViewById<GegenAnsicht>(R.id.gegen_balken).zeigen(id, GegenAnsicht.Reihe(jahr, z.zahl(EnergieJson.IST) ?: 0.0, z.zahl(EnergieJson.REST) ?: 0.0), damals)
            v.findViewById<TextView>(R.id.gegen_text).sage(HomesHttp.text(z, BlattJson.TEXT))
            inhalt.addView(v)
        }
        HomesHttp.text(c, BlattJson.TEXT)?.let { zeile(inhalt, null, it) }
    }

    private fun TextView.sage(was: String?) {
        text = was
        isVisible = !was.isNullOrEmpty()
    }

    private fun TextView.feld(farbe: Paint) = setCompoundDrawablesRelative(Feld(farbe, stift.dp), null, null, null)

    private fun JSONObject.zahl(was: String): Double? = optDouble(was).takeIf { !it.isNaN() }

    private fun JSONObject.kwh(was: String): Float = optDouble(was, 0.0).toFloat()

    private companion object {
        const val TAG = "tag"
        const val JAHR = EnergieJson.JAHR
        const val JAHR_HOCH = 206
        const val EINHEIT = 0.65f
        const val ZEILE = 12

        /** What went into the house, then what went on; as the bars, up and down. */
        val ins = listOf(EnergieJson.SOLAR to R.string.energie_solar, EnergieJson.AKKU to R.string.energie_akku, EnergieJson.BEZUG to R.string.energie_bezug)
        val weg = listOf(EnergieJson.GELADEN to R.string.energie_geladen, EnergieJson.EINSP to R.string.energie_einsp)

        /** What the meters counted, wherever it went: more than the bars' where the battery took some. */
        val zaehler = mapOf(EnergieJson.SOLAR to R.string.energie_erzeugt, EnergieJson.BEZUG to R.string.energie_bezogen, EnergieJson.EINSP to R.string.energie_eingespeist)
    }
}
