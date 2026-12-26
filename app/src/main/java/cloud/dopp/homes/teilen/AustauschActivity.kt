package cloud.dopp.homes.teilen

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.WlanAnbietenActivity
import cloud.dopp.homes.ausloeser.WlanAngebot
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.fragen.KontaktWahl
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.Liste
import cloud.dopp.homes.teilen.AustauschClient.Antwort
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.padForSystemBars
import cloud.dopp.homes.widget.HomesPages
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/**
 * „Kontakte“, the tile's screen and the one place for them (owner 2026-12-24: „Kontakte tauschen und meine Visitenkarte
 * sind redundant oder?“, „Und dazu noch Kontakte auf der Hauptseite“): who one is ([KarteWahl]) and what of it to
 * share, asking others for theirs, and the household's address book on Homes. Nothing starts by opening it.
 *
 * Sharing (owner approved 2026-11-28), on a tap: the session's link goes to the other phone at once — by NFC, as a QR code, or
 * already on the touch that started it ([Teilen], which opens this screen at
 * once: „Homes macht den Link …“ until the session is there) — and its page shows only
 * the first name until „Freigeben“ sends exactly what is switched on: the
 * card's fields (remembered per field), the guest Wi-Fi, the form to fill in
 * one's own details (for one's own contacts). Pressed again, the
 * page follows. Every 3 s while open: „Link geteilt · Seite geöffnet · hat
 * eingetragen“; „Beenden“ ends it, and so does its time.
 *
 * Released, the screen never goes quiet (owner feedback 2026-11-28): the switches give way to one line
 * per state — „✓ Sieht jetzt: Vorname, Mobil“, then „Wartet auf die Daten …“ with a gentle progress
 * while the guest's form is out — and what the guest sends comes at once as [Ankunft]'s card.
 * „Ändern“ brings the switches back.
 */
class AustauschActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var stand: TextView
    private lateinit var meldung: TextView
    private lateinit var freigeben: Button
    private lateinit var wlan: SwitchCompat
    private lateinit var eintragen: SwitchCompat
    private val schalter = mutableMapOf<Visitenkarte.Feld, SwitchCompat>()
    private lateinit var ankunft: Ankunft
    private var vorname: String? = null
    private var felder: Map<Visitenkarte.Feld, String> = emptyMap()

    private var geteilt = false
    private var geoeffnet = false
    private var eingetragen = false
    private var vorbei = false
    private var fragt = false
    private var formDraussen = false

    private val wahl = KarteWahl(this) { warum ->
        meldung.text = warum?.let(::getString).orEmpty()
        karte()
    }
    private val angebot = Anbieten(this) { satz -> stand.text = satz }
    private val link = LinkSchicken(this, ::linkStand)

    private val abfrage = object : Runnable {
        override fun run() {
            fragen()
            main.postDelayed(this, ABFRAGE_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_austausch)
        padForSystemBars(findViewById(R.id.austausch_root))
        findViewById<Kopf>(R.id.kopf).gross = Kopf.vonAussen(this, savedInstanceState)
        Teilen.weg(this)
        stand = findViewById(R.id.austausch_stand)
        meldung = findViewById(R.id.austausch_meldung)
        freigeben = findViewById(R.id.austausch_freigeben)
        wlan = findViewById(R.id.austausch_wlan)
        eintragen = findViewById(R.id.austausch_eintragen)
        eintragen.isChecked = Austausch.eintragenAn(this)
        eintragen.setOnCheckedChangeListener { _, an -> Austausch.setzeEintragen(this, an) }
        ankunft = Ankunft(this, ::satz)
        findViewById<SwitchCompat>(R.id.austausch_beruehrung).apply {
            isChecked = Austausch.beiBeruehrung(this@AustauschActivity)
            setOnCheckedChangeListener { _, an -> Austausch.setzeBeiBeruehrung(this@AustauschActivity, an) }
        }
        findViewById<Button>(R.id.austausch_aendern).setOnClickListener { gegeben(null) }
        findViewById<Button>(R.id.austausch_nfc).setOnClickListener { Austausch.jetzt?.let(::nfc) ?: starten(NFC) }
        findViewById<Button>(R.id.austausch_qr).setOnClickListener { Austausch.jetzt?.let(::qr) ?: starten(QR) }
        meldung.doAfterTextChanged { meldung.isVisible = !it.isNullOrEmpty() }
        findViewById<View>(R.id.austausch_wer).setOnClickListener { wahl.fragen() }
        findViewById<View>(R.id.austausch_buch).setOnClickListener { ServerStore.baseUrl(this)?.let { Abschnitte.oeffnen(this, HomesPages.url(it, HomesPages.KONTAKTE).toUri()) } }
        findViewById<View>(R.id.austausch_einladen).apply {
            isVisible = KannStore.kann(this@AustauschActivity)?.nennt(Liste.MEHR, KannKey.GAESTE) == true
            setOnClickListener { startActivity(Intent(this@AustauschActivity, EinladenActivity::class.java)) }
        }
        freigeben.setOnClickListener { freigeben() }
        findViewById<Button>(R.id.austausch_link).setOnClickListener { link.los() }
        findViewById<Button>(R.id.austausch_fragen).setOnClickListener { // „Kontakt fragen“ (owner field test 2026-11-29)
            findViewById<View>(R.id.austausch_fragen_stand).isVisible = !KontaktWahl.starten(this)
        }
        findViewById<Button>(R.id.austausch_beenden).setOnClickListener { beenden() }
        anfangen()
    }

    /** What it was opened for: a touch, a way to share, the session going on; else nothing starts. */
    private fun anfangen() {
        Austausch.aufraeumen()
        val s = Austausch.jetzt
        val wie = intent.getStringExtra(WIE)
        val beruehrt = intent.getBooleanExtra(BERUEHRT, false)
        val nicht = Austausch.gescheitert.takeIf { beruehrt }
        laeuft(Austausch.startet || s != null || wie != null)
        when {
            Austausch.startet -> warten()
            nicht != null -> ende(satz(nicht))
            s == null && wie == null -> Unit
            s == null -> starten(wie)
            wie == NFC -> nfc(s)
            wie == QR -> qr(s)
            else -> beruehrt()
        }
    }

    /** Whether a session goes on or was; before it only what one may do stands there. */
    private fun laeuft(ja: Boolean) {
        listOf(stand, freigeben, findViewById(R.id.austausch_beenden)).forEach { it.isVisible = ja }
        listOf(R.id.austausch_mehr, R.id.austausch_beruehrung).forEach { findViewById<View>(it).isVisible = !ja }
    }

    /** The touch's session is still being started ([Teilen]): said, then the switches once it is there. */
    private fun warten() {
        stand.text = getString(R.string.austausch_startet)
        freigeben.isEnabled = false
        Austausch.wennGestartet = { a ->
            Austausch.wennGestartet = null
            if (!isFinishing && !isDestroyed) {
                freigeben.isEnabled = true
                if (a is Antwort.Neu && Austausch.jetzt != null) beruehrt() else ende(satz(a))
                main.removeCallbacks(abfrage)
                main.post(abfrage)
            }
        }
    }

    /** The touch's session: its offer this screen's, or what came of it already. */
    private fun beruehrt() {
        if (WlanAngebot.einmal && WlanAngebot.ssid != null) return angebot.uebernehmen { ja -> danach(ja) }
        geteilt = WlanAngebot.geteilt // the touch's offer, read before this screen came
        zeigeStand()
    }

    override fun onResume() {
        super.onResume()
        Teilen.vorn(this, true)
        karte()
        angebot.vorn()
        main.post(abfrage)
    }

    override fun onPause() {
        Teilen.vorn(this, false)
        angebot.weg()
        main.removeCallbacks(abfrage)
        super.onPause()
    }

    override fun onDestroy() {
        Austausch.wennGestartet = null
        angebot.zu(isFinishing)
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** The card's fields, each its switch (as last time), the guest Wi-Fi's, the first name that always shows. */
    private fun karte() {
        val (v, f) = Austausch.karte(this)
        vorname = v
        felder = f
        findViewById<TextView>(R.id.austausch_wer).text =
            (f[Visitenkarte.Feld.NAME] ?: v)?.let { getString(R.string.karte_wer, it) } ?: getString(R.string.karte_waehlen)
        findViewById<TextView>(R.id.austausch_vorname).text =
            v?.let { getString(R.string.austausch_vorname, it) } ?: getString(R.string.austausch_vorname_login)
        val g = findViewById<ViewGroup>(R.id.austausch_felder)
        g.removeAllViews()
        schalter.clear()
        Visitenkarte.Feld.entries.filter { it in f }.forEach { feld -> // in the card's order; the first name always shows
            val sw = SwitchCompat(this).apply {
                text = titel(feld, f.getValue(feld))
                isChecked = Austausch.feldAn(this@AustauschActivity, feld)
                setOnCheckedChangeListener { _, an -> Austausch.setzeFeld(this@AustauschActivity, feld, an) }
            }
            schalter[feld] = sw
            g.addView(sw)
        }
        val gast = Behalten.gastWlan(this)
        wlan.isVisible = gast != null
        gast?.let { wlan.text = getString(R.string.austausch_wlan, it.ssid) }
    }

    /** A field's switch; the name only by its last name, the first always shows. */
    private fun titel(f: Visitenkarte.Feld, w: String): String =
        if (f == Visitenkarte.Feld.NAME) {
            getString(R.string.austausch_nachname, w.substringAfterLast(' '))
        } else {
            getString(TITEL.getValue(f), Visitenkarte.anzeige(f, w))
        }

    /** A new session, then its link at once: by NFC ([wie] [NFC]) or as a QR code. */
    private fun starten(wie: String?) {
        val c = Austausch.client(this) ?: return ende(getString(R.string.share_not_paired))
        laeuft(true)
        geben(false)
        stand.text = getString(R.string.austausch_startet)
        freigeben.isEnabled = false
        thread(name = "austausch-neu") {
            val a = c.neu(Austausch.karte(this).first)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                freigeben.isEnabled = true
                geben(true)
                if (a !is Antwort.Neu) return@runOnUiThread ende(satz(a))
                val s = Austausch.Sitzung(a.id, a.link, a.bis)
                Austausch.jetzt = s
                zeigeStand()
                main.removeCallbacks(abfrage)
                main.post(abfrage) // its first state now, then every 3 s
                if (wie == QR) qr(s) else nfc(s)
            }
        }
    }

    private fun geben(an: Boolean) = listOf(R.id.austausch_nfc, R.id.austausch_qr).forEach { findViewById<View>(it).isEnabled = an }

    private fun nfc(s: Austausch.Sitzung) {
        val warum = WlanAnbietenActivity.warum(this)
        if (warum != null) {
            meldung.text = warum
            return
        }
        angebot.starten(getString(R.string.austausch_titel), ndef(s.link)) { ja -> danach(ja) }
    }

    private fun danach(geteiltJetzt: Boolean) {
        geteilt = geteilt || geteiltJetzt
        zeigeStand()
    }

    private fun qr(s: Austausch.Sitzung) {
        angebot.abbrechen()
        geteilt = true
        zeigeStand()
        Anbieten.qr(this, getString(R.string.austausch_titel), s.link)
    }

    /** „Freigeben“: exactly what is switched on, all of it; the page follows. */
    private fun freigeben() {
        val s = Austausch.jetzt ?: return
        val c = Austausch.client(this)
        if (c == null) {
            meldung.text = getString(R.string.share_not_paired)
            return
        }
        val an = schalter.filterValues { it.isChecked }.keys
        val karte = Austausch.karteJson(felder, an)
        val netz = Behalten.gastWlan(this)?.takeIf { wlan.isChecked }?.let(Austausch::wlanJson)
        val form = eintragen.isChecked
        freigeben.isEnabled = false
        freigeben.text = getString(R.string.austausch_gibt_frei)
        thread(name = "austausch-setzen") {
            val a = c.setzen(s.id, vorname, karte, netz, form)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                freigeben.isEnabled = true
                freigeben.text = getString(R.string.austausch_freigeben)
                when {
                    a is Antwort.Ok -> {
                        meldung.text = ""
                        gegeben(sichtbar(an, netz != null) to form)
                    }
                    a is Antwort.Vorbei -> ende(a.satz ?: getString(R.string.austausch_vorbei))
                    else -> {
                        if (a is Antwort.Abgelehnt && a.code == HTTP_403 && form) eintragen.isChecked = false // an older Homes: an admin's only
                        meldung.text = satz(a)
                    }
                }
            }
        }
    }

    /** „Link schicken“ (owner 2026-11-28): „Macht den Link …“ on the button while it runs, then one line of what came of it. */
    private fun linkStand(s: LinkSchicken.Stand) {
        val laeuft = s == LinkSchicken.Stand.Laeuft
        findViewById<Button>(R.id.austausch_link).apply {
            isEnabled = !laeuft
            setText(if (laeuft) R.string.link_laeuft else R.string.link_schicken)
        }
        findViewById<TextView>(R.id.austausch_link_stand).apply {
            text = LinkSchicken.zeile(this@AustauschActivity, s).orEmpty()
            isVisible = !laeuft
        }
    }

    /** Every 3 s: was the page opened, the form sent; over once Homes says so or its time is up. */
    private fun fragen() {
        val s = Austausch.jetzt ?: return
        if (vorbei || fragt) return
        if (abgelaufen(s.bis, System.currentTimeMillis())) return ende(getString(R.string.austausch_vorbei))
        val c = Austausch.client(this) ?: return
        fragt = true
        thread(name = "austausch-stand") {
            val a = c.stand(s.id)
            runOnUiThread {
                fragt = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (a) {
                    is Antwort.Stand -> {
                        geoeffnet = a.geoeffnet
                        eingetragen = a.eingetragen
                        if (!angebot.an) zeigeStand()
                        a.eingang?.let { e -> angekommen(s.id, e) }
                    }
                    is Antwort.Vorbei -> ende(a.satz ?: getString(R.string.austausch_vorbei))
                    else -> Unit // no answer this time: the next one, in 3 s
                }
            }
        }
    }

    /** „Beenden“: the page says it ended; then this screen closes on the next tap. */
    private fun beenden() {
        val s = Austausch.jetzt
        val c = Austausch.client(this)
        if (s == null || c == null || vorbei) return finish()
        thread(name = "austausch-ende") {
            val a = c.beenden(s.id)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (a is Antwort.Ok || a is Antwort.Vorbei) ende(getString(R.string.austausch_beendet)) else meldung.text = satz(a)
            }
        }
    }

    /**
     * Released ([was]: what the page shows, whether the form is out): the live state instead of the switches;
     * null: the switches again („Ändern“).
     */
    private fun gegeben(was: Pair<String, Boolean>?) {
        findViewById<View>(R.id.austausch_wahl).isVisible = was == null
        findViewById<View>(R.id.austausch_live).isVisible = was != null
        freigeben.isVisible = was == null
        if (was == null) return
        findViewById<TextView>(R.id.austausch_sieht).apply {
            text = getString(R.string.austausch_sieht, was.first)
            isVisible = was.first.isNotEmpty()
        }
        formDraussen = was.second
        warteZeile()
    }

    /** „Wartet auf die Daten …“ while the form is out and nothing came; „Fertig? Dann Beenden.“ when none is out. */
    private fun warteZeile() {
        val wartet = formDraussen && !ankunft.da
        findViewById<TextView>(R.id.austausch_wartet).apply {
            isVisible = !ankunft.da
            setText(if (formDraussen) R.string.austausch_wartet else R.string.austausch_nur_geben)
        }
        findViewById<View>(R.id.austausch_fortschritt).isVisible = wartet
    }

    /** The guest sent [e]: its card, on the live state (also after this screen was opened again). */
    private fun angekommen(id: String, e: AustauschClient.Eingang) {
        if (!findViewById<View>(R.id.austausch_live).isVisible) gegeben("" to true)
        ankunft.sitzung = id
        ankunft.zeigen(e)
        warteZeile()
    }

    /** What the page shows now, in one line: the first name always, then the switched fields, the guest Wi-Fi. */
    private fun sichtbar(an: Set<Visitenkarte.Feld>, netz: Boolean): String =
        (listOf(getString(R.string.austausch_feld_vorname)) + Visitenkarte.Feld.entries.filter { it in an && it in felder }.map { getString(KURZ.getValue(it)) } +
            listOfNotNull(getString(R.string.austausch_feld_wlan).takeIf { netz })).joinToString(", ")

    /** Over: nothing answered or asked any more, [satz] said; the buttons gone but „Schließen“. */
    private fun ende(satz: String) {
        vorbei = true
        laeuft(true)
        Austausch.jetzt = null
        Austausch.gescheitert = null
        Teilen.weg(this)
        angebot.abbrechen()
        main.removeCallbacks(abfrage)
        stand.text = satz
        ankunft.sitzung = null
        findViewById<View>(R.id.austausch_fortschritt).isVisible = false
        findViewById<View>(R.id.austausch_wartet).isVisible = false
        freigeben.isEnabled = false
        geben(false)
        findViewById<Button>(R.id.austausch_beenden).setText(R.string.inhalt_zu)
    }

    private fun zeigeStand() {
        if (vorbei) return
        stand.text = listOfNotNull(
            getString(if (geteilt) R.string.austausch_geteilt else R.string.austausch_bereit),
            getString(R.string.austausch_geoeffnet).takeIf { geoeffnet },
            getString(R.string.austausch_eingetragen).takeIf { eingetragen },
        ).joinToString(" · ")
    }

    private fun satz(a: Antwort): String = when (a) {
        is Antwort.Abgelehnt -> a.satz ?: getString(R.string.einladen_unlesbar, a.code)
        is Antwort.Vorbei -> a.satz ?: getString(R.string.austausch_vorbei)
        Antwort.NichtGekoppelt -> getString(R.string.share_not_paired)
        Antwort.Zeit -> getString(R.string.einladen_zeit)
        Antwort.Offline -> getString(R.string.einladen_offline)
        else -> getString(R.string.einladen_unlesbar, 0)
    }

    companion object {
        /** How the link goes first: [NFC] or [QR]. */
        const val WIE = "wie"
        const val NFC = "nfc"
        const val QR = "qr"

        /** Opened by a touch ([Teilen]): its session is the one being started, or why it did not. */
        const val BERUEHRT = "beruehrt"

        private const val ABFRAGE_MS = 3_000L

        /** Each field's line, „Mobil: %1$s“. */
        private val TITEL = mapOf(
            Visitenkarte.Feld.NAME to R.string.karte_feld_name, Visitenkarte.Feld.MOBIL to R.string.karte_feld_mobil,
            Visitenkarte.Feld.TELEFON to R.string.karte_feld_telefon, Visitenkarte.Feld.MAIL to R.string.karte_feld_mail,
            Visitenkarte.Feld.ADRESSE to R.string.karte_feld_adresse, Visitenkarte.Feld.GEBURTSTAG to R.string.karte_feld_geburtstag,
            Visitenkarte.Feld.FIRMA to R.string.karte_feld_firma, Visitenkarte.Feld.SPITZNAMEN to R.string.karte_feld_spitznamen,
            Visitenkarte.Feld.PROFILE to R.string.karte_feld_profile,
        )

        /** Each field as the live line names it. */
        private val KURZ = mapOf(
            Visitenkarte.Feld.NAME to R.string.austausch_feld_name, Visitenkarte.Feld.MOBIL to R.string.austausch_feld_mobil,
            Visitenkarte.Feld.TELEFON to R.string.austausch_feld_telefon, Visitenkarte.Feld.MAIL to R.string.austausch_feld_mail,
            Visitenkarte.Feld.ADRESSE to R.string.austausch_feld_adresse, Visitenkarte.Feld.GEBURTSTAG to R.string.austausch_feld_geburtstag,
            Visitenkarte.Feld.FIRMA to R.string.austausch_feld_firma, Visitenkarte.Feld.SPITZNAMEN to R.string.austausch_feld_spitznamen,
            Visitenkarte.Feld.PROFILE to R.string.austausch_feld_profile,
        )
        private const val HTTP_403 = 403

        /** The link as the one record a reader gets. */
        fun ndef(link: String) = NdefMessage(arrayOf(NdefRecord.createUri(link)))

        /** Past Homes' `gueltig_bis` (RFC 3339 in UTC, as it writes it); unreadable: not. */
        fun abgelaufen(bis: String?, jetzt: Long): Boolean = bisMs(bis)?.let { jetzt >= it } ?: false

        /** Homes' `gueltig_bis` in epoch milliseconds; null when unreadable. */
        fun bisMs(bis: String?): Long? {
            val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            return runCatching { f.parse(bis ?: return null)?.time }.getOrNull()
        }
    }
}
