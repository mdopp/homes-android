package cloud.dopp.homes.auftraege

import android.content.Context
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.concurrent.thread

/**
 * The card's brief under its head (the owner 2026-12-05, „Besprechung als Normalfall“): what the worker gets at „Los“,
 * kept by the household model while they talk. Folded it is one line, „Brief ▸ <Was>“; a tap unfolds Was, Fertig,
 * wenn … and Grenzen under „Brief ▾“, and in the Besprechung „Ändern“ beside it ([BriefAendern]). It goes with the head's second line — the
 * keyboard open, reading further up ([Ansicht.briefZeigen]) — so the thread keeps the room.
 */
class BriefBlock(private val a: AuftraegeActivity) {

    private val box: LinearLayout = a.findViewById(R.id.auftraege_brief)
    private val zeile: TextView = a.findViewById(R.id.brief_zeile)
    private val ganz: TextView = a.findViewById(R.id.brief_ganz)
    private val aendern: TextView = a.findViewById(R.id.brief_aendern)
    private var karte: Karte? = null
    private var auf = false

    init {
        box.setOnClickListener {
            auf = !auf
            zeichnen()
        }
    }

    /** Another card: folded again. */
    fun leeren() {
        karte = null
        auf = false
        box.visibility = View.GONE
    }

    /** [k]'s brief, as the board says it now. */
    fun zeigen(k: Karte) {
        karte = k
        zeichnen()
    }

    /** Shown or not, as the head's second line ([kopfKlein]). */
    fun sichtbar(kopfKlein: Boolean) {
        box.visibility = if (Ansicht.briefZeigen(karte, kopfKlein)) View.VISIBLE else View.GONE
    }

    private fun zeichnen() {
        val k = karte ?: return
        val b = k.brief ?: return
        zeile.text = if (auf) a.getString(R.string.auftraege_brief_offen_kopf) else a.getString(R.string.auftraege_brief_zeile, b.was.lineSequence().first())
        ganz.text = text(a, b)
        ganz.visibility = if (auf) View.VISIBLE else View.GONE
        aendern.visibility = if (auf && Ansicht.briefAenderbar(k)) View.VISIBLE else View.GONE
        aendern.setOnClickListener { BriefAendern(a, k.id, b).dialog.show() }
        box.contentDescription = a.getString(if (auf) R.string.auftraege_brief_zu else R.string.auftraege_brief_auf)
    }

    companion object {
        /** Was, Fertig, wenn … and Grenzen, each its label quiet above its words; an empty one „noch offen“. */
        fun text(ctx: Context, b: Brief): CharSequence {
            val s = SpannableStringBuilder()
            listOf(R.string.auftraege_brief_was to b.was, R.string.auftraege_brief_fertig_wenn to b.fertigWenn, R.string.auftraege_brief_grenzen to b.grenzen)
                .forEach { (wort, inhalt) ->
                    if (s.isNotEmpty()) s.append("\n\n")
                    val von = s.length
                    s.append(ctx.getString(wort)).append("\n")
                    s.setSpan(ForegroundColorSpan(ContextCompat.getColor(ctx, R.color.gestaltung_muted)), von, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    val wo = s.length
                    s.append(inhalt.ifBlank { ctx.getString(R.string.auftraege_brief_offen) })
                    if (inhalt.isNotBlank()) s.setSpan(ForegroundColorSpan(ContextCompat.getColor(ctx, R.color.gestaltung_ink)), wo, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            return s
        }
    }
}

/**
 * „Ändern“: the brief's three fields in a sheet, as the board holds them, „Speichern“ and „Abbrechen“. „Speichert …“
 * on the button while Homes answers, no second tap; then the sheet goes and the card shows the new brief — or Homes'
 * sentence why not stays in the sheet, his words still in the fields.
 */
private class BriefAendern(private val a: AuftraegeActivity, private val id: String, b: Brief) {
    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    internal val was: EditText = feld(b.was)
    internal val fertigWenn: EditText = feld(b.fertigWenn)
    internal val grenzen: EditText = feld(b.grenzen)
    internal val status: TextView = Ansicht.klein(a, "").apply { visibility = View.GONE }
    internal val speichern: Button = Button(a).apply { setText(R.string.auftraege_brief_speichern) }

    init {
        val rand = a.resources.getDimensionPixelSize(R.dimen.space_md)
        val v = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(rand, rand, rand, rand)
            addView(Ansicht.einzeilig(a, a.getString(R.string.auftraege_brief), R.style.Text_Homes_Title))
            listOf(R.string.auftraege_brief_was to was, R.string.auftraege_brief_fertig_wenn to fertigWenn, R.string.auftraege_brief_grenzen to grenzen)
                .forEach { (wort, f) ->
                    addView(Ansicht.klein(a, a.getString(wort)).apply { setPadding(0, rand, 0, 0) })
                    addView(f)
                }
            addView(status)
            addView(
                LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(knopf(R.string.auftraege_abbrechen) { dialog.dismiss() })
                    addView(speichern.apply { layoutParams = gleich(); setOnClickListener { senden() } })
                },
            )
        }
        dialog.setContentView(v)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    private fun feld(text: String) = EditText(a).apply {
        setText(text)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        maxLines = FELD_ZEILEN
        setTextColor(ContextCompat.getColor(a, R.color.gestaltung_ink))
    }

    private fun gleich() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    private fun knopf(wort: Int, tun: () -> Unit) = Button(a).apply {
        setText(wort)
        layoutParams = gleich()
        setOnClickListener { tun() }
    }

    private fun sage(satz: String) {
        status.text = satz
        status.visibility = View.VISIBLE
    }

    private fun senden() {
        val neu = Brief(was.text.toString().trim(), fertigWenn.text.toString().trim(), grenzen.text.toString().trim())
        if (neu.was.isEmpty()) return sage(a.getString(R.string.auftraege_brief_was_fehlt))
        val c = a.client ?: return sage(a.getString(R.string.auftraege_nicht_gekoppelt))
        speichern.isEnabled = false
        speichern.setText(R.string.auftraege_brief_speichert)
        status.visibility = View.GONE
        thread(name = "auftrag-brief") {
            val r = c.brief(id, neu)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                fertig(r)
            }
        }
    }

    /** How the save ended: the sheet gone and the card fetched again, or Homes' sentence in the sheet. */
    internal fun fertig(r: Antwort<Unit>) {
        speichern.isEnabled = true
        speichern.setText(R.string.auftraege_brief_speichern)
        if (r is Antwort.Ok) {
            dialog.dismiss()
            a.laden()
        } else {
            sage(AuftraegeActivity.satz(a, r))
        }
    }

    private companion object {
        const val FELD_ZEILEN = 4
    }
}
