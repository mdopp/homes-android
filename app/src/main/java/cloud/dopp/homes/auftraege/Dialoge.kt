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
import cloud.dopp.homes.data.Napi.Brett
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
 * Who works on a card (the owner's redesign 2026-12-04): a bottom sheet with two big rows, each with what it means,
 * the current one marked (`sheet_arbeiter.xml`). One tap switches; „Wechselt …“ on the tapped row while the board
 * answers, then the result in the sheet itself — the board's sentence (or „Gewechselt.“), the mark moved, the sheet
 * gone a moment later — or Homes' sentence why not, the rows open again. [wechseln] answers on the main thread.
 */
class ArbeiterWahl(ctx: Context, private var aktuell: String?, private val wechseln: (auf: String, fertig: (Antwort<String?>) -> Unit) -> Unit) {
    val dialog = BottomSheetDialog(ctx, R.style.Theme_Homes_Sheet)
    private val v = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_arbeiter, FrameLayout(dialog.context), false)
    internal val status: TextView = v.findViewById(R.id.arbeiter_status)
    private val zeilen = mapOf(Brett.QWEN to R.id.arbeiter_qwen, Brett.CLAUDE to R.id.arbeiter_claude).mapValues { (_, id) -> v.findViewById<View>(id) }

    init {
        zeilen.forEach { (auf, z) -> z.setOnClickListener { waehle(auf) } }
        markieren()
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    private fun wirkung(auf: String): TextView = v.findViewById(if (auf == Brett.QWEN) R.id.arbeiter_qwen_wirkung else R.id.arbeiter_claude_wirkung)

    private fun markieren() = zeilen.forEach { (auf, z) ->
        z.isSelected = auf == aktuell
        z.setBackgroundResource(if (z.isSelected) R.drawable.row_current else Ansicht.ripple(dialog.context))
        v.findViewById<View>(if (auf == Brett.QWEN) R.id.arbeiter_qwen_haken else R.id.arbeiter_claude_haken).visibility = if (z.isSelected) View.VISIBLE else View.INVISIBLE
    }

    fun show() = dialog.show()

    /** The row of [auf] (`qwen`, `claude`). */
    fun zeileVon(auf: String): View = zeilen.getValue(auf)

    private fun waehle(auf: String) {
        if (auf == aktuell) return dialog.dismiss()
        val satz = wirkung(auf).text
        zeilen.values.forEach { it.isEnabled = false }
        wirkung(auf).setText(R.string.auftraege_arbeiter_laeuft)
        status.visibility = View.GONE
        wechseln(auf) { r ->
            zeilen.values.forEach { it.isEnabled = true }
            wirkung(auf).text = satz
            status.visibility = View.VISIBLE
            if (r is Antwort.Ok) {
                aktuell = auf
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
