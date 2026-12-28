package cloud.dopp.homes.einkauf

import android.content.Intent
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.einrichtung.Bilder
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.Leiste
import cloud.dopp.homes.ui.Reiter
import cloud.dopp.homes.ui.StartAngebot
import cloud.dopp.homes.ui.reihe
import cloud.dopp.homes.widget.HomesPages
import kotlin.concurrent.thread

/**
 * „Einkauf“ (owner 2026-12-24: „Einkaufsliste bitte auch!“): the household's list, there at once from the phone's own
 * copy, also with no net at all. The field adds, its mic takes what is said ([Ansagen]), a tap on a line ticks it off and back, × deletes it with
 * „Rückgängig“; the ticked ones stand below. Each change shows at once and waits in [EinkaufStore] until Homes has it
 * ([Nachtrag]); a quiet line says so while there is no net. While in front it asks Homes again every [NOCHMAL_MS], so
 * what somebody else adds at home appears in the shop.
 */
class EinkaufActivity : AppCompatActivity() {

    private lateinit var feld: EditText
    private lateinit var leiste: Leiste
    internal lateinit var ansagen: Ansagen
    private val haupt = Handler(Looper.getMainLooper())
    private val nochmal = Runnable { abgleichen() }

    /** The list shown; the household's until the person picks another. */
    private var wahl: String? = null
    private var gezeichnet: List<Zeile>? = null
    private var ende: Nachtrag.Ende? = null
    private var vorn = false
    private var laeuft = false
    private var neues = false

