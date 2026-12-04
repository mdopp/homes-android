package cloud.dopp.homes.auftraege

import android.app.Activity
import android.app.Dialog
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import kotlin.concurrent.thread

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
 * „+ Neuer Auftrag“: a title and what should happen, then „Legt an …“ on the button until the board gave it an
 * id — the card opens — or said why not, on the dialog, which stays with what was typed.
 */
object NeuDialog {

    /** [text] prefilled (what was shared); [fertig] with the new card's id; [abbrechen] when he lets it be. */
    fun zeigen(a: Activity, c: AuftraegeClient, text: String, abbrechen: () -> Unit = {}, fertig: (String) -> Unit) {
        val pad = a.resources.getDimensionPixelSize(R.dimen.space_md)
        val titel = EditText(a).apply { setHint(R.string.auftraege_neu_titel_feld); isSingleLine = true }
        val was = EditText(a).apply { setHint(R.string.auftraege_neu_text_feld); setText(text); minLines = 3 }
        val warum = TextView(a).apply { setTextAppearance(R.style.Text_Homes_Label) }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
            addView(titel)
            addView(was)
            addView(warum)
        }
        val d = android.app.AlertDialog.Builder(a)
            .setTitle(R.string.auftraege_neu_titel)
            .setView(box)
            .setPositiveButton(R.string.auftraege_neu_anlegen, null)
            .setNegativeButton(R.string.auftraege_abbrechen) { _, _ -> abbrechen() }
            .setOnCancelListener { abbrechen() }
            .show()
        val ja = d.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
        ja.setOnClickListener {
            val t = titel.text.toString().trim()
            val w = was.text.toString().trim()
            if (t.isNotEmpty() || w.isNotEmpty()) anlegen(a, c, t.ifEmpty { w.lineSequence().first().take(TITEL_MAX) }, w, Knopf(ja, warum)) { id ->
                d.dismiss()
                fertig(id)
            }
        }
    }

    /** „Legt an …“ on [ja] until the board answers: [fertig] with the id, or its sentence in [warum]. */
    private fun anlegen(a: Activity, c: AuftraegeClient, titel: String, text: String, k: Knopf, fertig: (String) -> Unit) {
        k.ja.isEnabled = false
        k.ja.setText(R.string.auftraege_neu_laeuft)
        k.warum.text = null
        thread(name = "auftrag-neu") {
            val r = c.neu(titel, text)
            a.runOnUiThread { angelegt(a, r, k, fertig) }
        }
    }

    private fun angelegt(a: Activity, r: Antwort<String>, k: Knopf, fertig: (String) -> Unit) {
        if (a.isDestroyed) return
        k.ja.isEnabled = true
        k.ja.setText(R.string.auftraege_neu_anlegen)
        if (r is Antwort.Ok) fertig(r.wert) else k.warum.text = AuftraegeActivity.satz(a, r)
    }

    /** The dialog's button and the line under the fields where a refusal is said. */
    private class Knopf(val ja: Button, val warum: TextView)

    private const val TITEL_MAX = 60
}
