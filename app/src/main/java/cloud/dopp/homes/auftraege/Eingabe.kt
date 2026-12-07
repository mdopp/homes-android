package cloud.dopp.homes.auftraege

import android.Manifest
import android.content.Context
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlin.concurrent.thread

/**
 * The one input line (the owner's redesign 2026-12-04, a chat's; his field test 2026-12-06): 📎 left, the field (up
 * to four lines), and right one round button — the mic while it is empty, the send arrow once there is text, the stop
 * square while recording, and under a card that runs the stop square that halts it („Anhalten“: „Hält an …“, then
 * what came of it). Under a card ([k]) his words and a tapped choice (the chips above it, gone at the tap) go into
 * the thread at once ([KarteAnsicht.senden]) and the field is empty again; files go to that card. Under the list
 * ([k] null) the same words or file file a new card, which then opens. Dictation goes through the box's Whisper — the voice stays in the
 * house — and lands in the field to read before sending. Every action says it runs on the line above the field
 * („Sendet …“), takes no second tap, and ends there: done, Homes' sentence why not, or too slow. Under a card in the
 * Besprechung „Los“ sits beside it and sends the card to its worker („Startet …“ on itself); under the list a long
 * press on the send arrow files the new card „sofort“, past the Besprechung (TalkBack: „Sofort losschicken“).
 */
class Eingabe(private val a: AuftraegeActivity, wurzel: View, private val k: KarteAnsicht?) {

    /** The right icon: the mic on an empty field, the send arrow with text, the stop square while recording. */
    enum class Knopf(val bild: Int, val wort: Int, val farbe: Int) {
        MIKRO(R.drawable.ic_mikro, R.string.auftraege_mikro, R.color.gestaltung_muted),
        SENDEN(R.drawable.ic_senden, R.string.auftraege_senden, R.color.gestaltung_accent),
        STOPP(R.drawable.ic_stopp, R.string.auftraege_mikro_stopp, R.color.gestaltung_accent),
        ANHALTEN(R.drawable.ic_stopp, R.string.auftraege_anhalten, R.color.gestaltung_accent),
    }

