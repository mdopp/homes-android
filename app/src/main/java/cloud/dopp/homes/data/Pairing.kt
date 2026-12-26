package cloud.dopp.homes.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.core.net.toUri
import cloud.dopp.homes.HomesConfig
import cloud.dopp.homes.einkauf.EinkaufStore
import cloud.dopp.homes.notizen.Entwurf
import cloud.dopp.homes.ui.Abmelden
import cloud.dopp.homes.ui.Gast
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pairing with Homes, the part that decides what may be stored (#176 review; homes ADR 0011).
 *
 * - Each pairing has a fresh random secret. Homes' page is opened with its
 *   fingerprint only ([start]); the pair link brings a one-time code back, and
 *   Homes gives the token for code and secret together, over HTTPS ([abholen]).
 *   Another app that caught the link has no secret, and a link the app did not
 *   ask for has a code that is not for this secret.
 * - The link counts only while a pairing the app started is [pending]: less
 *   than [PENDING_TTL_MS] ago, and only at the server the person confirmed.
 * - The screen asks before anything is stored, naming the host.
 */
object Pairing {

    /** How long a started pairing waits for its pair link. */
    private const val PENDING_TTL_MS = 15L * 60L * 1000L

    private const val PREFS = "homes_pairing"
    private const val KEY_SERVER = "server"
    private const val KEY_AT = "started_at"
    private const val KEY_GEHEIMNIS = "secret"
    private const val GEHEIMNIS_BYTES = 32

    enum class Outcome { PAIRED, REFUSED, UNREACHABLE, NOT_SAVED }

    /** How a pairing ended; [satz] is Homes' own sentence for a refusal, in the phone's language. */
    class Ergebnis(val outcome: Outcome, val satz: String? = null)

    /** What Homes answers to a code: the token, or its sentence why not. */
    class Antwort(val token: String?, val satz: String?)

    /** Asks the Homes at a server for a code's token, null when nothing came back ([ApiClient.koppeln]). Replaced in tests. */
    @Volatile
    var koppeln: (server: String, code: String, geheimnis: String) -> Antwort? =
        { server, code, geheimnis -> ApiClient.koppeln(server, code, geheimnis) }

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun base64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    /** What Homes is told of [geheimnis] beforehand: its SHA-256, base64url, as Homes computes it. */
    fun pruefsumme(geheimnis: String): String =
        base64(MessageDigest.getInstance("SHA-256").digest(geheimnis.toByteArray(Charsets.US_ASCII)))

    /** Start a pairing at [server], with a new secret: the page to open, whose pair link may come back. */
    fun start(ctx: Context, server: String, now: Long = System.currentTimeMillis()): Uri {
        val geheimnis = base64(ByteArray(GEHEIMNIS_BYTES).also { SecureRandom().nextBytes(it) })
        p(ctx).edit().putString(KEY_SERVER, server).putLong(KEY_AT, now).putString(KEY_GEHEIMNIS, geheimnis).apply()
        return (server + HomesConfig.PAIR_PATH).toUri().buildUpon()
            .appendQueryParameter(HomesConfig.PAIR_PRUEFSUMME_PARAM, pruefsumme(geheimnis)).build()
    }

    /** The server a pairing waits on, or null when none was started or it is stale. */
    fun pending(ctx: Context, now: Long = System.currentTimeMillis()): String? {
        val server = p(ctx).getString(KEY_SERVER, null) ?: return null
        val at = p(ctx).getLong(KEY_AT, 0L)
        return server.takeIf { now - at in 0..PENDING_TTL_MS }
    }

    /** The secret of the pairing that waits; "" without one. */
    fun geheimnis(ctx: Context): String = p(ctx).getString(KEY_GEHEIMNIS, null).orEmpty()

    /** No pairing waits any more: declined, done, or unpaired. */
    fun cancel(ctx: Context) {
        p(ctx).edit().clear().apply()
    }

    /**
     * Blocking, off the main thread: fetch the token for [code] from the Homes at
     * [server] and store it. A scanned code has no [geheimnis] (""). Code and secret
     * are for one try: whatever came of it, the next pairing starts anew.
     */
    fun abholen(ctx: Context, server: String, code: String, geheimnis: String): Ergebnis {
        cancel(ctx)
        val antwort = runCatching { koppeln(server, code, geheimnis) }.getOrNull() ?: return Ergebnis(Outcome.UNREACHABLE)
        val token = antwort.token ?: return Ergebnis(Outcome.REFUSED, antwort.satz)
        return Ergebnis(store(ctx, server, token))
    }

    /**
     * Store [token] as the device token for [server], which gave it.
     * The token first: if it cannot be saved, nothing changes ([Outcome.NOT_SAVED]).
     * Another server than the stored one replaces it, and the assistant's name kept from it.
     */
    fun store(ctx: Context, server: String, token: String): Outcome {
        if (!PairLinks.isDeviceToken(token)) return Outcome.REFUSED
        if (ServerStore.zuGast(ctx)) Abmelden.alles(ctx) // nothing of a guest's stays with the household's
        if (!TokenStore.save(ctx, token)) return Outcome.NOT_SAVED
        Gast.vergessen(ctx)
        if (ServerStore.baseUrl(ctx) != server) {
            ServerStore.setBaseUrl(ctx, server) // at once: the new token is this server's only
            Assistent.clear(ctx)
        }
        EinkaufStore.neuGekoppelt(ctx)
        Vorrat.leeren(ctx)
        Entwurf.leeren(ctx)
        return Outcome.PAIRED
    }
}
