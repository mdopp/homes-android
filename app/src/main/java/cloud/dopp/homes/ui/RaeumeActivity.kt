package cloud.dopp.homes.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.RaeumeJson
import cloud.dopp.homes.data.Napi.RaeumeTunJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.DeviceLook
import cloud.dopp.homes.widget.DeviceTaps
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * „Alle Geräte“ (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): every device by room, as the start screen's
 * tiles and with their taps ([Bedienung]). Above them the lamps that are on, with the one button that turns them off.
 * A long press asks: on the start screen or not, or everything about the device.
 */
class RaeumeActivity : Blatt(R.string.home_devices_all, HomesPages.RAEUME, Napi.GERAETE) {
    private val bedienung = Bedienung(this, ::oeffnen)
    private lateinit var suche: EditText

    private val geschaltet = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = holen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kopf = findViewById<Kopf>(R.id.blatt_titel)
        kopf.bereich(R.drawable.ic_modul_geraete, R.color.bereich_haus)
        kopf.gross = Kopf.vonAussen(this, savedInstanceState)
        layoutInflater.inflate(R.layout.raeume_suche, kopf)
        suche = findViewById(R.id.raeume_feld)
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
        if (lichter > 0 && worte.isEmpty()) lichterAn(inhalt, lichter)
        val sterne = mutableSetOf<String>()
        val ansicht = bedienung.ansicht { fragen(it, it.entityId in sterne) }
        val alle = objekte(o, RaeumeJson.RAEUME).flatMap { raum ->
            val name = raum.optString(RaeumeJson.ROOM)
            val karten = objekte(raum, RaeumeJson.CARDS).map { c ->
                ApiClient.parseCardJson(c).also { if (c.optBoolean(RaeumeJson.STERN)) sterne += it.entityId }
            }
            val passend = karten.filter { Suche.passt(worte, name, it.name) }
            if (passend.isNotEmpty()) ansicht.kacheln(karte(inhalt, name), passend)
            passend
        }
        if (alle.isEmpty()) zeile(inhalt, null, if (worte.isEmpty()) getString(R.string.raeume_leer) else getString(R.string.suche_nichts, suche.text.trim()))
        bedienung.neu(alle)
    }

    private fun lichterAn(inhalt: ViewGroup, n: Int) {
        val v = layoutInflater.inflate(R.layout.raeume_lichter, inhalt, false)
        v.findViewById<TextView>(R.id.lichter_text).text = resources.getQuantityString(R.plurals.raeume_lichter, n, n)
        val aus = v.findViewById<TextView>(R.id.lichter_aus)
        aus.setOnClickListener { tun(Napi.GERAETE_TUN, JSONObject().put(RaeumeTunJson.TUN, RaeumeTunJson.LICHT_AUS), aus, R.string.raeume_schaltet) { } }
        inhalt.addView(v)
    }

    private fun fragen(card: Card, stern: Boolean) {
        if (ServerStore.zuGast(this)) return // the stars and the pages are the household's
        val items = listOf(
            ActionItem(if (stern) R.string.raeume_stern_weg else R.string.raeume_stern, ActionTone.PRIMARY, icon = if (stern) R.drawable.ic_nicht else R.drawable.ic_check),
            ActionItem(R.string.raeume_alles, ActionTone.NORMAL, icon = R.drawable.ic_weiter_pfeil),
        )
        ActionDialog.show(this, DeviceLook.shortName(card.name), StartDevices.stateText(card), ActionSheet(items), { i ->
            if (i == 1) return@show bedienung.seite(card)
            val body = JSONObject().put(RaeumeTunJson.TUN, RaeumeTunJson.STERN).put(RaeumeTunJson.ENTITY_ID, card.entityId).put(RaeumeTunJson.AN, !stern)
            tun(Napi.GERAETE_TUN, body, null, R.string.fuer_dich_moment) { ok ->
                if (ok != null) leiste.sagen(getString(if (stern) R.string.raeume_stern_ist_weg else R.string.raeume_stern_ist))
            }
        }, {}, paintScrim = false)
    }
}
