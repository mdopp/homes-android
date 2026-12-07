package cloud.dopp.homes.sprechen

import android.content.Context
import androidx.core.content.edit

/**
 * The followed turn this phone asked last, kept up to an hour (Homes keeps a turn an hour after its end; owner
 * 2026-12-07, 23:40): back on the start screen, the sheet looks again — its steps while it runs, its answer once. Only
 * its id and the question, on this phone; nothing of the answer.
 */
object ZugMerker {

    /** A kept turn: its [id] and the [frage] that started it. */
    data class Gemerkt(val id: String, val frage: String)

    private const val PREFS = "sprechen_zug"
    private const val ID = "id"
    private const val FRAGE = "frage"
    private const val SEIT = "seit"
    private const val STUNDE_MS = 60 * 60 * 1000L

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun merken(ctx: Context, id: String, frage: String, jetzt: Long = System.currentTimeMillis()) =
        p(ctx).edit { putString(ID, id).putString(FRAGE, frage).putLong(SEIT, jetzt) }

    /** The kept turn; none after an hour (then forgotten too). */
    fun gemerkt(ctx: Context, jetzt: Long = System.currentTimeMillis()): Gemerkt? {
        val p = p(ctx)
        val id = p.getString(ID, null) ?: return null
        if (jetzt - p.getLong(SEIT, 0L) !in 0..STUNDE_MS) return null.also { vergessen(ctx, id) }
        return Gemerkt(id, p.getString(FRAGE, null).orEmpty())
    }

    /** [id] shown to its end, or gone on Homes: forgotten here (another turn kept since stays). */
    fun vergessen(ctx: Context, id: String) {
        val p = p(ctx)
        if (p.getString(ID, null) == id) p.edit { clear() }
    }
}
