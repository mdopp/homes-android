package cloud.dopp.homes.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.RaeumeJson
import cloud.dopp.homes.data.Napi.RaeumeTunJson
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.widget.DeviceTaps
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Alle Geräte“ (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): every device by room, as the start screen's
 * tiles and with their taps ([Bedienung]). Above them the lamps that are on, with the one button that turns them off.
 * Each tile ends in its star: a favourite stands on the start screen. Opened by [aussuchen], a line above says so.
 */
class RaeumeActivity : Blatt(R.string.home_devices_all, HomesPages.RAEUME, Napi.GERAETE) {
    private val bedienung = Bedienung(this, ::oeffnen)
    private lateinit var suche: EditText

    /** What the person starred just now, and which of it Homes has still to hear, one after the other. */
    private val gewollt = mutableMapOf<String, Boolean>()
    private val offen = ArrayDeque<Card>()

    /** The device a widget's tap wants to see; shown once. */
    private var gefragt: String? = null
    private val waehlt get() = intent.getBooleanExtra(EXTRA_AUSSUCHEN, false)

    private val geschaltet = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = holen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) gefragt = intent.getStringExtra(EXTRA_GERAET)
        val kopf = findViewById<Kopf>(R.id.blatt_titel)
        kopf.bereich(R.drawable.ic_modul_geraete, R.color.bereich_haus)
        kopf.gross = Kopf.vonAussen(this, savedInstanceState)
        layoutInflater.inflate(R.layout.such_feld, kopf)
        suche = findViewById(R.id.such_feld)
        suche.setHint(R.string.raeume_feld)
        suche.doAfterTextChanged { nochmalZeichnen() }
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(this, geschaltet, IntentFilter(DeviceTaps.ACTION_DONE), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onPause() {
        unregisterReceiver(geschaltet)
        super.onPause()
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val worte = Suche.worte(suche.text.toString())
        val lichter = o.optInt(RaeumeJson.LICHTER)
        if (waehlt) oben(inhalt, getString(R.string.aussuchen_hinweis), R.string.wort_fertig) { finish() }
        else if (lichter > 0 && worte.isEmpty()) lichterAn(inhalt, lichter)
        val sterne = mutableSetOf<String>()
        val ansicht = bedienung.ansicht { c -> da(c, sterne).let { ist -> bedienung.halten(c, ist) { waehlen(c, !ist) } } }
        val alle = objekte(o, RaeumeJson.RAEUME).flatMap { raum ->
            val name = raum.optString(RaeumeJson.ROOM)
            val karten = objekte(raum, RaeumeJson.CARDS).map { c ->
                ApiClient.parseCardJson(c).also { if (c.optBoolean(RaeumeJson.STERN)) sterne += it.entityId }
            }
            val passend = karten.filter { Suche.passt(worte, name, it.name) }
            if (passend.isNotEmpty()) raum(ansicht, karte(inhalt, name), passend, sterne)
            passend
        }
        if (alle.isEmpty()) zeile(inhalt, null, if (worte.isEmpty()) getString(R.string.raeume_leer) else getString(R.string.suche_nichts, suche.text.trim()))
        bedienung.neu(alle)
        alle.firstOrNull { it.entityId == gefragt }?.let { gefragt = null; bedienung.seite(it) }
    }

    private fun raum(ansicht: FavoritenAnsicht, karte: ViewGroup, karten: List<Card>, sterne: Set<String>) {
        ansicht.kacheln(karte, karten)
        karten.forEach { c ->
            karte.findViewWithTag<View>(c.entityId).findViewById<ImageView>(R.id.row_stern).run {
                visibility = View.VISIBLE
                Stern.zeigen(this, da(c, sterne))
                setOnClickListener { waehlen(c, !da(c, sterne)) }
            }
        }
    }

    private fun da(c: Card, sterne: Set<String>) = gewollt[c.entityId] ?: (c.entityId in sterne)

    private fun lichterAn(inhalt: ViewGroup, n: Int) {
        oben(inhalt, resources.getQuantityString(R.plurals.raeume_lichter, n, n), R.string.raeume_alle_aus) { aus ->
            tun(Napi.GERAETE_TUN, JSONObject().put(RaeumeTunJson.TUN, RaeumeTunJson.LICHT_AUS), aus, R.string.wort_schaltet) { }
        }
    }

    /** One line with its button, above the rooms. */
    private fun oben(inhalt: ViewGroup, satz: String, knopf: Int, tippen: (TextView) -> Unit) {
        val v = layoutInflater.inflate(R.layout.raeume_lichter, inhalt, false)
        v.findViewById<TextView>(R.id.lichter_text).text = satz
        v.findViewById<TextView>(R.id.lichter_aus).run {
            setText(knopf)
            setOnClickListener { tippen(this) }
        }
        inhalt.addView(v)
    }

    /** The star says it at once; quick taps wait their turn. */
    private fun waehlen(card: Card, an: Boolean) {
        gewollt[card.entityId] = an
        findViewById<View>(R.id.blatt_inhalt).findViewWithTag<View>(card.entityId)?.let { Stern.zeigen(it.findViewById(R.id.row_stern), an) }
        offen += card
        if (offen.size == 1) senden()
    }

    private fun senden() {
        val card = offen.firstOrNull() ?: return
        stern(card, gewollt[card.entityId] == false) { gut ->
            offen.removeFirst()
            if (!gut) {
                gewollt -= card.entityId
                nochmalZeichnen()
            }
            senden()
        }
    }

    /** Puts [card] on the start screen, or takes it off when it [ist] there. */
    private fun stern(card: Card, ist: Boolean, danach: (Boolean) -> Unit = {}) {
        val body = JSONObject().put(RaeumeTunJson.TUN, RaeumeTunJson.STERN).put(RaeumeTunJson.ENTITY_ID, card.entityId).put(RaeumeTunJson.AN, !ist)
        tun(Napi.GERAETE_TUN, body, null, R.string.wort_moment) { ok ->
            if (ok != null) leiste.sagen(getString(if (ist) R.string.raeume_stern_ist_weg else R.string.raeume_stern_ist))
            danach(ok != null)
        }
    }

    companion object {
        private const val EXTRA_AUSSUCHEN = "cloud.dopp.homes.AUSSUCHEN"

        private const val EXTRA_GERAET = "cloud.dopp.homes.GERAET"

        /** The page with [entityId]'s sheet open, from its widget. */
        fun geraet(ctx: Context, entityId: String) = Intent(ctx, RaeumeActivity::class.java).putExtra(EXTRA_GERAET, entityId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** The page with the line that says how a device gets onto the start screen. */
        fun aussuchen(ctx: Context) = Intent(ctx, RaeumeActivity::class.java).putExtra(EXTRA_AUSSUCHEN, true)
    }
}
