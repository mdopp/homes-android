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
import cloud.dopp.homes.widget.HomesPages
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlin.math.abs

/**
 * Where the mic's question and the assistant's reply show (the owner's field test 2026-12-06; the mic 2026-12-07): a sheet over the start
 * screen with his words, then „Homes denkt nach … 12 s“ until the reply comes — drawn as Markdown, its choices as chips
 * (a tap says that choice), Homes' line when it broke off — or the reason in plain German with „Nochmal senden“.
 * What Home Assistant switched at once (field report 2026-12-07: „noch etwas viel Zeit die weiter gedacht wird, nachdem es
 * schon passiert ist“) is „✓ Erledigt: Licht ausgeschaltet“, nothing thinks on, and the sheet closes by itself after
 * [ZU_MS]. „Antworten“ closes it and listens again; „Schließen“ closes it.
 *
 * A followed turn (owner 2026-12-07, 23:40: „Aber auch eine gewisse Transparenz zum User hilft.“) shows where it is
 * under the seconds: the step now with its count, the steps before it behind „Letzte Schritte“, and past half a minute
 * Homes' sentence that the app may be left ([laeuft]).
 */
class SprechenBlatt(private val a: ComponentActivity, private val sprechen: Sprechen) {

    internal val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val frage = text(R.style.Text_Homes_Body)
    private val antwort = text(R.style.Text_Homes_Body).apply { movementMethod = LinkMovementMethod.getInstance(); setTextIsSelectable(true) }
    private val zeile = text(R.style.Text_Homes_Label)
    private val wahl = ChipGroup(dialog.context)
    private val nochmal = knopf(R.string.wort_nochmal_senden)
    private val browser = knopf(R.string.unterwegs_browser)
    private val schritt = text(R.style.Text_Homes_Body)
    private val letzte = knopf(R.string.sprechen_letzte_zu).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setOnClickListener { aufklappen(!offen) }
    }
    private val liste = text(R.style.Text_Homes_Label)
    private val lang = text(R.style.Text_Homes_Label)
    private var offen = false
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
        listOf(frage, antwort, zeile, schritt, letzte, liste, lang, wahl, browser, nochmal).forEach { v ->
            spalte.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = innen })
        }
        (frage.layoutParams as LinearLayout.LayoutParams).apply { width = ViewGroup.LayoutParams.WRAP_CONTENT; gravity = Gravity.END }
        val knoepfe = LinearLayout(a).apply { gravity = Gravity.END }
        knoepfe.addView(knopf(R.string.wort_schliessen).apply { setOnClickListener { dialog.dismiss() } })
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
        start = SystemClock.elapsedRealtime()
        laufendWeg()
        denkt()
        uhr.removeCallbacks(zu)
        if (!dialog.isShowing) dialog.show()
    }

    /** A followed turn running: its seconds as Homes counts them, the step now and its count, the last steps, „lang“. */
    fun laeuft(z: Zug) {
        val ab = SystemClock.elapsedRealtime() - z.sekunden * SEKUNDE_MS
        if (abs(ab - start) > SEKUNDE_MS) start = ab
        denkt()
        val jetzt = z.jetzt
        schritt.text = when {
            z.schritt > 0 && jetzt != null -> a.getString(R.string.sprechen_schritt, jetzt, z.schritt)
            z.schritt > 0 -> a.getString(R.string.sprechen_schritt_nur, z.schritt)
            else -> jetzt
        }
        schritt.isVisible = !schritt.text.isNullOrEmpty()
        liste.text = z.zuletzt.joinToString("\n") { "· $it" }
        letzte.isVisible = z.zuletzt.isNotEmpty()
        aufklappen(offen)
        lang.text = z.lang
        lang.isVisible = z.lang != null
    }

    /** „Letzte Schritte“ open or closed, at once. */
    private fun aufklappen(auf: Boolean) {
        offen = auf
        letzte.setText(if (auf) R.string.sprechen_letzte_auf else R.string.sprechen_letzte_zu)
        liste.isVisible = auf && letzte.isVisible
    }

    /** „… denkt nach“ with the seconds, ticking; nothing else asked of him. */
    private fun denkt() {
        nochmal.isVisible = false
        zeile.isVisible = true
        zeile.setTextColor(ContextCompat.getColor(a, R.color.gestaltung_muted))
        uhr.removeCallbacks(tick)
        tick.run()
    }

    /** The turn's own lines gone: it ended, or a new one starts. */
    private fun laufendWeg() {
        listOf(schritt, letzte, liste, lang, browser).forEach { it.isVisible = false }
    }

    /** The reply: Markdown, its choices, and Homes' line when it broke off; switched at once: „✓ Erledigt: …“, then it closes. */
    fun antwort(e: Erwiderung) {
        uhr.removeCallbacks(tick)
        laufendWeg()
        val text = if (e.erledigt) a.getString(R.string.sprechen_erledigt, e.antwort) else e.antwort
        antwort.text = Markdown.spans(text, ContextCompat.getColor(a, R.color.gestaltung_edge), a.resources.getDimensionPixelSize(R.dimen.space_md))
        antwort.isVisible = true
        zeile.text = e.hinweis
        zeile.isVisible = e.hinweis != null
        wahlZeigen(e.wahl)
        browser.isVisible = e.seite != null
        browser.setOnClickListener { a.startActivity(HomesPages.intent(a, HomesPages.item(e.seite))) }
        if (e.erledigt && e.wahl.isEmpty()) uhr.postDelayed(zu, ZU_MS)
    }

    /**
     * Not sent or not answered: why, in plain German, and the next step — „Nochmal senden“, or [knopf] doing [wieder]
     * (a turn Homes could not be asked about: „Nachsehen“).
     */
    fun nein(text: String, warum: String, knopf: Int = R.string.wort_nochmal_senden, wieder: () -> Unit = { sprechen.weiter(text, this) }) {
        uhr.removeCallbacks(tick)
        laufendWeg()
        frage.text = text
        zeile.text = warum
        zeile.isVisible = true
        zeile.setTextColor(ContextCompat.getColor(a, R.color.gestaltung_bad))
        nochmal.setText(knopf)
        nochmal.isVisible = true
        nochmal.setOnClickListener { wieder() }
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
