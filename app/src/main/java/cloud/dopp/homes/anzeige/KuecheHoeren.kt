package cloud.dopp.homes.anzeige

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import cloud.dopp.homes.R
import cloud.dopp.homes.widget.Frage

/**
 * „Medien“ on a display, always there (owner 2026-12-29): what plays on the room's own speaker stands at the bottom as on every
 * page, above it how loud, above that its chapters or songs, else the stations. A display that is somebody's has their playlists, books and podcasts too, everybody's has nobody's. Another
 * room's music is said behind the menu.
 */
class KuecheHoeren(private val a: KuecheActivity, private val bild: KuecheBild, private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit) {
    private var da: Lage.Hoeren? = null
    private var holt = false
    var cover: Bitmap? = null
        private set
    private var art: String? = null
    private var auf: String? = null
    private var folge: Folge? = null
    private var anderes = false

    /** Nobody is choosing any more: the first list and the room's own speaker again. */
    fun vergessen() {
        art = null
        auf = null
    }

    fun cover(b: Bitmap?) {
        cover = b
        bild.menue.zeichnen()
        bild.jetzt.zeichnen()
    }

    fun holt() {
        holt = true
        anderes = false
    }

    /** What there is to hear; null when Homes did not answer: what was read before stays. */
    fun da(neu: Lage.Hoeren?) {
        holt = false
        if (neu != null) da = neu
    }

    /** What plays in the room's own speaker, or is about to. */
    private val hier get() = bild.gezeichnet?.laeuft?.takeIf { it.hier }

    /** Its chapters or songs, unless somebody looks for something else. */
    private val teile get() = folge?.takeIf { hier?.folge == true && !hier!!.wartet && !anderes && it.stuecke.isNotEmpty() }

    /** True when it is another one than before; null when Homes did not answer: what was read before stays. */
    fun folge(neu: Folge?): Boolean = neu != null && !neu.gleich(folge).also { folge = neu }

    fun fuellen(g: LinearLayout) {
        val t = teile
        when {
            t != null -> teile(g, t)
            hier?.film == true -> film(g) // nobody looks for a station beside a film (owner 2026-12-29)
            else -> sender(g)
        }
    }

    private fun teile(g: LinearLayout, f: Folge) {
        bild.leise(g, if (f.kapitel) R.string.hoeren_kapitel else R.string.musik_lieder)
        f.stuecke.forEachIndexed { i, s ->
            val z = a.layoutInflater.inflate(R.layout.kueche_teil, g, false)
            z.isActivated = i == f.an
            z.findViewById<TextView>(R.id.teil_text).text = s.text
            z.findViewById<TextView>(R.id.teil_dauer).text = if (s.minuten > 0) a.getString(R.string.anzeige_dauer, s.minuten) else ""
            if (i != f.an) z.setOnClickListener { tun("springen", s.id, null, null) }
            g.addView(z)
        }
    }

    /** The list opens where it is. */
    fun dahin() {
        val rollt = bild.v<NestedScrollView>(R.id.kueche_rollt)
        rollt.post {
            val an = bild.v<ViewGroup>(R.id.menue_inhalt).children.firstOrNull { it.isActivated }
            if (bild.menue.medien && an != null) rollt.scrollTo(0, (an.top - an.height).coerceAtLeast(0))
        }
    }

    private fun film(g: LinearLayout) {
        val b = cover ?: return
        val hoch = a.resources.getDimensionPixelSize(R.dimen.kueche_cover)
        g.addView(ImageView(a).apply { setImageBitmap(b) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hoch))
    }

    /** The rows between the list and what plays: something else, how loud, the one before and the next. */
    fun regler() {
        val s = hier?.takeIf { !it.wartet && bild.menue.medien }
        val laeuftTimer = bild.jetzt.hatTimer
        bild.v<View>(R.id.kueche_regler).isVisible = s != null
        if (s == null) return
        bild.v<View>(R.id.regler_reihe).isVisible = s.laut || s.vor || laeuftTimer
        anderes()
        lautUndWeiter(s, laeuftTimer)
    }

    private fun anderes() = bild.v<TextView>(R.id.regler_anderes).run {
        isVisible = teile != null
        setText(if (da?.listen.isNullOrEmpty()) R.string.anzeige_radio_waehlen else R.string.anzeige_anderes)
        setOnClickListener {
            anderes = true
            bild.v<NestedScrollView>(R.id.kueche_rollt).scrollTo(0, 0)
            bild.menue.fuellen()
        }
    }

    private fun lautUndWeiter(s: Lage.Laeuft, laeuftTimer: Boolean) {
        fun knopf(id: Int, was: String, da: Boolean) = bild.v<ImageView>(id).apply {
            isVisible = da
            setOnClickListener { tun("musik", null, was, null) }
        }
        knopf(R.id.hoeren_leiser, "leiser", s.laut)
        knopf(R.id.hoeren_lauter, "lauter", s.laut)
        knopf(R.id.hoeren_zurueck, "zurueck", s.vor)
        knopf(R.id.hoeren_vor, "vor", s.vor)
        knopf(R.id.hoeren_pause, if (s.spielt) "pause" else "weiter", laeuftTimer).run { // else it stands at the bottom
            setImageResource(if (s.spielt) R.drawable.ic_ctl_pause else R.drawable.ic_ctl_play)
            contentDescription = a.getString(if (s.spielt) R.string.wort_pause else R.string.wort_weiter)
        }
        bild.v<ProgressBar>(R.id.hoeren_stufe).run {
            visibility = if (s.laut && s.stufe != null) View.VISIBLE else View.INVISIBLE
            progress = s.stufe ?: 0
            contentDescription = a.getString(R.string.anzeige_laut_prozent, progress)
        }
    }

    /** The stations; a tap plays one in this room. */
    fun sender(g: LinearLayout) {
        val h = da
        when {
            h == null && holt -> bild.leise(g, R.string.anzeige_sender_holt)
            h == null || h.stumm && h.listen.isEmpty() -> bild.leise(g, R.string.anzeige_sender_fehlt).setOnClickListener { bild.menue.hoeren() }
            h.box == null -> bild.leise(g, R.string.anzeige_keine_box)
            h.leer -> bild.leise(g, R.string.anzeige_sender_leer)
            else -> auswahl(g, h)
        }
    }

    private fun auswahl(g: LinearLayout, h: Lage.Hoeren) {
        val offen = h.listen.firstOrNull { it.id == art } ?: h.listen.firstOrNull()
        if (h.listen.size > 1) arten(bild.menue.pillen(g), h.listen, offen)
        if (h.boxen.isNotEmpty()) box(g, h)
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

    /** Where it plays; with several speakers in the room a tap offers them (owner 2026-12-29): what plays goes along, and so does what is begun next. */
    private fun box(g: LinearLayout, h: Lage.Hoeren) {
        if (h.boxen.first().id == auf) auf = null // it is the room's own now
        val jetzt = h.boxen.indexOfFirst { it.id == auf }.coerceAtLeast(0)
        val name = h.boxen.getOrNull(jetzt)?.text ?: h.box.orEmpty()
        bild.pille(bild.menue.pillen(g), a.getString(R.string.anzeige_spielt_auf_wahl, name)) {
            Frage.wahl(a, R.string.anzeige_worauf, h.boxen.map { it.text }, jetzt) { i ->
                auf = h.boxen[i].id
                if (hier != null && i != jetzt) tun("umziehen", auf, null, null)
                bild.menue.fuellen()
            }
        }
    }
}
