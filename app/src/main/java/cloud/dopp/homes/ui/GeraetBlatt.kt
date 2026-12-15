package cloud.dopp.homes.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Geraet
import cloud.dopp.homes.data.Saugerblatt
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlin.concurrent.thread

/**
 * A robot vacuum's sheet (owner 2026-12-15: the app's tile and device sheet as on the web), opened by a long
 * press on its tile; Homes' `/napi/geraet` fills it, the same parts as its page `/raeume/<vacuum>`:
 * its words, Saugen, Pause, Zur Station and Finden, this run, the mop, the care bars („bald tauschen“
 * under 15 %), the last run, the map on Homes (it is SVG, which the app does not draw), and the
 * automations that use it, each with its switch.
 *
 * Every tap answers at once: a button reads „startet …“ and waits until Homes' fresh state redraws the
 * sheet ([refresh], after the device receiver's call; its toast says a failure), at most a minute; an
 * automation's switch reads „schaltet …“, and a refusal or no answer puts it back and says why in the
 * sheet. Homes not answering is a sentence and the way to the page on Homes.
 */
class GeraetBlatt(
    private val activity: Activity,
    private val card: Card,
    /** One vacuum service through the device receiver, so Homes' rule decides it and a failure is said. */
    private val send: (service: String) -> Unit,
    private val openHomes: (String) -> Unit,
    /** Homes' sheet of [entityId] (`/napi/geraet`), null when Homes does not answer; off the main thread. */
    private val lesen: (String) -> Geraet? = { ApiClient(activity.applicationContext).geraet(it) },
    /** One automation's switch through `/napi/ha/call`: did Homes do it? Off the main thread. */
    private val rufen: (entityId: String, service: String) -> Boolean = { id, service -> ApiClient(activity.applicationContext).call(id, service) },
) {
    val entityId: String = card.entityId
    val dialog = BottomSheetDialog(activity, R.style.Theme_Homes_Sheet)

    private val ctx = dialog.context
    private val inhalt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val gap = ctx.resources.getDimensionPixelSize(R.dimen.space_xs)

    /** The vacuum's service whose call runs now; null while none does. */
    private var laeuft: String? = null

    /** The automations whose switch runs now, and the sentence of the last one that failed. */
    private val schaltet = mutableSetOf<String>()
    private var fehler: String? = null
    private var blatt: Geraet? = null

    init {
        val pad = ctx.resources.getDimensionPixelSize(R.dimen.space_lg)
        inhalt.setPadding(pad, pad, pad, pad)
        dialog.setContentView(ScrollView(ctx).apply { addView(inhalt) })
        dialog.setCanceledOnTouchOutside(true)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        zeichnen()
    }

    fun show() {
        dialog.show()
        refresh()
    }

    /** Read the sheet again: after a call, or when the screen read the favourites anew. */
    fun refresh() {
        thread {
            val g = runCatching { lesen(entityId) }.getOrNull()
            activity.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                laeuft = null
                if (g != null) blatt = g
                zeichnen(gelesen = g != null)
            }
        }
    }

    private fun zeichnen(gelesen: Boolean = true) {
        inhalt.removeAllViews()
        val g = blatt
        text(g?.card?.name ?: card.name, R.style.Text_Homes_Title)
        when {
            g == null && gelesen -> text(ctx.getString(R.string.geraet_laedt), R.style.Text_Homes_Body)
            g == null -> nichtGelesen()
            else -> {
                text(StartDevices.stateText(g.card), R.style.Text_Homes_Headline)
                g.sauger?.let { sauger(g.card, it) }
                automationen(g)
            }
        }
        knopf(ctx.getString(R.string.geraet_fertig)) { dialog.dismiss() }
    }

    private fun nichtGelesen() {
        text(ctx.getString(R.string.geraet_nicht_gelesen), R.style.Text_Homes_Body)
        knopf(ctx.getString(R.string.geraet_auf_homes)) { openHomes(cloud.dopp.homes.widget.HomesPages.item(card.page)) }
    }

    private fun sauger(c: Card, s: Saugerblatt) {
        if (!s.erreichbar) text(ctx.getString(R.string.sauger_nicht_erreichbar), R.style.Text_Homes_Body)
        if (s.erreichbar) tasten(c)
        zeile(s.flaecheText, R.string.sauger_flaeche)
        zeile(s.dauerText, R.string.sauger_dauer)
        zeile(s.mopp, R.string.sauger_mopp)
        if (s.pflege.isNotEmpty()) {
            titel(R.string.sauger_pflege)
            s.pflege.forEach { t -> balken(t.name, t.prozent, t.bald) }
        }
        s.letzteMs?.let { ms ->
            titel(R.string.sauger_letzte)
            text(listOfNotNull(GeraetWorte.wann(ms, System.currentTimeMillis()), s.letzteWie).joinToString(" · "), R.style.Text_Homes_Body)
        }
        s.karteSeite?.let { seite -> knopf(ctx.getString(R.string.sauger_karte)) { openHomes(cloud.dopp.homes.widget.HomesPages.item(seite)) } }
    }

    /** Saugen, Pause, Zur Station, Finden: two a row, each one call; the pressed one says what runs. */
    private fun tasten(c: Card) {
        GeraetWorte.TASTEN.chunked(2).forEach { reihe ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            reihe.forEachIndexed { i, t ->
                val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
                b.text = ctx.getString(if (laeuft == t.service) t.laeuft else t.label)
                b.isEnabled = laeuft == null
                b.contentDescription = "${c.name}: ${ctx.getString(t.label)}"
                b.setOnClickListener { druecken(t.service) }
                row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = gap })
            }
            add(row)
        }
    }

    private fun druecken(service: String) {
        if (laeuft != null) return
        laeuft = service
        zeichnen()
        send(service)
        // no endless „startet …“: should no fresh state come, the buttons answer again after the call's longest wait
        inhalt.postDelayed({ if (laeuft == service) refresh() }, LAEUFT_HOECHSTENS_MS)
    }

    private fun balken(name: String, prozent: Int, bald: Boolean) {
        val worte = if (bald) ctx.getString(R.string.sauger_bald_tauschen, prozent) else "$prozent %"
        val t = text("$name · $worte", R.style.Text_Homes_Body)
        if (bald) t.setTextColor(ctx.getColor(R.color.gestaltung_bad))
        val bar = LinearProgressIndicator(ctx).apply {
            max = 100
            progress = prozent
            setIndicatorColor(ctx.getColor(if (bald) R.color.gestaltung_bad else R.color.gestaltung_ok))
            trackColor = ctx.getColor(R.color.gestaltung_line)
            contentDescription = ctx.getString(R.string.sauger_pflege_teil, name, prozent)
        }
        add(bar)
    }

    private fun automationen(g: Geraet) {
        titel(R.string.auto_titel)
        g.automationenFehlt?.let { text(it, R.style.Text_Homes_Body) }
        if (g.automationen.isEmpty() && g.automationenFehlt == null) text(ctx.getString(R.string.auto_keine), R.style.Text_Homes_Body)
        g.automationen.forEach { automation(it) }
        fehler?.let { text(it, R.style.Text_Homes_Body).setTextColor(ctx.getColor(R.color.gestaltung_bad)) }
    }

    private fun automation(a: Automation) {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val worte = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        worte.addView(TextView(ctx, null, 0, R.style.Text_Homes_Body).apply { text = a.name })
        val detail = if (a.entityId in schaltet) ctx.getString(R.string.auto_schaltet) else GeraetWorte.detail(ctx, a, System.currentTimeMillis())
        worte.addView(TextView(ctx, null, 0, R.style.Text_Homes_Label).apply { text = detail })
        row.addView(worte, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!a.weg) {
            val sw = SwitchCompat(ctx)
            sw.isChecked = a.an
            sw.isEnabled = a.entityId !in schaltet
            sw.contentDescription = a.name
            sw.thumbTintList = ColorStateList.valueOf(ctx.getColor(R.color.gestaltung_ink))
            sw.setOnCheckedChangeListener { _, an -> schalten(a, an) }
            row.addView(sw)
        }
        add(row)
    }

    /** automation.turn_on / turn_off: „schaltet …“ at once; done, Homes' fresh sheet; refused or no answer, back and said. */
    private fun schalten(a: Automation, an: Boolean) {
        schaltet += a.entityId
        fehler = null
        zeichnen()
        thread {
            val ok = runCatching { rufen(a.entityId, if (an) "automation.turn_on" else "automation.turn_off") }.getOrDefault(false)
            activity.runOnUiThread {
                schaltet -= a.entityId
                if (!ok) fehler = ctx.getString(R.string.auto_fehlgeschlagen, a.name)
                // done: the switch stays where it was put until Homes' fresh sheet says the same
                if (ok) blatt = blatt?.let { g -> g.copy(automationen = g.automationen.map { if (it.entityId == a.entityId) it.copy(an = an) else it }) }
                zeichnen()
                if (ok) refresh()
            }
        }
    }

    private fun zeile(wert: String?, label: Int) {
        wert ?: return
        text(wert, R.style.Text_Homes_Body)
        text(ctx.getString(label), R.style.Text_Homes_Label)
    }

    private fun titel(res: Int) = text(ctx.getString(res), R.style.Text_Homes_Title).also {
        (it.layoutParams as LinearLayout.LayoutParams).topMargin = gap * 3
    }

    private fun text(s: String, style: Int): TextView = TextView(ctx, null, 0, style).apply { text = s }.also { add(it) }

    private fun knopf(label: String, tun: () -> Unit) {
        val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
        b.text = label
        b.setOnClickListener { tun() }
        add(b)
    }

    private fun add(v: View) {
        inhalt.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap })
    }

    private companion object {
        const val LAEUFT_HOECHSTENS_MS = 60_000L
    }
}
