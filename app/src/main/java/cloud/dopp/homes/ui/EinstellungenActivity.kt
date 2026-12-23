package cloud.dopp.homes.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.kann.KannLeser
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.kann.hat
import cloud.dopp.homes.standort.StandortStore
import cloud.dopp.homes.widget.HomesPages

/**
 * Behind the start screen's gear (owner 2026-12-23): what is seldom needed. The phone's own first — the location's switch,
 * „Dieses Telefon“ — then the areas Homes puts there (`ort` `zahnrad`), „Wenn du mal Zeit hast“ and Homes in the browser;
 * below, quiet, what this box lacks, each with „Hier anfordern“ (homes ADR 0001 §10).
 */
class EinstellungenActivity : AppCompatActivity() {

    private val kannNeu = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_einstellungen)
        padForSystemBars(findViewById(R.id.einstellungen_root))
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(this, kannNeu, IntentFilter(KannLeser.ACTION_GEAENDERT), ContextCompat.RECEIVER_NOT_EXPORTED)
        render()
    }

    override fun onPause() {
        unregisterReceiver(kannNeu)
        super.onPause()
    }

    private fun render() {
        val g = findViewById<ViewGroup>(R.id.einstellungen_group)
        g.removeAllViews()
        val kann = KannStore.kann(this)
        fun zeile(bild: Int, titel: String, stand: String?, tap: () -> Unit) = reihe(g, StartAngebot.Zeile("", bild, titel, tap), stand).also(g::addView)
        if (kann.hat(Liste.MEHR, KannKey.STANDORTVERLAUF)) {
            zeile(R.drawable.ic_standort, getString(R.string.standort_aufzeichnen), getString(if (StandortStore(this).an()) R.string.telefon_an else R.string.telefon_aus)) {
                startActivity(Intent(this, StandortActivity::class.java))
            }
        }
        val telefon = zeile(R.drawable.ic_stat_homes, getString(R.string.telefon_zeile, Telefon.name(this)), Telefon.zeile(this).ifEmpty { null }) {
            startActivity(Intent(this, TelefonActivity::class.java))
        }
        if (Telefon.ueberfaellig(this).isNotEmpty()) telefon.findViewById<TextView>(R.id.einr_unter).setTextColor(getColor(R.color.gestaltung_accent))
        Ueberblick.bereiche(this, ZAHNRAD).forEach { b -> zeile(b.bild, b.name, b.stand, b.tap) }
        zeile(R.drawable.ic_check, getString(R.string.zahnrad_zeit), null) { homes(HomesPages.FUER_DICH) }
        zeile(R.drawable.ic_services, getString(R.string.zahnrad_browser), null) { homes(HomesPages.START) }
        findViewById<View>(R.id.spuren_section).isVisible = StartAngebot(this, kann, ::render).spuren(findViewById(R.id.spuren_group))
    }

    private fun homes(seite: String) {
        ServerStore.baseUrl(this)?.let { Abschnitte.oeffnen(this, HomesPages.url(it, seite).toUri()) }
    }

    private companion object {
        /** Homes' word for a row behind the gear. */
        const val ZAHNRAD = "zahnrad"
    }
}

/** One row, here and on „Dieses Telefon“: picture, name, where it stands. */
internal fun Activity.reihe(g: ViewGroup, z: StartAngebot.Zeile, stand: String?): View =
    layoutInflater.inflate(R.layout.item_einrichtung, g, false).apply {
        findViewById<ImageView>(R.id.einr_bild).setImageResource(z.icon)
        findViewById<TextView>(R.id.einr_titel).text = z.label
        findViewById<TextView>(R.id.einr_unter).apply {
            text = stand
            isVisible = stand != null
        }
        setOnClickListener { z.tap() }
    }