    /** Back from another list is the household's first. */
    private val zurueck = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = zu(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_einkauf)
        Leiste.einruecken(findViewById(R.id.einkauf_root))
        wahl = if (savedInstanceState != null) savedInstanceState.getString(WAHL) else intent.data?.getQueryParameter(HomesPages.LISTE)
        leiste = Leiste(this)
        findViewById<Kopf>(R.id.einkauf_kopf).gross = Kopf.vonAussen(this, savedInstanceState)
        feld = findViewById(R.id.einkauf_feld)
        ansagen = Ansagen(this, { zettel()?.id }, ::gesagt) { leiste.sagen(it) }
        feld.setOnEditorActionListener { _, _, _ -> dazu(); true } // the keyboard stays for the next one
        findViewById<View>(R.id.einkauf_dazu).setOnClickListener { dazu() }
        findViewById<View>(R.id.einkauf_verwalten).setOnClickListener { startActivity(Intent(this, ListenActivity::class.java)) }
        findViewById<View>(R.id.einkauf_nein).setOnClickListener { EinkaufStore.neinGelesen(this); zeichnen() }
        findViewById<View>(R.id.einkauf_reiter_liste).isSelected = true
        findViewById<View>(R.id.einkauf_reiter_rezepte).setOnClickListener { Reiter.wechseln(this, RezepteActivity::class.java, findViewById(R.id.einkauf_kopf)) }
        onBackPressedDispatcher.addCallback(this, zurueck)
        zeichnen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(WAHL, wahl)
    }

    override fun onResume() {
        super.onResume()
        vorn = true
        zeichnen() // the recipes may have put something on it
        abgleichen()
    }

    override fun onPause() {
        vorn = false
        ansagen.weg()
        haupt.removeCallbacks(nochmal)
        super.onPause()
    }

    // --- with Homes -----------------------------------------------------------------

    /** What waits to Homes and the lists from it, behind the screen; a change made meanwhile goes right after. */
    private fun abgleichen() {
        haupt.removeCallbacks(nochmal)
        neues = laeuft
        if (laeuft) return
        laeuft = true
        thread(name = "einkauf") {
            val e = Nachtrag.abgleichen(applicationContext)
            runOnUiThread {
                laeuft = false
                if (!isDestroyed) abgeglichen(e)
            }
        }
    }

    private fun abgeglichen(e: Nachtrag.Ende) {
        ende = e
        zeichnen()
        if (neues) abgleichen() else if (vorn) haupt.postDelayed(nochmal, NOCHMAL_MS)
    }

    private fun aendern(neu: List<Aenderung>) {
        EinkaufStore.aendern(this, neu)
        Nachtrag.anstossen(applicationContext)
        zeichnen()
        abgleichen()
    }

    // --- what the person does ---------------------------------------------------------

    private fun zettel(): Zettel? = EinkaufStore.einkauf(this)?.let(::gewaehlt)

    private fun gewaehlt(e: Einkauf): Zettel? = e.zettel.firstOrNull { it.id == wahl } ?: e.zettel.firstOrNull()

    private fun dazu() {
        val z = zettel() ?: return
        val text = feld.text.toString().trim()
        if (text.isEmpty()) return
        feld.setText("")
        val da = z.zeilen.firstOrNull { !it.erledigt && it.text.equals(text, ignoreCase = true) }
        if (da != null) return leiste.sagen(getString(R.string.einkauf_schon_da, da.text))
        val neu = Aenderung(z.id, Was.DAZU, Aenderung.kennung(), text)
        aendern(listOf(neu))
        zeigen(neu.zeile)
    }

    /** What was said, on [liste] at once, with the way back; what stands there already is not put twice. */
    private fun gesagt(liste: String, zeilen: List<String>) {
        val da = EinkaufStore.einkauf(this)?.zettel?.firstOrNull { it.id == liste }?.zeilen.orEmpty().filterNot { it.erledigt }
        val neu = zeilen.filter { z -> da.none { it.text.equals(z, ignoreCase = true) } }.map { Aenderung(liste, Was.DAZU, Aenderung.kennung(), it) }
        if (neu.isEmpty()) return leiste.sagen(getString(R.string.einkauf_schon_da, zeilen.joinToString(", ")))
        aendern(neu)
        zeigen(neu.last().zeile)
        leiste.sagen(getString(R.string.einkauf_gesagt, neu.joinToString(", ") { it.text.orEmpty() })) { aendern(neu.map { Aenderung(liste, Was.WEG, it.zeile) }) }
    }

    private fun loeschen(liste: String, zeilen: List<Zeile>) {
        aendern(zeilen.map { Aenderung(liste, Was.WEG, it.id) })
        val satz = zeilen.singleOrNull()?.let { getString(R.string.einkauf_geloescht, it.text) }
            ?: resources.getQuantityString(R.plurals.einkauf_geloescht_mehr, zeilen.size, zeilen.size)
        leiste.sagen(satz) { aendern(zeilen.flatMap { Aenderung.zurueck(liste, it) }) }
    }

    // --- what the screen shows --------------------------------------------------------

    private fun zeichnen() {
        val e = EinkaufStore.einkauf(this)
        val z = e?.let(::gewaehlt)
        stand(z != null)
        findViewById<View>(R.id.einkauf_eingabe).isVisible = z != null
        ansagen.anbieten(e?.gesagt == true)
        findViewById<View>(R.id.einkauf_verwalten).isVisible = z != null
        val rezepte = HomesPages.page(e?.rezepte)
        val eigene = z != null && z != e.zettel.firstOrNull() // another list has its name above it, and the way back
        findViewById<View>(R.id.einkauf_reiter).isVisible = rezepte != null && !eigene
        findViewById<Kopf>(R.id.einkauf_kopf).text = z?.name?.takeIf { eigene } ?: getString(R.string.einkauf_titel)
        zurueck.isEnabled = eigene
        val nein = EinkaufStore.nein(this)
        findViewById<TextView>(R.id.einkauf_nein).apply {
            isVisible = nein != null
            text = nein
        }
        auswahl(e?.zettel.orEmpty(), z)
        if (z != null && z.zeilen != gezeichnet) zeilen(z)
        gezeichnet = z?.zeilen
        findViewById<TextView>(R.id.einkauf_leer).apply {
            isVisible = if (z == null) ende != Nachtrag.Ende.ENTKOPPELT else z.zeilen.none { !it.erledigt }
            setText(if (z != null) R.string.einkauf_leer else if (ende == null) R.string.einkauf_laedt else R.string.einkauf_noch_nie)
        }
    }

    /** Quiet: nothing while Homes answers; else why the list may be old, and that what waits goes later. */
    private fun stand(da: Boolean) {
        val wartet = EinkaufStore.wartet(this).isNotEmpty()
        val satz = when (ende) {
            Nachtrag.Ende.KEIN_NETZ -> if (wartet) R.string.einkauf_wartet else R.string.einkauf_kein_netz
            Nachtrag.Ende.STUMM -> if (wartet) R.string.einkauf_stumm_wartet else R.string.einkauf_stumm
            Nachtrag.Ende.ENTKOPPELT -> R.string.einkauf_entkoppelt
            else -> null
        }
        findViewById<TextView>(R.id.einkauf_stand).apply {
            isVisible = satz != null && (da || ende == Nachtrag.Ende.ENTKOPPELT)
            satz?.let(::setText)
        }
    }

    /** The other lists, quiet below this one; one's own says that nobody else sees it. */
    private fun auswahl(alle: List<Zettel>, z: Zettel?) {
        val andere = alle.filter { it.id != z?.id }
        findViewById<View>(R.id.einkauf_wahl).isVisible = z != null && andere.isNotEmpty()
        val gruppe = findViewById<ViewGroup>(R.id.einkauf_wahl_gruppe)
        gruppe.removeAllViews()
        andere.forEach { l ->
            val offen = l.zeilen.count { !it.erledigt }.let { resources.getQuantityString(R.plurals.einkauf_offen, it, it) }
            gruppe.addView(reihe(gruppe, StartAngebot.Zeile("", Bilder.fuer(KannKey.EINKAUF), l.name) { zu(l.id) }, if (l.meine) getString(R.string.einkauf_nur_du, offen) else offen))
        }
    }

    private fun zu(liste: String?) {
        wahl = liste
        zeichnen()
    }

    private fun zeilen(z: Zettel) {
        val (erledigt, offen) = z.zeilen.partition { it.erledigt }
        reihen(findViewById(R.id.einkauf_offen), z.id, offen)
        reihen(findViewById(R.id.einkauf_erledigt), z.id, erledigt)
        findViewById<View>(R.id.einkauf_unten).isVisible = erledigt.isNotEmpty()
        findViewById<View>(R.id.einkauf_aufraeumen).setOnClickListener { loeschen(z.id, erledigt) }
    }

    private fun reihen(gruppe: ViewGroup, liste: String, zeilen: List<Zeile>) {
        gruppe.removeAllViews()
        zeilen.forEach { l ->
            val v = layoutInflater.inflate(R.layout.item_einkauf_zeile, gruppe, false)
            v.tag = l.id
            v.findViewById<CheckBox>(R.id.zeile_haken).isChecked = l.erledigt
            v.findViewById<TextView>(R.id.zeile_text).apply {
                text = l.text
                if (l.erledigt) {
                    paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    setTextColor(getColor(R.color.gestaltung_muted))
                }
            }
            v.findViewById<TextView>(R.id.zeile_herkunft).apply {
                // the recipes, or who wished it; the music wish's link is for Homes' page
                text = l.herkunft?.split(", ")?.filterNot { it.startsWith("http") }?.joinToString(", ")
                isVisible = !text.isNullOrBlank()
            }
            v.findViewById<View>(R.id.zeile_weg).apply {
                contentDescription = getString(R.string.einkauf_weg, l.text)
                setOnClickListener { loeschen(liste, listOf(l)) }
            }
            ViewCompat.setStateDescription(v, getString(if (l.erledigt) R.string.einkauf_abgehakt else R.string.einkauf_ist_offen))
            v.setOnClickListener { aendern(listOf(Aenderung(liste, if (l.erledigt) Was.OFFEN else Was.HAKEN, l.id))) }
            gruppe.addView(v)
        }
    }

    /** The new line scrolled to, once it is laid out. */
    private fun zeigen(zeile: String) {
        val gruppe = findViewById<ViewGroup>(R.id.einkauf_offen)
        gruppe.post { gruppe.findViewWithTag<View>(zeile)?.let { it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height)) } }
    }

    companion object {
        private const val WAHL = "wahl"
        private const val NOCHMAL_MS = 15_000L
    }
}
