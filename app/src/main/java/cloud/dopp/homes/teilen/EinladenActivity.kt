package cloud.dopp.homes.teilen

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.addCallback
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.data.Napi.GastNeu
import cloud.dopp.homes.fragen.Weitergeben
import cloud.dopp.homes.ui.KartenBlatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * „Einladen“ (owner 2026-12-26), an admin's, from „Kontakte“: someone who visits gets a link that switches what is ticked
 * here, only in the house's Wi-Fi and only after a yes; below, who is invited, each with their answers. Someone who
 * belongs to the house gets an account, on Homes' page behind the login: this phone's token alone must not make one.
 */
class EinladenActivity : KartenBlatt(R.string.einladen, HomesPages.GAESTE, Napi.GAESTE, Napi.GAESTE_TUN) {

    /** The form, open or not, and what is in it; kept while the screen is drawn anew. */
    private var formular = false
    private var name = ""
    private val gewaehlt = mutableMapOf<String, MutableSet<String>>()
    private val offen = mutableSetOf<String>()
    private var tage = TAGE

    /** The new link, for whom; only here, never kept: Homes says it once. */
    private var link: String? = null
    private var satz: String? = null

    private val angebot = Anbieten(this) { satz -> leiste.sagen(satz) }
    private val zurueck by lazy { onBackPressedDispatcher.addCallback(this, false) { zeige(false) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            bereich(R.drawable.ic_modul_kontakte, R.color.bereich_menschen)
            gross = Kopf.vonAussen(this@EinladenActivity, savedInstanceState)
        }
    }

    override fun onResume() {
        super.onResume()
        angebot.vorn()
    }

    override fun onPause() {
        angebot.weg()
        super.onPause()
    }

    override fun onDestroy() {
        angebot.zu(isFinishing)
        super.onDestroy()
    }

    /** While a link is out, whoever opened it shows here soon. */
    override fun wartet(o: JSONObject): Boolean = link != null

    /** The link stays out of what the phone keeps. */
    override fun ergaenzen(neu: JSONObject, alt: JSONObject) {
        neu.remove(FuerDichJson.LINK)
    }

    override fun getan(o: JSONObject) {
        link = HomesHttp.text(o, FuerDichJson.LINK) ?: return super.getan(o)
        satz = HomesHttp.text(o, Napi.BlattJson.SATZ)
        zeige(false)
        qr()
    }

    private fun zeige(form: Boolean) {
        formular = form
        zurueck.isEnabled = form
        nochmalZeichnen()
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        if (formular) return formular(o, inhalt, unten)
        if (link != null) weitergeben(inhalt)
        val wer = karte(inhalt, null)
        weg(wer, R.string.einladen_besuch, R.string.einladen_besuch_was) { zeige(true) }
        weg(wer, R.string.einladen_konto, R.string.einladen_konto_was) { oeffnen(HomesPages.PERSONEN) }
        karten(o, inhalt)
    }

    private fun weg(ziel: ViewGroup, titel: Int, was: Int, los: () -> Unit) {
        zeile(ziel, getString(titel), getString(was)).apply {
            findViewById<View>(R.id.zeile_weiter).isVisible = true
            setOnClickListener { los() }
        }
    }

    // --- the new link -------------------------------------------------------------------

    private fun weitergeben(inhalt: ViewGroup) {
        val k = karte(inhalt, satz)
        weg(k, R.string.einladen_qr, R.string.einladen_qr_was) { qr() }
        weg(k, R.string.einladen_schicken, R.string.einladen_schicken_was) {
            startActivity(Weitergeben.anders(link.orEmpty(), getString(R.string.einladen_schicken)))
        }
        weg(k, R.string.einladen_nfc, R.string.einladen_nfc_was) { link?.let { angebot.starten(getString(R.string.einladen), AustauschActivity.ndef(it)) } }
    }

    private fun qr() {
        angebot.abbrechen()
        link?.let { Anbieten.qr(this, getString(R.string.einladen_qr_titel), it) }
    }

    // --- the form ------------------------------------------------------------------------

