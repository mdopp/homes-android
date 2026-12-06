package cloud.dopp.homes.ui

import android.content.Context
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Card
import java.util.Locale

/**
 * The start screen's devices (owner, 2026-11-02; one device per widget came
 * back 2026-11-03, [cloud.dopp.homes.widget.DeviceWidgetProvider]): the person's favorites from Homes (`/napi/portal/favorites`,
 * the things they pinned with ☆ on Homes), first on the screen, in their
 * order, as tiles ([FavoritenAnsicht]), „Alle →“ in their head opening Homes' devices page.
 *
 * A tap acts the way the device widget's did: a light or a switch toggles, a
 * cover opens or closes (a garage asks first, the server's 403), a lock opens
 * its chooser (#92). Anything else opens the device's own page on Homes.
 *
 * The list last read is kept, so the screen draws at once and a failed read
 * keeps it (stale-then-fresh). Pure but for [load]/[save]: JVM-testable.
 */
object StartDevices {

    private const val PREFS = "homes_start"
    private const val KEY_FAVORITES = "favorites_json"

    /** The domains a tap acts on; everything else opens its page. */
    val ACTING = setOf("light", "switch", "cover", "lock")

    /** Does a tap on [card] switch it (or, for a lock, open its chooser)? */
    fun acts(card: Card): Boolean = card.domain in ACTING

    /** The favorites read last, or null when there is none yet. */
    fun load(ctx: Context): List<Card>? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FAVORITES, null)
            ?.let { ApiClient.parseFavorites(it) }

    /** Keep Homes' answer [body] as the list read last. */
    fun save(ctx: Context, body: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_FAVORITES, body).apply()
    }

    fun clear(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /**
     * The state as the row says it: Homes' words ([Card.text], mdopp/homes internal/geraetewort, the
     * same table its pages read, in the phone's language; the alignment of 2026-12-06). The app has
     * no words of its own for a device: from a Homes before them, HA's state as it is, with its unit.
     */
    fun stateText(card: Card): String = card.text ?: listOfNotNull(card.state?.trim(), card.unit).joinToString(" ").ifBlank { "—" }

    /**
     * The row's line for a favorite with a level (owner, 2026-11-03,
     * homes#230): the words before it and the level, which the row shows as
     * the button that opens [LevelSheet] — „an“ · „60 %“, „offen“ · „60 %“, and
     * „geschlossen“ · „0 %“, so a closed cover has something to tap; a lamp
     * that is off no words and „aus“ (owner, 2026-11-04). The words are Homes'
     * [Card.wort]. Null without a level: the row says [stateText].
     */
    fun levelLine(card: Card): Pair<String, DeviceControls.Slider>? {
        val level = DeviceControls.of(card).slider ?: return null
        val off = card.domain == "light" && card.state?.trim()?.lowercase(Locale.ROOT) != "on"
        return (if (off) "" else card.wort ?: card.state?.trim().orEmpty()) to level
    }

    /** A level as the row and the sheet say it. */
    fun percent(v: Int): String = "${v.coerceIn(0, 100)} %"
}
