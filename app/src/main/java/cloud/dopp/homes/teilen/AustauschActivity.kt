package cloud.dopp.homes.teilen

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.WlanAnbietenActivity
import cloud.dopp.homes.ausloeser.WlanAngebot
import cloud.dopp.homes.teilen.AustauschClient.Antwort
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.padForSystemBars
import com.google.android.material.chip.ChipGroup
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/**
 * „Meine Karte teilen“ (owner approved 2026-11-28, one page of Kontakte since 2026-12-26). Homes makes a page for the other
 * phone; its link is here as a QR code and goes to a phone held to this one. The chips say what the page shows, remembered:
 * the card's fields, the guest Wi-Fi, the form for the other's own data.
 *
 * „Teilen“ on Kontakte is the release ([Austausch.teilen]). Opened any other way, by a touch ([Teilen]), a link or a
 * notification, the page shows the first name only until „Freigeben“ here. Released, a chip changed changes the page.
 *
 * Every 3 s while open: „Link geteilt · Seite geöffnet · hat eingetragen“, what the page shows, „Wartet auf die Daten …“
 * while the form is out, and what the other sends at once as [Ankunft]'s card (owner feedback 2026-11-28: the screen never
 * goes quiet). „Beenden“ ends it, and so does its time.
 */
class AustauschActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var stand: TextView
    private lateinit var meldung: TextView
    private lateinit var freigeben: Button
    private lateinit var wlan: CheckBox
    private lateinit var eintragen: CheckBox
    private val chips = mutableMapOf<Visitenkarte.Feld, CheckBox>()
    private lateinit var ankunft: Ankunft
    private var vorname: String? = null
    private var felder: Map<Visitenkarte.Feld, String> = emptyMap()

    private var geteilt = false
    private var geoeffnet = false
    private var eingetragen = false
    private var vorbei = false
    private var fragt = false
    private var formDraussen = false

    /** „Teilen“ was tapped for this session: nothing waits for „Freigeben“. */
    private var getippt = false

    /** The page shows what is switched on; a chip changed is sent at once. */
    private var frei = false
    private var setzt = false
    private var nochmal = false
    private var vorn = false

    private val wahl = KarteWahl(this) { warum ->
        meldung.text = warum?.let(::getString).orEmpty()
        karte()
    }
    private val angebot = Anbieten(this) { satz -> if (!getippt) stand.text = satz } // a touch's two minutes; else the QR code is there

    /** A touch's two minutes stand there now, counted down. */
    private val zaehlt get() = !getippt && angebot.an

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
        chip(eintragen, Austausch.eintragenAn(this)) { Austausch.setzeEintragen(this, it) }
        ankunft = Ankunft(this, ::satz)
        meldung.doAfterTextChanged { meldung.isVisible = !it.isNullOrEmpty() }
        findViewById<View>(R.id.austausch_wer).setOnClickListener { wahl.fragen() }
        freigeben.setOnClickListener {
            getippt = getippt || Austausch.jetzt == null
            if (Austausch.jetzt == null) starten() else freigeben()
        }
        findViewById<Button>(R.id.austausch_beenden).setOnClickListener { beenden() }
        getippt = savedInstanceState?.getBoolean(GETIPPT) ?: Austausch.getippt
        Austausch.getippt = false
        anfangen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(GETIPPT, getippt || frei)
    }

    /** [c] as [an], remembered by [merken]; the page follows once it is released. */
    private fun chip(c: CheckBox, an: Boolean, merken: (Boolean) -> Unit) {
        c.setOnCheckedChangeListener(null)
        c.isChecked = an
        haken(c, an)
        c.setOnCheckedChangeListener { _, ja ->
            haken(c, ja)
            merken(ja)
            if (frei) freigeben()
        }
    }

    private fun haken(c: CheckBox, an: Boolean) = c.setCompoundDrawablesRelativeWithIntrinsicBounds(if (an) R.drawable.chip_haken else 0, 0, 0, 0)

    /** What it was opened for: „Teilen“, a touch, the session going on; else nothing starts. */
    private fun anfangen() {
        Austausch.aufraeumen()
        val s = Austausch.jetzt
        val nicht = Austausch.gescheitert.takeIf { intent.getBooleanExtra(BERUEHRT, false) }
        laeuft(Austausch.startet || s != null || getippt)
        when {
            Austausch.startet -> warten()
            nicht != null -> ende(satz(nicht))
            s == null -> if (getippt) starten()
            getippt -> main.post { zeigen(s) } // the chips come first
            else -> beruehrt()
        }
    }

    /** Whether a session goes on or was; before it only what one may choose stands there. */
    private fun laeuft(ja: Boolean) {
        listOf(stand, findViewById(R.id.austausch_beenden)).forEach { it.isVisible = ja }
        freigeben.setText(if (ja) R.string.austausch_freigeben else R.string.wort_teilen)
        freigeben.isVisible = !(ja && getippt)
    }

    /** [s] for the other phone, both ways at once, and what is switched on on its page. */
    private fun zeigen(s: Austausch.Sitzung) {
        if (isDestroyed) return
        nfc(s)
        zeigeStand()
        freigeben()
    }

    /** The touch's session is still being started ([Teilen]): said, then the switches once it is there. */
    private fun warten() {
        stand.text = getString(R.string.austausch_startet)
        freigeben.isEnabled = false
        Austausch.wennGestartet = { a ->
            Austausch.wennGestartet = null
            if (!isFinishing && !isDestroyed) {
                freigeben.isEnabled = true
                val s = Austausch.jetzt
                if (a !is Antwort.Neu || s == null) ende(satz(a)) else if (getippt) zeigen(s) else beruehrt()
                main.removeCallbacks(abfrage)
                main.post(abfrage)
            }
        }
    }

    /** The touch's session: its offer this screen's, or what came of it already. */
    private fun beruehrt() {
        zeigeStand()
        if (WlanAngebot.einmal && WlanAngebot.ssid != null) return angebot.uebernehmen { ja -> danach(ja) }
        geteilt = WlanAngebot.geteilt // the touch's offer, read before this screen came
        zeigeStand()
    }

    override fun onResume() {
        super.onResume()
        vorn = true
        Teilen.vorn(this, true)
        karte()
        angebot.vorn()
        main.post(abfrage)
    }

    override fun onPause() {
        vorn = false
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
        findViewById<View>(R.id.austausch_wer).isVisible = v == null && f.isEmpty()
        findViewById<TextView>(R.id.austausch_vorname).text =
            v?.let { getString(R.string.austausch_vorname, it) } ?: getString(R.string.austausch_vorname_login)
        val g = findViewById<ChipGroup>(R.id.austausch_felder)
        g.removeViews(0, chips.size)
        chips.clear()
        Visitenkarte.Feld.entries.filter { it in f }.forEachIndexed { i, feld -> // in the card's order; the first name always shows
            val c = layoutInflater.inflate(R.layout.austausch_chip, g, false) as CheckBox
            c.setText(Austausch.KURZ.getValue(feld))
            chip(c, Austausch.feldAn(this, feld)) { Austausch.setzeFeld(this, feld, it) }
            chips[feld] = c
            g.addView(c, i)
        }
        wlan.isVisible = Behalten.gastWlan(this) != null
        chip(wlan, Austausch.wlanAn(this)) { Austausch.setzeWlan(this, it) }
    }

    /** A new session, then its link both ways and what is switched on. */
    private fun starten() {
        val c = Austausch.client(this) ?: return ende(getString(R.string.share_not_paired))
        laeuft(true)
        stand.text = getString(R.string.austausch_startet)
        freigeben.isEnabled = false
        thread(name = "austausch-neu") {
            val a = c.neu(Austausch.karte(this).first)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                freigeben.isEnabled = true
                if (a !is Antwort.Neu) return@runOnUiThread ende(satz(a))
                val s = Austausch.Sitzung(a.id, a.link, a.bis)
                Austausch.jetzt = s
                zeigen(s)
                main.removeCallbacks(abfrage)
                main.post(abfrage) // its first state now, then every 3 s
            }
        }
    }

    /** For a phone held to this one, again while nobody took it; a phone that cannot has the QR code. */
    private fun nfc(s: Austausch.Sitzung) {
        if (WlanAnbietenActivity.warum(this) != null) return
        angebot.starten(getString(R.string.austausch_titel), ndef(s.link)) { ja ->
            if (!ja && vorn && !vorbei) nfc(s)
            danach(ja)
        }
    }

    private fun danach(geteiltJetzt: Boolean) {
        geteilt = geteilt || geteiltJetzt
        zeigeStand()
    }

    /** „Freigeben“: exactly what is switched on, all of it; the page follows. */
    /** Gone or over meanwhile: a late answer switches nothing on again. */
    private fun weg() = isFinishing || isDestroyed || vorbei

    private fun freigeben() {
        val s = Austausch.jetzt ?: return
        nochmal = setzt
        if (setzt) return // what is switched on then goes after it
        val c = Austausch.client(this)
        if (c == null) {
            meldung.text = getString(R.string.share_not_paired)
            return
        }
        val an = chips.filterValues { it.isChecked }.keys
        val karte = Austausch.karteJson(felder, an)
        val netz = Behalten.gastWlan(this)?.takeIf { wlan.isChecked }?.let(Austausch::wlanJson)
        val form = eintragen.isChecked
        val sieht = Austausch.sichtbar(this) // the chips are what is remembered
        setzt = true
        freigeben.isEnabled = false
        freigeben.text = getString(R.string.austausch_gibt_frei)
        thread(name = "austausch-setzen") {
            val a = c.setzen(s.id, vorname, karte, netz, form)
            runOnUiThread {
                setzt = false
                if (weg()) return@runOnUiThread
                freigeben.isEnabled = true
                freigeben.text = getString(R.string.austausch_freigeben)
                when {
                    a is Antwort.Ok -> {
                        meldung.text = ""
                        gegeben(sieht, form)
                        if (nochmal) freigeben()
                    }
                    a is Antwort.Vorbei -> ende(a.satz ?: getString(R.string.austausch_vorbei))
                    else -> {
                        frei = false
                        freigeben.isVisible = true // once more
                        if (a is Antwort.Abgelehnt && a.code == HTTP_403 && form) eintragen.isChecked = false // an older Homes: an admin's only
                        meldung.text = satz(a)
                    }
                }
            }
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
                        if (!zaehlt) zeigeStand()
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

    /** Released: what the page shows ([was]) and whether the form is out ([form]). */
    private fun gegeben(was: String, form: Boolean) {
        frei = true
        freigeben.isVisible = false
        findViewById<View>(R.id.austausch_live).isVisible = true
        findViewById<TextView>(R.id.austausch_sieht).apply {
            text = getString(R.string.austausch_sieht, was)
            isVisible = was.isNotEmpty()
        }
        formDraussen = form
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
        if (!findViewById<View>(R.id.austausch_live).isVisible) gegeben("", true)
        ankunft.sitzung = id
        ankunft.zeigen(e)
        warteZeile()
    }

    /** Over: nothing answered or asked any more, [satz] said; the buttons gone but „Schließen“. */
    private fun ende(satz: String) {
        vorbei = true
        frei = false
        laeuft(true)
        qr(null)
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
        findViewById<Button>(R.id.austausch_beenden).setText(R.string.wort_schliessen)
    }

    /** [link] as the QR code, the screen bright for it; null: gone. */
    private fun qr(link: String?) {
        val v = findViewById<ImageView>(R.id.austausch_qr)
        if (v.isVisible == (link != null)) return
        v.isVisible = link != null
        link?.let { v.setImageBitmap(Visitenkarte.qrBild(it, resources.getDimensionPixelSize(R.dimen.austausch_qr))) }
        window.attributes = window.attributes.apply {
            screenBrightness = if (link != null) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    private fun zeigeStand() {
        if (vorbei) return
        qr(Austausch.jetzt?.link)
        stand.text = listOfNotNull(
            getString(if (geteilt || geoeffnet) R.string.austausch_geteilt else if (angebot.an) R.string.austausch_scannen_nfc else R.string.austausch_scannen),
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
        /** Opened by a touch ([Teilen]): its session is the one being started, or why it did not. */
        const val BERUEHRT = "beruehrt"

        private const val ABFRAGE_MS = 3_000L
        private const val GETIPPT = "getippt"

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
