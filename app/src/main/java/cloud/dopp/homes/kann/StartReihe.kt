package cloud.dopp.homes.kann

import android.content.Context
import androidx.core.content.edit

/**
 * Start's sections in Homes' one order (`GET /napi/start`, owner 2026-12-06: the web's Start as clean as the app's,
 * the order defined once in Homes): kept, so the start screen draws by it offline. Without an answer — none yet, or a
 * 404 from an older Homes — the app's own order, which is Homes' today.
 */
object StartReihe {
    /** The app's sections, in its own order. */
    val EIGENE = listOf("jetzt", "geraete", "aufgaben", "bereiche", "spuren")

    private const val PREFS = "homes_start"
    private const val KEY = "abschnitte"

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The order to draw: Homes' kept one, ids the app does not know left out, a section it lacks after, in the app's order. */
    fun reihe(ctx: Context): List<String> = ordnen(p(ctx).getString(KEY, null)?.split(',').orEmpty())

    /** [homes]' order over the app's sections. */
    private fun ordnen(homes: List<String>): List<String> = homes.filter { it in EIGENE }.distinct().let { it + (EIGENE - it.toSet()) }

    /** Keep Homes' answer ([KannClient.abschnitte]); null keeps the old, empty forgets; true when the order changed. */
    @Synchronized
    fun neu(ctx: Context, abschnitte: List<String>?): Boolean {
        abschnitte ?: return false
        val vorher = reihe(ctx)
        p(ctx).edit { if (abschnitte.isEmpty()) remove(KEY) else putString(KEY, abschnitte.joinToString(",")) }
        return reihe(ctx) != vorher
    }

    /** Unpaired: the next Homes is asked afresh. */
    fun clear(ctx: Context) {
        p(ctx).edit { clear() }
    }
}
