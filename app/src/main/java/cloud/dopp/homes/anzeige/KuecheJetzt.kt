package cloud.dopp.homes.anzeige

import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import cloud.dopp.homes.R

/**
 * The bottom of a display says the one thing that counts now, large enough for two metres (owner 2026-12-29: „der nächste timer
 * ist immer sehr klein, obwohl er doch gerade sehr wichtig ist“; gestaltung ADR 0002 rule 30): the next timer, else what plays,
 * else nothing: the weather stands in the head. And the timers that run, behind it.
 */
class KuecheJetzt(private val a: KuecheActivity, private val bild: KuecheBild, private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit) {
    private var timer = emptyList<Lage.Timer>()
    val hatTimer get() = timer.isNotEmpty()
    private val zeilen = LinkedHashMap<String, View>()

    fun zeichnen(alle: List<Lage.Timer> = timer) {
        timer = alle
        val l = bild.gezeichnet
        val s = l?.laeuft?.takeIf { it.hier && (it.spielt || it.wartet || bild.menue.medien) }
        val t = alle.firstOrNull()
        bild.v<View>(R.id.kueche_jetzt).run {
            isVisible = t != null || s != null
            isActivated = t?.fertig == true
        }
        bild.text(R.id.jetzt_duenn, s?.takeIf { t != null }?.let { listOfNotNull(it.titel, it.unter).joinToString(" · ") })
        bild.v<View>(R.id.jetzt_weg).isVisible = t?.fertig == true
        when {
            t != null -> timer(t, alle.getOrNull(1))
            s != null -> {
                worte(s.titel, s.unter ?: a.getString(R.string.wort_pause).takeIf { !s.spielt }, R.dimen.kueche_titel) { bild.menue.hoeren() }
                zeichen(R.drawable.ic_modul_hoeren)
                bild.hoeren.cover?.let { bild.v<ImageView>(R.id.jetzt_zeichen).setImageBitmap(it) }
                val (bildchen, wort, was) = if (s.spielt) Triple(R.drawable.ic_ctl_pause, R.string.wort_pause, "pause") else Triple(R.drawable.ic_ctl_play, R.string.wort_weiter, "weiter")
                knopf(bildchen.takeIf { !s.wartet }, wort) { tun("musik", null, was, null) }
            }
        }
        bild.hoeren.regler()
        laufende()
    }

    private fun name(t: Lage.Timer) = t.name ?: a.getString(R.string.anzeige_timer)

    private fun timer(t: Lage.Timer, danach: Lage.Timer?) {
        zeichen(null)
        if (t.fertig) {
            worte(t.name?.let { a.getString(R.string.anzeige_fertig_was, it) } ?: a.getString(R.string.anzeige_fertig), a.getString(R.string.anzeige_und_stopp).takeIf { t.stimme && !t.stoppt }, R.dimen.kueche_jetzt) { bild.menue.timer() }
            bild.v<View>(R.id.jetzt_weg).setOnClickListener { tun("weg", t.id, null, null) }
            return knopf(null, R.string.anzeige_verlaengern) {}
        }
        val dann = danach?.let { listOfNotNull(it.name, rest(it)).joinToString(", ") }
        worte(rest(t), if (dann == null) name(t) else a.getString(R.string.anzeige_danach, name(t), dann), R.dimen.kueche_jetzt) { bild.menue.timer() }
        knopf(R.drawable.ic_timer_mehr, R.string.anzeige_verlaengern) { bild.menue.verlaengern(t.id, name(t)) }
    }

    private fun rest(t: Lage.Timer) = Lage.uhr(t.rest)

    private fun worte(gross: String, klein: String?, @DimenRes wie: Int, tap: () -> Unit) {
        bild.text(R.id.jetzt_gross, gross)
        bild.v<TextView>(R.id.jetzt_gross).run {
            val platz = a.resources.displayMetrics.run { widthPixels - NEBEN * density }
            val voll = a.resources.getDimension(wie)
            fun breit(px: Float) = TextPaint(paint).apply { textSize = px }.measureText(gross)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, KLEINER.map { it * voll }.firstOrNull { breit(it) <= platz } ?: (KLEINER.last() * voll))
        }
        bild.text(R.id.jetzt_klein, klein)
        bild.v<View>(R.id.jetzt_worte).setOnClickListener { tap() }
    }

    private fun zeichen(@DrawableRes id: Int?) = bild.v<ImageView>(R.id.jetzt_zeichen).run {
        isVisible = id != null
        if (id != null) setImageResource(id)
    }

    private fun knopf(@DrawableRes id: Int?, wort: Int, tap: () -> Unit) = bild.v<ImageView>(R.id.jetzt_tun).run {
        isVisible = id != null
        if (id != null) setImageResource(id)
        contentDescription = a.getString(wort)
        setOnClickListener { tap() }
    }

    // --- all that run --------------------------------------------------------

    /** Every running timer in [g], with its buttons; they count on until the page is another one. */
    fun alle(g: ViewGroup) {
        zeilen.clear()
        timer.forEach { t ->
            val k = a.layoutInflater.inflate(R.layout.kueche_timer, g, false)
            zeilen[t.id] = k
            g.addView(k)
        }
        laufende()
    }

    fun niemand() = zeilen.clear()

    private fun laufende() {
        if (zeilen.isEmpty() && !bild.menue.zeigtTimer) return
        if (zeilen.keys != timer.map { it.id }.toSet()) return bild.menue.fuellen()
        timer.forEach { t ->
            val k = zeilen.getValue(t.id)
            fun knopf(id: Int, was: String, sek: Int? = null) = k.findViewById<TextView>(id).apply { setOnClickListener { tun(was, t.id, null, sek) } }
            k.isActivated = t.fertig
            k.findViewById<TextView>(R.id.timer_name).text = if (t.fertig && t.stimme && !t.stoppt) a.getString(R.string.anzeige_sag_stopp, name(t)) else name(t)
            k.findViewById<TextView>(R.id.timer_rest).text = if (t.fertig) a.getString(R.string.anzeige_fertig) else rest(t)
            knopf(R.id.timer_mehr, "mehr", KuecheBild.MINUTE)
            knopf(R.id.timer_pause, if (t.steht) "weiter" else "pause").run {
                setText(if (t.steht) R.string.wort_weiter else R.string.wort_pause)
                isVisible = !t.fertig
            }
            knopf(R.id.timer_weg, "weg")
        }
    }

    private val Lage.Timer.fertig get() = !steht && rest <= 0

    private companion object {
        const val NEBEN = 300 // dp: the button beside it, and the edges
        val KLEINER = listOf(1f, 0.8f, 0.65f, 0.5f) // a long name gets smaller before it is cut
    }
}
