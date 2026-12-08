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
 * The share's sheet (Teilen → Homes, owner 2026-12-08; `sheet_teilen.xml`): what was shared — the page's first
 * picture, its title and site —, one line of what runs now with the spinner („Lädt die Seite …“, „Hängt 4 Bilder an
 * … 2 von 4“), „Wohin?“ („+ Neuer Auftrag“, then the open cards, the last one used on top and chosen), a note, and
 * „Abbrechen“ / „Senden“. Its states: [Zustand]. „Senden“ is open only with something to send ([bereit]); once a
 * share went out its card is fixed and a failure offers „Nochmal senden“, which goes on where it stopped; at the end
 * „Auftrag öffnen“ and „Fertig“.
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
        zeile(NEU, a.getString(R.string.auftraege_neu), a.getString(R.string.teilen_neu_zeile))
        ziele(null, a.getString(R.string.teilen_ziele_laden), null)
        knoepfe()
    }

    /** What was shared: [titel], the site or the files' line [ort], the first picture. */
    fun vorschau(titel: String, ort: String?, bild: Bitmap?) {
        v.findViewById<TextView>(R.id.teilen_titel).text = titel
        v.findViewById<TextView>(R.id.teilen_ort).apply {
            text = ort
            visibility = if (ort.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        bild(bild)
    }

    /** The first picture of what was shared; null: none. */
    fun bild(b: Bitmap?) = v.findViewById<ImageView>(R.id.teilen_bild).run {
        setImageBitmap(b)
        visibility = if (b == null) View.GONE else View.VISIBLE
    }

    /** A card's title as its row says it; its id when it has no row. */
    fun titelVon(id: String): String = zeilen[id]?.findViewById<TextView>(R.id.modell_name)?.text?.toString() ?: id

    /** The line of what runs now, or how it ended. */
    fun lage(satz: String, z: Zustand) {
        lageText.text = satz
        zustand = z
        knoepfe()
    }

    /** Where it went: the line, and „Auftrag öffnen“. */
    fun fertig(satz: String, id: String) {
        karte = id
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
            box.addView(TextView(a, null, 0, R.style.Text_Homes_Body).apply { text = satz; tag = HINWEIS })
        }
        AuftragTeilenActivity.reihe(karten.orEmpty(), letzte).forEach { k -> zeile(k.id, k.titel, Ansicht.stand(a, k.stand)) }
        waehle(if (letzte != null && letzte in zeilen) letzte else ziel.takeIf { it in zeilen } ?: NEU)
    }

    private fun zeile(id: String, titel: String, unter: String) {
        val z = LayoutInflater.from(dialog.context).inflate(R.layout.zeile_modell, box, false)
        z.findViewById<TextView>(R.id.modell_name).text = titel
        z.findViewById<TextView>(R.id.modell_zeile).text = unter
        z.setOnClickListener { waehle(id) }
        box.addView(z)
        zeilen[id] = z
    }

    private fun waehle(id: String) {
        ziel = id
        zeilen.forEach { (k, z) ->
            z.isSelected = k == id
            z.setBackgroundResource(if (z.isSelected) R.drawable.row_current else Ansicht.ripple(dialog.context))
            z.findViewById<View>(R.id.modell_haken).visibility = if (z.isSelected) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun knoepfe() {
        val laeuft = zustand == Zustand.LAEUFT
        dreht.visibility = if (laeuft) View.VISIBLE else View.GONE
        zeilen.values.forEach { it.isEnabled = !sendet }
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
    }
}
