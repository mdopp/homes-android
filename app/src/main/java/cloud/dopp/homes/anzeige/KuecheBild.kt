package cloud.dopp.homes.anzeige

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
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

/** The display's one page (sketched 2026-12-28), beside each other where it is wide, below each other where it is narrow. */
class KuecheBild(
    private val a: KuecheActivity,
    private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit,
    private val abmelden: () -> Unit,
    rezepte: () -> Unit,
    hoeren: () -> Unit,
) {
    val wurzel: View = a.layoutInflater.inflate(R.layout.kueche, FrameLayout(a), false)
    /** „Version … ist da · Aktualisieren“ (owner 2026-12-28: „Dann sollte ein Hinweis auf dem Display stehen“): only a tap installs. */
    val neu: TextView = wurzel.findViewById(R.id.kueche_neu)
    var licht = Licht.HELL
        private set
    internal val breit = a.resources.configuration.screenWidthDp >= BREIT
    private val schrift = a.resources.configuration.fontScale.coerceAtLeast(1f)
    private var zeilen = 0
    private var gezeichnet: Lage? = null
    private var waehlt = false
    private var mehrZeiten = false
    /** What is behind „Menü“. */
    val menue = KuecheMenue(a, this, rezepte, hoeren)
    val hoeren = KuecheHoeren(a, this, tun)
    private val weg = HashSet<String>() // ticked off here, until Homes says the same

    init {
        listOf(R.id.kueche_oben, R.id.kueche_mitte, R.id.kueche_karten).forEach { id ->
            val g = v<LinearLayout>(id)
            g.orientation = if (breit) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (!breit) (v<View>(R.id.kueche_raum).layoutParams as LinearLayout.LayoutParams).gravity = Gravity.START
            if (!breit) g.children.forEach { it.layoutParams = LinearLayout.LayoutParams(VOLL, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = a.resources.getDimensionPixelSize(R.dimen.space_md) } }
        }
        grund(R.id.kueche_laeuft, R.color.bereich_hoeren)
        grund(R.id.kueche_strom, R.color.gestaltung_homes)
        grund(R.id.kueche_an, R.color.bereich_einkauf)
        v<View>(R.id.kueche_raum).setOnClickListener { raeume(!waehlt) }
        zeiten()
        v<TextView>(R.id.kueche_uhr).setTextSize(TypedValue.COMPLEX_UNIT_PX, a.resources.getDimension(R.dimen.kueche_uhr) / schrift) // large as it is
        v<View>(R.id.kueche_menue).setOnClickListener { menue.auf() }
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
        text(R.id.menue_uhr, uhr)
        text(R.id.kueche_tag, SimpleDateFormat("EEEE, d. MMMM", Locale.GERMANY).format(jetzt))
        timer(timer)
        val platz = platz(timer.isNotEmpty())
        if (l == null || (l === gezeichnet && platz == zeilen)) return
        zeilen = platz
        gezeichnet = l
        val raum = l.raum ?: a.getString(R.string.anzeige_raum_waehlen)
        text(R.id.kueche_raum, l.drinnen?.let { a.getString(R.string.anzeige_raum_grad, raum, it) } ?: raum)
        raeume(waehlt || l.raum == null)
        wetter(l.wetter)
        kalender(l)
        einkauf(l)
        hoeren.zeichnen(l)
        strom(l)
        geraete(l)
        menue.zeichnen()
    }

    /** How many things of the list fit above the cards: a running timer takes their place, not the cards'. */
    private fun platz(timer: Boolean): Int =
        if (breit) ((a.resources.configuration.screenHeightDp - DRUMHERUM - (schrift - 1) * MEHR - (if (timer) TIMER * schrift else 0f) - if (neu.isVisible) ZEILE else 0) / maxOf(ZEILE.toFloat(), schrift * SATZ)).toInt().coerceIn(1, 12) else ZEILEN

    private fun wetter(w: Lage.Wetter?) {
        v<View>(R.id.kueche_wetter).isVisible = w?.grad != null
        text(R.id.wetter_grad, w?.grad?.let { a.getString(R.string.anzeige_grad, it).replace('-', '−') })
        text(R.id.wetter_wort, w?.wort)
        val zeichen = ZEICHEN[w?.art]
        v<ImageView>(R.id.wetter_zeichen).run {
            isVisible = zeichen != null
            if (zeichen != null) setImageResource(zeichen)
        }
        text(R.id.kueche_heute_kopf, listOfNotNull(a.getString(R.string.wort_heute), w?.heute).joinToString(" · "))
    }

    private fun kalender(l: Lage) {
        val g = v<ViewGroup>(R.id.kueche_heute)
        g.removeAllViews()
        val knapp = breit && timerIds.isNotEmpty() // the timers above take the room
        (if (knapp) l.heute.take(2) else l.heute).forEach { t ->
            val z = a.layoutInflater.inflate(R.layout.kueche_termin, g, false)
            z.findViewById<TextView>(R.id.termin_wann).text = t.wann
            z.findViewById<TextView>(R.id.termin_text).text = t.text
            g.addView(z)
        }
        if (l.heute.isEmpty()) leise(g, if (l.fehlt("kalender")) R.string.anzeige_kalender_fehlt else R.string.anzeige_heute_frei)
        val morgen = listOfNotNull(l.wetter?.morgen, l.morgen.joinToString(", ") { it.text }.ifEmpty { null })
        if (morgen.isNotEmpty() && !knapp) leise(g, a.getString(R.string.anzeige_morgen, morgen.joinToString(" · ")))
    }

    private fun einkauf(l: Lage) {
        weg.retainAll(l.einkauf.map { it.id }.toSet())
        val offen = l.einkauf.count { it.id !in weg }
        text(R.id.kueche_einkauf, if (offen == 0) a.getString(R.string.anzeige_einkauf) else a.getString(R.string.anzeige_einkauf_zahl, offen))
        liste(v(R.id.kueche_liste), zeilen)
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

    private fun strom(l: Lage) {
        val s = l.strom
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

    private fun geraete(l: Lage) {
        v<View>(R.id.kueche_an).isVisible = l.an.isNotEmpty()
        text(R.id.an_zahl, a.resources.getQuantityString(R.plurals.anzeige_lichter, l.an.size, l.an.size))
        val g = v<ViewGroup>(R.id.an_liste)
        g.removeAllViews()
        l.an.take(LICHTER).forEach { pille(g, it, null) }
        if (l.an.size > LICHTER) pille(g, a.getString(R.string.anzeige_plus, l.an.size - LICHTER), null)
    }

    // --- timers ------------------------------------------------------------

    private var timerIds = emptyList<Pair<String, Boolean>>()

    private fun timer(alle: List<Lage.Timer>) {
        val g = v<ViewGroup>(R.id.kueche_timer)
        val ids = alle.map { it.id to it.steht }
        if (ids != timerIds) {
            timerIds = ids
            g.removeAllViews()
            alle.forEach { t ->
                val k = a.layoutInflater.inflate(R.layout.kueche_timer, g, false)
                fun knopf(id: Int, was: String, sek: Int? = null) = k.findViewById<View>(id).setOnClickListener { tun(was, t.id, null, sek) }
                k.findViewById<TextView>(R.id.timer_pause).setText(if (t.steht) R.string.wort_weiter else R.string.wort_pause)
                knopf(R.id.timer_pause, if (t.steht) "weiter" else "pause")
                knopf(R.id.timer_mehr, "mehr", MINUTE)
                knopf(R.id.timer_weg, "weg")
                g.addView(k)
            }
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

    /** The three one needs most, „andere …“ for the rest. */
    private fun zeiten() {
        val g = v<ViewGroup>(R.id.kueche_zeiten)
        while (g.childCount > 1) g.removeViewAt(1) // the word „Timer“ stays
        minuten(g, if (mehrZeiten) ALLE else WENIGE, { null }) {
            mehrZeiten = false
            zeiten()
        }
        pille(g, a.getString(if (mehrZeiten) R.string.anzeige_weniger else R.string.anzeige_andere)) {
            mehrZeiten = !mehrZeiten
            zeiten()
        }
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
        seiten(!menue.offen)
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

    /** The start page or the rooms to choose from; neither behind the menu. */
    internal fun seiten(da: Boolean) {
        v<View>(R.id.kueche_wahl).isVisible = da && waehlt
        v<View>(R.id.kueche_seite).isVisible = da && !waehlt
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
        const val ZEILEN = 5
        const val ZEILE = 48 // dp
        const val DRUMHERUM = 540 // dp: the clock, the timers' times, the cards
        const val TIMER = 180 // dp
        const val MEHR = 80 // dp: what all that grows by when everything is written twice as large
        const val SATZ = 35 // dp: a line of the list, written normally
        const val LICHTER = 5
        const val MINUTE = 60
        const val TAUSEND = 1000
        val WENIGE = listOf(5, 10, 15)
        val ALLE = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 25, 30, 40, 45, 60, 90, 120)
    }
}
