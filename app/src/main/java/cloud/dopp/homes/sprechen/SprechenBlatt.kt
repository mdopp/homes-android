package cloud.dopp.homes.sprechen

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.Markdown
import cloud.dopp.homes.data.Assistent
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

/**
 * Where the mic's question and the assistant's reply show (the owner's field test 2026-12-06; the mic 2026-12-07): a sheet over the start
 * screen with his words, then „Homes denkt nach … 12 s“ until the reply comes — drawn as Markdown, its choices as chips
 * (a tap says that choice), Homes' line when it broke off — or the reason in plain German with „Nochmal senden“.
 * What Home Assistant switched at once (field report 2026-12-07: „noch etwas viel Zeit die weiter gedacht wird, nachdem es
 * schon passiert ist“) is „✓ Erledigt: Licht ausgeschaltet“, nothing thinks on, and the sheet closes by itself after
 * [ZU_MS]. „Antworten“ closes it and listens again; „Schließen“ closes it.
 */
class SprechenBlatt(private val a: ComponentActivity, private val sprechen: Sprechen) {

    internal val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val frage = text(R.style.Text_Homes_Body)
    private val antwort = text(R.style.Text_Homes_Body).apply { movementMethod = LinkMovementMethod.getInstance(); setTextIsSelectable(true) }
    private val zeile = text(R.style.Text_Homes_Label)
    private val wahl = ChipGroup(dialog.context)
    private val nochmal = knopf(R.string.sprechen_nochmal)
    private var start = 0L
    private val uhr = Handler(Looper.getMainLooper())
    private val zu = Runnable { if (dialog.isShowing) dialog.dismiss() }
    private val tick = object : Runnable {
        override fun run() {
            val s = ((SystemClock.elapsedRealtime() - start) / SEKUNDE_MS).toInt()
            val name = Assistent.name(a)
            zeile.text = if (s >= DREI) a.getString(R.string.sprechen_denkt_sek, name, s) else a.getString(R.string.sprechen_denkt, name)
            uhr.postDelayed(this, SEKUNDE_MS)
        }
    }

    init {
        val pad = a.resources.getDimensionPixelSize(R.dimen.space_md)
        val spalte = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        frage.setBackgroundResource(R.drawable.blase_du)
        val innen = a.resources.getDimensionPixelSize(R.dimen.space_sm)
        frage.setPadding(innen, innen, innen, innen)
        listOf(frage, antwort, zeile, wahl, nochmal).forEach { v ->
            spalte.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = innen })
        }
        (frage.layoutParams as LinearLayout.LayoutParams).apply { width = ViewGroup.LayoutParams.WRAP_CONTENT; gravity = Gravity.END }
        val knoepfe = LinearLayout(a).apply { gravity = Gravity.END }
        knoepfe.addView(knopf(R.string.sprechen_schliessen).apply { setOnClickListener { dialog.dismiss() } })
        knoepfe.addView(
            knopf(R.string.sprechen_antworten).apply {
                setOnClickListener {
                    dialog.dismiss()
                    sprechen.tippen()
                }
            },
        )
        spalte.addView(knoepfe)
        dialog.setContentView(ScrollView(a).apply { addView(spalte) })
        dialog.setOnDismissListener {
            uhr.removeCallbacks(tick)
            uhr.removeCallbacks(zu)
        }
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    /** His words, sent now: „… denkt nach“ with the seconds. */
    fun fragt(text: String) {
        frage.text = text
        antwort.isVisible = false
        wahlZeigen(emptyList())
        nochmal.isVisible = false
        zeile.isVisible = true
        zeile.setTextColor(ContextCompat.getColor(a, R.color.gestaltung_muted))
        start = SystemClock.elapsedRealtime()
        uhr.removeCallbacks(tick)
        uhr.removeCallbacks(zu)
        tick.run()
        if (!dialog.isShowing) dialog.show()
    }

    /** The reply: Markdown, its choices, and Homes' line when it broke off; switched at once: „✓ Erledigt: …“, then it closes. */
    fun antwort(e: Erwiderung) {
        uhr.removeCallbacks(tick)
        val text = if (e.erledigt) a.getString(R.string.sprechen_erledigt, e.antwort) else e.antwort
        antwort.text = Markdown.spans(text, ContextCompat.getColor(a, R.color.gestaltung_edge), a.resources.getDimensionPixelSize(R.dimen.space_md))
        antwort.isVisible = true
        zeile.text = e.hinweis
        zeile.isVisible = e.hinweis != null
        wahlZeigen(e.wahl)
        if (e.erledigt && e.wahl.isEmpty()) uhr.postDelayed(zu, ZU_MS)
    }

    /** Not sent or not answered: why, in plain German, and „Nochmal senden“. */
    fun nein(text: String, warum: String) {
        uhr.removeCallbacks(tick)
        frage.text = text
        zeile.text = warum
        zeile.isVisible = true
        zeile.setTextColor(ContextCompat.getColor(a, R.color.gestaltung_bad))
        nochmal.isVisible = true
        nochmal.setOnClickListener { sprechen.weiter(text, this) }
        if (!dialog.isShowing) dialog.show()
    }

    private fun wahlZeigen(liste: List<String>) {
        wahl.removeAllViews()
        wahl.isVisible = liste.isNotEmpty()
        liste.forEach { w ->
            wahl.addView(
                Chip(dialog.context).apply {
                    text = w
                    setChipBackgroundColorResource(R.color.gestaltung_accent_soft)
                    setTextColor(ContextCompat.getColor(a, R.color.gestaltung_ink))
                    chipStrokeWidth = 0f
                    setOnClickListener { sprechen.weiter(w, this@SprechenBlatt) }
                },
            )
        }
    }

    private fun text(stil: Int) = TextView(dialog.context).apply { setTextAppearance(stil) }

    private fun knopf(wort: Int) = Button(dialog.context).apply {
        setText(wort)
        isAllCaps = false
        setBackgroundResource(android.R.color.transparent)
        setTextColor(ContextCompat.getColor(a, R.color.gestaltung_accent))
    }

    private companion object {
        const val SEKUNDE_MS = 1000L
        const val DREI = 3

        /** How long „✓ Erledigt: …“ stays before the sheet closes by itself. */
        const val ZU_MS = 4000L
    }
}
