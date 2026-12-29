package cloud.dopp.homes.anzeige

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import cloud.dopp.homes.R
import com.google.android.material.chip.ChipGroup

/**
 * What is behind the display's „Menü“ (owner 2026-12-28: „einen Menü Button … und dahinter mehrere Dinge einsortieren über die
 * Zeit“): a field stands there once it can do something. The room's timers stay above every page of it. Fields and rows take
 * the focus, so a button that steps and one that opens will do where there is no touch.
 */
class KuecheMenue(
    private val a: KuecheActivity,
    private val bild: KuecheBild,
    private val rezepteHolen: () -> Unit,
    private val hoerenHolen: () -> Unit,
) {
    private enum class Seite(@StringRes val titel: Int) {
        ZU(0), MENUE(R.string.anzeige_menue), REZEPTE(R.string.einkauf_rezepte), REZEPT(0), EINKAUF(R.string.anzeige_einkauf), TIMER(R.string.anzeige_timer), SCHRIFT(R.string.anzeige_schrift), HOEREN(R.string.hoeren_titel)
    }

    private var seite = Seite.ZU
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
    fun zu() = zeige(Seite.ZU)
    fun zurueck() = zeige(if (seite == Seite.REZEPT) Seite.REZEPTE else if (seite == Seite.MENUE || seite == Seite.HOEREN) Seite.ZU else Seite.MENUE)

    /** Homes' recipes; null when it did not answer: what was read before stays. */
    fun rezepte(neu: List<Rezept>?) {
        holt = false
        if (neu != null) rezepte = neu
        if (seite == Seite.REZEPTE) fuellen()
    }

    fun hoeren(neu: Lage.Hoeren?) {
        bild.hoeren.da(neu)
        if (seite == Seite.HOEREN) fuellen()
    }

    /** Something changed: only the shopping list and what there is to hear show it here. */
    fun zeichnen() {
        if (seite == Seite.EINKAUF || seite == Seite.HOEREN) fuellen()
    }

    private fun zeige(neu: Seite) {
        seite = neu
        if (neu == Seite.REZEPTE) {
            holt = true
            rezepteHolen()
        }
        if (neu == Seite.HOEREN) {
            bild.hoeren.holt()
            hoerenHolen()
        }
        if (neu == Seite.TIMER) name = null
        bild.v<ViewGroup>(R.id.menue_kopf).isVisible = offen
        bild.v<ViewGroup>(R.id.kueche_oben).isVisible = !offen
        bild.seiten(!offen)
        bild.v<ViewGroup>(R.id.menue_inhalt).isVisible = offen
        bild.v<TextView>(R.id.menue_titel).run {
            text = a.getString(R.string.anzeige_zurueck, if (neu == Seite.REZEPT) rezept?.titel.orEmpty() else if (offen) a.getString(neu.titel) else "")
            setOnClickListener { zurueck() }
        }
        bild.v<NestedScrollView>(R.id.kueche_rollt).scrollTo(0, 0)
        fuellen()
    }

    private fun fuellen() {
        val g = bild.v<LinearLayout>(R.id.menue_inhalt)
        g.removeAllViews()
        when (seite) {
            Seite.ZU -> Unit
            Seite.MENUE -> felder(g)
            Seite.REZEPTE -> alle(g)
            Seite.REZEPT -> rezept?.let { eins(g, it) }
            Seite.EINKAUF -> bild.liste(g, Int.MAX_VALUE)
            Seite.TIMER -> timer(g)
            Seite.SCHRIFT -> schrift(g)
            Seite.HOEREN -> bild.hoeren.seite(g, pillen(g))
        }
    }

    private fun felder(g: LinearLayout) {
        val r = reihe(g, true)
        feld(r, Seite.REZEPTE, R.drawable.ic_modul_rezepte, R.color.bereich_papier)
        feld(r, Seite.EINKAUF, R.drawable.ic_modul_einkauf, R.color.bereich_einkauf)
        val s = reihe(g, true)
        feld(s, Seite.TIMER, R.drawable.ic_modul_timer, R.color.bereich_menschen)
        feld(s, Seite.SCHRIFT, R.drawable.ic_schrift, R.color.gestaltung_muted)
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

    private fun pillen(g: LinearLayout) = ChipGroup(a).apply {
        val luft = a.resources.getDimensionPixelSize(R.dimen.space_xs)
        chipSpacingHorizontal = luft
        chipSpacingVertical = luft
        g.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 2 * luft })
    }

    private companion object {
        const val LESEN_MS = 2 * 60_000L
        const val KOCHEN_MS = 90 * 60_000L
        const val SCHMAL = 2f
        const val BREITER = 3f
    }
}
