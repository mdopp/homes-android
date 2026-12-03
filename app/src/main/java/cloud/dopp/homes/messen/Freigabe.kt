package cloud.dopp.homes.messen

import android.content.Context
import androidx.core.content.edit

/**
 * What this phone keeps of its person's yes (homes ADR 0006 §3, §5), on this phone only, never sent: „Für 10 Minuten
 * alle Messungen erlauben“ as the time it ends, and the times of the last measurements, at most [HOECHSTENS] in
 * [FENSTER_MS].
 */
object Freigabe {

    const val FENSTER_MS = 10 * 60 * 1000L
    const val HOECHSTENS = 30

    private const val PREFS = "messen"
    private const val ALLE_BIS = "alle_bis"
    private const val GEMESSEN = "gemessen"

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Every measurement allowed without asking until [jetzt] + 10 minutes. */
    fun alleErlauben(ctx: Context, jetzt: Long) = p(ctx).edit { putLong(ALLE_BIS, jetzt + FENSTER_MS) }

    fun alleErlaubt(ctx: Context, jetzt: Long): Boolean = jetzt < p(ctx).getLong(ALLE_BIS, 0L)

    /** Whether one more may be measured now, and if so counted. */
    fun zaehlen(ctx: Context, jetzt: Long): Boolean {
        val schon = imFenster(p(ctx).getString(GEMESSEN, "").orEmpty(), jetzt)
        if (schon.size >= HOECHSTENS) return false
        p(ctx).edit { putString(GEMESSEN, (schon + jetzt).joinToString(",")) }
        return true
    }

    /** The times in [kette] (comma-separated, epoch ms) within the last [FENSTER_MS] before [jetzt]. */
    fun imFenster(kette: String, jetzt: Long): List<Long> =
        kette.split(',').mapNotNull { it.trim().toLongOrNull() }.filter { jetzt - it in 0 until FENSTER_MS }
}
