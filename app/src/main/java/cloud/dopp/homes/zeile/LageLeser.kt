package cloud.dopp.homes.zeile

import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.ScreenGate
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.request
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * When the app asks Homes what matters now (`GET /napi/jetzt`) for the live notification and the badge: only on the
 * live widgets' own occasions, never on a timer of its own (the owner's battery rule) — the stream opening with the
 * screen on, its 20-minute re-post of the watch set, a device frame that changes whether a thing needs a look, and
 * the app's screen in front; at most once a minute, never while the screen is off ([ScreenGate]). The answer is kept,
 * so the notification shows the last one known after a restart; a frame of the favourite lamp changes the kept
 * answer in place, without a request. Each new answer is said with [GEAENDERT] and the badge follows it ([Zeile]).
 */
object LageLeser {

    /** The kept answer changed: the live notification draws again. */
    const val GEAENDERT = "cloud.dopp.homes.zeile.GEAENDERT"

    private const val PREFS = "homes_lage"
    private const val KEY_BODY = "body"
    private const val KEY_AM = "am"
    private const val MINUTE_MS = 60_000L

    private val laeuft = AtomicBoolean(false)

    @Volatile
    private var zuletztMs = 0L

    private val http by lazy { HomesHttp.client(connect = 10, read = 20) }

    /** One read of Homes' answer, blocking: its body, or null for none (an older Homes, no line). Replaced in tests. */
    @VisibleForTesting
    @Volatile
    var lesen: (Context) -> String? = { ctx -> einmal(ctx) }

    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The kept answer; [Lage.LEER] before the first. */
    fun lage(ctx: Context): Lage = Lage.aus(p(ctx).getString(KEY_BODY, null)) ?: Lage.LEER

    /** When the kept answer came, ms since the epoch; 0 for none. */
    fun am(ctx: Context): Long = p(ctx).getLong(KEY_AM, 0L)

    /** Ask, off the main thread, when due: at most once a minute unless [immer], with the screen on and paired. */
    fun holen(ctx: Context, immer: Boolean = false) {
        val app = ctx.applicationContext
        if (!ServerStore.isConfigured(app) || !TokenStore.isPaired(app) || !ScreenGate.open(app)) return
        val jetzt = System.currentTimeMillis()
        if (!immer && jetzt - zuletztMs < MINUTE_MS) return
        if (!laeuft.compareAndSet(false, true)) return
        zuletztMs = jetzt
        thread(name = "lage") {
            try {
                lesen(app)?.let { neu(app, it, System.currentTimeMillis()) }
            } finally {
                laeuft.set(false)
            }
        }
    }

    /** Keep [body] when it is an answer, and say it. */
    fun neu(ctx: Context, body: String, am: Long) {
        if (Lage.aus(body) == null) return
        p(ctx).edit { putString(KEY_BODY, body).putLong(KEY_AM, am) }
        gesagt(ctx)
    }

    /**
     * A device's frame from the stream: the favourite lamp's own changes the kept answer in place; one that changes
     * whether a thing needs a look (a printer gone, back) asks Homes again.
     */
    fun karte(ctx: Context, entityId: String, card: Card) {
        val lage = lage(ctx)
        val s = lage.schalter
        if (s != null && s.entityId == entityId && s.an != card.isOn) {
            val body = p(ctx).getString(KEY_BODY, null) ?: return
            runCatching {
                val o = org.json.JSONObject(body)
                o.optJSONObject(Napi.LageJson.SCHALTER)?.put(Napi.LageJson.AN, card.isOn)
                p(ctx).edit { putString(KEY_BODY, o.toString()) }
                gesagt(ctx)
            }
        }
        val war = lage.kaputt.any { it.art == ART_GERAET && it.seite?.substringAfterLast('/') == entityId }
        if (war != (card.achtung != null)) holen(ctx)
    }

    /** Forget the kept answer (the pairing ended): the badge goes too. */
    fun vergessen(ctx: Context) {
        p(ctx).edit { clear() }
        zuletztMs = 0L
        gesagt(ctx)
    }

    private fun gesagt(ctx: Context) {
        Zeile.zahl(ctx, lage(ctx))
        runCatching { ctx.sendBroadcast(Intent(GEAENDERT).setPackage(ctx.packageName)) }
    }

    // No answer is an answer here: the kept one stays.
    @Suppress("SwallowedException")
    private fun einmal(ctx: Context): String? {
        val base = ServerStore.baseUrl(ctx) ?: return null
        val token = TokenStore.get(ctx) ?: return null
        return try {
            ScreenGate.check(ctx)
            http.newCall(Napi.JETZT.request(base, token)).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (e: IOException) {
            null
        }
    }

    private const val ART_GERAET = "geraet"
}
