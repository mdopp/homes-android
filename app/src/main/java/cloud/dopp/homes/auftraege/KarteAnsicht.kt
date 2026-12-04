package cloud.dopp.homes.auftraege

import android.app.AlertDialog
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.Brett
import cloud.dopp.homes.einrichtung.Abschnitte
import kotlin.concurrent.thread

/**
 * The open card (laib ADR 0038 §4): its head (title, state, worker with the switch, the context gauge, the way to
 * the Inbox for a `freigabe`), its thread (the person's words right, the others' left, pictures inline (a diagram too)
 * drawn as one, a tap to zoom, the choice buttons of a question) and the [Eingabe] below. Drawn again only when
 * the board says something new, so a poll neither jumps the scroll nor fetches a picture twice.
 */
class KarteAnsicht(private val a: AuftraegeActivity) {

    private val kopf: LinearLayout = a.findViewById(R.id.auftraege_kopf)
    private val liste: LinearLayout = a.findViewById(R.id.auftraege_verlauf)
    private val scroll: ScrollView = a.findViewById(R.id.auftraege_scroll)
    private val status: TextView = a.findViewById(R.id.auftraege_status)
    private val eingabe = Eingabe(a, this)
    private var gezeigt: Verlauf? = null
    private val bilder = LinkedHashMap<String, Datei>()

    /** Another card: nothing of the last one stays on screen. */
    fun leeren() {
        gezeigt = null
        kopf.removeAllViews()
        liste.removeAllViews()
        sage(null)
        eingabe.leeren()
    }

    fun weg() = eingabe.weg()

    /** What the board said of the open card. */
    fun zeigen(v: Antwort<Verlauf>) {
        when (v) {
            is Antwort.Ok -> if (v.wert != gezeigt) zeichnen(v.wert)
            else -> if (gezeigt == null) sage(AuftraegeActivity.satz(a, v))
        }
    }

    /** A line under the thread: the end of what the person started (done, refused, too slow), or nothing. */
    fun sage(satz: String?) {
        status.text = satz.orEmpty()
        status.visibility = if (satz.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun zeichnen(v: Verlauf) {
        val unten = gezeigt == null || !scroll.canScrollVertically(1)
        gezeigt = v
        sage(null)
        kopfZeichnen(v.karte)
        liste.removeAllViews()
        v.eintraege.forEachIndexed { i, e -> liste.addView(blase(v.karte, e, i == v.eintraege.lastIndex)) }
        if (unten) scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun kopfZeichnen(k: Karte) {
        kopf.removeAllViews()
        kopf.addView(TextView(a).apply { setTextAppearance(R.style.Text_Homes_Title); text = k.titel })
        kopf.addView(Ansicht.meta(a, k))
        k.kontext?.let { kopf.addView(Ansicht.gauge(a, it)) }
        val knoepfe = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        if (k.art == Brett.AUFTRAG) knoepfe.addView(eingabe.arbeiterKnopf(k))
        k.link?.let { link ->
            val wort = if (k.art == Brett.FREIGABE) R.string.auftraege_inbox else R.string.auftraege_laib
            knoepfe.addView(geist(a.getString(wort)) { Abschnitte.oeffnen(a, link.toUri()) })
        }
        kopf.addView(knoepfe)
    }

    /** One entry: who and when, the text, the files, and on the last one its choices. */
    private fun blase(k: Karte, e: Eintrag, letzte: Boolean): View {
        val du = e.von == VON_DU
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (du) R.drawable.blase_du else R.drawable.blase_andere)
            val pad = a.resources.getDimensionPixelSize(R.dimen.space_sm)
            setPadding(pad, pad, pad, pad)
        }
        val wer = listOf(e.name.ifBlank { e.von }, Ansicht.ms(e.zeit)?.let { Ansicht.zeit(it, System.currentTimeMillis()) }.orEmpty())
        box.addView(Ansicht.klein(a, wer.filter { it.isNotBlank() }.joinToString(" · ")))
        if (e.text.isNotBlank()) box.addView(TextView(a).apply { setTextAppearance(R.style.Text_Homes_Body); text = e.text; setTextIsSelectable(true) })
        e.anhaenge.forEach { box.addView(anhang(k.id, it)) }
        if (letzte) e.wahl?.forEach { w -> box.addView(eingabe.wahlKnopf(k.id, w)) }
        return LinearLayout(a).apply {
            gravity = if (du) Gravity.END else Gravity.START
            val rand = a.resources.getDimensionPixelSize(R.dimen.space_lg)
            setPadding(if (du) rand else 0, a.resources.getDimensionPixelSize(R.dimen.space_xs), if (du) 0 else rand, 0)
            addView(box)
        }
    }

    /** A picture fetched after the thread (cached by its id); another file as its name and size. */
    private fun anhang(id: String, an: Anhang): View {
        if (!Bild.istBild(an.typ, an.name)) return Ansicht.klein(a, Ansicht.datei(a, an))
        val platz = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val schon = bilder[an.id]
        if (schon != null) {
            bildRein(platz, schon, an)
            return platz
        }
        platz.addView(Ansicht.klein(a, a.getString(R.string.auftraege_anhang_laedt)))
        val c = a.client ?: return platz
        thread(name = "auftrag-bild") {
            val d = c.anhang(id, an.id)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                platz.removeAllViews()
                if (d is Antwort.Ok) {
                    merken(an.id, d.wert)
                    bildRein(platz, d.wert, an)
                } else {
                    platz.addView(Ansicht.klein(a, Ansicht.datei(a, an) + " · " + AuftraegeActivity.satz(a, d)))
                }
            }
        }
        return platz
    }

    private fun bildRein(platz: LinearLayout, d: Datei, an: Anhang) {
        val v = Bild.ansicht(a, d, an.name, a.resources.getDimensionPixelSize(R.dimen.auftrag_bild_hoehe))
        platz.addView(v)
        platz.isClickable = true
        platz.contentDescription = an.name
        platz.setOnClickListener { Bild.gross(a, d, an.name) }
    }

    private fun merken(aid: String, d: Datei) {
        bilder[aid] = d
        while (bilder.size > MAX_BILDER) bilder.remove(bilder.keys.first())
    }

    /** A quiet button with [text] that does [tun]. */
    fun geist(text: String, tun: () -> Unit): Button =
        Button(a, null, 0, R.style.Widget_Homes_Button_Ghost).apply {
            this.text = text
            setOnClickListener { tun() }
        }

    /** A plain question with its buttons. */
    fun frage(titel: Int, view: View?, ja: Int, tun: () -> Unit): AlertDialog = AlertDialog.Builder(a)
        .setTitle(titel)
        .setView(view)
        .setPositiveButton(ja) { _, _ -> tun() }
        .setNegativeButton(R.string.auftraege_abbrechen, null)
        .show()

    private companion object {
        const val VON_DU = "du"
        const val MAX_BILDER = 24
    }
}
