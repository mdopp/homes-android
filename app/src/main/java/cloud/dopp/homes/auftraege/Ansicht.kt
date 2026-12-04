package cloud.dopp.homes.auftraege

import android.content.Context
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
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
 * How the Aufträge look (laib ADR 0038 §4): the board's words in the family's, a row of the list, the context
 * gauge, a time. Only drawing: what a card is and does is the board's.
 */
object Ansicht {

    /** The board's `stand` in words; an unknown one as the board wrote it. */
    fun stand(ctx: Context, stand: String): String = STAENDE[stand]?.let(ctx::getString) ?: stand

    /** The colour a state wears: asking is the accent, running green, blocked red, the rest quiet. */
    private fun standFarbe(ctx: Context, stand: String): Int = ContextCompat.getColor(
        ctx,
        when (stand) {
            Brett.RUECKFRAGE -> R.color.homes_accent
            Brett.LAEUFT, Brett.BEREIT, Brett.PRUEFUNG -> R.color.terminal_green
            Brett.BLOCKIERT -> R.color.homes_warn
            else -> R.color.homes_text_muted
        },
    )

    /** Does the screen look again soon (every few seconds) rather than now and then? */
    fun bewegt(stand: String?): Boolean = stand == Brett.LAEUFT || stand == Brett.BEREIT || stand == Brett.PRUEFUNG

    fun arbeiter(ctx: Context, arbeiter: String?): String = when (arbeiter) {
        Brett.QWEN -> ctx.getString(R.string.auftraege_arbeiter_qwen)
        Brett.CLAUDE -> ctx.getString(R.string.auftraege_arbeiter_claude)
        null -> ctx.getString(R.string.auftraege_arbeiter_keiner)
        else -> arbeiter
    }

    /** The card's kind when it is no board card: a Box-Aufgabe, or a proposal waiting in the Inbox. */
    fun art(ctx: Context, art: String): String? = when (art) {
        Brett.BOX_AUFGABE -> ctx.getString(R.string.auftraege_art_box_aufgabe)
        Brett.FREIGABE -> ctx.getString(R.string.auftraege_art_freigabe)
        else -> null
    }

    /** „Kontext: 12 k von 32 k Tokens · verdichtet 10:04“. */
    fun kontext(ctx: Context, k: Kontext): String {
        val verdichtet = k.verdichtetUm?.let(::ms)?.let { zeit(it, System.currentTimeMillis()) }
        return if (verdichtet == null) {
            ctx.getString(R.string.auftraege_kontext, tausend(k.benutzt), tausend(k.fenster))
        } else {
            ctx.getString(R.string.auftraege_kontext_verdichtet, tausend(k.benutzt), tausend(k.fenster), verdichtet)
        }
    }

    /** 12345 → „12 k“; under a thousand as it is. */
    fun tausend(n: Long): String = if (n < TAUSEND) n.toString() else "${(n + TAUSEND / 2) / TAUSEND} k"

    /** The gauge: how full the worker's window is, as the board reports it. */
    fun gauge(ctx: Context, k: Kontext): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(
            ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = PROMILLE
                progress = ((k.benutzt.coerceAtMost(k.fenster) * PROMILLE) / k.fenster).toInt()
                progressTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, if (k.benutzt * VIERTEL >= k.fenster * DREI) R.color.homes_accent else R.color.terminal_green),
                )
            },
        )
        addView(klein(ctx, kontext(ctx, k)))
    }

    /** A row of the list: the title, its state, its worker or kind, its gauge. */
    fun zeile(ctx: Context, k: Karte, offen: Boolean, tippen: () -> Unit): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(if (offen) R.drawable.row_current else R.drawable.card_homes)
        val pad = ctx.resources.getDimensionPixelSize(R.dimen.space_sm)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ctx.resources.getDimensionPixelSize(R.dimen.space_xs) }
        addView(TextView(ctx).apply { setTextAppearance(R.style.Text_Homes_Title); text = k.titel })
        addView(meta(ctx, k))
        k.kontext?.let { addView(gauge(ctx, it)) }
        isClickable = true
        isFocusable = true
        contentDescription = k.titel
        setOnClickListener { tippen() }
    }

    /** „Fragt dich · Qwen 4 auf der Box · 10:04“. */
    fun meta(ctx: Context, k: Karte): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(ctx).apply {
            setTextAppearance(R.style.Text_Homes_Label)
            text = stand(ctx, k.stand)
            setTextColor(standFarbe(ctx, k.stand))
        })
        val rest = listOfNotNull(art(ctx, k.art) ?: arbeiter(ctx, k.arbeiter), ms(k.aktualisiert)?.let { zeit(it, System.currentTimeMillis()) })
        addView(klein(ctx, rest.joinToString(" · ", prefix = " · ")))
    }

    fun klein(ctx: Context, s: String): TextView = TextView(ctx).apply {
        setTextAppearance(R.style.Text_Homes_Label)
        text = s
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

    private val ISO = Regex("""(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?(Z|[+-]\d{2}:?\d{2})?""")
    private val STAENDE = mapOf(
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
