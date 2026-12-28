package cloud.dopp.homes.teilen

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.addCallback
import androidx.core.text.toSpannable
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.data.Napi.GastNeu
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.fragen.Weitergeben
import cloud.dopp.homes.ui.KartenBlatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.HomesPages
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * „Gäste“ (owner 2026-12-27: „noch etwas chaotisch“), an admin's, from „Kontakte“: who waits for a yes, and a row for each
 * invitation with its one state; a tap opens it: what it may, who is in, its code. A guest's link switches what was ticked
 * here, only in the house's Wi-Fi and only after a yes. Someone who belongs to the house gets an account, on Homes' page
 * behind the login: this phone's token alone must not make one.
 */
class EinladenActivity : KartenBlatt(R.string.gaeste, HomesPages.GAESTE, Napi.GAESTE, Napi.GAESTE_TUN) {

    /** The form, open or not, and what is in it; kept while the screen is drawn anew. */
    private var formular = false
    private var name = ""
    private val gewaehlt = mutableMapOf<String, MutableSet<String>>()
    private val offen = mutableSetOf<String>()
    private var tage = TAGE

    /** The invitation that is open; none: the list. */
    private var eine: String? = null
    private var vorbeiAuf = false

    /** The invitations drawn last: one that is not among them is the new one. */
    private var bekannt = emptySet<String>()

    /** The new link and whose; only here, never kept: Homes says it once. */
    private var link: Pair<String, String>? = null

    private val angebot = Anbieten(this) { satz -> leiste.sagen(satz) }
    private val zurueck by lazy { onBackPressedDispatcher.addCallback(this, false) { zeige(false, null) } }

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

    private fun zeige(form: Boolean, id: String?) {
        formular = form
        eine = id
        findViewById<Kopf>(R.id.blatt_titel).gross = false
        zurueck.isEnabled = form || id != null
        nochmalZeichnen()
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val alle = objekte(o, GaesteJson.EINLADUNGEN)
        bekannt = alle.map { it.optString(FuerDichJson.ID) }.toSet()
        val e = alle.firstOrNull { it.optString(FuerDichJson.ID) == eine }
        if (eine != null && e == null) { // ended
            eine = null
            zurueck.isEnabled = formular
        }
        findViewById<Kopf>(R.id.blatt_titel).text = when {
            formular -> getString(R.string.wort_einladen)
            e != null -> e.optString(FuerDichJson.NAME)
            else -> getString(R.string.gaeste)
        }
        when {
            formular -> formular(o, inhalt)
            e != null -> einladung(o, e, inhalt)
            else -> liste(o, alle, inhalt)
        }
    }

    // --- the list and one invitation ------------------------------------------------------

    private fun liste(o: JSONObject, alle: List<JSONObject>, inhalt: ViewGroup) {
        worte(o, FuerDichJson.STUMM).forEach { zeile(inhalt, null, it) }
        val k = karte(inhalt, null)
        val fragen = objekte(o, GaesteJson.FRAGEN)
        fragen.forEach { f -> person(k, f) { zeige(false, wessen(f)) } }
        for (e in alle) {
            val id = e.optString(FuerDichJson.ID)
            if (objekte(e, GaesteJson.DABEI).isEmpty() && fragen.any { wessen(it) == id }) continue // who waits stands for it
            gast(k, e.optString(FuerDichJson.NAME), e.optString(BlattJson.TEXT), emptyList()) { zeige(false, id) }
        }
        if (alle.isEmpty()) zeile(k, null, getString(R.string.gaeste_keiner))
        val vorbei = objekte(o, GaesteJson.VORBEI)
        if (vorbei.isNotEmpty()) {
            val v = karte(inhalt, getString(R.string.fuer_dich_zu, getString(R.string.gaeste_vorbei), vorbei.size))
            vorbei.forEach { zeile(v, it.optString(BlattJson.TITEL), it.optString(BlattJson.TEXT)) }
            v.isVisible = vorbeiAuf
            (v.parent as View).setOnClickListener {
                vorbeiAuf = !vorbeiAuf
                v.isVisible = vorbeiAuf
            }
        }
        val satz = getString(R.string.einladen_konto)
        val rand = unten(R.string.gaeste_einladen) { zeige(true, null) }
        val konto = layoutInflater.inflate(R.layout.gaeste_konto, rand, false) as TextView
        konto.text = satz.toSpannable().apply { setSpan(ForegroundColorSpan(getColor(R.color.gestaltung_accent)), satz.lastIndexOf('?') + 1, length, 0) }
        konto.setOnClickListener { oeffnen(HomesPages.PERSONEN) }
        rand.addView(konto)
    }

    /** The invitation the button of the row [z] names: `<invitation>.<person>`. */
    private fun wessen(z: JSONObject) = objekte(z, FuerDichJson.KNOEPFE).firstOrNull()?.optString(FuerDichJson.NAME).orEmpty().substringBefore('.')

    private fun einladung(o: JSONObject, e: JSONObject, inhalt: ViewGroup) {
        val id = e.optString(FuerDichJson.ID)
        val name = e.optString(FuerDichJson.NAME)
        val fragen = objekte(o, GaesteJson.FRAGEN).filter { wessen(it) == id }
        if (fragen.isNotEmpty()) karte(inhalt, null).let { k -> fragen.forEach { person(k, it) } }
        zeile(karte(inhalt, getString(R.string.gaeste_darf)), null, e.optString(GaesteJson.DARF))
        val drin = objekte(e, GaesteJson.DABEI)
        if (drin.isNotEmpty()) karte(inhalt, getString(R.string.gaeste_dabei)).let { k -> drin.forEach { person(k, it) } }
        unten(R.string.wort_qr_zeigen) { code(id, it) }
        unten(R.string.gaeste_beenden, leise = true) {
            antworten(
                JSONObject().put(FuerDichJson.TUN, GastNeu.BEENDEN).put(FuerDichJson.NAME, id)
                    .put(FuerDichJson.WORT, getString(R.string.gaeste_beenden)).put(FuerDichJson.FRAGE, getString(R.string.gaeste_beenden_frage, name)),
            )
        }
    }

