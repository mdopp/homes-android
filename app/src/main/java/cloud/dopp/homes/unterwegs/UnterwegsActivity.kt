package cloud.dopp.homes.unterwegs

import cloud.dopp.homes.ui.objekte
import android.os.Bundle
import android.util.Base64
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.Ausloeser
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.UnterwegsJson
import cloud.dopp.homes.data.json
import cloud.dopp.homes.ui.Blatt
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * „Unterwegs schalten“ behind the gear (homes ADR 0009 §8): the switch, which goes on only at home, and the person's phones that
 * may, each with „Sperren“, from anywhere. Homes keeps the public halves of the keys; without them the phone's own open nothing.
 */
class UnterwegsActivity : Blatt(R.string.finger_seite, "unterwegs", Napi.UNTERWEGS) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).bereich(R.drawable.ic_zahnrad, R.color.bereich_haus)
    }

    override fun zeichnen(o: JSONObject, inhalt: ViewGroup, unten: ViewGroup) {
        val handys = objekte(o, UnterwegsJson.GERAETE)
        val dieses = handys.firstOrNull { it.optBoolean(UnterwegsJson.DIESES) }
        val an = dieses != null && Finger.tresor.da()
        layoutInflater.inflate(R.layout.unterwegs_schalter, inhalt)
        val stand = inhalt.findViewById<TextView>(R.id.finger_stand)
        val hindernis = when {
            an -> null
            !Finger.moeglich(this) -> R.string.finger_ohne_sperre
            !o.optBoolean(UnterwegsJson.DAHEIM) -> R.string.finger_nur_daheim
            else -> null
        }
        stand.isVisible = hindernis != null
        hindernis?.let(stand::setText)
        inhalt.findViewById<SwitchCompat>(R.id.finger_an).apply {
            isChecked = an
            isEnabled = hindernis == null
            setOnCheckedChangeListener { _, ja ->
                isEnabled = false
                stand.isVisible = true
                if (ja) einschalten(stand) else dieses?.let { sperren(it.optString(UnterwegsJson.ID), true, stand) }
            }
        }
        if (handys.isEmpty()) return
        val k = karte(unten, getString(R.string.finger_handys))
        handys.forEach { h ->
            val selbst = h === dieses
            val seit = getString(R.string.finger_seit, Ausloeser.wann(h.optLong(UnterwegsJson.SEIT) * MS))
            val z = zeile(k, h.optString(UnterwegsJson.NAME), if (selbst) getString(R.string.dieses_handy) + " · " + seit else seit)
            z.findViewById<TextView>(R.id.zeile_wort).apply {
                setText(R.string.finger_sperren)
                minHeight = resources.getDimensionPixelSize(R.dimen.space_xl) * 3 / 2
                setOnClickListener { sperren(h.optString(UnterwegsJson.ID), selbst, this) }
            }
        }
    }

    /** The keys are made off the main thread, their public halves go to Homes; it did not take them: they are gone again. */
    private fun einschalten(knopf: TextView) {
        knopf.setText(R.string.wort_moment)
        thread(name = "finger") {
            val neu = runCatching { Finger.tresor.neu() }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (neu == null) {
                    Finger.tresor.weg()
                    leiste.sagen(getString(R.string.finger_kein_schluessel))
                    return@runOnUiThread nochmalZeichnen()
                }
                tun(Napi.UNTERWEGS_TUN, Napi.UNTERWEGS_TUN.json(b64(neu.first), b64(neu.second), null), knopf, R.string.wort_moment) { if (it == null) Finger.tresor.weg() }
            }
        }
    }

    private fun sperren(id: String, selbst: Boolean, knopf: TextView) =
        tun(Napi.UNTERWEGS_TUN, Napi.UNTERWEGS_TUN.json(null, null, id), knopf, R.string.wort_moment) { if (it != null && selbst) Finger.tresor.weg() }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private companion object {
        const val MS = 1000L
    }
}