    internal val feld: EditText = wurzel.findViewById(R.id.eingabe_feld)
    private val hoert: TextView = wurzel.findViewById(R.id.eingabe_hoert)
    internal val knopf: ImageButton = wurzel.findViewById(R.id.eingabe_knopf)
    private val plus: ImageButton = wurzel.findViewById(R.id.eingabe_anhang)
    private val status: TextView = wurzel.findViewById(R.id.eingabe_status)
    private val wahlen: ChipGroup = wurzel.findViewById(R.id.eingabe_wahl)
    internal val losKnopf: TextView = wurzel.findViewById(R.id.eingabe_los)
    private var gezeigteWahl: List<String>? = null
    private var laeuft = false
    private var karte: Karte? = null
    private val diktat = Diktat()
    private val uhr = Handler(Looper.getMainLooper())
    private val weg = Runnable { sage(null) }
    private val tick = object : Runnable {
        override fun run() {
            if (!diktat.aktiv) {
                if (hoert.isVisible) mikroStopp()
                return
            }
            val s = diktat.sekunden
            hoert.text = a.getString(R.string.auftraege_mikro_hoert, s / MINUTE, s % MINUTE)
            uhr.postDelayed(this, SEKUNDE_MS)
        }
    }
    private val erlaubnis = a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ja ->
        if (ja) mikroStart() else sage(a.getString(R.string.auftraege_mikro_erlaubnis))
    }
    private val holen = a.registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::dateiAnhaengen) }

    init {
        if (k == null) feld.setHint(R.string.auftraege_feld_neu)
        plus.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(a, R.color.gestaltung_muted))
        feld.doAfterTextChanged { zeigeKnopf() }
        knopf.setOnClickListener {
            when (knopf(feld.text, diktat.aktiv, anhaltbar())) {
                Knopf.STOPP -> mikroStopp()
                Knopf.SENDEN -> sendeText()
                Knopf.MIKRO -> erlaubnis.launch(Manifest.permission.RECORD_AUDIO)
                Knopf.ANHALTEN -> anhalten()
            }
        }
        plus.setOnClickListener { anhangWaehlen() }
        if (k == null) {
            knopf.setOnLongClickListener {
                val sofort = !laeuft && knopf(feld.text, diktat.aktiv, anhaltbar()) == Knopf.SENDEN
                if (sofort) sendeText(sofort = true)
                sofort
            }
            ViewCompat.replaceAccessibilityAction(knopf, AccessibilityActionCompat.ACTION_LONG_CLICK, a.getString(R.string.auftraege_sofort), null)
        } else {
            losKnopf.setOnClickListener { los() }
        }
        zeigeKnopf()
    }

    /** The open card as the board said it last: whether the round button halts it. */
    fun karte(k: Karte?) {
        karte = k
        zeigeKnopf()
    }

    private fun anhaltbar() = k != null && Ansicht.anhaltenZeigen(karte)

    /** The stop square under a running card: „Hält an …“ on the line above, no second tap; then the card is back in
     *  the Besprechung (said, and the thread follows), or Homes' sentence why not, or too slow. */
    private fun anhalten() {
        val id = a.offen ?: return
        lauf(R.string.auftraege_anhalten_laeuft, { c -> c.anhalten(id) }) {
            sage(a.getString(R.string.auftraege_anhalten_gesagt), kurz = true)
        }
    }

    /** His words back into the field when they could not be sent — unless he typed something new meanwhile. */
    fun zurueck(text: String) {
        if (feld.text.isNotBlank()) return
        feld.setText(text)
        feld.setSelection(feld.text.length)
    }

    /** „Nochmal senden“ took [text] again: the field lets go of it, if it still holds just that. */
    fun vergessen(text: String) {
        if (feld.text.toString().trim() == text.trim()) feld.text.clear()
    }

    /** „Los“ beside the field: only under a card in the Besprechung and while the field is empty ([Ansicht.losZeigen]). */
    fun los(karte: Karte?) {
        losKnopf.isEnabled = true
        losKnopf.setText(R.string.auftraege_los)
        losSichtbar(karte)
    }
    private fun losSichtbar(karte: Karte?) {
        losKnopf.visibility = if (k != null && Ansicht.losZeigen(karte, feld.text.isBlank())) View.VISIBLE else View.GONE
    }

    /** The card goes to its worker with its brief: „Startet …“ on the button, then „Losgeschickt.“, or why not. */
    private fun los() {
        val id = a.offen ?: return
        val c = a.client ?: return sage(a.getString(R.string.auftraege_nicht_gekoppelt))
        losKnopf.isEnabled = false
        losKnopf.setText(R.string.auftraege_los_laeuft)
        sage(null)
        thread(name = "auftrag-los") {
            val r = c.los(id)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                if (r is Antwort.Ok) {
                    losKnopf.visibility = View.GONE
                    sage(a.getString(R.string.auftraege_los_gesagt), kurz = true)
                    a.laden()
                } else {
                    losKnopf.isEnabled = true
                    losKnopf.setText(R.string.auftraege_los)
                    sage(AuftraegeActivity.satz(a, r))
                }
            }
        }
    }

    fun leeren() {
        feld.text.clear()
        sage(null)
        wahl(null)
        karte(null)
    }

    fun weg() {
        uhr.removeCallbacks(tick)
        uhr.removeCallbacks(weg)
        if (diktat.aktiv) diktat.stopp()
    }

    /** The line above the field: how the last action ended, or nothing. A plain „Gesendet.“ ([kurz]) goes by itself. */
    fun sage(satz: String?, kurz: Boolean = false) {
        uhr.removeCallbacks(weg)
        status.text = satz.orEmpty()
        status.visibility = if (satz.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (kurz) uhr.postDelayed(weg, KURZ_MS)
    }

    private fun zeigeKnopf() {
        val wie = knopf(feld.text, diktat.aktiv, anhaltbar())
        knopf.setImageResource(wie.bild)
        knopf.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(a, wie.farbe))
        knopf.contentDescription = a.getString(wie.wort)
        val aufnahme = wie == Knopf.STOPP
        feld.visibility = if (aufnahme) View.INVISIBLE else View.VISIBLE
        hoert.visibility = if (aufnahme) View.VISIBLE else View.GONE
        plus.isEnabled = !aufnahme && !laeuft
        knopf.isEnabled = !laeuft
        knopf.alpha = if (laeuft) GEDAEMPFT else 1f
        if (losKnopf.isEnabled) losSichtbar(karte) // not while „Startet …“ runs
    }

    /** The question's choices as chips right above the field; one tap sends it. Drawn again only when they change. */
    fun wahl(liste: List<String>?) {
        if (liste == gezeigteWahl) return
        gezeigteWahl = liste
        wahlen.removeAllViews()
        wahlen.visibility = if (liste.isNullOrEmpty()) View.GONE else View.VISIBLE
        liste?.forEach { w ->
            wahlen.addView(
                Chip(wahlen.context).apply {
                    text = w
                    setChipBackgroundColorResource(R.color.gestaltung_accent_soft)
                    setTextColor(ContextCompat.getColor(a, R.color.gestaltung_ink))
                    chipStrokeWidth = 0f
                    setOnClickListener { waehle(w) }
                },
            )
        }
    }

    /** A tapped choice goes like his words: into the thread at once, the chips gone. */
    private fun waehle(w: String) {
        wahl(null)
        k?.senden(w, wahl = true)
    }

    /** „läuft …“ above the field, no second tap while [arbeit] runs off the main thread; then [ok], or why not. */
    private fun <T> lauf(wort: Int, arbeit: (AuftraegeClient) -> Antwort<T>, ok: (T) -> Unit) {
        val c = a.client ?: return sage(a.getString(R.string.auftraege_nicht_gekoppelt))
        laeuft = true
        sage(a.getString(wort))
        zeigeKnopf()
        for (i in 0 until wahlen.childCount) wahlen.getChildAt(i).isEnabled = false
        thread(name = "auftrag-eingabe") {
            val r = arbeit(c)
            a.runOnUiThread {
                if (a.isDestroyed) return@runOnUiThread
                laeuft = false
                for (i in 0 until wahlen.childCount) wahlen.getChildAt(i).isEnabled = true
                zeigeKnopf()
                if (r is Antwort.Ok) {
                    sage(null)
                    ok(r.wert)
                    a.laden()
                } else {
                    sage(AuftraegeActivity.satz(a, r))
                }
            }
        }
    }

    /** The card this goes to: the open one, or (under the list) a new one titled by the words or the file. */
    private fun ziel(c: AuftraegeClient, text: String, sonst: String): Antwort<String> {
        if (k == null) return c.neu(titel(text, sonst), text)
        return a.offen?.let { Antwort.Ok(it) } ?: Antwort.Nein(0, null)
    }

    private fun sendeText(sofort: Boolean = false) {
        val text = feld.text.toString().trim()
        if (text.isEmpty()) return
        if (k == null) {
            lauf(R.string.auftraege_neu_laeuft, { c -> if (sofort) c.neu(titel(text, text), text, sofort = true) else ziel(c, text, text) }) { id ->
                feld.text.clear()
                a.oeffne(id)
                if (sofort) a.karte.sage(a.getString(R.string.auftraege_sofort_gesagt))
            }
            return
        }
        feld.text.clear()
        sage(null)
        k.senden(text, wahl = false)
    }

    private fun mikroStart() {
        if (!diktat.start(a)) return sage(a.getString(R.string.auftraege_mikro_kaputt))
        sage(null)
        zeigeKnopf()
        uhr.post(tick)
    }

    /** The recording ends; its words go into the field, to read and change before sending. */
    private fun mikroStopp() {
        uhr.removeCallbacks(tick)
        val wav = diktat.stopp()
        zeigeKnopf()
        if (wav == null) return sage(a.getString(R.string.auftraege_mikro_nichts))
        lauf(R.string.auftraege_mikro_erkennt, { c -> c.diktat(wav) }) { text ->
            val neu = listOf(feld.text.toString().trimEnd(), text).filter { it.isNotEmpty() }.joinToString(" ")
            feld.setText(neu)
            feld.setSelection(feld.text.length)
            feld.requestFocus()
        }
    }

    /** 📎: a photo, a file or a sketch, from a small menu at the clip. */
    private fun anhangWaehlen() {
        val m = PopupMenu(a, plus)
        val worte = listOf(R.string.auftraege_anhang_foto, R.string.auftraege_anhang_datei, R.string.auftraege_anhang_skizze)
        worte.forEachIndexed { i, w -> m.menu.add(0, i, i, w) }
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                0 -> holen.launch(BILDER)
                1 -> holen.launch(ALLES)
                else -> SkizzeDialog.zeigen(a) { bmp -> anhaengen(SKIZZE_NAME, SKIZZE_TYP) { SkizzeView.png(bmp) } }
            }
            true
        }
        m.show()
    }

    private fun dateiAnhaengen(uri: Uri) {
        val gelesen = lesen(a, uri) ?: return sage(a.getString(R.string.auftraege_anhang_unlesbar))
        if (gelesen.bytes.size > MAX_ANHANG) return sage(a.getString(R.string.auftraege_anhang_zu_gross))
        anhaengen(gelesen.name, gelesen.typ) { gelesen.bytes }
    }

    /** [bytes] made off the main thread (a sketch's PNG), then sent; under the list with the words as a new card. */
    private fun anhaengen(name: String, typ: String, bytes: () -> ByteArray) {
        val text = feld.text.toString().trim()
        lauf(R.string.auftraege_anhang_laeuft, { c -> ziel(c, text, name).dann { id -> c.anhaengen(id, name, typ, bytes()).dann { Antwort.Ok(id) } } }) { id ->
            if (k == null) {
                feld.text.clear()
                a.oeffne(id)
            } else {
                sage(a.getString(R.string.auftraege_anhang_angehaengt), kurz = true)
            }
        }
    }

    /** A shared or picked file: its name, its type, its bytes (null when Android would not give them). */
    class Gelesen(val name: String, val typ: String, val bytes: ByteArray)

    companion object {
        const val MAX_ANHANG = 25 * 1024 * 1024
        private const val TITEL_MAX = 60
        private const val SEKUNDE_MS = 1000L
        private const val KURZ_MS = 4000L
        private const val MINUTE = 60
        private const val GEDAEMPFT = 0.4f
        private const val BILDER = "image/*"
        private const val ALLES = "*/*"
        private const val SKIZZE_NAME = "skizze.png"
        private const val SKIZZE_TYP = "image/png"
        private const val DATEI = "datei"

        fun knopf(text: CharSequence, aufnahme: Boolean, anhaltbar: Boolean = false): Knopf = when {
            aufnahme -> Knopf.STOPP
            text.isNotBlank() -> Knopf.SENDEN
            anhaltbar -> Knopf.ANHALTEN
            else -> Knopf.MIKRO
        }

        /** A new card's title: the first line of his words, at most 60 characters, else [sonst] (a file's name). */
        fun titel(text: String, sonst: String): String =
            text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(TITEL_MAX) ?: sonst

        /** [uri]'s name, type and bytes, read up to one byte over [MAX_ANHANG] (so too big is told, not read whole). */
        fun lesen(ctx: Context, uri: Uri): Gelesen? = runCatching {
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
