package cloud.dopp.homes.kontakte

import cloud.dopp.homes.ui.objekte
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.net.toUri
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.Napi.LeuteJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.fragen.KontaktFragenActivity
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.teilen.Austausch
import cloud.dopp.homes.teilen.EinladenActivity
import cloud.dopp.homes.teilen.GastReihen
import cloud.dopp.homes.teilen.KarteWahl
import cloud.dopp.homes.teilen.LinkSchicken
import cloud.dopp.homes.teilen.Visitenkarte
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.SeiteActivity
import cloud.dopp.homes.ui.SuchBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.Frage
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * Kontakte (owner 2026-12-26: „die Kontakte sind auch nur gewachsen nicht geplant“): the people in the middle. The field
 * finds in all of them; without it one's own card, then one part at a time: the house's, one's own, an admin's guests. A tap
 * opens somebody ([KontaktActivity]), the receiver calls; the plus has every way somebody is added.
 */
class KontakteActivity : SuchBlatt(R.string.kontakte_titel, HomesPages.KONTAKTE, Napi.KONTAKTE_LISTE, R.string.kontakte_feld, R.string.kontakte_neu) {
    private var teil = 0

    /** Only who lacks something. */
    private var unvollstaendig = false

    /** The rows drawn so far, by what they show: hundreds are not made anew for every letter typed. */
    private val gemacht = HashMap<String, View>()

    private val wahl = KarteWahl(this) { warum ->
        warum?.let { leiste.sagen(getString(it)) }
        nochmalZeichnen()
    }
    private val link = LinkSchicken(this) { s -> leiste.sagen(LinkSchicken.zeile(this, s) ?: getString(R.string.link_laeuft)) }

    private val gaeste = GastReihen(this, ::antworten)

    override val imTelefon = true

    /** One's own card is there without a net, too. */
    override val ohne = JSONObject()

