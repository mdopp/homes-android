package cloud.dopp.homes.anzeige

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import cloud.dopp.homes.R

/**
 * „Hören“ on a display, always there (owner 2026-12-29): what plays on the room's own speaker with its buttons, else what could.
 * Another room's music is only said: nobody in the kitchen stops the living room's.
 */
class KuecheHoeren(private val a: KuecheActivity, private val bild: KuecheBild, private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit) {
    private var art = Lage.Art.PLAYLISTS
    private var da: Lage.Hoeren? = null
    private var holt = false
    private var cover: String? = null

    init {
        val g = bild.v<ViewGroup>(R.id.hoeren_waehlen)
        Lage.Art.entries.forEach { x ->
            bild.pille(g, a.getString(x.wort)) {
                art = x
                bild.menue.hoeren()
            }
        }
        listOf(R.id.laeuft_kopf, R.id.hoeren_anderes).forEach { bild.v<View>(it).setOnClickListener { bild.menue.hoeren() } }
        knopf(R.id.hoeren_leiser, "leiser")
        knopf(R.id.hoeren_zurueck, "zurueck")
        knopf(R.id.hoeren_vor, "vor")
        knopf(R.id.hoeren_lauter, "lauter")
    }

    private fun knopf(id: Int, was: String) = bild.v<View>(id).setOnClickListener { tun("musik", null, was, null) }

    /** What plays now; a cover that is another one goes until [cover] brings it. */
    fun zeichnen(l: Lage) {
        val s = l.laeuft
        kopf(s)
        if (s?.cover != cover) {
            cover = s?.cover
            cover(null)
        }
        val da = s?.takeIf { it.hier }
        zeige(da != null, R.id.hoeren_knoepfe)
        if (da != null) knoepfe(da)
    }

    private fun zeige(an: Boolean, vararg ids: Int) = ids.forEach { bild.v<View>(it).isVisible = an }

    private fun kopf(s: Lage.Laeuft?) {
        val wort = if (s?.spielt == true) R.string.anzeige_laeuft else R.string.anzeige_pausiert
        bild.text(R.id.laeuft_wo, if (s == null || s.wartet) a.getString(R.string.hoeren_titel) else a.getString(wort, s.raum))
        bild.text(R.id.laeuft_titel, s?.titel)
        bild.text(R.id.laeuft_von, s?.von)
        bild.text(R.id.hoeren_anderes, s?.let { a.getString(if (it.hier) R.string.anzeige_anderes else R.string.anzeige_hier_hoeren) })
        zeige(s != null, R.id.laeuft_kopf)
        zeige(s == null, R.id.hoeren_waehlen)
    }

    private fun knoepfe(s: Lage.Laeuft) {
        val fest = !s.wartet
        zeige(fest && s.laut, R.id.hoeren_leiser, R.id.hoeren_lauter)
        zeige(fest && s.vor, R.id.hoeren_zurueck, R.id.hoeren_vor)
        zeige(fest, R.id.hoeren_pause)
        bild.v<ImageView>(R.id.hoeren_pause).run {
            setImageResource(if (s.spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            contentDescription = a.getString(if (s.spielt) R.string.wort_pause else R.string.wort_weiter)
        }
        knopf(R.id.hoeren_pause, if (s.spielt) "pause" else "weiter")
    }

    fun cover(b: Bitmap?) = bild.v<ImageView>(R.id.laeuft_cover).run {
        isVisible = b != null
        clipToOutline = true
        setImageBitmap(b)
    }

    fun holt() {
        holt = true
    }

    /** What there is to hear; null when Homes did not answer: what was read before stays. */
    fun da(neu: Lage.Hoeren?) {
        holt = false
        if (neu != null) da = neu
    }

    /** The page behind the card: the three lists, the one that is open, and a tap plays. */
    fun seite(g: LinearLayout, pillen: ViewGroup) {
        Lage.Art.entries.forEach { x ->
            bild.pille(pillen, a.getString(x.wort)) {
                art = x
                bild.menue.zeichnen()
            }.run { if (x == art) setTextColor(a.getColor(R.color.gestaltung_accent)) }
        }
        val h = da
        when {
            h == null && holt -> bild.leise(g, R.string.anzeige_hoeren_holt)
            h == null || h.fehlt(art) -> bild.leise(g, R.string.anzeige_hoeren_fehlt).setOnClickListener { bild.menue.hoeren() }
            h.box == null -> bild.leise(g, R.string.anzeige_keine_box)
            h.liste(art).isEmpty() -> bild.leise(g, art.leer)
            else -> {
                bild.leise(g, a.getString(R.string.anzeige_spielt_auf, h.box))
                h.liste(art).forEach { d ->
                    bild.zeile(g, d.text) {
                        tun("spielen", d.id, null, null)
                        bild.menue.zu()
                    }
                }
            }
        }
    }
}
