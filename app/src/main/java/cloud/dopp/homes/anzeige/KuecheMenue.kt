package cloud.dopp.homes.anzeige

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isNotEmpty
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import cloud.dopp.homes.R
import com.google.android.material.chip.ChipGroup

/** What a part of the page asks Homes for. */
enum class Holt { REZEPTE, HOEREN, VORRAT, FOLGE, WETTER }

/**
 * The page's tabs and what each opens. Untouched it is the day: what plays stands at the bottom. Behind „≡“ (owner
 * 2026-12-28: „dahinter mehrere Dinge einsortieren über die Zeit“) a field stands once it can do something. Fields and rows
 * take the focus, so a button that steps and one that opens will do where there is no touch.
 */
class KuecheMenue(
    private val a: KuecheActivity,
    private val bild: KuecheBild,
    private val tun: (tun: String, id: String?, name: String?, sekunden: Int?) -> Unit,
    private val holen: (Holt) -> Unit,
) {
    /** [ueber]: the page back leads to; a tab has none. */
    private enum class Seite(@StringRes val titel: Int, val ueber: Seite? = null, val holt: Holt? = null) {
        ZU(0), WETTER(0, null, Holt.WETTER), HOEREN(R.string.anzeige_medien, null, Holt.HOEREN), TERMINE(R.string.anzeige_termine),
        EINKAUF(R.string.anzeige_einkauf, null, Holt.VORRAT), HINZU(R.string.hoeren_hinzufuegen, EINKAUF, Holt.VORRAT),
        ZIMMER(R.string.anzeige_raum), MENUE(R.string.anzeige_menue), REZEPTE(R.string.einkauf_rezepte, MENUE, Holt.REZEPTE), REZEPT(0, REZEPTE), TIMER(R.string.anzeige_timer, MENUE), LAENGER(0, TIMER), SCHRIFT(R.string.anzeige_schrift, MENUE);

        val reiter: Seite get() = ueber?.reiter ?: this
    }

    private val reiter = mapOf(R.id.reiter_hoeren to Seite.HOEREN, R.id.reiter_termine to Seite.TERMINE, R.id.reiter_einkauf to Seite.EINKAUF, R.id.reiter_raum to Seite.ZIMMER, R.id.reiter_menue to Seite.MENUE)
    private var seite = Seite.ZU
    private var vorrat: List<String>? = null
    private val drauf = HashSet<String>()

    init {
        reiter.forEach { (id, s) -> bild.v<android.view.View>(id).setOnClickListener { zeige(s) } }
    }

    private var rezept: Rezept? = null
    private var rezepte: List<Rezept>? = null
    private var holt = false
    private var name: String? = null
    private var laenger: Pair<String, String>? = null
    private var vorher = Seite.ZU
    private var wetterBis = 0L // while it is shown because a voice asked
    private var zuletztBis = 0L
    private val schaltet = HashSet<String>()

    val offen get() = seite != Seite.ZU
    val medien get() = seite == Seite.HOEREN
    internal val zeigtTimer get() = seite == Seite.TIMER

    /** How long it stays when nobody touches it: a recipe as long as one cooks. */
    val bleibt get() = when (seite) {
        Seite.ZU -> Long.MAX_VALUE
        Seite.WETTER -> if (wetterBis > 0) Long.MAX_VALUE else LESEN_MS
        Seite.REZEPT -> KOCHEN_MS
        else -> LESEN_MS
    }

    fun auf() = zeige(Seite.MENUE)
    fun hoeren() = zeige(Seite.HOEREN)
    fun wetter() = zeige(Seite.WETTER)
    fun termine() = zeige(Seite.TERMINE)
    fun timer() = zeige(Seite.TIMER)
    fun verlaengern(id: String, wie: String) {
        laenger = id to wie
        zeige(Seite.LAENGER)
    }

    /** Somebody asked the room's voice device for the weather: it is seen until [bis], then the page from before again. */
    fun zeigen(bis: Long) {
        if (bis <= zuletztBis + UNGEFAEHR_MS) return // the same question, asked for once more
        zuletztBis = bis
        if (seite != Seite.WETTER) vorher = seite
        zeige(Seite.WETTER)
        wetterBis = bis
    }

    fun gezeigt(jetzt: Long) {
        if (wetterBis in 1..jetzt) zeige(vorher)
    }

    fun wetter(neu: Ausblick?) {
        bild.wetter.da(neu)
        if (seite == Seite.WETTER) fuellen()
    }

    fun folge(neu: Folge?) {
        if (bild.hoeren.folge(neu) && medien) {
            fuellen()
            bild.hoeren.dahin()
        }
    }

    fun zu() {
        bild.hoeren.vergessen()
        zeige(Seite.ZU)
    }
    fun zurueck() = zeige(seite.ueber ?: Seite.ZU)

    /** Homes' recipes; null when it did not answer: what was read before stays. */
    fun rezepte(neu: List<Rezept>?) {
        holt = false
        if (neu != null) rezepte = neu
        if (seite == Seite.REZEPTE) fuellen()
    }

    fun hoeren(neu: Lage.Hoeren?) {
        bild.hoeren.da(neu)
        if (seite.reiter == Seite.HOEREN) fuellen()
    }

    fun vorrat(neu: List<String>?) {
        holt = false
        if (neu != null) vorrat = neu
        drauf.clear()
        if (seite.reiter == Seite.EINKAUF) fuellen()
    }

    /** Something changed: a page one reads or chooses from stays as it is. */
    fun zeichnen() {
        schaltet.clear()
        if (medien && bild.gezeichnet?.laeuft?.folge == true) holen(Holt.FOLGE)
        if (seite in LEBENDIG) fuellen()
    }

    private fun offene() = if (seite != Seite.ZU) seite else Seite.TERMINE

    private fun zeige(neu: Seite) {
        seite = neu
        wetterBis = 0
        neu.holt?.let {
            when (it) {
                Holt.HOEREN -> bild.hoeren.holt()
                Holt.WETTER -> bild.wetter.holt()
                else -> holt = true
            }
            holen(it)
        }
        if (medien && bild.gezeichnet?.laeuft?.folge == true) holen(Holt.FOLGE)
        if (neu == Seite.TIMER) name = null
        bild.raumDa()
        bild.v<NestedScrollView>(R.id.kueche_rollt).scrollTo(0, 0)
        fuellen()
        bild.jetzt.zeichnen()
        if (medien) bild.hoeren.dahin()
    }

    private val inhalt = mapOf<Seite, (LinearLayout) -> Unit>(
        Seite.HOEREN to { g -> bild.hoeren.fuellen(g) }, Seite.WETTER to { g -> bild.wetter.fuellen(g) }, Seite.ZIMMER to ::zimmer, Seite.TERMINE to bild::termine,
        Seite.EINKAUF to ::einkauf, Seite.HINZU to ::hinzu, Seite.MENUE to ::felder, Seite.REZEPTE to ::alle,
        Seite.REZEPT to { g -> rezept?.let { eins(g, it) } }, Seite.TIMER to ::timer, Seite.LAENGER to ::laenger, Seite.SCHRIFT to ::schrift,
    )

    internal fun fuellen() {
        val g = bild.v<LinearLayout>(R.id.menue_inhalt)
        g.removeAllViews()
        val s = offene()
        bild.jetzt.niemand()
        reiter.forEach { (id, r) -> bild.v<TextView>(id).isSelected = s.reiter == r }
        if (s.ueber != null) kopf(g, titel(s))
        inhalt.getValue(s)(g)
        bild.hoeren.regler()
    }

    private fun titel(s: Seite) = when (s) {
        Seite.REZEPT -> rezept?.titel.orEmpty()
        Seite.LAENGER -> a.getString(R.string.anzeige_verlaengern_was, laenger?.second.orEmpty())
        else -> a.getString(s.titel)
    }

    /** The room's own things (owner 2026-12-29: „geräte zu steuern die in DEM raum sind“). */
    private fun zimmer(g: LinearLayout) {
        val l = bild.gezeichnet ?: return
        if (l.fehlt("haus")) return bild.leise(g, R.string.anzeige_raum_fehlt).let { }
        if (l.geraete.isEmpty()) return bild.leise(g, R.string.anzeige_raum_leer).let { }
        l.geraete.chunked(2).forEach { paar ->
            val r = reihe(g, true)
            paar.forEach { spalte(r, geraet(r, it), 1f, true) }
            if (paar.size == 1) spalte(r, android.view.View(a), 1f, true)
        }
    }

    private fun geraet(r: LinearLayout, d: Lage.Geraet) = a.layoutInflater.inflate(R.layout.kueche_geraet, r, false).apply {
        val wort = findViewById<TextView>(R.id.geraet_wort)
        findViewById<TextView>(R.id.geraet_name).text = d.name
        wort.text = d.wort
        isActivated = d.an
        fun warte() {
            isEnabled = false
            wort.setText(R.string.wort_schaltet)
        }
        if (d.id in schaltet) warte()
        setOnClickListener {
            schaltet += d.id
            warte()
            tun("schalten", d.id, null, null)
        }
    }

    private fun kopf(g: LinearLayout, titel: String) = (a.layoutInflater.inflate(R.layout.kueche_zurueck, g, false) as TextView).run {
        text = a.getString(R.string.anzeige_zurueck, titel)
        setOnClickListener { zurueck() }
        g.addView(this)
    }

    private fun einkauf(g: LinearLayout) {
        if (bild.quer) return hinzu(g)
        bild.pille(pillen(g), a.getString(R.string.hoeren_hinzufuegen)) { zeige(Seite.HINZU) }
        bild.liste(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }.also(g::addView))
    }

    /** What was bought before: a tap puts it on the list, which stands on the right where it lies. */
    private fun hinzu(g: LinearLayout) {
        val v = vorrat
        when {
            v == null && holt -> bild.leise(g, R.string.anzeige_vorrat_holt)
            v == null -> bild.leise(g, R.string.anzeige_vorrat_fehlt).setOnClickListener { zeige(seite) }
            v.isEmpty() -> bild.leise(g, R.string.anzeige_vorrat_leer)
            else -> {
                bild.leise(g, R.string.anzeige_vorrat_was)
                val p = pillen(g)
                v.forEach { w ->
                    val pille = bild.pille(p, w, null)
                    fun da() = pille.run {
                        isEnabled = false
                        setTextColor(a.getColor(R.color.gestaltung_accent))
                    }
                    if (w in drauf) da() else pille.setOnClickListener {
                        drauf += w
                        da()
                        tun("drauf", null, w, null)
                    }
                }
            }
        }
    }

    private fun felder(g: LinearLayout) {
        val r = reihe(g, true)
        feld(r, Seite.REZEPTE, R.drawable.ic_modul_rezepte, R.color.bereich_papier)
        feld(r, Seite.TIMER, R.drawable.ic_modul_timer, R.color.bereich_menschen)
        feld(r, Seite.SCHRIFT, R.drawable.ic_schrift, R.color.gestaltung_muted)
        bild.haus(g)
    }

    private fun schrift(g: LinearLayout) {
        bild.leise(g, R.string.anzeige_schrift_was)
        val p = pillen(g)
        a.resources.getStringArray(R.array.anzeige_schriften).zip(Schrift.entries).forEach { (wort, s) ->
            bild.pille(p, wort) {
                s.merken(a)
                a.recreate()
            }.run { if (s == Schrift.lesen(a)) setTextColor(a.getColor(R.color.gestaltung_accent)) }
        }
    }

    private fun feld(r: LinearLayout, wohin: Seite, @DrawableRes icon: Int, @ColorRes farbe: Int) {
        val f = a.layoutInflater.inflate(R.layout.kueche_feld, r, false) as TextView
        val gross = a.resources.getDimensionPixelSize(R.dimen.kueche_kreis)
        f.setText(wohin.titel)
        f.setCompoundDrawables(null, AppCompatResources.getDrawable(a, icon)?.mutate()?.apply { setBounds(0, 0, gross, gross) }, null, null)
        TextViewCompat.setCompoundDrawableTintList(f, a.getColorStateList(farbe))
        bild.grund(f, farbe)
        f.setOnClickListener { zeige(wohin) }
        spalte(r, f, 1f, true)
    }

    private fun alle(g: LinearLayout) {
        val r = rezepte
        when {
            r == null && holt -> bild.leise(g, R.string.anzeige_rezepte_holt)
            r == null -> bild.leise(g, R.string.anzeige_rezepte_fehlt).setOnClickListener { zeige(Seite.REZEPTE) }
            r.isEmpty() -> bild.leise(g, R.string.anzeige_rezepte_leer)
            else -> r.forEach { e ->
                bild.zeile(g, e.titel) {
                    rezept = e
                    zeige(Seite.REZEPT)
                }
            }
        }
    }

    private fun eins(g: LinearLayout, e: Rezept) {
        if (e.portionen > 0) bild.leise(g, a.resources.getQuantityString(R.plurals.anzeige_portionen, e.portionen, e.portionen))
        if (e.minuten.isNotEmpty()) {
            val p = pillen(g)
            bild.leise(p, R.string.anzeige_timer_dafuer).run { layoutParams = layoutParams.apply { width = ViewGroup.LayoutParams.WRAP_CONTENT } }
            bild.minuten(p, e.minuten, R.string.wort_minuten) { tun("timer", null, e.titel, it) }
        }
        if (e.zutaten.isEmpty() && e.schritte.isEmpty()) bild.leise(g, R.string.anzeige_rezept_leer)
        val r = reihe(g)
        absaetze(r, R.string.anzeige_zutaten, e.zutaten, SCHMAL)
        absaetze(r, R.string.anzeige_schritte, e.schritte.mapIndexed { i, s -> a.getString(R.string.mix_platz, i + 1, s) }, BREITER)
    }

    private fun absaetze(r: LinearLayout, @StringRes titel: Int, zeilen: List<String>, gewicht: Float) {
        if (zeilen.isEmpty()) return
        val s = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        bild.leise(s, titel)
        zeilen.forEach { z -> s.addView((a.layoutInflater.inflate(R.layout.kueche_absatz, s, false) as TextView).apply { text = z }) }
        spalte(r, s, gewicht)
    }

    private fun laenger(g: LinearLayout) {
        val (id, _) = laenger ?: return
        bild.leise(g, R.string.anzeige_dazu)
        bild.minuten(pillen(g), KuecheBild.DAZU, R.string.anzeige_dazu_min) {
            tun("mehr", id, null, it)
            zu()
        }
    }

    private fun timer(g: LinearLayout) {
        bild.jetzt.alle(g)
        bild.leise(g, R.string.anzeige_neuer_timer)
        val namen = pillen(g)
        a.resources.getStringArray(R.array.anzeige_timer_namen).forEach { n ->
            bild.pille(namen, n) {
                name = n.takeIf { it != name }
                fuellen()
            }.run { if (n == name) setTextColor(a.getColor(R.color.gestaltung_accent)) }
        }
        bild.leise(g, R.string.einladen_dauer)
        bild.minuten(pillen(g), KuecheBild.ALLE, R.string.wort_minuten) {
            tun("timer", null, name, it)
            name = null
            fuellen()
        }
    }

    // --- the pieces ---------------------------------------------------------

    /** Beside each other where it is wide, below each other where it is narrow. */
    private fun reihe(g: LinearLayout, neben: Boolean = bild.breit) = LinearLayout(a).apply {
        orientation = if (neben) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        isBaselineAligned = false
        g.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = a.resources.getDimensionPixelSize(R.dimen.space_md) })
    }

    private fun spalte(r: LinearLayout, v: android.view.View, gewicht: Float, neben: Boolean = bild.breit) {
        val hoch = v.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        val luft = a.resources.getDimensionPixelSize(R.dimen.space_md)
        val p = if (neben) LinearLayout.LayoutParams(0, hoch, gewicht) else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, hoch)
        if (r.isNotEmpty()) if (neben) p.marginStart = luft else p.topMargin = luft
        r.addView(v, p)
    }

    internal fun pillen(g: LinearLayout) = ChipGroup(a).apply {
        val luft = a.resources.getDimensionPixelSize(R.dimen.space_xs)
        chipSpacingHorizontal = luft
        chipSpacingVertical = luft
        g.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 2 * luft })
    }

    private companion object {
        val LEBENDIG = setOf(Seite.ZU, Seite.HOEREN, Seite.TERMINE, Seite.EINKAUF, Seite.ZIMMER)
        const val LESEN_MS = 2 * 60_000L
        const val UNGEFAEHR_MS = 2_000L
        const val KOCHEN_MS = 90 * 60_000L
        const val SCHMAL = 2f
        const val BREITER = 3f
    }
}
