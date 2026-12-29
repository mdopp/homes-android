package cloud.dopp.homes.kontakte

import android.app.Activity
import cloud.dopp.homes.ui.objekte
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.LeuteJson
import cloud.dopp.homes.data.Napi.LeuteTun
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.fragen.KontaktWahl
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.HomesKontoActivity
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.SeiteActivity
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONArray
import org.json.JSONObject

/**
 * Somebody of Kontakte (owner 2026-12-26): what is known, a tap calls, writes or shows the way; „Daten prüfen lassen“ asks the
 * person themselves. It is the list's answer, so it is there at once and without a net. „Bearbeiten“ is the phone's own form
 * ([ImTelefon]); the groups are ticked here, and an answer that came back on a link is taken over or dropped here (owner 2026-12-27).
 */
class KontaktActivity : MenschenBlatt(R.string.kontakt, HomesPages.KONTAKTE, Napi.KONTAKTE_LISTE) {
    override val kopfGross = false

    /** What was ticked otherwise than Homes proposes, by the answer and the change. */
    private val genommen = mutableMapOf<String, Boolean>()
    private var bearbeitet = Long.MIN_VALUE / 2
    private val telefon = ImTelefon(this, { bearbeitet = SystemClock.elapsedRealtime() }) { satz, abgleich ->
        if (abgleich) {
            fragen(getString(R.string.konto_title), getString(satz), R.drawable.ic_konto) { startActivity(Intent(this, HomesKontoActivity::class.java)) }
        } else {
            leiste.sagen(getString(satz))
        }
    }