    override fun onCreate(savedInstanceState: Bundle?) {
        teil = savedInstanceState?.getInt(TEIL) ?: 0
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_modul_kontakte, R.color.bereich_menschen)
    }

    override fun onResume() {
        super.onResume()
        Austausch.getippt = false // back here: a tap that opened nothing releases nothing later
        EinladenActivity.gesagt?.let { leiste.sagen(it) }
        EinladenActivity.gesagt = null
        nochmalZeichnen() // what „Teilen“ shows may be another choice now
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(TEIL, teil)
    }

    override fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup) {
        val teile = objekte(o, LeuteJson.TEILE)
        if (worte.isNotEmpty()) return gefunden(teile, worte, inhalt)
        meine(inhalt)
        if (teile.isEmpty()) return
        teil = teil.coerceIn(teile.indices)
        val leiste = layoutInflater.inflate(R.layout.kontakte_teile, inhalt, false) as ViewGroup
        teile.forEachIndexed { i, t ->
            val v = layoutInflater.inflate(R.layout.kontakte_teil, leiste, false) as TextView
            v.text = t.optString(LeuteJson.TITEL)
            v.isSelected = i == teil
            v.setOnClickListener {
                teil = i
                unvollstaendig = false
                nochmalZeichnen()
            }
            leiste.addView(v)
        }
        inhalt.addView(leiste)
        val t = teile[teil]
        if (t.optBoolean(LeuteJson.GAESTE)) return gaeste.liste(o, inhalt)
        val da = objekte(t, LeuteJson.KONTAKTE)
        val offen = da.filter { it.has(LeuteJson.FEHLT) }
        wege(inhalt, t, offen.size)
        val k = karte(inhalt, null)
        (if (unvollstaendig) offen else da).forEach { person(k, t, it) }
        HomesHttp.text(t, LeuteJson.HINWEIS)?.let { zeile(k, null, it) }
    }

    /** What else is done with one's own: names, groups, faces, Familie; and who lacks a number or an address. */
    private fun wege(inhalt: ViewGroup, t: JSONObject, offen: Int) {
        val wege = objekte(t, LeuteJson.WEGE)
        if (offen == 0) unvollstaendig = false
        if (wege.isEmpty() && offen == 0) return
        val k = karte(inhalt, null)
        for (w in wege) {
            val hin = objekte(w, LeuteJson.KNOEPFE).firstOrNull() ?: continue
            reihe(k, w.optString(LeuteJson.TITEL), w.optString(LeuteJson.TEXT)) {
                startActivity(SeiteActivity.intent(this, hin.optString(LeuteJson.SEITE), titel = w.optString(LeuteJson.TITEL)))
            }
        }
        if (offen == 0) return
        val wort = if (unvollstaendig) getString(R.string.kontakte_alle) else resources.getQuantityString(R.plurals.kontakte_unvollstaendig, offen, offen)
        reihe(k, wort, getString(R.string.kontakte_unvollstaendig_was)) {
            unvollstaendig = !unvollstaendig
            nochmalZeichnen()
        }
    }

    private fun gefunden(teile: List<JSONObject>, worte: List<String>, inhalt: ViewGroup) {
        for (t in teile) {
            val da = objekte(t, LeuteJson.KONTAKTE).filter { Suche.passt(worte, bekannt(it)) }
            if (da.isEmpty()) continue
            val k = karte(inhalt, t.optString(LeuteJson.TITEL))
            da.forEach { person(k, t, it) }
        }
        if (inhalt.isEmpty()) zeile(inhalt, null, getString(R.string.kontakte_keiner, gesucht))
    }

    /** All that is known of [k], its numbers also without what stands between the digits. */
    private fun bekannt(k: JSONObject): String {
        val werte = objekte(k, LeuteJson.ZEILEN).joinToString("\n") { it.optString(LeuteJson.WERT) }
        return listOf(k.optString(LeuteJson.NAME), k.optString(LeuteJson.TEXT), werte, werte.filterNot(ZWISCHEN::contains)).joinToString("\n")
    }

    /** One's own card: a tap says who one is, „Teilen“ gives it. */
    private fun meine(inhalt: ViewGroup) {
        val v = layoutInflater.inflate(R.layout.kontakte_meine, inhalt, false)
        val (vorname, felder) = Austausch.karte(this)
        val name = felder[Visitenkarte.Feld.NAME] ?: vorname
        v.findViewById<TextView>(R.id.meine_kreis).text = name?.let(KontaktFragenActivity::initialen) ?: "?"
        v.findViewById<TextView>(R.id.meine_wer).text = if (name == null) getString(R.string.karte_waehlen) else Austausch.sichtbar(this)
        v.findViewById<View>(R.id.meine_karte).setOnClickListener { wahl.fragen() }
        v.findViewById<View>(R.id.meine_teilen).setOnClickListener { Austausch.teilen(this) }
        inhalt.addView(v)
    }

    private fun person(ziel: ViewGroup, t: JSONObject, k: JSONObject) {
        val v = gemacht.getOrPut(t.optString(LeuteJson.TITEL) + k) { neueZeile(ziel, t, k) }
        (v.parent as? ViewGroup)?.removeView(v)
        ziel.addView(v)
    }

    private fun neueZeile(ziel: ViewGroup, t: JSONObject, k: JSONObject): View {
        val name = k.optString(LeuteJson.NAME)
        val nummer = objekte(k, LeuteJson.ZEILEN).firstOrNull { it.optString(LeuteJson.ART) == TELEFON }?.optString(LeuteJson.WERT)
        return layoutInflater.inflate(R.layout.item_kontakt, ziel, false).apply {
            findViewById<TextView>(R.id.kontakt_kreis).text = KontaktFragenActivity.initialen(name)
            findViewById<TextView>(R.id.kontakt_name).text = name
            findViewById<TextView>(R.id.kontakt_text).apply {
                text = k.optString(LeuteJson.TEXT)
                isVisible = text.isNotEmpty()
            }
            findViewById<View>(R.id.kontakt_ruf).apply {
                isVisible = nummer != null
                contentDescription = getString(R.string.kontakt_anrufen, name)
                setOnClickListener { rufen(nummer.orEmpty()) }
            }
            setOnClickListener {
                startActivity(
                    if (t.optBoolean(LeuteJson.GAESTE)) { // found by name: the guests' own part has the rest
                        EinladenActivity.intent(context, k.optString(LeuteJson.UID).ifEmpty { null })
                    } else {
                        KontaktActivity.intent(context, t.optString(LeuteJson.TITEL), k)
                    },
                )
            }
        }
    }

    private fun rufen(nummer: String) = starten(Intent(Intent.ACTION_DIAL, "tel:$nummer".toUri()))

    private fun starten(i: Intent) = try {
        startActivity(i)
    } catch (ignored: ActivityNotFoundException) {
        leiste.sagen(getString(R.string.kontakt_keine_app))
    }

    /** The plus: every way somebody is added, in one place. */
    override fun neu() {
        val admin = KannStore.kann(this)?.nennt(Liste.MEHR, KannKey.GAESTE) == true
        val wege = listOfNotNull(
            ActionItem(R.string.kontakte_selbst, icon = R.drawable.ic_stift, unter = R.string.kontakte_selbst_was) to ::eintragen,
            ActionItem(R.string.kontakte_traegt, icon = R.drawable.ic_senden, unter = R.string.kontakte_traegt_was) to link::los,
            (ActionItem(R.string.gaeste_einladen, icon = R.drawable.ic_modul_kontakte, unter = R.string.kontakte_einladen_was) to { startActivity(EinladenActivity.intent(this)) }).takeIf { admin },
            (ActionItem(R.string.kontakte_konto, icon = R.drawable.ic_konto, unter = R.string.kontakte_konto_was) to { oeffnen(HomesPages.PERSONEN) }).takeIf { admin },
        )
        Frage.menue(this, getString(R.string.kontakte_wer), null, wege)
    }

    /** The phone's own form, with what was typed as the name. */
    private fun eintragen() = starten(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI).putExtra(ContactsContract.Intents.Insert.NAME, gesucht))

    /** A guest let in, or not; what cannot be undone asks first. */
    private fun antworten(k: JSONObject) {
        fun los() = tun(Napi.GAESTE_TUN, JSONObject().put(FuerDichJson.TUN, k.optString(FuerDichJson.TUN)).put(FuerDichJson.NAME, k.optString(FuerDichJson.NAME)), null, R.string.wort_moment) { o ->
            o?.let { HomesHttp.text(it, BlattJson.SATZ) }?.let { leiste.sagen(it) }
        }
        val frage = HomesHttp.text(k, FuerDichJson.FRAGE) ?: return los()
        val wort = k.optString(FuerDichJson.WORT)
        Frage.ja(this, wort, frage, ActionItem(0, ActionTone.PRIMARY, icon = R.drawable.ic_nicht, wort = wort), dann = ::los)
    }

    internal companion object {
        private const val TEIL = "teil"
        const val TELEFON = "telefon"

        /** What stands between a number's digits: „0170 12“ is found by „017012“. */
        private const val ZWISCHEN = " -/()"
    }
}
