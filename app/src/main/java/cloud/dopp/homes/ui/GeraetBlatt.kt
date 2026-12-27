package cloud.dopp.homes.ui

import android.app.Activity
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Einstellung
import cloud.dopp.homes.data.Geraet
import cloud.dopp.homes.data.Pflegeteil
import cloud.dopp.homes.data.Saugerblatt
import cloud.dopp.homes.unterwegs.Finger
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Unterwegs
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlin.concurrent.thread

/**
 * A device's sheet (owner 2026-12-27: „Alles auf dem Handy“; first the robot vacuum's, 2026-12-15): its state, room, since
 * when, what can be set and the automations that use it, as Homes' `/napi/geraet` says them. A vacuum's has more:
 * its words, Saugen, Pause, Zur Station and Finden, this run, the mop, the care bars („bald tauschen“
 * under 15 %), the last run, its map ([SaugerKarte], owner 2026-12-16: under its buttons, as on the page's „Jetzt“),
 * and the automations that use it, each with its switch. While it cleans or drives home the sheet asks Homes every 5 s
 * whether the map has a new picture, and only then loads it ([nachsehen]); the rest is redrawn as before.
 *
 * Every tap answers at once: a button reads „startet …“ and waits until Homes' fresh state redraws the
 * sheet ([refresh], after the device receiver's call; its toast says a failure), at most a minute; an
 * automation's switch reads „schaltet …“, and a refusal or no answer puts it back and says why in the
 * sheet. Homes not answering is a sentence and the way to the page on Homes.
 *
 * A care part Homes can reset has „Gewechselt“ (owner 2026-12-16): its one question in the app's dialog,
 * then „setzt zurück …“; done, the part says it is set to 100 % shortly (the robot reports it when it
 * next reports), until Homes' sheet shows it so; refused or too slow, a sentence under the bars.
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
    private val rufen: (entityId: String, service: String) -> Boolean = { id, service ->
        Unterwegs.gerufen(activity, card.entityId) { ApiClient(activity.applicationContext).call(id, service, wer = Finger.Wer(card.name)) }
    },
    /** A call with data (the joystick's move) through `/napi/ha/call`; off the main thread. */
    private val rufenMit: (entityId: String, service: String, data: org.json.JSONObject) -> Boolean = { id, service, data ->
        Unterwegs.gerufen(activity, card.entityId) { ApiClient(activity.applicationContext).call(id, service, data = data, wer = Finger.Wer(card.name)) }
    },
) {
    val entityId: String = card.entityId

    /** One control of any other device, the same way: a lamp's level, a blind's Hoch; null: a lock's own question. */
    var steuern: (DeviceControls.Button?) -> Unit = {}

    /** The one question before a care part is reset (the app's one dialog); [ja] on its yes. */
    var fragen: (titel: String, frage: String, ja: () -> Unit) -> Unit = { titel, frage, ja ->
        ActionDialog.show(activity, titel, frage, ActionSheet(listOf(ActionItem(R.string.sauger_gewechselt_ja, ActionTone.PRIMARY))), { ja() }, {}, paintScrim = false)
    }
    /** The map's picture at its stand (`/napi/geraet/karte`); off the main thread. */
    var karteHolen: (entityId: String, stand: String) -> ApiClient.Karte = { id, v -> ApiClient(activity.applicationContext).saugerKarte(id, v) }
    val dialog = BottomSheetDialog(activity, R.style.Theme_Homes_Sheet)

    private val ctx = dialog.context
    private val inhalt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val gap = ctx.resources.getDimensionPixelSize(R.dimen.space_xs)

    private var regler: Regler? = null
    private var reglerAnsicht: View? = null

    /** The settings whose call runs, and the last refusal's sentence. */
    private val stellt = mutableSetOf<String>()
    private var einstFehler: String? = null
    private val einstellungen = GeraetEinstellungen(ctx, gap, ::add, ::stellen)
    private val karte = SaugerKarte(activity, ctx, { id, v -> karteHolen(id, v) }) {
        blatt?.sauger?.karteSeite?.let { openHomes(cloud.dopp.homes.widget.HomesPages.item(it)) }
    }

    /** While it cleans or drives home: the sheet read again, for a new picture of the map only. */
    private val nachsehen = Runnable { nachlesen(still = true) }

    /** The joystick's line, kept across a redraw. */
    private var fahrText = ""
    private var fahrFehler = false
    private var fahrStand: TextView? = null

    private val fahrer = GeraetFahren(
        { service, data -> rufenMit(entityId, service, data) },
        { t, bad ->
            fahrText = t
            fahrFehler = bad
            fahrStand?.let { zeigeStand(it) }
        },
        GeraetFahren.Worte(
            mapOf(
                GeraetFahren.VOR to ctx.getString(R.string.sauger_faehrt_vor), GeraetFahren.ZURUECK to ctx.getString(R.string.sauger_faehrt_zurueck),
                GeraetFahren.LINKS to ctx.getString(R.string.sauger_dreht_links), GeraetFahren.RECHTS to ctx.getString(R.string.sauger_dreht_rechts),
            ),
            ctx.getString(R.string.sauger_haelt_an), ctx.getString(R.string.sauger_steht), ctx.getString(R.string.sauger_fahren_fehler, card.name),
        ),
    )


    /** The vacuum's service whose call runs now; null while none does. */
    private var laeuft: String? = null

    /** The automations whose switch runs now, and the sentence of the last one that failed. */
    private val schaltet = mutableSetOf<String>()
    private var fehler: String? = null
    private var blatt: Geraet? = null

    /** The care part whose reset runs, those reset that Homes does not show at 100 % yet, the last failure's sentence. */
    private var wechselt: String? = null
    private val gewechselt = mutableSetOf<String>()
    private var pflegeFehler: String? = null

    init {
        val pad = ctx.resources.getDimensionPixelSize(R.dimen.space_lg)
        inhalt.setPadding(pad, pad, pad, pad)
        inhalt.clipChildren = false // the slider's round end stands over the edge
        inhalt.clipToPadding = false
        dialog.setContentView(ScrollView(ctx).apply { addView(inhalt) })
        dialog.setCanceledOnTouchOutside(true)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        inhalt.viewTreeObserver.addOnWindowFocusChangeListener { fokus -> if (!fokus) fahrer.loslassen() } // hidden, the shade: it stops
        zeichnen()
    }

    fun show() {
        dialog.show()
        refresh()
    }

    /** Read the sheet again: after a call, or when the screen read the favourites anew. */
    fun refresh() = nachlesen(still = false)

    /** [still]: only the map follows (a typed number or a pressed button is not redrawn away every 5 s). */
    private fun nachlesen(still: Boolean) {
        thread {
            val g = runCatching { lesen(entityId) }.getOrNull()
            activity.runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                if (g != null) blatt = g
                if (still) {
                    g?.sauger?.let { karte.fuer(entityId, g.card.name, it.karteStand) }
                } else {
                    laeuft = null
                    if (fahrer.act == null) zeichnen(gelesen = g != null) // a held key is not taken away under the finger
                }
                inhalt.removeCallbacks(nachsehen)
                if (blatt?.card?.state in FAEHRT && blatt?.sauger?.karteStand != null) inhalt.postDelayed(nachsehen, KARTE_ALLE_MS)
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
                if (DeviceControls.of(g.card).slider == null) { // its level says it large
                    text(if (GeraetWorte.stumm(g.card)) GeraetWorte.stummText(ctx, g.card) else StartDevices.stateText(g.card), R.style.Text_Homes_Headline)
                }
                if (g.sauger == null) bedienen(g.card) else sauger(g.card, g.sauger)
                g.angaben.forEach { (titel, was) ->
                    text("$titel: $was", R.style.Text_Homes_Label)
                }
                einstellungen.zeigen(if (GeraetWorte.stumm(g.card)) emptyList() else g.einstellungen, stellt, einstFehler) // none a silent robot would ignore
                automationen(g)
            }
        }
        knopf(ctx.getString(R.string.geraet_fertig)) { dialog.dismiss() }
    }

    /** What the device can do now, as its tile and its page: on or off, its buttons, its level and colours, a lock's question. */
    private fun bedienen(c: Card) {
        when {
            c.domain == "lock" -> knopf(ctx.getString(R.string.geraet_schloss)) { steuern(null) }
            c.domain in SCHALTBAR && (c.state == "on" || c.state == "off") ->
                schalter(c, if (c.state == "on") "turn_off" else "turn_on")
        }
        val k = DeviceControls.of(c)
        val knoepfe = DeviceControls.coverButtons(c).ifEmpty { k.buttons }
        if (knoepfe.isNotEmpty()) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            knoepfe.forEachIndexed { i, b ->
                row.addView(step(b.label) { steuern(b) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = gap })
            }
            add(row)
        }
        val stufe = k.slider ?: return
        val r = regler?.also { it.refresh(stufe) }
        if (r == null) {
            val v = LayoutInflater.from(ctx).inflate(R.layout.sheet_regler, inhalt, false)
            regler = Regler(v, c.name, stufe, { service, data -> steuern(DeviceControls.Button("", service, data)) })
            reglerAnsicht = v
        }
        reglerAnsicht?.let(::add)
    }

    /** „Einschalten“ or „Ausschalten“: „schaltet …“ until Homes' fresh state redraws it. */
    private fun schalter(c: Card, wie: String) {
        val dienst = "${c.domain}.$wie"
        val b = step(ctx.getString(if (laeuft == dienst) R.string.home_device_switching else if (wie == "turn_on") R.string.geraet_an else R.string.geraet_aus)) {
            laeuft = dienst
            zeichnen()
            steuern(DeviceControls.Button("", dienst))
            inhalt.postDelayed({ if (laeuft == dienst) refresh() }, LAEUFT_HOECHSTENS_MS)
        }
        b.isEnabled = laeuft == null
        add(b)
    }

    private fun nichtGelesen() {
        text(ctx.getString(R.string.geraet_nicht_gelesen), R.style.Text_Homes_Body)
        knopf(ctx.getString(R.string.geraet_auf_homes)) { openHomes(cloud.dopp.homes.widget.HomesPages.item(card.page)) }
    }

    private fun sauger(c: Card, blatt: Saugerblatt) {
        val stumm = GeraetWorte.stumm(c) // says nothing (owner 2026-12-17): as out of reach, its last word no news
        val s = if (stumm) blatt.copy(erreichbar = false, flaecheText = null, dauerText = null, mopp = null) else blatt
        when {
            stumm && c.state != "unavailable" && c.state != "unknown" -> text(ctx.getString(R.string.sauger_stumm_hinweis, c.name), R.style.Text_Homes_Body)
            !s.erreichbar -> text(ctx.getString(R.string.sauger_nicht_erreichbar), R.style.Text_Homes_Body)
        }
        if (s.erreichbar) tasten(c)
        karte.fuer(entityId, c.name, s.karteStand)
        add(karte.ansicht)
        if (s.erreichbar) fahren(c)
        raeume(c, s)
        zeile(s.flaecheText, R.string.sauger_flaeche)
        zeile(s.dauerText, R.string.sauger_dauer)
        zeile(s.mopp, R.string.sauger_mopp)
        if (s.pflege.isNotEmpty()) {
            titel(R.string.sauger_pflege)
            s.pflege.forEach { t -> teil(c, t, s.erreichbar) }
            pflegeFehler?.let { text(it, R.style.Text_Homes_Body).setTextColor(ctx.getColor(R.color.gestaltung_bad)) }
        }
        s.letzteMs?.let { ms ->
            titel(R.string.sauger_letzte)
            text(listOfNotNull(GeraetWorte.wann(ms, System.currentTimeMillis()), s.letzteWie).joinToString(" · "), R.style.Text_Homes_Body)
        }
        s.hauskarte?.let { seite -> knopf(ctx.getString(R.string.sauger_hauskarte)) { openHomes(cloud.dopp.homes.widget.HomesPages.item(seite)) } }
    }

    private fun zeigeStand(t: TextView) {
        t.text = fahrText
        t.setTextColor(ctx.getColor(if (fahrFehler) R.color.gestaltung_bad else R.color.gestaltung_muted))
    }

    /**
     * Fahren: the arrows and Stopp, held to drive ([GeraetFahren]). A key taken away while held (the sheet
     * redrawn, closed) or the window losing focus (the app hidden, the shade pulled) stops it.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility") // a screen reader's tap drives one step and stops: performClick below
    private fun fahren(c: Card) {
        titel(R.string.sauger_fahren)
        text(ctx.getString(R.string.sauger_fahren_hinweis, c.name), R.style.Text_Homes_Label)
        val namen = mapOf(
            GeraetFahren.VOR to R.string.sauger_vor, GeraetFahren.LINKS to R.string.sauger_links, GeraetFahren.STOP to R.string.sauger_stopp,
            GeraetFahren.RECHTS to R.string.sauger_rechts, GeraetFahren.ZURUECK to R.string.sauger_zurueck,
        )
        val reihen = listOf(listOf(null, GeraetFahren.VOR, null), listOf(GeraetFahren.LINKS, GeraetFahren.STOP, GeraetFahren.RECHTS), listOf(null, GeraetFahren.ZURUECK, null))
        val pfeile = GeraetFahren.TASTEN.toMap()
        reihen.forEach { reihe ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            reihe.forEachIndexed { i, act ->
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = gap }
                if (act == null) {
                    row.addView(android.widget.Space(ctx), lp)
                    return@forEachIndexed
                }
                val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
                b.text = pfeile[act].orEmpty().ifEmpty { ctx.getString(R.string.sauger_stopp) }
                b.contentDescription = ctx.getString(namen.getValue(act))
                b.isPressed = fahrer.act == act
                b.setOnTouchListener { v, e -> taste(v, e, act) }
                b.setOnClickListener { if (fahrer.act == null) { fahrer.druecken(act); fahrer.loslassen() } } // a screen reader's tap
                b.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) = Unit
                        override fun onViewDetachedFromWindow(v: View) { if (fahrer.act == act) fahrer.loslassen() }
                    },
                )
                row.addView(b, lp)
            }
            add(row)
        }
        fahrStand = text(fahrText, R.style.Text_Homes_Body).also { zeigeStand(it) }
    }

    private fun taste(v: View, e: android.view.MotionEvent, act: String): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                v.parent?.requestDisallowInterceptTouchEvent(true) // the sheet does not take the finger away
                v.isPressed = true
                fahrer.druecken(act)
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                if (act != GeraetFahren.STOP) fahrer.loslassen()
            }
        }
        return true
    }

    /** „Nur einen Raum saugen“: a button per room of HA's mapping (vacuum.clean_area), or why there is none. */
    private fun raeume(c: Card, s: Saugerblatt) {
        titel(R.string.sauger_raeume)
        when {
            !s.kannRaeume -> text(ctx.getString(R.string.sauger_raeume_kann_nicht, c.name), R.style.Text_Homes_Body)
            s.raeume.isEmpty() -> text(ctx.getString(R.string.sauger_raeume_ohne, c.name), R.style.Text_Homes_Body)
            s.erreichbar -> s.raeume.forEach { r ->
                val service = "vacuum.clean_area#" + r.areaId
                val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
                b.text = if (laeuft == service) ctx.getString(R.string.sauger_startet) else ctx.getString(R.string.sauger_raum_nur, r.name)
                b.isEnabled = laeuft == null
                b.setOnClickListener { druecken(service) }
                add(b)
            }
        }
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
        send(service) // „vacuum.clean_area#<area>“ for one room
        // no endless „startet …“: should no fresh state come, the buttons answer again after the call's longest wait
        inhalt.postDelayed({ if (laeuft == service) refresh() }, LAEUFT_HOECHSTENS_MS)
    }

    /** One care part: its bar, then „Gewechselt“, or „setzt zurück …“, or that it is set to 100 % shortly. */
    private fun teil(c: Card, t: Pflegeteil, erreichbar: Boolean) {
        val typ = t.typ
        if (typ != null && t.prozent >= VOLL) gewechselt -= typ // Homes shows it: done
        val frage = t.frage
        val gleich = typ != null && typ in gewechselt
        balken(t.name, t.prozent, t.bald && !gleich, if (gleich) ctx.getString(R.string.sauger_gewechselt_worte) else null)
        if (gleich) {
            text(ctx.getString(R.string.sauger_gewechselt_gleich, c.name), R.style.Text_Homes_Label)
        } else if (typ != null && frage != null && erreichbar) {
            val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
            b.text = ctx.getString(if (wechselt == typ) R.string.sauger_setzt_zurueck else R.string.sauger_gewechselt)
            b.isEnabled = wechselt == null
            b.contentDescription = t.name + ": " + ctx.getString(R.string.sauger_gewechselt)
            b.setOnClickListener { fragen(t.name, frage) { zuruecksetzen(c, t, typ) } }
            add(b)
        }
    }

    /** The reset: „setzt zurück …“ at once; done, marked until Homes shows 100 %; refused or too slow, said. */
    private fun zuruecksetzen(c: Card, t: Pflegeteil, typ: String) {
        if (wechselt != null) return
        wechselt = typ
        pflegeFehler = null
        zeichnen()
        thread {
            val r = runCatching { rufenMit(entityId, "vacuum.send_command", t.zuruecksetzen()) }
            activity.runOnUiThread {
                wechselt = null
                when {
                    r.getOrNull() == true -> gewechselt += typ
                    r.exceptionOrNull() is java.io.InterruptedIOException -> pflegeFehler = ctx.getString(R.string.sauger_gewechselt_zu_lange, c.name)
                    else -> pflegeFehler = ctx.getString(R.string.sauger_gewechselt_fehler, c.name)
                }
                zeichnen()
                if (r.getOrNull() == true) refresh()
            }
        }
    }

    private fun balken(name: String, prozent: Int, bald: Boolean, statt: String? = null) {
        val worte = statt ?: if (bald) ctx.getString(R.string.sauger_bald_tauschen, prozent) else "$prozent %"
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
        g.automationen.forEach { a -> add(AutomationZeile.zeile(ctx, a, a.entityId in schaltet) { an -> schalten(a, an) }) }
        fehler?.let { text(it, R.style.Text_Homes_Body).setTextColor(ctx.getColor(R.color.gestaltung_bad)) }
    }

    /**
     * One setting set: „stellt …“ at once; done, Homes' fresh sheet shows the new one; refused or no answer,
     * it stays as it was and the sheet says why. A number outside its range is said before anything is sent.
     */
    private fun stellen(e: Einstellung, neu: String?) {
        val daten = neu?.let { e.datenFuer(it) }
        if (neu != null && daten == null) {
            einstFehler = ctx.getString(R.string.einst_ungueltig, e.name, zahlText(e.min), zahlText(e.max))
            zeichnen()
            return
        }
        stellt += e.entityId
        einstFehler = null
        zeichnen()
        thread {
            val ok = runCatching { if (daten == null) rufen(e.entityId, e.dienst) else rufenMit(e.entityId, e.dienst, daten) }.getOrDefault(false)
            activity.runOnUiThread {
                stellt -= e.entityId
                if (!ok) einstFehler = ctx.getString(R.string.einst_fehler, e.name)
                // done: it shows the new one until Homes' fresh sheet says the same
                val jetzt = neu ?: if (e.wert == "on") "off" else "on"
                if (ok) blatt = blatt?.let { g -> g.copy(einstellungen = g.einstellungen.map { if (it.entityId == e.entityId) it.nun(jetzt) else it }) }
                zeichnen()
                if (ok) refresh()
            }
        }
    }

    private fun zahlText(x: Double) = if (x == Math.floor(x)) x.toLong().toString() else x.toString()

    /** automation.turn_on / turn_off: „schaltet …“ at once; done, Homes' fresh sheet; refused or no answer, back and said. */
    private fun schalten(a: Automation, an: Boolean) {
        schaltet += a.entityId
        fehler = null
        zeichnen()
        thread {
            val ok = runCatching { rufen(a.entityId, AutomationZeile.dienst(an)) }.getOrDefault(false)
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

    private fun step(label: String, tun: () -> Unit) = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0).apply {
        text = label
        setOnClickListener { tun() }
    }

    private fun knopf(label: String, tun: () -> Unit) = add(step(label, tun))

    private fun add(v: View) {
        inhalt.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap })
    }

    companion object {
        private const val LAEUFT_HOECHSTENS_MS = 60_000L
        private const val VOLL = 100
        private val SCHALTBAR = setOf("light", "switch")

        /** How often an open sheet asks for a new picture of the map while it cleans or drives home (the page's 5 s). */
        internal const val KARTE_ALLE_MS = 5_000L
        private val FAEHRT = setOf("cleaning", "returning")
    }
}
