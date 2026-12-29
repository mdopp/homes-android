package cloud.dopp.homes.ausloeser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import kotlin.concurrent.thread

/**
 * A touched NFC tag (homes ADR 0004 §1): Android opens this for a tag Homes
 * wrote (the box's address, below) or HA's app wrote
 * (`https://www.home-assistant.io/tag/<id>`). It says „Meldet …“ at once,
 * posts the tag once, shows the outcome in one short line — „Bürotür –
 * gemeldet“, the unknown tag's sentence with „Benennen“ (§2: names that id on
 * the Auslöser screen, the tag is not written again), or why not — and closes. A tag
 * asking for whom to scan (§8, `scanner-fragen`) shows its answers as buttons, right here.
 * The tag's own address `https://<homes>/tag/<id>` (§5, an App Link) comes two
 * ways: touched, reported at once as every tag; opened as a link (from a chat or
 * a page), reported only after „Auslösen“ — a link never acts by itself, as
 * Homes' page acts only on its button. Touched is NDEF_DISCOVERED, or a VIEW
 * Android's NFC service sent ([weg]): Android 12+ hands a touched tag's web
 * address over as VIEW (seen on a Samsung, 2026-11-27). Translucent,
 * not in the recents, its own empty task: nothing is left behind.
 */
class TagActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val schliessen = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tag)
        findViewById<TextView>(R.id.tag_zeile).setOnClickListener { finish() }
        melden(intent)
    }

    /** „Benennen“: the Auslöser screen names [tag], in the app's own task. */
    private fun benennen(tag: String) {
        runCatching {
            startActivity(
                Intent(this, AusloeserActivity::class.java).putExtra(AusloeserActivity.EXTRA_TAG, tag)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
    }

    /** A second tag while the line still shows: this one is reported too. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        melden(intent)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun melden(intent: Intent?) {
        main.removeCallbacks(schliessen)
        findViewById<Button>(R.id.tag_benennen).visibility = View.GONE
        findViewById<Button>(R.id.tag_ausloesen).visibility = View.GONE
        findViewById<LinearLayout>(R.id.tag_wahl).removeAllViews()
        val weg = weg(intent?.action, intent?.extras?.keySet().orEmpty(), referrer)
        Log.i(LOG, "tag: $weg") // which way it came, nothing of the tag or the person
        val link = weg == WEG_LINK
        val tag = Ausloeser.tagAus(intent?.dataString, ServerStore.host(this))
        val base = ServerStore.baseUrl(this)
        val token = TokenStore.get(this)
        when {
            tag == null -> ende(Ausloeser.KEIN_TAG)
            base == null || token.isNullOrBlank() -> ende(Ausloeser.NICHT_GEKOPPELT)
            link -> fragen(tag, base, token)
            else -> los(tag, base, token)
        }
    }

    /** A tag's link: it acts on „Auslösen“ alone. */
    private fun fragen(tag: String, base: String, token: String) {
        zeile(getString(R.string.tag_link_frage))
        findViewById<Button>(R.id.tag_ausloesen).apply {
            visibility = View.VISIBLE
            setOnClickListener {
                visibility = View.GONE
                los(tag, base, token)
            }
        }
        main.postDelayed(schliessen, BENENNEN_MS)
    }

    /** The tag reported once; its line, „Benennen“ for an unknown one, or a scanner's question; [fuer] answers that. */
    private fun los(tag: String, base: String, token: String, fuer: String? = null) {
        main.removeCallbacks(schliessen)
        zeile(getString(R.string.tag_meldet))
        thread(name = "tag") {
            val a = AusloeserClient(base, token).nfc(tag, fuer)
            runOnUiThread { if (!isFinishing) gemeldet(a, tag, base, token) }
        }
    }

    private fun gemeldet(a: AusloeserClient.Ausgang, tag: String, base: String, token: String) {
        val wahl = (a as? AusloeserClient.Ausgang.Gemeldet)?.wahl.orEmpty()
        if (wahl.isNotEmpty()) return waehlen(wahl, tag, base, token, Ausloeser.tagZeile(a))
        val unbekannt = a is AusloeserClient.Ausgang.Gemeldet && a.name.isEmpty() && a.text == null
        if (unbekannt) {
            findViewById<Button>(R.id.tag_benennen).apply {
                visibility = View.VISIBLE
                setOnClickListener { benennen(tag) }
            }
        }
        ende(Ausloeser.tagZeile(a), if (unbekannt) BENENNEN_MS else ZEIGEN_MS)
    }

    /** §8: for whom the scanner starts, one button each; nothing starts without a tap. */
    private fun waehlen(wahl: List<AusloeserClient.Aktion>, tag: String, base: String, token: String, frage: String) {
        val reihe = findViewById<LinearLayout>(R.id.tag_wahl)
        reihe.removeAllViews()
        for (w in wahl) {
            val b = layoutInflater.inflate(R.layout.tag_antwort, reihe, false) as Button
            b.text = w.titel
            b.setOnClickListener {
                reihe.removeAllViews()
                los(tag, base, token, w.id)
            }
            reihe.addView(b)
        }
        ende(frage, WAEHLEN_MS)
    }

    private fun zeile(text: String) {
        findViewById<TextView>(R.id.tag_zeile).text = text
    }

    /** The outcome, read for a moment ([ms]), then gone. */
    private fun ende(text: String, ms: Long = ZEIGEN_MS) {
        zeile(text)
        main.removeCallbacks(schliessen)
        main.postDelayed(schliessen, ms)
    }

    companion object {
        private const val LOG = "HomesTag"
        private const val WEG_NFC = "nfc"
        private const val WEG_NFC_VIEW = "nfc-view"
        private const val WEG_LINK = "link"

        /** Android's NFC service, as an activity's referrer names its sender. */
        private const val NFC_PAKET = "com.android.nfc"

        /** What NfcAdapter puts on an intent for a touched tag; a vendor's VIEW may carry them too. */
        private val NFC_EXTRAS = setOf(NfcAdapter.EXTRA_TAG, NfcAdapter.EXTRA_NDEF_MESSAGES, NfcAdapter.EXTRA_ID)

        /**
         * How an intent came: touched ([WEG_NFC], [WEG_NFC_VIEW]: a VIEW from Android's NFC service, by its
         * [referrer] or the NFC extras [extras] names) or a link ([WEG_LINK]: a chat, a browser, nobody known).
         * Any app could send either (the activity is exported for NDEF_DISCOVERED anyway); what a person taps
         * in a chat or a page never says it is the NFC service.
         */
        @VisibleForTesting
        fun weg(action: String?, extras: Set<String>, referrer: Uri?): String = when {
            action == NfcAdapter.ACTION_NDEF_DISCOVERED -> WEG_NFC
            extras.any { it in NFC_EXTRAS } -> WEG_NFC_VIEW
            referrer != null && referrer.scheme == "android-app" && referrer.host == NFC_PAKET -> WEG_NFC_VIEW
            else -> WEG_LINK
        }

        /** Long enough to read one line. */
        @VisibleForTesting
        const val ZEIGEN_MS = 2_500L

        /** With „Benennen“: long enough to decide. */
        @VisibleForTesting
        const val BENENNEN_MS = 8_000L

        /** Asked for whom: long enough to lay the paper in first. */
        @VisibleForTesting
        const val WAEHLEN_MS = 60_000L
    }
}
