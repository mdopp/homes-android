package cloud.dopp.homes.anzeige

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * The display's one page, built like the Kobo's (owner 2026-12-29: „Können wir Tablet und Kobo nicht näher zusammen bringen“): the
 * clock, four tabs always in the same place, the part one of them opens ([KuecheMenue]), and beside it where it lies, below it
 * where it stands, what is always in sight: weather, timers, the list, the power.
 */
class KuecheBild(
    private val a: KuecheActivity,
    private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit,
    private val abmelden: () -> Unit,
    holen: (Holt) -> Unit,
) {
    val wurzel: View = a.layoutInflater.inflate(R.layout.kueche, FrameLayout(a), false)
    /** „Version … ist da · Aktualisieren“ (owner 2026-12-28: „Dann sollte ein Hinweis auf dem Display stehen“): only a tap installs. */
    val neu: TextView = wurzel.findViewById(R.id.kueche_neu)
    var licht = Licht.HELL
        private set
    internal val breit = a.resources.configuration.screenWidthDp >= BREIT
    /** It lies: what is always in sight stands on the right, the shopping list with it. */
    internal val quer = a.resources.configuration.screenWidthDp >= QUER
    private val schrift = a.resources.configuration.fontScale.coerceAtLeast(1f)
    private var zeilen = 0
    internal var gezeichnet: Lage? = null
        private set
    private var waehlt = false
    val menue = KuecheMenue(a, this, tun, holen)
    val hoeren = KuecheHoeren(a, this, tun)
    private val weg = HashSet<String>() // ticked off here, until Homes says the same

    init {
        v<LinearLayout>(R.id.kueche_mitte).orientation = if (quer) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (!quer) {
            v<View>(R.id.kueche_links).layoutParams = LinearLayout.LayoutParams(VOLL, 0, 1f)
            v<View>(R.id.kueche_rechts).layoutParams = LinearLayout.LayoutParams(VOLL, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        v<View>(R.id.kueche_dazu).isVisible = quer
        grund(R.id.kueche_strom, R.color.gestaltung_homes)
        v<View>(R.id.kueche_raum).setOnClickListener { raeume(!waehlt) }
        v<TextView>(R.id.kueche_uhr).setTextSize(TypedValue.COMPLEX_UNIT_PX, a.resources.getDimension(R.dimen.kueche_uhr) / schrift) // large as it is
    }

    internal fun <T : View> v(id: Int): T = wurzel.findViewById(id)
    internal fun text(id: Int, wort: CharSequence?) = v<TextView>(id).let {
        it.isVisible = !wort.isNullOrEmpty()
        if (it.text.toString() != wort?.toString()) it.text = wort
    }

    private fun grund(id: Int, @ColorRes farbe: Int) = grund(v<View>(id), farbe)

    internal fun grund(v: View, @ColorRes farbe: Int) {
        val f = a.getColor(farbe)
        v.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(ColorUtils.setAlphaComponent(f, STARK), ColorUtils.setAlphaComponent(f, SCHWACH))).apply {
            cornerRadius = a.resources.getDimension(R.dimen.space_md)
        }
    }

    fun zurueck() = if (menue.offen) menue.zurueck() else raeume(false)

    /** Whether Homes answered: if not, [satz] stands there, and the page as it was last. */
    fun stand(gut: Boolean, satz: String) = text(R.id.kueche_satz, satz.takeIf { !gut })

    fun zeichnen(l: Lage?, timer: List<Lage.Timer>, neu: Licht) {
        licht = neu
        val jetzt = Date()
        val uhr = SimpleDateFormat("H:mm", Locale.GERMANY).format(jetzt)
        v<View>(R.id.kueche_nacht).isVisible = neu == Licht.NACHT
        text(R.id.kueche_nachtuhr, uhr)
        text(R.id.kueche_uhr, uhr)
        text(R.id.kueche_tag, SimpleDateFormat("EEEE, d. MMMM", Locale.GERMANY).format(jetzt))
        timer(timer)
        val platz = platz(timer.size)
        if (l == null || (l === gezeichnet && platz == zeilen)) return
        zeilen = platz
        gezeichnet = l
        val raum = l.raum ?: a.getString(R.string.anzeige_raum_waehlen)
        text(R.id.kueche_raum, raum)
        raeume(waehlt || l.raum == null)
        wetter(l)
        einkauf(l)
        strom(l.strom.takeIf { !quer || timer.size < VIELE })
        text(R.id.kueche_an, lichter(l.an))
        menue.zeichnen()
    }

    /** How many things of the list fit on the right: a running timer takes their place. */
    private fun platz(timer: Int): Int {
        val frei = a.resources.configuration.screenHeightDp - DRUMHERUM - schrift * WORTE - timer * (TIMER + schrift * TIMER_WORTE) + (if (timer < VIELE) 0 else STROM) - if (neu.isVisible) ZEILE else 0
        return (frei / maxOf(ZEILE.toFloat(), schrift * SATZ)).toInt().coerceIn(1, 12)
    }

    private fun wetter(l: Lage) {
        val w = l.wetter
        fun grad(n: Int?) = n?.let { a.getString(R.string.anzeige_grad, it).replace('-', '−') }
        v<View>(R.id.kueche_wetter).isVisible = w?.grad != null || l.drinnen != null
        text(R.id.wetter_grad, grad(w?.grad))
        text(R.id.wetter_wort, w?.wort)
        text(R.id.wetter_drinnen, grad(l.drinnen))
        v<View>(R.id.wetter_drin).isVisible = l.drinnen != null
        val zeichen = ZEICHEN[w?.art]
        v<ImageView>(R.id.wetter_zeichen).run {
            isVisible = zeichen != null
            if (zeichen != null) setImageResource(zeichen)
        }
    }

    /** Today and tomorrow in [g], each under its forecast. */
    internal fun termine(g: ViewGroup) {
        val l = gezeichnet ?: return
        tag(g, R.string.wort_heute, l.wetter?.heute, l.heute)
        if (l.fehlt("kalender")) leise(g, R.string.anzeige_kalender_fehlt) else if (l.heute.isEmpty()) leise(g, R.string.anzeige_heute_frei)
        if (l.morgen.isNotEmpty() || l.wetter?.morgen != null) tag(g, R.string.wort_morgen, l.wetter?.morgen, l.morgen)
    }

    private fun tag(g: ViewGroup, @StringRes wort: Int, wetter: String?, termine: List<Lage.Termin>) {
        leise(g, listOfNotNull(a.getString(wort), wetter).joinToString(" · "))
        termine.forEach { t ->
            val z = a.layoutInflater.inflate(R.layout.kueche_termin, g, false)
            z.findViewById<TextView>(R.id.termin_wann).text = t.wann.ifEmpty { a.getString(R.string.anzeige_ganztags) }
            z.findViewById<TextView>(R.id.termin_text).text = t.text
            g.addView(z)
        }
    }

    private fun lichter(an: List<String>) = if (an.isEmpty()) null else a.resources.getQuantityString(R.plurals.anzeige_lichter, an.size, an.size) + ": " + an.joinToString(", ")

    private fun einkauf(l: Lage) {
        weg.retainAll(l.einkauf.map { it.id }.toSet())
        val offen = l.einkauf.count { it.id !in weg }
        val wort = if (offen == 0) a.getString(R.string.anzeige_einkauf) else a.getString(R.string.anzeige_einkauf_zahl, offen)
        text(R.id.reiter_einkauf, wort)
        text(R.id.kueche_einkauf, wort)
        if (quer) liste(v(R.id.kueche_liste), zeilen)
    }

    /** The shopping list in [g], at most [zeilen] of it. */
    internal fun liste(g: ViewGroup, zeilen: Int) {
        val l = gezeichnet ?: return
        g.removeAllViews()
        val da = l.einkauf.filter { it.id !in weg }
        da.take(zeilen).forEach { d ->
            val z = a.layoutInflater.inflate(R.layout.kueche_ding, g, false) as TextView
            z.text = d.text
            z.setOnClickListener {
                weg += d.id
                einkauf(l)
                menue.zeichnen()
                tun("haken", d.id, null, null)
            }
            g.addView(z)
        }
        when {
            da.size > zeilen -> leise(g, a.resources.getQuantityString(R.plurals.anzeige_weitere, da.size - zeilen, da.size - zeilen))
            da.isEmpty() -> leise(g, if (l.fehlt("einkauf")) R.string.anzeige_einkauf_fehlt else R.string.anzeige_einkauf_leer)
        }
    }

    private fun strom(s: Lage.Strom?) {
        v<View>(R.id.kueche_strom).isVisible = s != null
        if (s == null) return
        kreis(R.id.strom_sonne, R.id.strom_sonne_teil, s.sonne?.let(::kw), R.color.energie_solar)
        kreis(R.id.strom_haus, R.id.strom_haus_teil, s.haus?.let(::kw), R.color.gestaltung_ink)
        kreis(R.id.strom_akku, R.id.strom_akku_teil, s.akku?.toInt()?.toString(), R.color.energie_akku)
        text(R.id.strom_netz, s.netz?.let { a.getString(if (it < 0) R.string.anzeige_ins_netz else R.string.anzeige_aus_netz, kw(abs(it))) })
    }

    private fun kw(w: Double) = "%.1f".format(Locale.GERMANY, w / TAUSEND)

    private fun kreis(id: Int, teil: Int, wert: String?, @ColorRes farbe: Int) {
        v<View>(teil).isVisible = wert != null
        v<TextView>(id).run {
            text = wert
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(a.resources.getDimensionPixelSize(R.dimen.kueche_ring), a.getColor(farbe))
            }
        }
    }

    // --- timers ------------------------------------------------------------

    private var timerIds = emptyList<Pair<String, Boolean>>()

    private fun timer(alle: List<Lage.Timer>) {
        val g = v<ViewGroup>(R.id.kueche_timer)
        val ids = alle.map { it.id to it.steht }
        if (ids != timerIds) {
            timerIds = ids
            g.removeAllViews()
            alle.forEach { neuerTimer(g, it) }
            g.isVisible = alle.isNotEmpty()
        }
        alle.zip(g.children.toList()).forEach { (t, k) ->
            val fertig = !t.steht && t.rest <= 0
            k.isActivated = fertig
            val name = t.name ?: a.getString(if (fertig) R.string.anzeige_fertig else R.string.anzeige_timer)
            k.findViewById<TextView>(R.id.timer_name).text = if (fertig && t.stimme) a.getString(R.string.anzeige_sag_stopp, name) else name
            k.findViewById<TextView>(R.id.timer_rest).text = Lage.uhr(if (fertig) -t.rest else t.rest)
            k.findViewById<View>(R.id.timer_pause).isVisible = !fertig
            k.findViewById<TextView>(R.id.timer_weg).setText(if (fertig) R.string.wort_aus_knopf else R.string.anzeige_weg)
        }
    }

    private fun neuerTimer(g: ViewGroup, t: Lage.Timer) {
        val k = a.layoutInflater.inflate(R.layout.kueche_timer, g, false)
        fun knopf(id: Int, was: String, sek: Int? = null) = k.findViewById<View>(id).setOnClickListener { tun(was, t.id, null, sek) }
        k.findViewById<TextView>(R.id.timer_pause).setText(if (t.steht) R.string.wort_weiter else R.string.wort_pause)
        knopf(R.id.timer_pause, if (t.steht) "weiter" else "pause")
        knopf(R.id.timer_mehr, "mehr", MINUTE)
        knopf(R.id.timer_weg, "weg")
        if (quer) k.layoutParams.width = VOLL
        g.addView(k)
    }

    /** One pill per length in [alle]: a tap starts a timer called [name]. */
    internal fun minuten(g: ViewGroup, alle: List<Int>, name: () -> String?, danach: () -> Unit) = alle.forEach { m ->
        pille(g, a.getString(R.string.wort_minuten, m)) {
            tun("timer", null, name(), m * MINUTE)
            danach()
        }
    }

    // --- the room ----------------------------------------------------------

    /** Where it stands: said once, changed by a tap on its name (owner 2026-12-28). */
    private fun raeume(offen: Boolean) {
        waehlt = offen || gezeichnet?.let { it.raum == null } == true
        v<View>(R.id.kueche_wahl).isVisible = waehlt
        v<View>(R.id.menue_inhalt).isVisible = !waehlt
        if (!waehlt) return
        val g = v<ViewGroup>(R.id.wahl_raeume)
        g.removeAllViews()
        gezeichnet?.raeume.orEmpty().forEach { r ->
            pille(g, r) {
                tun("raum", null, r, null)
                if (gezeichnet?.raum != null) raeume(false)
            }
        }
        v<View>(R.id.wahl_abmelden).setOnClickListener { abmelden() }
    }

    /** A tab was tapped: the question for the room goes, once it has one. */
    internal fun raumDa() {
        if (waehlt && gezeichnet?.raum != null) raeume(false)
    }

    internal fun pille(g: ViewGroup, wort: String, tap: (() -> Unit)?): TextView {
        val p = a.layoutInflater.inflate(R.layout.kueche_pille, g, false) as TextView
        p.text = wort
        if (tap != null) p.setOnClickListener { tap() } else p.minimumHeight = 0
        g.addView(p)
        return p
    }

    /** A row of a list one chooses from. */
    internal fun zeile(g: ViewGroup, wort: String, tap: () -> Unit) = (a.layoutInflater.inflate(R.layout.kueche_ding, g, false) as TextView).run {
        text = wort
        setCompoundDrawablesRelative(null, null, null, null)
        setOnClickListener { tap() }
        g.addView(this)
    }

    internal fun leise(g: ViewGroup, @StringRes wort: Int) = leise(g, a.getString(wort))
    internal fun leise(g: ViewGroup, wort: String): TextView {
        val t = a.layoutInflater.inflate(R.layout.kueche_leise, g, false) as TextView
        t.text = wort
        g.addView(t)
        return t
    }

    internal companion object {
        /** Home Assistant's conditions; one without a sign is said in words only. */
        val ZEICHEN = mapOf(
            "sunny" to R.drawable.ic_wetter_sonne, "clear-night" to R.drawable.ic_wetter_nacht, "partlycloudy" to R.drawable.ic_wetter_teils,
            "cloudy" to R.drawable.ic_wetter_wolke, "fog" to R.drawable.ic_wetter_nebel, "rainy" to R.drawable.ic_wetter_regen,
            "pouring" to R.drawable.ic_wetter_regen, "snowy" to R.drawable.ic_wetter_schnee, "snowy-rainy" to R.drawable.ic_wetter_schnee,
            "hail" to R.drawable.ic_wetter_schnee, "lightning" to R.drawable.ic_wetter_gewitter, "lightning-rainy" to R.drawable.ic_wetter_gewitter,
            "windy" to R.drawable.ic_wetter_wind, "windy-variant" to R.drawable.ic_wetter_wind,
        )
        const val VOLL = ViewGroup.LayoutParams.MATCH_PARENT
        const val BREIT = 700
        const val STARK = 0x4D
        const val SCHWACH = 0x1A
        const val QUER = 900
        const val ZEILE = 48 // dp
        const val SATZ = 35 // dp: a line of the list, written normally
        const val DRUMHERUM = 380 // dp: the clock, the power's rings, the space between
        const val WORTE = 190 // dp: the words around the list
        const val TIMER = 76 // dp: its buttons
        const val TIMER_WORTE = 42 // dp
        const val STROM = 170 // dp
        const val VIELE = 2 // timers at once: the power makes room for them
        const val MINUTE = 60
        const val TAUSEND = 1000
        val ALLE = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 25, 30, 40, 45, 60, 90, 120)
    }
}
