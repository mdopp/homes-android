package cloud.dopp.homes.auftraege

import android.app.Activity
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import cloud.dopp.homes.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * The share's sheet (Teilen → Homes, owner 2026-12-08; `sheet_teilen.xml`), in the Aufträge' own look: what was
 * shared as a card — the page's first picture, its title, site and a few of its facts —, one line of what runs now with
 * the spinner („Lädt die Seite …“, „Hängt 4 Bilder an … 2 von 4“) in the state's colour, „Wohin?“ as the Aufträge
 * list's rows („+ Neuer Auftrag“, then the open cards, the last one used on top and chosen), a note, and „Abbrechen“ /
 * „Senden“ always on screen. Its states: [Zustand]. „Senden“ is open only with something to send ([bereit]); once a
 * share went out its card is fixed and a failure offers „Nochmal senden“, which goes on where it stopped; at the end
 * only the card and its line stay, with „Auftrag öffnen“ and „Fertig“.
 */
class TeilenBlatt(private val a: Activity) {

    /** Idle (ready to send), running, done, failed, timed out. */
    enum class Zustand { BEREIT, LAEUFT, FERTIG, FEHLER, ZEIT }

    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val v = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_teilen, FrameLayout(dialog.context), false)
    private val lageText: TextView = v.findViewById(R.id.teilen_lage)
    internal val senden: Button = v.findViewById(R.id.teilen_senden)
    internal val abbrechen: Button = v.findViewById(R.id.teilen_abbrechen)
    internal val notiz: EditText = v.findViewById(R.id.teilen_notiz)
    private val dreht: ProgressBar = v.findViewById(R.id.teilen_dreht)
    private val box: LinearLayout = v.findViewById(R.id.teilen_ziele)
    private val zeilen = LinkedHashMap<String, View>()
    private val rand = a.resources.getDimensionPixelSize(R.dimen.space_xs)

    var zustand = Zustand.LAEUFT
        private set

    /** The chosen card; [NEU] for a new one. */
    var ziel = NEU
        private set

    /** There is something to send (the page read, photographed, or its link). */
    var bereit = false
        set(b) {
            field = b
            knoepfe()
        }

    /** A share went out: the card is fixed. */
    var sendet = false
        set(b) {
            field = b
            knoepfe()
        }
    private var karte: String? = null
    var beimSenden: () -> Unit = {}
    var oeffnen: (String) -> Unit = {}

    init {
        senden.setOnClickListener { karte?.let(oeffnen) ?: beimSenden() }
        abbrechen.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        neben(NEU, neu())
        ziele(null, a.getString(R.string.teilen_ziele_laden), null)
        knoepfe()
    }

    /** What was shared: [titel], the site or the files' line [ort], the first picture, a few of its facts [auszug]. */
    fun vorschau(titel: String, ort: String?, bild: Bitmap?, auszug: String? = null) {
        v.findViewById<TextView>(R.id.teilen_titel).text = titel
        zeigen(R.id.teilen_ort, ort)
        zeigen(R.id.teilen_auszug, auszug)
        bild(bild)
    }

    private fun zeigen(id: Int, s: String?) = v.findViewById<TextView>(id).run { text = s; visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE }

    /** The first picture of what was shared; null: none. */
    fun bild(b: Bitmap?) = v.findViewById<ImageView>(R.id.teilen_bild).run {
        setImageBitmap(b)
        clipToOutline = true
        visibility = if (b == null) View.GONE else View.VISIBLE
    }

    /** A card's title as its row says it; its id when it has no row. */
    fun titelVon(id: String): String = zeilen[id]?.findViewById<TextView>(R.id.zeile_titel)?.text?.toString() ?: id

    /** The line of what runs now, or how it ended: muted while it runs or waits, red when it failed, green when done. */
    fun lage(satz: String, z: Zustand) {
        lageText.text = satz
        lageText.setTextColor(a.getColor(FARBE[z] ?: R.color.gestaltung_muted))
        zustand = z
        knoepfe()
    }

    /** Where it went: the line, and „Auftrag öffnen“; the choice and the note go, nothing is left to choose. */
    fun fertig(satz: String, id: String) {
        karte = id
        v.findViewById<View>(R.id.teilen_wahl).visibility = View.GONE
        lage(satz, Zustand.FERTIG)
    }

    /**
     * The cards it may go to, [letzte] (the one the last share went to) on top and chosen; null with [satz] while they
     * load or when they could not be had — „+ Neuer Auftrag“ stays.
     */
    fun ziele(karten: List<Karte>?, satz: String?, letzte: String?) {
        zeilen.keys.filter { it != NEU }.forEach { k -> zeilen.remove(k)?.let(box::removeView) }
        box.findViewWithTag<View>(HINWEIS)?.let(box::removeView)
        if (karten == null) {
            box.addView(Ansicht.klein(dialog.context, satz.orEmpty()).apply { tag = HINWEIS; setPadding(rand, 0, rand, 0) })
        }
        AuftragTeilenActivity.reihe(karten.orEmpty(), letzte).forEach { k -> neben(k.id, Ansicht.zeile(box, k, false, false) { waehle(k.id) }) }
        waehle(if (letzte != null && letzte in zeilen) letzte else ziel.takeIf { it in zeilen } ?: NEU)
    }

    /** „+ Neuer Auftrag“ as a row of the list, in the accent like the list's own „+ Neuer Auftrag“. */
    private fun neu() = LayoutInflater.from(dialog.context).inflate(R.layout.auftrag_zeile, box, false).apply {
        findViewById<TextView>(R.id.zeile_titel).apply { setText(R.string.auftraege_neu); setTextColor(a.getColor(R.color.gestaltung_accent)) }
        findViewById<TextView>(R.id.zeile_meta).setText(R.string.teilen_neu_zeile)
        setOnClickListener { waehle(NEU) }
    }

    /** A row in the sheet: its title on up to two lines (the list's one is too short to choose by), 48 dp at least. */
    private fun neben(id: String, z: View) {
        z.findViewById<TextView>(R.id.zeile_titel).maxLines = 2
        z.minimumHeight = a.resources.getDimensionPixelSize(R.dimen.auftrag_knopf)
        box.addView(z)
        zeilen[id] = z
    }

    private fun waehle(id: String) {
        ziel = id
        zeilen.forEach { (k, z) ->
            z.isSelected = k == id
            z.setBackgroundResource(if (z.isSelected) R.drawable.row_current else Ansicht.ripple(dialog.context))
        }
    }

    private fun knoepfe() {
        val laeuft = zustand == Zustand.LAEUFT
        dreht.visibility = if (laeuft) View.VISIBLE else View.GONE
        zeilen.values.forEach { it.isEnabled = !sendet; it.alpha = if (sendet) GEDAEMPFT else 1f }
        notiz.isEnabled = !sendet
        senden.setText(
            when {
                zustand == Zustand.FERTIG -> R.string.auftrag_teilen_oeffnen
                laeuft && sendet -> R.string.auftraege_sendet
                sendet -> R.string.teilen_nochmal
                else -> R.string.teilen_senden
            },
        )
        senden.isEnabled = zustand == Zustand.FERTIG || !laeuft && bereit
        abbrechen.setText(if (zustand == Zustand.FERTIG) R.string.auftrag_teilen_schliessen else R.string.auftraege_abbrechen)
    }

    companion object {
        /** The row of a new card. */
        const val NEU = ""
        private const val HINWEIS = "hinweis"
        private const val GEDAEMPFT = 0.5f
        private val FARBE = mapOf(Zustand.FEHLER to R.color.gestaltung_bad, Zustand.ZEIT to R.color.gestaltung_bad, Zustand.FERTIG to R.color.gestaltung_ok)
    }
}
