package cloud.dopp.homes.einkauf

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.ServerStore

/**
 * The lists as Homes sent them last, and the changes Homes does not have yet, in the order they were made (owner
 * 2026-12-24: in the shop the net is often bad). In the app's own preferences, not its cache, and written before the
 * screen shows a change: a killed app or a reboot loses none. A change leaves only when Homes said it is done, or never
 * will be, in the same write as the lists that came with that word.
 */
object EinkaufStore {
    private const val PREFS = "homes_einkauf"
    private const val LISTEN = "listen"
    private const val WARTET = "wartet"
    private const val NEIN = "nein"

    private fun p(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Another Homes, another queue. */
    private fun wartetKey(ctx: Context) = WARTET + Integer.toHexString(ServerStore.baseUrl(ctx).hashCode())

    /** The lists with what the person did since; null before Homes ever sent them. */
    @Synchronized
    fun einkauf(ctx: Context): Einkauf? = EinkaufClient.einkaufAus(HomesHttp.json(p(ctx).getString(LISTEN, null)))?.mit(wartet(ctx))

    /** The changes Homes does not have yet, the oldest first. */
    @Synchronized
    fun wartet(ctx: Context): List<Aenderung> = EinkaufClient.aenderungenAus(p(ctx).getString(wartetKey(ctx), null))

    @Synchronized
    fun aendern(ctx: Context, neu: List<Aenderung>) {
        val alle = EinkaufClient.aenderungen(wartet(ctx) + neu).toString()
        p(ctx).edit(commit = true) { putString(wartetKey(ctx), alle) }
    }

    /** Homes answered: its lists kept, what it settled out of the queue, what it refused said on the screen. */
    @Synchronized
    fun angekommen(ctx: Context, a: EinkaufClient.Antwort) {
        val vorher = einkauf(ctx)
        val (geklaert, rest) = wartet(ctx).partition { it.id in a.getan || it.id in a.abgelehnt }
        val abgelehnt = geklaert.filter { it.id in a.abgelehnt }.map { c ->
            val text = c.text ?: vorher?.zettel.orEmpty().flatMap { it.zeilen }.firstOrNull { it.id == c.zeile }?.text.orEmpty()
            ctx.getString(R.string.einkauf_nein, text, a.abgelehnt[c.id].orEmpty())
        }
        p(ctx).edit(commit = true) {
            a.body?.let { putString(LISTEN, it) }
            if (geklaert.isNotEmpty()) putString(wartetKey(ctx), EinkaufClient.aenderungen(rest).toString())
            if (abgelehnt.isNotEmpty()) putString(NEIN, (listOfNotNull(nein(ctx)) + abgelehnt).distinct().joinToString("\n"))
        }
    }

    /** What Homes refused, until the person has read it. */
    fun nein(ctx: Context): String? = p(ctx).getString(NEIN, null)

    fun neinGelesen(ctx: Context) = p(ctx).edit { remove(NEIN) }

    /** Paired anew, perhaps by somebody else: the old lists go, what the person did stays. */
    fun neuGekoppelt(ctx: Context) = p(ctx).edit { remove(LISTEN) }

    fun clear(ctx: Context) = p(ctx).edit { clear() }
}