    private fun formular(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val v = LayoutInflater.from(this).inflate(R.layout.einladen_formular, inhalt)
        v.findViewById<EditText>(R.id.einladen_name).apply {
            setText(name)
            doAfterTextChanged { name = it.toString() }
        }
        worte(o, FuerDichJson.STUMM).forEach { zeile(inhalt, null, it) }
        val raeume = v.findViewById<ViewGroup>(R.id.einladen_raeume)
        objekte(o, GaesteJson.RAEUME).forEach { raum(raeume, it) }
        val musik = objekte(o, GastNeu.MUSIK)
        v.findViewById<View>(R.id.einladen_musik_teil).isVisible = musik.isNotEmpty()
        val m = v.findViewById<ViewGroup>(R.id.einladen_musik)
        musik.forEach { haken(m, it.optString(GaesteJson.FELD), it.optString(GaesteJson.WERT), it.optString(Napi.BlattJson.TEXT)) }
        v.findViewById<RadioGroup>(R.id.einladen_dauer).apply {
            check(DAUER.entries.first { it.value == tage }.key)
            setOnCheckedChangeListener { _, id -> tage = DAUER.getValue(id) }
        }
        LayoutInflater.from(this).inflate(R.layout.einladen_knopf, unten).findViewById<Button>(R.id.einladen_los).setOnClickListener { anlegen(it as TextView) }
    }

    /** A room as a whole; its things one by one only when asked for, or when they are in no room. */
    private fun raum(ziel: ViewGroup, r: JSONObject) {
        val wert = HomesHttp.text(r, GaesteJson.WERT)
        val titel = r.optString(FuerDichJson.NAME)
        val dinge = objekte(r, GaesteJson.DINGE)
        val v = LayoutInflater.from(this).inflate(R.layout.einladen_raum, ziel, false)
        val einzeln = v.findViewById<ViewGroup>(R.id.raum_einzeln)
        dinge.forEach { haken(einzeln, GastNeu.GERAET, it.optString(FuerDichJson.ID), it.optString(FuerDichJson.NAME)) }
        fun auf() {
            einzeln.isVisible = titel in offen
        }
        v.findViewById<CompoundButton>(R.id.raum_ganz).apply {
            text = titel
            isEnabled = wert != null
            if (wert != null) verbinden(this, GastNeu.RAUM, wert) else buttonTintList = ColorStateList.valueOf(getColor(android.R.color.transparent))
        }
        v.findViewById<TextView>(R.id.raum_dinge).apply {
            text = dinge.joinToString { it.optString(FuerDichJson.NAME) }
            setOnClickListener {
                if (!offen.remove(titel)) offen += titel
                auf()
            }
        }
        auf()
        ziel.addView(v)
    }

    private fun haken(ziel: ViewGroup, feld: String, wert: String, wort: String) {
        val v = LayoutInflater.from(this).inflate(R.layout.einladen_haken, ziel, false) as CompoundButton
        v.text = wort
        verbinden(v, feld, wert)
        ziel.addView(v)
    }

    private fun verbinden(v: CompoundButton, feld: String, wert: String) {
        val an = gewaehlt.getOrPut(feld) { mutableSetOf() }
        v.isChecked = wert in an
        v.setOnCheckedChangeListener { _, ja -> if (ja) an += wert else an -= wert }
    }

    private fun anlegen(knopf: TextView) {
        val body = JSONObject().put(FuerDichJson.TUN, GastNeu.NEU).put(FuerDichJson.NAME, name.trim()).put(GastNeu.BIS, bis())
        listOf(GastNeu.RAUM, GastNeu.GERAET, GastNeu.MUSIK, GastNeu.LISTE).forEach { body.put(it, JSONArray(gewaehlt[it].orEmpty().toList())) }
        tun(Napi.GAESTE_TUN, body, knopf, R.string.einladen_laeuft) { o ->
            if (o == null) return@tun
            name = ""
            gewaehlt.clear()
            getan(o)
        }
    }

    /** The last day it opens, for Homes; none: until ended. */
    private fun bis(): String {
        if (tage < 0) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Calendar.getInstance().apply { add(Calendar.DATE, tage) }.time)
    }

    private companion object {
        const val TAGE = 3
        val DAUER = mapOf(R.id.einladen_heute to 0, R.id.einladen_drei to TAGE, R.id.einladen_woche to 7, R.id.einladen_immer to -1)
    }
}
