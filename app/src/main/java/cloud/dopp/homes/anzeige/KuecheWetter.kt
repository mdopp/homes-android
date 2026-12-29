package cloud.dopp.homes.anzeige

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.AnzeigeWetterJson
import org.json.JSONObject

/** What the weather will be: today and tomorrow by the hour, then the days that follow. */
class Ausblick(o: JSONObject) {
    class Stunde(val wann: String, val art: String, val grad: String, val regen: String?)
    class Tag(val name: String, val art: String, val von: Int, val bis: Int)

    val heute = stunden(o, AnzeigeWetterJson.HEUTE)
    val morgen = stunden(o, AnzeigeWetterJson.MORGEN)
    val tage = with(Lage) { o.optJSONArray(AnzeigeWetterJson.TAGE).alle { Tag(it.optString(AnzeigeWetterJson.NAME), it.optString(AnzeigeWetterJson.ART), it.optInt(AnzeigeWetterJson.VON), it.optInt(AnzeigeWetterJson.BIS)) } }
    val stumm = o.optBoolean(AnzeigeWetterJson.STUMM)

    private fun stunden(o: JSONObject, was: String) = with(Lage) {
        o.optJSONArray(was).alle { Stunde(it.optString(AnzeigeWetterJson.WANN), it.optString(AnzeigeWetterJson.ART), it.optString(AnzeigeWetterJson.GRAD), HomesHttp.text(it, AnzeigeWetterJson.REGEN)) }
    }
}

/**
 * The weather's page (owner 2026-12-29: „nicht nur das jetzt sondern die entwicklung von heute / morgen / woche“): opened by a
 * finger on the weather in the head, or for a moment when somebody asked the room's voice device.
 */
class KuecheWetter(private val a: KuecheActivity, private val bild: KuecheBild) {
    private var da: Ausblick? = null
    private var holt = false

    fun holt() {
        holt = true
    }

    /** Null when Homes did not answer: what was read before stays. */
    fun da(neu: Ausblick?) {
        holt = false
        if (neu != null) da = neu
    }

    fun fuellen(g: LinearLayout) {
        val w = da
        when {
            w == null && holt -> bild.leise(g, R.string.anzeige_wetter_holt)
            w == null || w.stumm -> bild.leise(g, R.string.anzeige_wetter_fehlt).setOnClickListener { bild.menue.wetter() }
            else -> {
                stunden(g, R.string.wort_heute, w.heute)
                stunden(g, R.string.wort_morgen, w.morgen)
                tage(g, w.tage)
            }
        }
    }

    private fun stunden(g: LinearLayout, wort: Int, alle: List<Ausblick.Stunde>) {
        if (alle.isEmpty()) return
        bild.leise(g, wort)
        val r = LinearLayout(a).also(g::addView)
        alle.forEach { s ->
            val v = a.layoutInflater.inflate(R.layout.kueche_stunde, r, false)
            v.findViewById<TextView>(R.id.stunde_wann).text = a.getString(R.string.anzeige_uhr, s.wann)
            v.findViewById<TextView>(R.id.stunde_grad).text = s.grad
            v.findViewById<TextView>(R.id.stunde_regen).run {
                isInvisible = s.regen == null
                text = s.regen
            }
            zeichen(v.findViewById(R.id.stunde_zeichen), s.art)
            r.addView(v)
        }
    }

    /** How cold and how warm, all days on one scale. */
    private fun tage(g: LinearLayout, alle: List<Ausblick.Tag>) {
        if (alle.isEmpty()) return
        val kalt = alle.minOf { it.von }
        val warm = alle.maxOf { it.bis }
        alle.forEach { t ->
            val v = a.layoutInflater.inflate(R.layout.kueche_tag, g, false)
            v.findViewById<TextView>(R.id.tag_name).text = t.name
            zeichen(v.findViewById(R.id.tag_zeichen), t.art)
            v.findViewById<TextView>(R.id.tag_von).text = bild.grad(t.von)
            v.findViewById<TextView>(R.id.tag_bis).text = bild.grad(t.bis)
            val balken = v.findViewById<ViewGroup>(R.id.tag_balken)
            listOf(t.von - kalt, (t.bis - t.von).coerceAtLeast(1), warm - t.bis).forEachIndexed { i, teil ->
                balken.getChildAt(i).run { layoutParams = (layoutParams as LinearLayout.LayoutParams).apply { weight = teil.toFloat() } }
            }
            g.addView(v)
        }
    }

    private fun zeichen(v: ImageView, art: String) = KuecheBild.ZEICHEN[art].let {
        if (it != null) v.setImageResource(it) else v.visibility = View.INVISIBLE
    }

    /** The head: how warm it is inside, then the sky and how warm it is outside. */
    fun kopf(l: Lage) {
        val w = l.wetter
        bild.text(R.id.kueche_innen, l.drinnen?.let { a.getString(R.string.anzeige_innen, bild.grad(it)) })
        bild.text(R.id.kueche_aussen, bild.grad(w?.grad))
        bild.v<ImageView>(R.id.kueche_himmel).run {
            val z = KuecheBild.ZEICHEN[w?.art]
            isVisible = z != null
            if (z != null) setImageResource(z)
            contentDescription = w?.wort
        }
        bild.v<View>(R.id.kueche_wetter).run {
            isVisible = l.drinnen != null || w != null
            isClickable = w != null
        }
    }
}
