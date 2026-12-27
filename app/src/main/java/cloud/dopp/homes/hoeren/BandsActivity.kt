package cloud.dopp.homes.hoeren

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.MixJson
import cloud.dopp.homes.data.Napi.MixWort
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.ui.SuchBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * „Was magst du?“ (owner 2026-12-25): bands to tap, each brings fitting ones; the field narrows them, its plus looks one up.
 * A tap shows at once; Homes hears of one after the other, however fast one taps.
 */
class BandsActivity : SuchBlatt(R.string.bands_titel, HomesPages.MUSIK_FUER_DICH, Napi.MIX, R.string.bands_feld, R.string.bands_dazu) {
    override val vorrat = "bands"
    override val imTelefon = true

    /** Tapped and not yet at Homes, the oldest first. */
    private val getippt = ArrayDeque<String>()
    private var unterwegs = false
    private var fertig = false
    private val datei = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::lesen) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        feld.setOnEditorActionListener { _, _, _ -> neu(); true }
    }

    override fun neu() {
        if (gesucht.isEmpty()) return leiste.sagen(getString(R.string.bands_schreiben))
        tun(MixWort.SUCHEN, R.string.suche_sucht, gesucht) { feld.setText("") }
    }

    override fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup) {
        val alle = objekte(o, MixJson.BANDS)
        val mag = alle.count(::mag)
        layoutInflater.inflate(R.layout.bands, inhalt)
        val gitter = findViewById<ViewGroup>(R.id.bands_gitter)
        val da = alle.filter { Suche.passt(worte, it.optString(MixJson.NAME)) }
        findViewById<View>(R.id.bands_nichts).isVisible = da.isEmpty()
        da.chunked(SPALTEN).forEach { reihe ->
            val r = LinearLayout(this)
            gitter.addView(r)
            repeat(SPALTEN) { i -> band(r, reihe.getOrNull(i)) }
        }
        findViewById<View>(R.id.bands_mehr).setOnClickListener { tun(MixWort.MEHR, R.string.suche_sucht) }
        verlauf(karte(inhalt, null), HomesHttp.text(o, MixJson.VERLAUF))
        layoutInflater.inflate(R.layout.bands_fertig, findViewById(R.id.blatt_rand))
        findViewById<Button>(R.id.bands_fertig).apply {
            text = if (mag > 0) getString(R.string.bands_fertig, resources.getQuantityString(R.plurals.bands_zahl, mag, mag)) else getString(R.string.bands_ohne)
            setOnClickListener {
                fertig = true
                weiter()
            }
        }
    }

    private fun mag(b: JSONObject) = b.optBoolean(MixJson.MAG) != (getippt.count { it == b.optString(MixJson.NAME) } % 2 == 1)

    private fun band(reihe: ViewGroup, b: JSONObject?) {
        val v = layoutInflater.inflate(R.layout.item_band, reihe, false)
        reihe.addView(v)
        v.isInvisible = b == null // keeps the last row's columns
        if (b == null) return
        val name = b.optString(MixJson.NAME)
        v.findViewById<TextView>(R.id.band_name).text = name
        bandBild(v.findViewById(R.id.band_bild), b)
        v.isSelected = mag(b)
        v.findViewById<View>(R.id.band_haken).isVisible = v.isSelected
        v.setOnClickListener {
            getippt.addLast(name)
            nochmalZeichnen()
            weiter()
        }
    }

    /** The next tap to Homes; after the last one the mix, when „Fertig“ was tapped. */
    private fun weiter() {
        if (unterwegs) return
        val name = getippt.firstOrNull()
        unterwegs = name != null || fertig
        if (name != null) {
            tun(Napi.MIX_TUN, body(MixWort.BAND, name), TextView(this), R.string.fuer_dich_moment) {
                getippt.removeFirst()
                unterwegs = false
                nochmalZeichnen()
                weiter()
            }
        } else if (fertig) {
            fertig = false
            tun(Napi.MIX_TUN, body(MixWort.MISCHEN), findViewById<Button>(R.id.bands_fertig), R.string.musik_mischt) {
                unterwegs = false
                if (it != null) finish()
            }
        }
    }

    // --- what was heard in YouTube Music ----------------------------------------------

    private fun verlauf(ziel: ViewGroup, da: String?) {
        val v = layoutInflater.inflate(R.layout.item_blatt_zeile, ziel, false)
        v.findViewById<TextView>(R.id.zeile_titel).setText(if (da == null) R.string.verlauf_holen else R.string.verlauf_da)
        v.findViewById<TextView>(R.id.zeile_unter).text = da ?: getString(R.string.verlauf_was)
        v.findViewById<View>(R.id.zeile_weiter).isVisible = true
        v.setOnClickListener { if (da == null) datei.launch(arrayOf("*/*")) else vergessen() }
        ziel.addView(v)
    }

    private fun vergessen() = ActionDialog.show(
        this, getString(R.string.verlauf_da), getString(R.string.verlauf_weg_frage),
        ActionSheet(listOf(ActionItem(0, ActionTone.PRIMARY, icon = R.drawable.ic_nicht, wort = getString(R.string.verlauf_weg)))), { tun(MixWort.VERGESSEN, R.string.fuer_dich_moment) }, {}, paintScrim = false,
    )

    private fun lesen(uri: Uri) {
        leiste.sagen(getString(R.string.verlauf_liest))
        thread(name = "verlauf") {
            val fund = Verlauf.lesen(this, uri)
            runOnUiThread {
                when {
                    isDestroyed -> Unit
                    fund is Verlauf.Fund.Lieder -> tun(MixWort.VERLAUF, R.string.verlauf_uebernimmt, lieder = fund.lieder)
                    else -> leiste.sagen(getString((fund as Verlauf.Fund.Nichts).warum))
                }
            }
        }
    }

    private fun body(was: String, name: String? = null, lieder: JSONArray? = null): JSONObject = JSONObject().put(FuerDichJson.TUN, was).putOpt(MixJson.NAME, name).putOpt(MixJson.LIEDER, lieder)

    private fun tun(was: String, @StringRes warte: Int, name: String? = null, lieder: JSONArray? = null, dann: () -> Unit = {}) = tun(Napi.MIX_TUN, body(was, name, lieder), null, warte) { o ->
        HomesHttp.text(o, BlattJson.SATZ)?.let { leiste.sagen(it) }
        if (o != null) dann()
    }

    private companion object {
        const val SPALTEN = 3
    }
}
