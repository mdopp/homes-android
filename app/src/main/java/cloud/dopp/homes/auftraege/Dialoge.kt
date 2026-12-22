package cloud.dopp.homes.auftraege

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** The sketch (laib ADR 0038 §4): the whole screen to draw on, „Rückgängig“, „Abbrechen“, „Anhängen“. */
object SkizzeDialog {

    fun zeigen(a: Activity, fertig: (android.graphics.Bitmap) -> Unit) {
        val d = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val flaeche = SkizzeView(a)
        val leiste = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        val zurueck = knopf(a, R.string.auftrag_skizze_zurueck) { flaeche.zurueck() }
        val senden = knopf(a, R.string.auftrag_skizze_senden) {
            d.dismiss()
            fertig(flaeche.bild())
        }
        fun stand() {
            zurueck.isEnabled = !flaeche.leer
            senden.isEnabled = !flaeche.leer
        }
        flaeche.geaendert = ::stand
        stand()
        leiste.addView(knopf(a, R.string.auftraege_abbrechen) { d.dismiss() })
        leiste.addView(zurueck)
        leiste.addView(senden)
        d.setContentView(
            LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                addView(flaeche, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(leiste)
            },
        )
        d.show()
    }

    private fun knopf(a: Activity, wort: Int, tun: () -> Unit) = Button(a).apply {
        setText(wort)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        setOnClickListener { tun() }
    }
}

/**
 * Which model works on a card (laib ADR 0038, amendment 2026-12-05; the owner: „ich kann auch andere Modelle, die llama
 * anbietet, auswählen, richtig?“): a bottom sheet (`sheet_modell.xml`) with the card's exact context fill („Kontext:
 * 48k von 131k“) and one row per model Homes lists — every model of the box's llama with its line, then Claude — the
 * current one ticked. The app lists no model of its own: [laden] brings Homes' list („Lädt …“ until then, Homes'
 * sentence if it fails, its hint when only Claude is there). One tap switches; „Wechselt …“ on the tapped row while
 * Homes answers, then the result in the sheet itself — Homes' sentence (or „Gewechselt.“), the tick moved, the sheet
 * gone a moment later — or Homes' sentence why not, the rows open again. Both callbacks answer on the main thread.
 */
class ModellAuswahl(
    ctx: Context,
    private var aktuell: String?,
    kontext: Kontext?,
    laden: ((Antwort<Modelle>) -> Unit) -> Unit,
    anleitungen: Anleitungen? = null,
    private val wechseln: (modell: String, fertig: (Antwort<String?>) -> Unit) -> Unit,
) {
    val dialog = BottomSheetDialog(ctx, R.style.Theme_Homes_Sheet)
    private val v = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_modell, FrameLayout(dialog.context), false)
    internal val status: TextView = v.findViewById(R.id.modell_status)
    private val box: LinearLayout = v.findViewById(R.id.modell_zeilen)
    private val zeilen = LinkedHashMap<String, View>()

    init {
        v.findViewById<TextView>(R.id.modell_kontext).apply {
            if (kontext == null) {
                visibility = View.GONE
            } else {
                text = context.getString(R.string.auftraege_modell_kontext, Ansicht.tausend(kontext.benutzt), Ansicht.tausend(kontext.fenster))
            }
        }
        v.findViewById<TextView>(R.id.modell_anleitungen).apply {
            text = Ansicht.anleitungen(context, anleitungen)
            visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        status.setText(R.string.auftraege_modelle_laden)
        status.visibility = View.VISIBLE
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        laden(::zeigen)
    }

    /** Homes' list of models, or why there is none. */
    fun zeigen(r: Antwort<Modelle>) {
        if (r !is Antwort.Ok) {
            status.text = AuftraegeActivity.satz(dialog.context, r)
            return
        }
        status.visibility = View.GONE
        box.removeAllViews()
        zeilen.clear()
        r.wert.wahl.forEach { m ->
            val z = LayoutInflater.from(dialog.context).inflate(R.layout.zeile_modell, box, false)
            z.findViewById<TextView>(R.id.modell_name).text = m.label
            z.findViewById<TextView>(R.id.modell_zeile).text = m.zeile
            z.tag = m.zeile
            z.setOnClickListener { waehle(m.id) }
            box.addView(z)
            zeilen[m.id] = z
        }
        v.findViewById<TextView>(R.id.modell_hinweis).apply {
            text = r.wert.hinweis
            visibility = if (r.wert.hinweis == null) View.GONE else View.VISIBLE
        }
        markieren()
    }

    private fun markieren() = zeilen.forEach { (id, z) ->
        z.isSelected = id == aktuell
        z.setBackgroundResource(if (z.isSelected) R.drawable.row_current else Ansicht.ripple(dialog.context))
        z.findViewById<View>(R.id.modell_haken).visibility = if (z.isSelected) View.VISIBLE else View.INVISIBLE
    }

    /** The row of the model [id]; null while the list has not come. */
    fun zeileVon(id: String): View? = zeilen[id]

    private fun waehle(id: String) {
        if (id == aktuell) return dialog.dismiss()
        val zeile = zeilen.getValue(id).findViewById<TextView>(R.id.modell_zeile)
        zeilen.values.forEach { it.isEnabled = false }
        zeile.setText(R.string.auftraege_arbeiter_laeuft)
        status.visibility = View.GONE
        wechseln(id) { r ->
            zeilen.values.forEach { it.isEnabled = true }
            zeile.text = zeilen.getValue(id).tag as String
            status.visibility = View.VISIBLE
            if (r is Antwort.Ok) {
                aktuell = id
                markieren()
                status.text = r.wert ?: dialog.context.getString(R.string.auftraege_arbeiter_gewechselt)
                status.postDelayed({ if (dialog.isShowing) dialog.dismiss() }, ZU_MS)
            } else {
                status.text = AuftraegeActivity.satz(dialog.context, r)
            }
        }
    }

    private companion object {
        const val ZU_MS = 1500L
    }
}