    /** Somebody, with their buttons on the row: Homes' words, the fitting one filled and last. */
    private fun person(ziel: ViewGroup, z: JSONObject, auf: (() -> Unit)? = null) =
        gast(ziel, z.optString(BlattJson.TITEL), z.optString(BlattJson.TEXT), objekte(z, FuerDichJson.KNOEPFE).sortedBy { it.optBoolean(FuerDichJson.HAUPT) }, auf)

    private fun gast(ziel: ViewGroup, name: String, text: String, knoepfe: List<JSONObject>, auf: (() -> Unit)?) {
        val v = layoutInflater.inflate(R.layout.item_gast, ziel, false)
        v.findViewById<TextView>(R.id.gast_kreis).text = KontaktFragenActivity.initialen(name)
        v.findViewById<TextView>(R.id.gast_name).text = name
        val wartet = knoepfe.any { it.optBoolean(FuerDichJson.HAUPT) }
        v.findViewById<TextView>(R.id.gast_text).apply {
            this.text = text
            if (wartet) setTextColor(getColor(R.color.gestaltung_accent))
        }
        v.findViewById<View>(R.id.gast_weiter).isVisible = knoepfe.isEmpty()
        val reihe = v.findViewById<ViewGroup>(R.id.gast_knoepfe)
        for (k in knoepfe) {
            val b = layoutInflater.inflate(R.layout.gast_knopf, reihe, false) as TextView
            b.text = k.optString(FuerDichJson.WORT)
            if (k.optBoolean(FuerDichJson.HAUPT)) {
                b.setBackgroundResource(R.drawable.btn_homes)
                b.setTextColor(getColor(R.color.gestaltung_accent_ink))
            }
            b.setOnClickListener { antworten(k) }
            reihe.addView(b)
        }
        auf?.let { v.setOnClickListener { _ -> it() } }
        ziel.addView(v)
    }

    /** What this page is there for, under the thumb. */
    private fun unten(wort: Int, leise: Boolean = false, los: (TextView) -> Unit): ViewGroup {
        val rand = findViewById<ViewGroup>(R.id.blatt_rand)
        val v = layoutInflater.inflate(R.layout.gaeste_knopf, rand, false) as Button
        v.setText(wort)
        if (leise) {
            v.setBackgroundResource(R.drawable.btn_homes_ruhig)
            v.setTextColor(getColor(R.color.gestaltung_ink))
        }
        v.setOnClickListener { los(v) }
        rand.addView(v)
        return rand
    }

    // --- the code --------------------------------------------------------------------------

    /** A new code at once: Homes keeps no old one to show. The one made on this screen stays good, it may be on its way to someone. */
    private fun code(id: String, knopf: TextView) {
        if (link?.first == id) return zeigen()
        tun(Napi.GAESTE_TUN, JSONObject().put(FuerDichJson.TUN, GastNeu.NEUER).put(FuerDichJson.NAME, id), knopf, R.string.wort_moment) { o -> neu(id, o) }
    }

    private fun neu(id: String, o: JSONObject?) {
        link = id to (o?.let { HomesHttp.text(it, FuerDichJson.LINK) } ?: return)
        zeige(false, id)
        zeigen()
    }

    /** The code in its sheet, as bright as the screen gets, and the two other ways to hand it over. */
    private fun zeigen() {
        val url = link?.second ?: return
        angebot.abbrechen()
        val d = BottomSheetDialog(this, R.style.Theme_Homes_Sheet)
        d.setContentView(R.layout.gast_qr)
        d.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        d.behavior.skipCollapsed = true
        d.findViewById<ImageView>(R.id.gast_qr)?.run { setImageBitmap(Visitenkarte.qrBild(url, layoutParams.width)) }
        d.findViewById<View>(R.id.gast_schicken)?.setOnClickListener {
            d.dismiss()
            startActivity(Weitergeben.anders(url, getString(R.string.einladen_schicken)))
        }
        d.findViewById<View>(R.id.gast_nfc)?.setOnClickListener {
            d.dismiss()
            angebot.starten(getString(R.string.wort_einladen), AustauschActivity.ndef(url))
        }
        d.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL } }
        d.show()
    }

    // --- the form ------------------------------------------------------------------------

    private fun formular(o: JSONObject, inhalt: ViewGroup) {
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
        musik.forEach { haken(m, it.optString(GaesteJson.FELD), it.optString(GaesteJson.WERT), it.optString(BlattJson.TEXT)) }
        v.findViewById<RadioGroup>(R.id.einladen_dauer).apply {
            check(DAUER.entries.first { it.value == tage }.key)
            setOnCheckedChangeListener { _, id -> tage = DAUER.getValue(id) }
        }
        unten(R.string.wort_einladen, los = ::anlegen)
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
        val vorher = bekannt
        tun(Napi.GAESTE_TUN, body, knopf, R.string.einladen_laeuft) { o ->
            if (o == null) return@tun
            name = ""
            gewaehlt.clear()
            neu((bekannt - vorher).firstOrNull().orEmpty(), o)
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
