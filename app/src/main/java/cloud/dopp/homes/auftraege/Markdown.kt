package cloud.dopp.homes.auftraege

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan

/**
 * The Markdown a worker or the household model writes, as a chat bubble shows it (the owner's field test 2026-12-06:
 * „**…**“ and „- “ stood there raw): headings, bold, italic, inline code, fenced code, bullet and numbered lists and
 * links. No library — the part chat answers use, nothing else; HTML stays text, a link goes out only to http(s).
 * [code] is the ground of inline code and code blocks, [einzug] a list item's indent in px.
 */
object Markdown {

    fun spans(text: String, code: Int, einzug: Int): CharSequence {
        val s = SpannableStringBuilder()
        var codeStart: Int? = null
        for (zeile in text.replace("\r\n", "\n").split('\n')) {
            val start = codeStart
            when {
                ZAUN.matches(zeile) -> codeStart = zaun(s, start, code)
                start != null -> s.append(zeile).append('\n')
                else -> zeile(s, zeile, code, einzug)
            }
        }
        codeStart?.let { block(s, it, code) }
        while (s.endsWith("\n")) s.delete(s.length - 1, s.length)
        return s
    }

    /** A fence: it opens a code block (its start), or closes the one open since [start] (null then). */
    private fun zaun(s: SpannableStringBuilder, start: Int?, code: Int): Int? {
        if (start == null) return s.length
        if (s.endsWith("\n")) s.delete(s.length - 1, s.length)
        block(s, start, code)
        s.append('\n')
        return null
    }

    private fun zeile(s: SpannableStringBuilder, zeile: String, code: Int, einzug: Int) {
        val kopf = KOPF.matchEntire(zeile)
        val punkt = PUNKT.matchEntire(zeile)
        val nummer = NUMMER.matchEntire(zeile)
        val start = s.length
        when {
            kopf != null -> {
                inline(s, kopf.groupValues[2], code)
                s.setSpan(StyleSpan(Typeface.BOLD), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (kopf.groupValues[1].length <= 2) s.setSpan(RelativeSizeSpan(GROSS), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            punkt != null -> liste(s, "• ", punkt.groupValues[1].length, punkt.groupValues[2], code, einzug)
            nummer != null -> liste(s, nummer.groupValues[2] + ". ", nummer.groupValues[1].length, nummer.groupValues[3], code, einzug)
            else -> inline(s, zeile, code)
        }
        s.append('\n')
    }

    /** A list item: its mark, its text, the lines it wraps to under its text, nested by the source's indent. */
    private fun liste(s: SpannableStringBuilder, marke: String, tiefe: Int, text: String, code: Int, einzug: Int) {
        val start = s.length
        val ebene = einzug * (tiefe / 2)
        s.append(marke)
        inline(s, text, code)
        s.setSpan(LeadingMarginSpan.Standard(ebene + einzug / 2, ebene + einzug), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun block(s: SpannableStringBuilder, start: Int, code: Int) {
        if (start >= s.length) return
        s.setSpan(TypefaceSpan(MONO), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(BackgroundColorSpan(code), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** `code`, **bold**, *italic* / _italic_, [text](https://…) and a bare https:// address, in that order. */
    private fun inline(s: SpannableStringBuilder, text: String, code: Int) {
        var i = 0
        while (i < text.length) {
            val m = INLINE.find(text, i)
            if (m == null) {
                s.append(text.substring(i))
                return
            }
            s.append(text.substring(i, m.range.first))
            val start = s.length
            val g = m.groups
            when {
                g[1] != null -> {
                    s.append(m.groupValues[1])
                    s.setSpan(TypefaceSpan(MONO), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    s.setSpan(BackgroundColorSpan(code), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[2] != null -> stil(s, m.groupValues[2], Typeface.BOLD, code)
                g[3] != null -> stil(s, m.groupValues[3], Typeface.ITALIC, code)
                g[4] != null -> stil(s, m.groupValues[4], Typeface.ITALIC, code)
                g[5] != null -> {
                    s.append(m.groupValues[5])
                    s.setSpan(URLSpan(m.groupValues[6]), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> {
                    s.append(m.value)
                    s.setSpan(URLSpan(m.value), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            i = m.range.last + 1
        }
    }

    private fun stil(s: SpannableStringBuilder, text: String, art: Int, code: Int) {
        val start = s.length
        inline(s, text, code)
        s.setSpan(StyleSpan(art), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private const val GROSS = 1.15f
    private const val MONO = "monospace"
    private val ZAUN = Regex("""^\s*(```|~~~).*$""")
    private val KOPF = Regex("""^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$""")
    private val PUNKT = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val NUMMER = Regex("""^(\s*)(\d{1,9})[.)]\s+(.*)$""")
    private val INLINE = Regex(
        """`([^`\n]+)`""" +
            """|\*\*(\S(?:[^*\n]*?\S)?)\*\*""" +
            """|(?<![\w*])\*(\S(?:[^*\n]*?\S)?)\*(?!\*)""" +
            """|(?<!\w)_(\S(?:[^_\n]*?\S)?)_(?!\w)""" +
            """|\[([^\]\n]+)]\((https?://[^\s)]+)\)""" +
            """|https?://[^\s<>()]+[^\s<>().,;:!?'"]""",
    )
}
