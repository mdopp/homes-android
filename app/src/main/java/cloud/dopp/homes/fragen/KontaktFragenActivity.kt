package cloud.dopp.homes.fragen

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.TeilenPaket
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.einrichtung.EinrichtungLeser
import cloud.dopp.homes.fragen.FragenClient.Ausgang
import cloud.dopp.homes.ui.PhotoShare
import cloud.dopp.homes.ui.ShareActivity
import cloud.dopp.homes.ui.padForSystemBars
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Daten erfragen (owner 2026-11-28): a contact shared as a vCard ([GeteilteKarte]) — by Share → „Daten erfragen
 * (Homes)“, or picked in Android's contact picker from „Kontakt fragen“ on „Kontakt austauschen“ and the launcher's
 * „Kontaktdaten erfragen“ ([WAEHLEN], [KontaktWahl]; owner field test 2026-11-29: the share target is hard to find)
 * — is looked for on Homes (`POST /napi/kontakte/fragen`: one's own contacts first, then the household's book, else
 * asked all the same), and the link that asks its person to check and complete goes out by WhatsApp, SMS, e-mail or
 * any app. One screen, opened directly (owner 2026-11-28: „direkt als Screen … Ein Klick weniger“): initials and
 * name, the state line, where Homes found it in one line, and every choice as a button on it — one tap sends and
 * ends it. Nothing is stored on the phone. On while `kontakte` is (kann/Teilen.kt).
 */
class KontaktFragenActivity : AppCompatActivity() {

    private var client: FragenClient? = null

    /** The contact picked, kept for a second read once the person allowed it. */
    private var gewaehlt: Uri? = null

