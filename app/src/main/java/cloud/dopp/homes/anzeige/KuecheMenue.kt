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
enum class Holt { REZEPTE, HOEREN, VORRAT }

/**
 * The page's four tabs and what each opens. Untouched it is what plays in the room, else the day. Behind „Menü“ (owner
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
        ZU(0), HOEREN(R.string.hoeren_titel, null, Holt.HOEREN), SENDER(R.string.radio, HOEREN, Holt.HOEREN), TERMINE(R.string.anzeige_termine),
        EINKAUF(R.string.anzeige_einkauf, null, Holt.VORRAT), HINZU(R.string.hoeren_hinzufuegen, EINKAUF, Holt.VORRAT),
        MENUE(R.string.anzeige_menue), REZEPTE(R.string.einkauf_rezepte, MENUE, Holt.REZEPTE), REZEPT(0, REZEPTE), TIMER(R.string.anzeige_timer, MENUE), SCHRIFT(R.string.anzeige_schrift, MENUE);

        val reiter: Seite get() = ueber?.reiter ?: this
    }

    private val reiter = mapOf(R.id.reiter_hoeren to Seite.HOEREN, R.id.reiter_termine to Seite.TERMINE, R.id.reiter_einkauf to Seite.EINKAUF, R.id.reiter_menue to Seite.MENUE)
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

    val offen get() = seite != Seite.ZU

    /** How long it stays when nobody touches it: a recipe as long as one cooks. */
    val bleibt get() = when (seite) {
        Seite.ZU -> Long.MAX_VALUE
        Seite.REZEPT -> KOCHEN_MS
        else -> LESEN_MS
    }

    fun auf() = zeige(Seite.MENUE)
    fun hoeren() = zeige(Seite.HOEREN)
    fun sender() = zeige(Seite.SENDER)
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
        if (seite in LEBENDIG) fuellen()
    }

    /** Untouched it is what plays here, else the day. */
    private fun offene() = if (seite != Seite.ZU) seite else if (bild.gezeichnet?.laeuft?.hier == true) Seite.HOEREN else Seite.TERMINE

    private fun zeige(neu: Seite) {
        seite = neu
        neu.holt?.let {
            if (it == Holt.HOEREN) bild.hoeren.holt() else holt = true
            holen(it)
        }
        if (neu == Seite.TIMER) name = null
        bild.raumDa()
        bild.v<NestedScrollView>(R.id.kueche_rollt).scrollTo(0, 0)
        fuellen()
    }

    private val inhalt = mapOf<Seite, (LinearLayout) -> Unit>(
        Seite.HOEREN to ::hoeren, Seite.SENDER to { bild.hoeren.sender(it, null) }, Seite.TERMINE to bild::termine,
        Seite.EINKAUF to ::einkauf, Seite.HINZU to ::hinzu, Seite.MENUE to ::felder, Seite.REZEPTE to ::alle,
        Seite.REZEPT to { g -> rezept?.let { eins(g, it) } }, Seite.TIMER to ::timer, Seite.SCHRIFT to ::schrift,
    )

    internal fun fuellen() {
        val g = bild.v<LinearLayout>(R.id.menue_inhalt)
        g.removeAllViews()
        val s = offene()
        reiter.forEach { (id, r) -> bild.v<TextView>(id).isSelected = s.reiter == r }
        if (s.ueber != null) kopf(g, if (s == Seite.REZEPT) rezept?.titel.orEmpty() else a.getString(s.titel))
        inhalt.getValue(s)(g)
    }

    private fun hoeren(g: LinearLayout) {
        val s = bild.gezeichnet?.laeuft
        if (s?.hier == true) bild.hoeren.spieler(g, s) else bild.hoeren.sender(g, s)
    }

    private fun kopf(g: LinearLayout, titel: String) = (a.layoutInflater.inflate(R.layout.kueche_zurueck, g, false) as TextView).run {
        text = a.getString(R.string.anzeige_zurueck, titel)
        setOnClickListener { zurueck() }
        g.addView(this)
    }

    private fun einkauf(g: LinearLayout) {
        if (bild.quer) return hinzu(g)
        bild.pille(pillen(g), a.getString(R.string.hoeren_hinzufuegen)) { zeige(Seite.HINZU) }
        bild.liste(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }.also(g::addView), Int.MAX_VALUE)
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
            bild.minuten(p, e.minuten, { e.titel }) {}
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

    private fun timer(g: LinearLayout) {
        bild.leise(g, R.string.anzeige_timer_wofuer)
        val namen = pillen(g)
        a.resources.getStringArray(R.array.anzeige_timer_namen).forEach { n ->
            bild.pille(namen, n) {
                name = n.takeIf { it != name }
                fuellen()
            }.run { if (n == name) setTextColor(a.getColor(R.color.gestaltung_accent)) }
        }
        bild.leise(g, R.string.einladen_dauer)
        bild.minuten(pillen(g), KuecheBild.ALLE, { name }) {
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
        val LEBENDIG = setOf(Seite.ZU, Seite.HOEREN, Seite.TERMINE, Seite.EINKAUF)
        const val LESEN_MS = 2 * 60_000L
        const val KOCHEN_MS = 90 * 60_000L
        const val SCHMAL = 2f
        const val BREITER = 3f
    }
}
