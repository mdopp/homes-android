package cloud.dopp.homes.notizen

import android.content.Context
import android.os.Build
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BulletSpan
import android.text.style.URLSpan
import android.widget.TextView
import androidx.core.text.HtmlCompat
import androidx.core.text.getSpans
import cloud.dopp.homes.R
import kotlin.math.roundToInt

/** A note as it is read: Homes' HTML of it (homes `internal/markdown`) in the app's own letters. */
object NotizText {
    private val SCHRITTE = Regex("<ol>(.*?)</ol>", RegexOption.DOT_MATCHES_ALL)
    private val PUNKT = Regex("<li>(.*?)</li>", RegexOption.DOT_MATCHES_ALL)
    private val WIE_ES_STEHT = Regex("<pre>.*?</pre>", RegexOption.DOT_MATCHES_ALL)
    private const val LISTE = HtmlCompat.FROM_HTML_SEPARATOR_LINE_BREAK_LIST_ITEM or HtmlCompat.FROM_HTML_SEPARATOR_LINE_BREAK_LIST
    private const val EINZUG = 12
    private const val RADIUS = 3

    fun lesbar(ctx: Context, html: String): Spannable {
        // Android draws a numbered list without its numbers: the steps of a recipe need them
        val nummeriert = SCHRITTE.replace(html) { l ->
            PUNKT.findAll(l.groupValues[1]).mapIndexed { i, p -> "<p><b>${i + 1}.</b> ${p.groupValues[1]}</p>" }.joinToString("")
        }
        val t = SpannableStringBuilder(HtmlCompat.fromHtml(WIE_ES_STEHT.replace(nummeriert) { it.value.replace("\n", "<br>") }, LISTE).trim() as Spanned)
        val dp = ctx.resources.displayMetrics.density
        val farbe = ctx.getColor(R.color.gestaltung_muted)
        t.getSpans<BulletSpan>().forEach { alt ->
            val wo = t.getSpanStart(alt) to t.getSpanEnd(alt)
            t.removeSpan(alt)
            val weit = (EINZUG * dp).roundToInt()
            val neu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) BulletSpan(weit, farbe, (RADIUS * dp).roundToInt()) else BulletSpan(weit, farbe)
            t.setSpan(neu, wo.first, wo.second, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return t
    }

    /** The link at [x], [y] of [v], or null: a tap beside one is for writing. */
    fun link(v: TextView, x: Float, y: Float): String? {
        val t = v.text as? Spanned ?: return null
        val stelle = v.getOffsetForPosition(x, y)
        return t.getSpans<URLSpan>(stelle, stelle).firstOrNull()?.url
    }
}
