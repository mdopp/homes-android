package cloud.dopp.homes.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import cloud.dopp.homes.fotos.GeraeteActivity
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.Ausloeser
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.kann.KannLeser
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.kann.hat
import cloud.dopp.homes.neu.NeueVersion
import cloud.dopp.homes.standort.StandortStore
import cloud.dopp.homes.teilen.Austausch
import cloud.dopp.homes.teilen.Behalten
import cloud.dopp.homes.teilen.BehalteneActivity
import cloud.dopp.homes.teilen.GastWlanActivity
import cloud.dopp.homes.unterwegs.Finger
import cloud.dopp.homes.unterwegs.UnterwegsActivity
import cloud.dopp.homes.verbindung.BoxWeg
import cloud.dopp.homes.verbindung.BoxWegActivity
import cloud.dopp.homes.widget.HomesPages

/**
 * Behind the start screen's gear: what is seldom needed, all on one level (owner 2026-12-24: „Dieses Telefon als unter Punkt
 * macht auch wenig Sinn, die Punkte sollten in die Zahnrad Ebene eingearbeitet werden“). What the phone backs up and keeps in
 * step, what it shares by a touch, the house (the areas Homes puts there, `ort` `zahnrad`), the pairing with the version;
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
        findViewById<View>(R.id.logout_btn).setOnClickListener {
            start(HomeActivity.EXTRA_ENTKOPPELN) // unpairs as it always did, and shows the pairing
        }
        findViewById<TextView>(R.id.app_version).text = getString(
            R.string.app_version_fmt,
            runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?",
        )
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
        gruppe(R.id.zahnrad_sichert, sichert())
        gruppe(R.id.zahnrad_teilt, teilt())
        gruppe(R.id.zahnrad_haus, haus())
        gruppe(R.id.zahnrad_app, listOf(testversionen(), display(), zu(R.drawable.ic_modul_dokumente, R.string.lizenzen_titel, getString(R.string.lizenzen_kurz), LizenzenActivity::class.java)))
        if (Telefon.ueberfaellig(this).isNotEmpty()) { // Daten sichern is the first row wherever a part is set up
            findViewById<View>(R.id.zahnrad_sichert).findViewById<TextView>(R.id.einr_unter).setTextColor(getColor(R.color.gestaltung_accent))
        }
        findViewById<TextView>(R.id.status).text = getString(R.string.telefon_gekoppelt, Telefon.name(this), ServerStore.host(this) ?: "")
        findViewById<View>(R.id.spuren_section).isVisible = StartAngebot(this, KannStore.kann(this), ::render).spuren(findViewById(R.id.spuren_group))
    }

    /** One row: picture, name, where it stands, what a tap does. */
    private class Reihe(@DrawableRes val bild: Int, val titel: String, val stand: String?, val tap: () -> Unit)

    private fun gruppe(id: Int, reihen: List<Reihe>) {
        val g = findViewById<ViewGroup>(id)
        g.removeAllViews()
        reihen.forEach { r -> g.addView(reihe(g, StartAngebot.Zeile("", r.bild, r.titel, r.tap), r.stand)) }
    }

    private fun sichert(): List<Reihe> {
        val kann = KannStore.kann(this)
        return listOfNotNull(
            zu(R.drawable.ic_backup, R.string.sicherung_title, Telefon.gesichert(this), SicherungActivity::class.java)
                .takeIf { kann.hat(Liste.MEHR, KannKey.DATEN_SICHERN) },
            zu(R.drawable.ic_konto, R.string.konto_title, Telefon.synchron(this), HomesKontoActivity::class.java),
            zu(R.drawable.ic_standort, R.string.standort_aufzeichnen, standort(), StandortActivity::class.java)
                .takeIf { kann.hat(Liste.MEHR, KannKey.STANDORTVERLAUF) },
        )
    }

    private fun standort(): String {
        val s = StandortStore(this)
        val zuletzt = s.zuletztGesendet()?.first
        return if (s.an() && zuletzt != null) getString(R.string.telefon_an_zuletzt, Ausloeser.wann(zuletzt)) else anAus(s.an())
    }

    private fun teilt(): List<Reihe> {
        val behalten = Behalten.alle(this).size
        return listOf(
            zu(R.drawable.ic_ausloeser, R.string.gast_titel, Behalten.gastWlan(this)?.ssid ?: anAus(false), GastWlanActivity::class.java),
            zu(R.drawable.ic_ausloeser, R.string.behalten_titel, resources.getQuantityString(R.plurals.behalten_anzahl, behalten, behalten), BehalteneActivity::class.java),
            Reihe(R.drawable.ic_modul_kontakte, getString(R.string.austausch_beruehrung), anAus(Austausch.beiBeruehrung(this))) {
                Austausch.setzeBeiBeruehrung(this, !Austausch.beiBeruehrung(this))
                render()
            },
        )
    }

    /** Homes' areas behind the gear, but Meine Daten: Daten sichern leads there. */
    private fun haus(): List<Reihe> =
        Ueberblick.bereiche(this, ZAHNRAD).filter { it.key != MEINE_DATEN }.map { Reihe(it.bild, it.name, it.stand, it.tap) } + listOfNotNull(
            Reihe(R.drawable.ic_modul_geraete, getString(R.string.homes_setup), getString(R.string.homes_setup_was)) { // an admin's (homes ADR 0016)
                ServerStore.baseUrl(this)?.let { Abschnitte.oeffnen(this, HomesPages.url(it, HomesPages.SETUP).toUri()) }
            }.takeIf { KannStore.kann(this).hat(Liste.MEHR, KannKey.HOMES_SETUP) },
            Reihe(R.drawable.ic_check, getString(R.string.zahnrad_zeit), null) {
                ServerStore.baseUrl(this)?.let { Abschnitte.oeffnen(this, HomesPages.url(it, HomesPages.FUER_DICH).toUri()) }
            },
            zu(R.drawable.ic_finger, R.string.finger_seite, anAus(Finger.tresor.da()), UnterwegsActivity::class.java).takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.P },
            zu(R.drawable.ic_modul_fotos, R.string.foto_geraete, null, GeraeteActivity::class.java).takeIf { KannStore.kann(this).hat(Liste.MEHR, KannKey.ZERTIFIKATE) }, // an admin's
            zu(R.drawable.ic_stat_homes, R.string.box_weg_schalter, anAus(BoxWeg.an(this)), BoxWegActivity::class.java).takeIf { BoxWeg.moeglich(this) }, // an admin's
        )

    /** Which new versions the start page offers; off again, the next release brings this phone back. */
    private fun testversionen(): Reihe {
        val an = NeueVersion.test(this)
        return Reihe(R.drawable.ic_refresh, getString(R.string.neu_test), getString(if (an) R.string.neu_test_an else R.string.neu_test_aus)) {
            NeueVersion.setzeTest(this, !an)
            render()
        }
    }

    /** This device stops being somebody's and shows the room's page (owner 2026-12-28: „von einem User oder Gast zu einem Display“). */
    private fun display() = Reihe(R.drawable.ic_modul_kalender, getString(R.string.anzeige_werden), getString(R.string.anzeige_werden_was)) { start(HomeActivity.EXTRA_DISPLAY) }

    /** The start screen, to do [was]. */
    private fun start(was: String) {
        startActivity(Intent(this, HomeActivity::class.java).putExtra(was, true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun anAus(an: Boolean) = getString(if (an) R.string.wort_an else R.string.wort_aus)

    private fun zu(@DrawableRes bild: Int, @StringRes titel: Int, stand: String?, ziel: Class<*>) =
        Reihe(bild, getString(titel), stand) { startActivity(Intent(this, ziel)) }

    private companion object {
        /** Homes' word for a row behind the gear. */
        const val ZAHNRAD = "zahnrad"
        const val MEINE_DATEN = "meine-daten"
    }
}

/** One row behind the gear: picture, name, where it stands. */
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
