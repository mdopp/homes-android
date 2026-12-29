package cloud.dopp.homes.anzeige

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.widget.Frage

/**
 * „Hören“ on a display, always there (owner 2026-12-29): what plays on the room's own speaker with its buttons, else the
 * stations. A display that is somebody's has their playlists, books and podcasts too, everybody's has nobody's. Another
 * room's music is only said.
 */
class KuecheHoeren(private val a: KuecheActivity, private val bild: KuecheBild, private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit) {
    private var da: Lage.Hoeren? = null
    private var holt = false
    private var cover: Bitmap? = null
    private var art: String? = null
    private var auf: String? = null

    /** Nobody is choosing any more: the first list and the room's own speaker again. */
    fun vergessen() {
        art = null
        auf = null
    }

    fun cover(b: Bitmap?) {
        cover = b
        bild.menue.zeichnen()
    }

    fun holt() {
        holt = true
    }

    /** What there is to hear; null when Homes did not answer: what was read before stays. */
    fun da(neu: Lage.Hoeren?) {
        holt = false
        if (neu != null) da = neu
    }

    /** What plays here. */
    fun spieler(g: LinearLayout, s: Lage.Laeuft) {
        val v = a.layoutInflater.inflate(R.layout.kueche_hoeren, g, false)
        fun wort(id: Int, t: String?) = v.findViewById<TextView>(id).run {
            isVisible = t != null
            text = t
        }
        fun knopf(id: Int, was: String, da: Boolean) = v.findViewById<ImageView>(id).apply {
            isVisible = da && !s.wartet
            setOnClickListener { tun("musik", null, was, null) }
        }
        wort(R.id.laeuft_titel, s.titel)
        wort(R.id.laeuft_von, s.von ?: a.getString(R.string.wort_pause).takeIf { !s.spielt })
        v.findViewById<ImageView>(R.id.laeuft_cover).run {
            clipToOutline = true
            if (cover != null) {
                setPadding(0, 0, 0, 0)
                setImageBitmap(cover)
            }
        }
        v.findViewById<View>(R.id.hoeren_radio).run {
            isVisible = !s.film
            setOnClickListener { bild.menue.sender() }
        }
        knopf(R.id.hoeren_leiser, "leiser", s.laut)
        knopf(R.id.hoeren_zurueck, "zurueck", s.vor)
        knopf(R.id.hoeren_vor, "vor", s.vor)
        knopf(R.id.hoeren_lauter, "lauter", s.laut)
        knopf(R.id.hoeren_pause, if (s.spielt) "pause" else "weiter", true).run {
            setImageResource(if (s.spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            contentDescription = a.getString(if (s.spielt) R.string.wort_pause else R.string.wort_weiter)
        }
        g.addView(v)
    }

    /** The stations; a tap plays one in this room. */
    fun sender(g: LinearLayout, woanders: Lage.Laeuft?) {
        if (woanders != null) bild.leise(g, a.getString(if (woanders.spielt) R.string.anzeige_laeuft else R.string.anzeige_pausiert, "${woanders.raum} · ${woanders.titel}"))
        val h = da
        when {
            h == null && holt -> bild.leise(g, R.string.anzeige_sender_holt)
            h == null || h.stumm && h.listen.isEmpty() -> bild.leise(g, R.string.anzeige_sender_fehlt).setOnClickListener { bild.menue.sender() }
            h.box == null -> bild.leise(g, R.string.anzeige_keine_box)
            h.leer -> bild.leise(g, R.string.anzeige_sender_leer)
            else -> auswahl(g, h)
        }
    }

    private fun auswahl(g: LinearLayout, h: Lage.Hoeren) {
        val offen = h.listen.firstOrNull { it.id == art } ?: h.listen.firstOrNull()
        if (h.listen.size > 1) arten(bild.menue.pillen(g), h.listen, offen)
        box(g, h)
        (offen?.dinge ?: h.sender).forEach { d ->
            bild.zeile(g, d.text) {
                tun("spielen", d.id, auf, null)
                auf = null
                bild.menue.hoeren()
            }
        }
    }

    private fun arten(p: ViewGroup, listen: List<Lage.Art>, offen: Lage.Art?) = listen.forEach { l ->
        bild.pille(p, l.text) {
            art = l.id
            bild.menue.fuellen()
        }.run { if (l === offen) setTextColor(a.getColor(R.color.gestaltung_accent)) }
    }

    /** Where it plays; with several speakers in the room a tap offers them (owner 2026-12-29), for what is begun next. */
    private fun box(g: LinearLayout, h: Lage.Hoeren) {
        val jetzt = h.boxen.indexOfFirst { it.id == auf }.coerceAtLeast(0)
        val name = h.boxen.getOrNull(jetzt)?.text ?: h.box.orEmpty()
        if (h.boxen.isEmpty()) return bild.leise(g, a.getString(R.string.anzeige_spielt_auf, name)).let { }
        bild.pille(bild.menue.pillen(g), a.getString(R.string.anzeige_spielt_auf_wahl, name)) {
            Frage.wahl(a, R.string.anzeige_worauf, h.boxen.map { it.text }, jetzt) { i ->
                auf = h.boxen[i].id
                bild.menue.fuellen()
            }
        }
    }
}