    /** Back from the form the change is on its way to Homes. */
    override fun wartet(o: JSONObject): Boolean = SystemClock.elapsedRealtime() - bearbeitet < UNTERWEGS_MS

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val teile = objekte(o, LeuteJson.TEILE)
        val teil = teile.firstOrNull { it.optString(LeuteJson.TITEL) == intent.getStringExtra(TEIL) }
        val uid = intent.getStringExtra(UID).orEmpty()
        val k = teil?.let { objekte(it, LeuteJson.KONTAKTE) }.orEmpty().firstOrNull {
            it.optString(LeuteJson.UID) == uid && (uid.isNotEmpty() || it.optString(LeuteJson.NAME) == intent.getStringExtra(NAME))
        }
        if (teil == null || k == null) {
            zeile(inhalt, null, getString(R.string.kontakt_weg))
            return
        }
        val name = k.optString(LeuteJson.NAME)
        val (spitz, zeilen) = objekte(k, LeuteJson.ZEILEN).partition { it.optString(LeuteJson.ART) == SPITZNAME }
        kopf(inhalt, name, spitz.joinToString { it.optString(LeuteJson.WERT) }, uid, teil === teile.first())
        k.optJSONObject(LeuteJson.ANTWORT)?.let { antwort(it, inhalt) }
        angaben(k, zeilen, inhalt)
        knoepfe(inhalt, objekte(k, LeuteJson.KNOEPFE)) { b, _ ->
            HomesHttp.text(b, FuerDichJson.LINK)?.let { Abschnitte.oeffnen(this, it.toUri()) }
                ?: startActivity(SeiteActivity.intent(this, b.optString(LeuteJson.SEITE), b.optString(FuerDichJson.NAME), name))
        }
        gruppen(inhalt, uid, worte(teil, LeuteJson.GRUPPEN), worte(k, LeuteJson.GRUPPEN))
        if (teil.optBoolean(LeuteJson.FRAGEN) && uid.isNotEmpty()) {
            layoutInflater.inflate(R.layout.kontakt_pruefen, unten).findViewById<View>(R.id.kontakt_pruefen).setOnClickListener {
                if (!KontaktWahl.fragen(this, name, uid)) leiste.sagen(getString(R.string.link_aus))
            }
        }
    }

    /** Numbers, addresses, dates, and what is missing. */
    private fun angaben(k: JSONObject, zeilen: List<JSONObject>, inhalt: ViewGroup) {
        val was = karte(inhalt, null)
        zeilen.forEach { z ->
            val wert = z.optString(LeuteJson.WERT)
            tippen(zeile(was, wert, z.optString(LeuteJson.TEXT)), ziel(z.optString(LeuteJson.ART), wert))
        }
        if (zeilen.isEmpty()) zeile(was, null, getString(R.string.kontakt_leer))
        HomesHttp.text(k, LeuteJson.FEHLT)?.let { zeile(was, null, getString(R.string.kontakt_fehlt, it)) }
    }

    /** Who it is, and „Bearbeiten“ where the phone may have them. */
    private fun kopf(inhalt: ViewGroup, name: String, spitz: String, uid: String, haushalt: Boolean) {
        wer(inhalt, name, spitz).apply {
            isVisible = uid.isNotEmpty()
            setOnClickListener { telefon.bearbeiten(uid, haushalt) }
        }
    }

    /** [alle] to tick for who may; for the others the ones they are in. */
    private fun gruppen(inhalt: ViewGroup, uid: String, alle: List<String>, drin: List<String>) {
        if (alle.isEmpty() && drin.isEmpty()) return
        val k = karte(inhalt, getString(R.string.kontakt_gruppen))
        if (alle.isEmpty()) {
            zeile(k, drin.joinToString(), null)
            return
        }
        val chips = layoutInflater.inflate(R.layout.kontakt_gruppen, k, false) as ViewGroup
        k.addView(chips)
        for (g in alle) {
            val c = layoutInflater.inflate(R.layout.austausch_chip, chips, false) as CheckBox
            c.text = g
            c.isChecked = g in drin
            c.setOnCheckedChangeListener { _, ja -> senden(if (ja) LeuteTun.GRUPPE_DAZU else LeuteTun.GRUPPE_WEG, uid, null) { put(LeuteTun.WERT, g) } }
            chips.addView(c)
        }
    }

    /** What came back on a link: each change with its tick, and the ways to end it. */
    private fun antwort(o: JSONObject, inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.kontakt_antwort, inhalt, false)
        inhalt.addView(v)
        v.findViewById<TextView>(R.id.antwort_text).text = o.optString(LeuteJson.TEXT)
        val ziel = v.findViewById<ViewGroup>(R.id.antwort_zeilen)
        worte(o, LeuteJson.HINWEISE).forEach { zeile(ziel, null, it) }
        val knoepfe = objekte(o, LeuteJson.KNOEPFE)
        val nimm = mutableSetOf<Int>()
        for (z in objekte(o, LeuteJson.ZEILEN)) {
            val nr = z.optInt(LeuteJson.NR)
            val merk = knoepfe.firstOrNull()?.optString(LeuteTun.NAME) + "/" + nr
            aenderung(ziel, z, genommen[merk] ?: z.optBoolean(LeuteJson.AN)) { ja ->
                genommen[merk] = ja
                if (ja) nimm += nr else nimm -= nr
            }
        }
        knoepfe(v.findViewById(R.id.antwort_knoepfe), knoepfe) { b, knopf ->
            val los = { senden(b.optString(LeuteTun.TUN), b.optString(LeuteTun.NAME), knopf) { put(LeuteTun.NIMM, JSONArray(nimm.sorted())) } }
            val frage = HomesHttp.text(b, FuerDichJson.FRAGE)
            if (frage == null) los() else fragen(b.optString(FuerDichJson.WORT), frage, R.drawable.ic_nicht, los)
        }
    }

    private fun aenderung(ziel: ViewGroup, z: JSONObject, an: Boolean, merken: (Boolean) -> Unit) {
        val v = layoutInflater.inflate(R.layout.kontakt_aenderung, ziel, false)
        val vorher = HomesHttp.text(z, LeuteJson.VORHER)
        val wert = HomesHttp.text(z, LeuteJson.WERT)
        val was = when {
            vorher != null && wert != null -> getString(R.string.kontakt_statt, wert, vorher)
            vorher != null -> getString(R.string.kontakt_faellt_weg, vorher)
            else -> wert
        }
        v.findViewById<CheckBox>(R.id.aenderung_nimm).apply {
            text = listOfNotNull(z.optString(LeuteJson.TEXT), was, HomesHttp.text(z, LeuteJson.HINWEIS)).joinToString("\n")
            setOnCheckedChangeListener { _, ja -> merken(ja) }
            isChecked = an
        }
        HomesHttp.text(z, LeuteJson.BILD)?.let { b ->
            val jpg = runCatching { Base64.decode(b, Base64.DEFAULT) }.getOrNull() ?: return@let
            v.findViewById<ImageView>(R.id.aenderung_bild).apply {
                setImageBitmap(BitmapFactory.decodeByteArray(jpg, 0, jpg.size))
                isVisible = true
            }
        }
        ziel.addView(v)
    }

    /** [liste] side by side, the fitting one filled. */
    private fun knoepfe(ziel: ViewGroup, liste: List<JSONObject>, los: (JSONObject, TextView) -> Unit) {
        if (liste.isEmpty()) return
        val reihe = LinearLayout(this).also(ziel::addView)
        liste.forEachIndexed { i, b ->
            val v = layoutInflater.inflate(R.layout.blatt_knopf, reihe, false) as TextView
            v.text = b.optString(FuerDichJson.WORT)
            if (b.optBoolean(FuerDichJson.HAUPT)) {
                v.setBackgroundResource(R.drawable.btn_homes)
                v.setTextColor(getColor(R.color.gestaltung_accent_ink))
            }
            if (i > 0) (v.layoutParams as LinearLayout.LayoutParams).marginStart = resources.getDimensionPixelSize(R.dimen.space_sm)
            v.setOnClickListener { los(b, v) }
            reihe.addView(v)
        }
    }

    private fun fragen(wort: String, frage: String, bild: Int, los: () -> Unit) {
        val ja = ActionItem(0, ActionTone.PRIMARY, icon = bild, wort = wort)
        ActionDialog.show(this, wort, frage, ActionSheet(listOf(ja)), { los() }, {}, paintScrim = false)
    }

    private fun senden(was: String, name: String, knopf: TextView?, dazu: JSONObject.() -> Unit) {
        val body = JSONObject().put(LeuteTun.TUN, was).put(LeuteTun.NAME, name).apply(dazu)
        tun(Napi.KONTAKTE_TUN, body, knopf, R.string.wort_moment) { o -> o?.let { HomesHttp.text(it, Napi.BlattJson.SATZ) }?.let { leiste.sagen(it) } }
    }

    private fun tippen(v: View, i: Intent?) {
        v.findViewById<View>(R.id.zeile_weiter).isVisible = i != null
        i ?: return
        v.setOnClickListener {
            try {
                startActivity(i)
            } catch (ignored: ActivityNotFoundException) {
                leiste.sagen(getString(R.string.kontakt_keine_app))
            }
        }
    }

    private fun ziel(art: String, wert: String): Intent? = when (art) {
        KontakteActivity.TELEFON -> Intent(Intent.ACTION_DIAL, "tel:$wert".toUri())
        MAIL -> Intent(Intent.ACTION_SENDTO, "mailto:$wert".toUri())
        ADRESSE -> Intent(Intent.ACTION_VIEW, "geo:0,0?q=${Uri.encode(wert)}".toUri())
        else -> null
    }

    companion object {
        private const val TEIL = "teil"
        private const val NAME = "name"
        private const val UID = "uid"
        private const val SPITZNAME = "spitzname"
        private const val UNTERWEGS_MS = 60_000L
        private const val MAIL = "mail"
        private const val ADRESSE = "adresse"

        /** The page of [k] of the part [teil]. */
        fun intent(ctx: Context, teil: String, k: JSONObject): Intent = Intent(ctx, KontaktActivity::class.java)
            .putExtra(TEIL, teil).putExtra(UID, k.optString(LeuteJson.UID)).putExtra(NAME, k.optString(LeuteJson.NAME))
    }
}

/** Somebody's page begins with who it is, [unter] smaller below; back comes „Bearbeiten“. */
internal fun Activity.wer(ziel: ViewGroup, name: String, unter: String): View {
    layoutInflater.inflate(R.layout.kontakt_kopf, ziel)
    ziel.findViewById<TextView>(R.id.kontakt_kreis).text = KontaktFragenActivity.initialen(name)
    ziel.findViewById<TextView>(R.id.kontakt_name).text = name
    ziel.findViewById<TextView>(R.id.kontakt_spitz).apply {
        text = unter
        isVisible = unter.isNotEmpty()
    }
    return ziel.findViewById(R.id.kontakt_bearbeiten)
}

/** A page about people, with their sign and colour in its head. */
abstract class MenschenBlatt(@StringRes titel: Int, seite: String, lesen: Napi.Endpoint) : Blatt(titel, seite, lesen) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_kontakte, R.color.bereich_menschen)
    }
}
