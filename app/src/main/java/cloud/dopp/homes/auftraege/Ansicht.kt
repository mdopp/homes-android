package cloud.dopp.homes.auftraege

import android.content.Context
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Napi.Brett
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * How the Aufträge look (laib ADR 0038 §4; the owner's redesign 2026-12-04: „nur angezeigt, was benötigt wird“): the
 * board's words in the family's, the list's order, a row, the context gauge, a time. Only drawing and its rules —
 * what a card is and does is the board's. The rules are plain functions, so a test holds them.
 */
object Ansicht {

    /** The list in its order: what waits for him first (a question, a Freigabe), then what runs, then the rest, each
     *  newest first; what is done or archived apart, under one row „Erledigt (n)“. */
    data class Ordnung(val offen: List<Karte>, val erledigt: List<Karte>)

    fun ordnen(karten: List<Karte>): Ordnung {
        val neu = compareByDescending<Karte> { ms(it.aktualisiert) ?: 0L }
        val (erledigt, offen) = karten.partition { erledigt(it.stand) }
        return Ordnung(offen.sortedWith(compareBy<Karte> { rang(it) }.then(neu)), erledigt.sortedWith(neu))
    }

    private fun rang(k: Karte): Int = when {
        wartetAufDich(k) -> 0
        bewegt(k.stand) || k.stand == Brett.BESPRECHUNG -> 1
        else -> 2
    }

    /** A question to him, or a proposal waiting for his yes in the Inbox. */
    private fun wartetAufDich(k: Karte): Boolean = k.stand == Brett.RUECKFRAGE || k.art == Brett.FREIGABE

    fun erledigt(stand: String): Boolean = stand == Brett.FERTIG || stand == Brett.ARCHIVIERT

    /** Does the screen look again soon (every few seconds) rather than now and then? */
    fun bewegt(stand: String?): Boolean = stand == Brett.LAEUFT || stand == Brett.BEREIT || stand == Brett.PRUEFUNG

    /** Look again soon: something runs, or the household model is writing its answer. */
    fun schnell(k: Karte): Boolean = bewegt(k.stand) || k.antwortet

    /** „Los“ beside the field: only on a card of the board's own in the Besprechung. */
    fun losZeigen(k: Karte?): Boolean = k != null && k.art == Brett.AUFTRAG && k.stand == Brett.BESPRECHUNG

    /** „Anhalten“ in the head: on a card of the board's own that waits for, works for or asks its worker. */
    fun anhaltenZeigen(k: Karte): Boolean = k.art == Brett.AUFTRAG && k.stand in ANHALTBAR

    /** The brief block under the head: while the card has one and the head shows its second line. */
    fun briefZeigen(k: Karte?, kopfKlein: Boolean): Boolean = k?.brief != null && !kopfKlein

    /** The brief can be changed only in the Besprechung: after „Los“ it is the worker's order. */
    fun briefAenderbar(k: Karte): Boolean = k.stand == Brett.BESPRECHUNG

    /** The list's thin line: only on a card that runs. */
    fun gaugeInListe(k: Karte): Boolean = k.kontext != null && bewegt(k.stand)

    /** The card's 2 dp line: while it is not done. */
    fun gaugeInKarte(k: Karte): Boolean = k.kontext != null && !erledigt(k.stand)

    /** The card's head shrinks to back and title while the keyboard is open or he reads further up. */
    fun kopfKlein(tastatur: Boolean, amEnde: Boolean): Boolean = tastatur || !amEnde

    /** Does a thread of [hoehe] px, scrolled to [y] in a window [fenster] px tall, show its end (within [schwelle])? */
    fun amEnde(hoehe: Int, y: Int, fenster: Int, schwelle: Int): Boolean = hoehe - (y + fenster) <= schwelle

    /** The list's field for a new card: not beside an open card (unfolded), only one field on the screen. */
    fun neuesFeld(zweiSpalten: Boolean, karteOffen: Boolean): Boolean = !(zweiSpalten && karteOffen)

    /** Where a row (and the card's head) leads instead of the card: a Freigabe to the Inbox, a Box-Aufgabe to Laib. */
    fun linkWort(k: Karte): Int? = when {
        k.link == null -> null
        k.art == Brett.FREIGABE -> R.string.auftraege_inbox
        k.art == Brett.BOX_AUFGABE -> R.string.auftraege_laib
        else -> null
    }

    /** The choices to tap: the last entry's, when it is the other side's question. */
    fun wahl(v: Verlauf): List<String>? = v.eintraege.lastOrNull()?.takeIf { it.von != VON_DU }?.wahl

    /** The household model's name as the thread has it (its last line in the Besprechung), null before it spoke. */
    fun hausmodell(v: Verlauf): String? = v.eintraege.lastOrNull { it.von == Brett.HAUSMODELL }?.name?.takeIf { it.isNotBlank() }

    /** The board's `stand` in words; an unknown one as the board wrote it. */
    fun stand(ctx: Context, stand: String): String = STAENDE[stand]?.let(ctx::getString) ?: stand

    /** The colour a state wears: asking is the accent, running green, blocked red, the Besprechung and the rest quiet. */
    private fun standFarbe(ctx: Context, k: Karte): Int = ContextCompat.getColor(
        ctx,
        when {
            wartetAufDich(k) -> R.color.homes_accent
            bewegt(k.stand) -> R.color.terminal_green
            k.stand == Brett.BLOCKIERT -> R.color.homes_warn
            k.stand == Brett.BESPRECHUNG -> R.color.homes_text_muted
            else -> R.color.homes_text_faint
        },
    )

    /** The worker's short name: „Qwen 4“, „Claude“. */
    fun arbeiter(ctx: Context, arbeiter: String?): String = when (arbeiter) {
        Brett.QWEN -> ctx.getString(R.string.auftraege_arbeiter_qwen_kurz)
        Brett.CLAUDE -> ctx.getString(R.string.auftraege_arbeiter_claude_kurz)
        null -> ctx.getString(R.string.auftraege_arbeiter_keiner)
        else -> arbeiter
    }

    /** 12345 → „12k“; under a thousand as it is. */
    fun tausend(n: Long): String = if (n < TAUSEND) n.toString() else "${(n + TAUSEND / 2) / TAUSEND}k"

    /** The 2 dp gauge set to [k]: green, the accent from three quarters full. */
    fun gauge(ctx: Context, bar: ProgressBar, k: Kontext) {
        bar.max = PROMILLE
        bar.progress = ((k.benutzt.coerceAtMost(k.fenster) * PROMILLE) / k.fenster).toInt()
        val voll = k.benutzt * VIERTEL >= k.fenster * DREI
        bar.progressTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, if (voll) R.color.homes_accent else R.color.terminal_green))
    }

    /** „● Läuft · 22:59“ — the dot and the word in the state's colour; with [mitZeit] false the word alone. */
    fun standZeile(ctx: Context, k: Karte, mitZeit: Boolean = true): CharSequence {
        val s = SpannableStringBuilder()
        s.append(PUNKT + stand(ctx, k.stand))
        s.setSpan(ForegroundColorSpan(standFarbe(ctx, k)), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (mitZeit) ms(k.aktualisiert)?.let { s.append(TRENNER + zeit(it, System.currentTimeMillis())) }
        return s
    }

    /** A row's one small line: its state and time, or for a Freigabe the way to the Inbox. */
    fun zeilenMeta(ctx: Context, k: Karte): CharSequence {
        if (k.art == Brett.FREIGABE && k.link != null) {
            val s = SpannableStringBuilder(PUNKT + ctx.getString(R.string.auftraege_inbox))
            s.setSpan(ForegroundColorSpan(ContextCompat.getColor(ctx, R.color.homes_accent)), 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return s
        }
        val wort = linkWort(k) ?: return standZeile(ctx, k)
        return SpannableStringBuilder(standZeile(ctx, k, mitZeit = false)).append(TRENNER + ctx.getString(wort))
    }

    /** A row of the list (`auftrag_zeile.xml`): the title on one line, one small line under it, a thin line while it runs. */
    fun zeile(box: ViewGroup, k: Karte, offen: Boolean, leise: Boolean, tippen: () -> Unit): View =
        LayoutInflater.from(box.context).inflate(R.layout.auftrag_zeile, box, false).apply {
            val ctx = box.context
            setBackgroundResource(if (offen) R.drawable.row_current else ripple(ctx))
            findViewById<TextView>(R.id.zeile_titel).apply { text = k.titel; if (leise) setTextColor(ContextCompat.getColor(ctx, R.color.homes_text_muted)) }
            findViewById<TextView>(R.id.zeile_meta).text = zeilenMeta(ctx, k)
            k.kontext?.takeIf { gaugeInListe(k) }?.let { kx -> findViewById<ProgressBar>(R.id.zeile_gauge).also { it.visibility = View.VISIBLE; gauge(ctx, it, kx) } }
            contentDescription = k.titel
            setOnClickListener { tippen() }
        }

    /** „Erledigt (3) ▸“: folds the done cards in and out. */
    fun erledigtZeile(ctx: Context, n: Int, auf: Boolean, tippen: () -> Unit): View = einzeilig(ctx, ctx.getString(R.string.auftraege_erledigt, n) + if (auf) " ▾" else " ▸", R.style.Text_Homes_Label).apply {
        val pad = ctx.resources.getDimensionPixelSize(R.dimen.space_xs)
        setPadding(pad, pad * 2, pad, pad * 2)
        setBackgroundResource(ripple(ctx))
        setOnClickListener { tippen() }
    }

    fun einzeilig(ctx: Context, s: CharSequence, stil: Int): TextView = TextView(ctx).apply {
        setTextAppearance(stil)
        text = s
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    fun klein(ctx: Context, s: String): TextView = TextView(ctx).apply {
        setTextAppearance(R.style.Text_Homes_Label)
        text = s
    }

    /** The platform's pressed ripple, for a row without a box. */
    fun ripple(ctx: Context): Int {
        val a = ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        val id = a.getResourceId(0, 0)
        a.recycle()
        return id
    }

    /** A file's line: its name and size. */
    fun datei(ctx: Context, a: Anhang): String = ctx.getString(R.string.auftraege_anhang_datei_zeile, a.name, Formatter.formatShortFileSize(ctx, a.groesse))

    /** An ISO 8601 time as the board writes it (`2026-12-04T10:00:00Z`, an offset, a fraction), in ms; null if none. */
    fun ms(iso: String): Long? {
        val m = ISO.matchEntire(iso.trim()) ?: return null
        val g = m.groupValues
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.clear()
        c.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].ifEmpty { "0" }.toInt())
        val versatz = g[7].takeIf { it.isNotEmpty() && it != "Z" }?.let { o ->
            val ziffern = o.drop(1).replace(":", "")
            val minuten = ziffern.take(2).toInt() * STUNDE + ziffern.drop(2).ifEmpty { "0" }.toInt()
            (if (o.startsWith("-")) -minuten else minuten) * MINUTE_MS
        } ?: 0L
        return c.timeInMillis - versatz
    }

    /** „10:04“ today, „3.12. 10:04“ before. */
    fun zeit(ms: Long, jetzt: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val tag = SimpleDateFormat("yyyyMMdd", Locale.GERMANY).apply { timeZone = zone }
        val heute = tag.format(Date(ms)) == tag.format(Date(jetzt))
        return SimpleDateFormat(if (heute) "HH:mm" else "d.M. HH:mm", Locale.GERMANY).apply { timeZone = zone }.format(Date(ms))
    }

    const val VON_DU = "du"
    private const val PUNKT = "● "
    private const val TRENNER = " · "
    private val ISO = Regex("""(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?(Z|[+-]\d{2}:?\d{2})?""")
    private val ANHALTBAR = setOf(Brett.BEREIT, Brett.LAEUFT, Brett.RUECKFRAGE)
    private val STAENDE = mapOf(
        Brett.BESPRECHUNG to R.string.auftraege_stand_besprechung,
        Brett.BEREIT to R.string.auftraege_stand_bereit,
        Brett.LAEUFT to R.string.auftraege_stand_laeuft,
        Brett.RUECKFRAGE to R.string.auftraege_stand_rueckfrage,
        Brett.PRUEFUNG to R.string.auftraege_stand_pruefung,
        Brett.FERTIG to R.string.auftraege_stand_fertig,
        Brett.BLOCKIERT to R.string.auftraege_stand_blockiert,
        Brett.ARCHIVIERT to R.string.auftraege_stand_archiviert,
    )
    private const val TAUSEND = 1000L
    private const val PROMILLE = 1000
    private const val VIERTEL = 4
    private const val DREI = 3
    private const val STUNDE = 60
    private const val MINUTE_MS = 60_000L
}
