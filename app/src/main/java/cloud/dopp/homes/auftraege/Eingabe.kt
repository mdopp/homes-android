package cloud.dopp.homes.auftraege

import android.Manifest
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.Brett
import kotlin.concurrent.thread

/**
 * What the admin gives a card (laib ADR 0038 §4): his words (typed, or dictated through the box's Whisper — the
 * voice stays in the house), a tapped choice, a photo, a file, a link, a sketch, and who works on it. Every tap
 * answers on the button at once („Sendet …“), and ends under the thread: done, Homes' sentence why not, or too slow.
 */
class Eingabe(private val a: AuftraegeActivity, private val k: KarteAnsicht) {

    private val senden: Button = a.findViewById(R.id.auftraege_senden)
    private val mikro: Button = a.findViewById(R.id.auftraege_mikro)
    private val plus: Button = a.findViewById(R.id.auftraege_anhang)
    private val diktat = Diktat()
    private val uhr = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!diktat.aktiv) {
                if (mikro.isEnabled) mikroStopp()
                return
            }
            mikro.text = a.getString(R.string.auftraege_mikro_stopp, diktat.sekunden)
            uhr.postDelayed(this, SEKUNDE_MS)
        }
    }
    private val erlaubnis = a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        if (ja) mikroStart() else k.sage(a.getString(R.string.auftraege_mikro_erlaubnis))
    }
    private val holen = a.registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::dateiAnhaengen) }

    init {
        senden.setOnClickListener { sendeText() }
        mikro.setOnClickListener { if (diktat.aktiv) mikroStopp() else erlaubnis.launch(Manifest.permission.RECORD_AUDIO) }
        plus.setOnClickListener { anhangWaehlen() }
    }

    fun leeren() {
        a.feld.text.clear()
    }

    fun weg() {
        uhr.removeCallbacks(tick)
        if (diktat.aktiv) diktat.stopp()
    }

    /** [b] says [laeuft] and takes no second tap while [arbeit] runs off the main thread; then [ok], or why not. */
    private fun <T> lauf(b: Button, laeuft: Int, arbeit: (AuftraegeClient) -> Antwort<T>, ok: (T) -> Unit) {
        val c = a.client ?: return
        val vorher = b.text
        b.isEnabled = false
        b.text = a.getString(laeuft)
        k.sage(null)
        thread(name = "auftrag-eingabe") {
            val r = arbeit(c)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                b.isEnabled = true
                b.text = vorher
                if (r is Antwort.Ok) {
                    ok(r.wert)
                    a.laden()
                } else {
                    k.sage(AuftraegeActivity.satz(a, r))
                }
            }
        }
    }

    private fun sendeText() {
        val id = a.offen ?: return
        val text = a.feld.text.toString().trim()
        if (text.isEmpty()) return
        lauf(senden, R.string.auftraege_sendet, { c -> c.nachricht(id, text, null) }) {
            a.feld.text.clear()
            k.sage(a.getString(R.string.auftraege_gesendet))
        }
    }

    /** A choice of the board's question, as a button that sends it. */
    fun wahlKnopf(id: String, wahl: String): Button {
        lateinit var b: Button
        b = k.geist(wahl) { lauf(b, R.string.auftraege_sendet, { c -> c.nachricht(id, null, wahl) }) { k.sage(a.getString(R.string.auftraege_gesendet)) } }
        return b
    }

    /** „Arbeiter: Qwen 4 auf der Box“: a tap asks which, each with what it means. */
    fun arbeiterKnopf(karte: Karte): Button {
        lateinit var b: Button
        b = k.geist(a.getString(R.string.auftraege_arbeiter_knopf, Ansicht.arbeiter(a, karte.arbeiter))) {
            val wahl = listOf(Brett.QWEN, Brett.CLAUDE)
            val worte = arrayOf(a.getString(R.string.auftraege_arbeiter_qwen_wirkung), a.getString(R.string.auftraege_arbeiter_claude_wirkung))
            android.app.AlertDialog.Builder(a)
                .setTitle(R.string.auftraege_arbeiter_frage)
                .setItems(worte) { _, i ->
                    lauf(b, R.string.auftraege_arbeiter_laeuft, { c -> c.arbeiter(karte.id, wahl[i]) }) { wirkung ->
                        k.sage(wirkung ?: a.getString(R.string.auftraege_arbeiter_gewechselt))
                    }
                }
                .setNegativeButton(R.string.auftraege_abbrechen, null)
                .show()
        }
        return b
    }

    private fun mikroStart() {
        if (!diktat.start(a)) {
            k.sage(a.getString(R.string.auftraege_mikro_kaputt))
            return
        }
        k.sage(null)
        uhr.post(tick)
    }

    /** The recording ends; its words go into the field, to read and change before sending. */
    private fun mikroStopp() {
        uhr.removeCallbacks(tick)
        mikro.text = a.getString(R.string.auftraege_mikro)
        val wav = diktat.stopp()
        if (wav == null) {
            k.sage(a.getString(R.string.auftraege_mikro_nichts))
            return
        }
        lauf(mikro, R.string.auftraege_mikro_erkennt, { c -> c.diktat(wav) }) { text ->
            val f = a.feld
            val vorher = f.text.toString().trimEnd()
            val neu = listOf(vorher, text).filter { it.isNotEmpty() }.joinToString(" ")
            f.setText(neu)
            f.setSelection(f.text.length)
        }
    }

    private fun anhangWaehlen() {
        val worte = arrayOf(
            a.getString(R.string.auftraege_anhang_foto),
            a.getString(R.string.auftraege_anhang_datei),
            a.getString(R.string.auftraege_anhang_link),
            a.getString(R.string.auftraege_anhang_skizze),
        )
        android.app.AlertDialog.Builder(a)
            .setTitle(R.string.auftraege_anhang)
            .setItems(worte) { _, i ->
                when (i) {
                    0 -> holen.launch(BILDER)
                    1 -> holen.launch(ALLES)
                    2 -> linkFragen()
                    else -> SkizzeDialog.zeigen(a) { bmp -> anhaengen(SKIZZE_NAME, SKIZZE_TYP) { SkizzeView.png(bmp) } }
                }
            }
            .setNegativeButton(R.string.auftraege_abbrechen, null)
            .show()
    }

    /** A link goes as a message of its own: the worker reads it like any other words. */
    private fun linkFragen() {
        val id = a.offen ?: return
        val feld = EditText(a).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setHint(R.string.auftraege_anhang_link)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        k.frage(R.string.auftraege_link_frage, feld, R.string.auftraege_senden) {
            val link = feld.text.toString().trim()
            if (link.isNotEmpty()) lauf(plus, R.string.auftraege_sendet, { c -> c.nachricht(id, link, null) }) { k.sage(a.getString(R.string.auftraege_gesendet)) }
        }
    }

    private fun dateiAnhaengen(uri: Uri) {
        val gelesen = lesen(a, uri)
        if (gelesen == null) {
            k.sage(a.getString(R.string.auftraege_anhang_unlesbar))
            return
        }
        if (gelesen.bytes.size > MAX_ANHANG) {
            k.sage(a.getString(R.string.auftraege_anhang_zu_gross))
            return
        }
        anhaengen(gelesen.name, gelesen.typ) { gelesen.bytes }
    }

    /** [bytes] made off the main thread (a sketch's PNG), then sent. */
    private fun anhaengen(name: String, typ: String, bytes: () -> ByteArray) {
        val id = a.offen ?: return
        lauf(plus, R.string.auftraege_anhang_laeuft, { c -> c.anhaengen(id, name, typ, bytes()) }) { k.sage(a.getString(R.string.auftraege_anhang_angehaengt)) }
    }

    /** A shared or picked file: its name, its type, its bytes (null when Android would not give them). */
    class Gelesen(val name: String, val typ: String, val bytes: ByteArray)

    companion object {
        const val MAX_ANHANG = 25 * 1024 * 1024
        private const val SEKUNDE_MS = 1000L
        private const val BILDER = "image/*"
        private const val ALLES = "*/*"
        private const val SKIZZE_NAME = "skizze.png"
        private const val SKIZZE_TYP = "image/png"
        private const val DATEI = "datei"

        /** [uri]'s name, type and bytes, read up to one byte over [MAX_ANHANG] (so too big is told, not read whole). */
        fun lesen(ctx: android.content.Context, uri: Uri): Gelesen? = runCatching {
            val cr = ctx.contentResolver
            val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: DATEI
            val bytes = cr.openInputStream(uri)?.use { s -> s.readNBytesCompat(MAX_ANHANG + 1) } ?: return null
            Gelesen(name, cr.getType(uri) ?: "application/octet-stream", bytes)
        }.getOrNull()

        private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(BUFFER)
            while (out.size() < n) {
                val r = read(buf, 0, minOf(buf.size, n - out.size()))
                if (r < 0) break
                out.write(buf, 0, r)
            }
            return out.toByteArray()
        }

        private const val BUFFER = 64 * 1024
    }
}