    private val waehler = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data.takeIf { r.resultCode == RESULT_OK }
        if (uri == null) finish() else gewaehltLesen(uri) // nothing picked: back where it was started
    }

    private val erlauben = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        val uri = gewaehlt
        if (ja && uri != null) gewaehltLesen(uri) else sagen(getString(R.string.fragen_ohne_zugriff))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_kontakt_fragen)
        padForSystemBars(findViewById(R.id.fragen_root))
        findViewById<View>(R.id.fragen_zu).setOnClickListener { finish() }
        val base = ServerStore.baseUrl(this)
        val token = TokenStore.get(this)
        if (base.isNullOrBlank() || token.isNullOrBlank()) {
            sagen(getString(R.string.share_not_paired))
            return
        }
        client = http?.let { FragenClient(base, token, it) } ?: FragenClient(base, token)
        val geteilt = intent ?: Intent()
        if (geteilt.action == WAEHLEN) {
            @Suppress("DEPRECATION") // getParcelable(key, Uri::class.java) is API 33
            val schon = savedInstanceState?.getParcelable<Uri>(GEWAEHLT)
            when {
                schon != null -> gewaehltLesen(schon) // recreated after the pick: read and asked again
                savedInstanceState == null -> waehlen()
                else -> zeige(getString(R.string.fragen_waehlt), laeuft = true) // the picker is open: its result comes
            }
            return
        }
        geteilt.getStringExtra(UID)?.let { return fragen(GeteilteKarte.Karte(geteilt.getStringExtra(NAME).orEmpty(), emptyList(), emptyList()), it) }
        zeige(getString(R.string.fragen_liest), laeuft = true)
        thread {
            val karte = lesen(geteilt)?.let(GeteilteKarte::lies)
            runOnUiThread { if (!isFinishing) geteiltGelesen(geteilt, karte) }
        }
    }

    /**
     * A shared card asked for; nothing shared said; anything else (a link, an article: the entry takes `text/plain`,
     * owner 2026-12-08) offered to „In Homes merken“ or „An die Werkstatt“ in [KeinKontakt]'s sheet, while one is on.
     */
    private fun geteiltGelesen(i: Intent, karte: GeteilteKarte.Karte?) {
        val text = ShareActivity.sharedText(i.getStringExtra(Intent.EXTRA_SUBJECT), i.getStringExtra(Intent.EXTRA_TEXT))
        val dateien = PhotoShare.uris(i)
        val wege = KeinKontakt.wege(this, text)
        when {
            karte != null -> weiter(karte, getString(R.string.fragen_keine_karte))
            text == null && dateien.isEmpty() -> sagen(getString(R.string.fragen_nichts))
            wege.isEmpty() -> sagen(getString(R.string.fragen_keine_karte))
            else -> {
                zeige(getString(R.string.fragen_kein_kontakt))
                val blatt = KeinKontakt(this, i, wege)
                val datei = dateien.firstOrNull()?.let { TeilenPaket.name(this, it) }
                blatt.vorschau(KeinKontakt.vorschau(i.getStringExtra(Intent.EXTRA_SUBJECT), i.getStringExtra(Intent.EXTRA_TEXT), datei))
                blatt.dialog.setOnDismissListener { finish() }
                blatt.dialog.show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        gewaehlt?.let { outState.putParcelable(GEWAEHLT, it) }
    }

    /** Android's contact picker, „Wähle den Kontakt …“ meanwhile. */
    private fun waehlen() {
        zeige(getString(R.string.fragen_waehlt), laeuft = true)
        try {
            waehler.launch(Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI))
        } catch (ignored: ActivityNotFoundException) {
            sagen(getString(R.string.fragen_kein_waehler))
        }
    }

    /** The picked contact's vCard, read off the main thread; a refusal of the provider asks for the contacts once. */
    private fun gewaehltLesen(uri: Uri) {
        gewaehlt = uri
        zeige(getString(R.string.fragen_liest_kontakt), laeuft = true)
        thread {
            val r = runCatching { KontaktWahl.oeffnen(contentResolver, uri)?.use { text(it) } }
            runOnUiThread {
                val fehler = r.exceptionOrNull()
                when {
                    isFinishing -> Unit
                    fehler is SecurityException && !darfLesen() -> zeige(
                        getString(R.string.fragen_zugriff),
                        listOf(
                            getString(R.string.fragen_erlauben) to { erlauben.launch(Manifest.permission.READ_CONTACTS) },
                            getString(R.string.fragen_schliessen) to { finish() },
                        ),
                    )
                    fehler != null -> sagen(getString(R.string.fragen_kontakt_unlesbar), ::waehlen)
                    else -> weiter(r.getOrNull()?.let(GeteilteKarte::lies), getString(R.string.fragen_kontakt_unlesbar))
                }
            }
        }
    }

    private fun darfLesen() = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** The card read: asked for, or why not ([keine] when it was none). */
    private fun weiter(karte: GeteilteKarte.Karte?, keine: String) = when {
        karte == null -> sagen(keine)
        karte.leer -> sagen(getString(R.string.fragen_leer))
        else -> fragen(karte)
    }

    /** The shared text: the file (a VCF) when one came, else the text itself; at most [MAX_BYTES]. */
    private fun lesen(i: Intent): String? {
        val uri = PhotoShare.uris(i).firstOrNull() ?: return i.getStringExtra(Intent.EXTRA_TEXT)
        return runCatching { contentResolver.openInputStream(uri)?.use { text(it) } }.getOrNull()
    }

    private fun fragen(karte: GeteilteKarte.Karte, uid: String? = null) {
        val c = client ?: return
        val wer = karte.name.ifBlank { karte.telefon.firstOrNull() ?: karte.mail.first() }
        kopf(wer)
        zeige(getString(R.string.fragen_sucht, wer), laeuft = true)
        thread {
            val a = c.fragen(karte, uid)
            runOnUiThread { if (!isFinishing) zeigen(karte, a) { fragen(karte, uid) } }
        }
    }

    private fun zeigen(karte: GeteilteKarte.Karte, a: Ausgang, nochmal: () -> Unit) {
        when (a) {
            is Ausgang.Gefunden -> gefunden(karte, a)
            is Ausgang.Mehrere -> zeige(a.satz ?: getString(R.string.fragen_welcher), a.kandidaten.map { k -> k.kontakt to { fragen(karte, uid = k.uid) } }, gefuellt = false)
            // a refusal stays one; a box that answered badly may answer next time
            is Ausgang.Abgelehnt -> sagen(a.satz ?: getString(R.string.fragen_unlesbar, a.code), nochmal.takeIf { a.code >= HTTP_500 })
            Ausgang.NichtGekoppelt -> sagen(getString(R.string.share_not_paired))
            Ausgang.Zeit -> sagen(getString(R.string.fragen_zeit), nochmal)
            Ausgang.Offline -> sagen(getString(R.string.fragen_offline), nochmal)
        }
    }

    /**
     * What is missing, where Homes found it, and the ways to send the link: WhatsApp only with Homes' mobile number
     * and WhatsApp there, SMS with a number, e-mail with an address, any app always.
     */
    private fun gefunden(karte: GeteilteKarte.Karte, g: Ausgang.Gefunden) {
        kopf(g.kontakt.ifBlank { g.vorname })
        val nummer = g.telefon ?: karte.telefon.firstOrNull()
        val mail = g.mail ?: karte.mail.firstOrNull()
        val wege = buildList {
            if (g.telefon != null && EinrichtungLeser.installiert(this@KontaktFragenActivity, Weitergeben.WHATSAPP)) {
                add(getString(R.string.fragen_whatsapp, g.vorname) to Weitergeben.whatsapp(g.telefon, g.text))
            }
            if (nummer != null) add(getString(R.string.fragen_sms) to Weitergeben.sms(nummer, g.text))
            if (mail != null) add(getString(R.string.fragen_mail) to Weitergeben.mail(mail, getString(R.string.fragen_betreff), g.text))
            add(getString(R.string.fragen_anders) to Weitergeben.anders(g.text, getString(R.string.fragen_titel)))
        }
        val fehlt = g.fehlt.joinToString(", ") { it.replaceFirstChar(Char::uppercaseChar) }
        val satz = if (g.fehlt.isEmpty()) getString(R.string.fragen_alles_da) else getString(R.string.fragen_fehlen, g.vorname, fehlt)
        zeige(satz, wege.map { (wort, weg) -> wort to { senden(weg) } }, wo = woZeile(g))
    }

    /** Where Homes found the contact, in one line; none from a Homes that does not say. */
    private fun woZeile(g: Ausgang.Gefunden): String? = when (g.wo) {
        Napi.FragenWo.EIGEN -> getString(R.string.fragen_wo_eigen)
        Napi.FragenWo.HAUSHALT -> getString(R.string.fragen_wo_haushalt)
        Napi.FragenWo.NEU -> getString(R.string.fragen_wo_neu, g.vorname.ifBlank { g.kontakt })
        else -> null
    }

    private fun senden(weg: Intent) {
        try {
            startActivity(weg)
            finish()
        } catch (ignored: ActivityNotFoundException) {
            findViewById<TextView>(R.id.fragen_stand).text = getString(R.string.fragen_keine_app)
        }
    }

    /** The header: [name] big, its initials in the circle (none without a letter). */
    private fun kopf(name: String) {
        findViewById<TextView>(R.id.fragen_name).text = name
        val kreis = findViewById<TextView>(R.id.fragen_initialen)
        kreis.text = initialen(name)
        kreis.isVisible = kreis.text.isNotEmpty()
    }

    /** The state line, its progress while [laeuft], [wo] under it, [knoepfe] full width: the first filled when [gefuellt]. */
    private fun zeige(text: String, knoepfe: List<Pair<String, () -> Unit>> = emptyList(), laeuft: Boolean = false, wo: String? = null, gefuellt: Boolean = true) {
        findViewById<TextView>(R.id.fragen_stand).text = text
        findViewById<View>(R.id.fragen_laeuft).isVisible = laeuft
        findViewById<TextView>(R.id.fragen_wo).apply {
            this.text = wo.orEmpty()
            isVisible = wo != null
        }
        val reihe = findViewById<ViewGroup>(R.id.fragen_knoepfe)
        reihe.removeAllViews()
        knoepfe.forEachIndexed { i, (wort, tippen) ->
            val b = Button(this, null, 0, if (i == 0 && gefuellt) R.style.Widget_Homes_Button else R.style.Widget_Homes_Button_Ghost)
            b.text = wort
            b.setOnClickListener { tippen() }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0) lp.topMargin = resources.getDimensionPixelSize(R.dimen.space_sm)
            reihe.addView(b, lp)
        }
    }

    /** [text] on the screen; „Noch einmal“ when [nochmal] can help, and „Schließen“ ends it. */
    private fun sagen(text: String, nochmal: (() -> Unit)? = null) = zeige(
        text, listOfNotNull(nochmal?.let { getString(R.string.fragen_nochmal) to it }, getString(R.string.fragen_schliessen) to { finish() }),
    )

    companion object {
        /** A card with a photo is a few hundred KB; more is not a contact. */
        private const val MAX_BYTES = 2 * 1024 * 1024
        private const val BLOCK = 8192
        private const val HTTP_500 = 500

        /** [ein] as UTF-8, its first [MAX_BYTES] at most. */
        private fun text(ein: InputStream): String {
            val out = ByteArrayOutputStream()
            val puffer = ByteArray(BLOCK)
            while (out.size() < MAX_BYTES) {
                val r = ein.read(puffer)
                if (r < 0) break
                out.write(puffer, 0, r)
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        /** „Anna Schäfer“ → „AS“: the first and the last word's first letter, a title like „Dr.“ left out. */
        internal fun initialen(name: String): String {
            val worte = name.split(' ').filter { w -> w.firstOrNull()?.isLetter() == true && !w.endsWith(".") }
            return listOfNotNull(worte.firstOrNull(), worte.drop(1).lastOrNull()).joinToString("") { it.first().uppercase() }
        }

        /** The intent's action that opens the contact picker first (Kontakt fragen; the launcher's chooser). */
        const val WAEHLEN = "cloud.dopp.homes.fragen.WAEHLEN"
        private const val GEWAEHLT = "gewaehlt"

        /** A contact Homes has ([KontaktWahl.fragen]): how it is called, and its UID there. */
        const val NAME = "name"
        const val UID = "uid"

        /** The tests' client with short timeouts; null: [FragenClient]'s own. */
        var http: OkHttpClient? = null
    }
}
