package cloud.dopp.homes.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.net.toUri
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.teilen.Tresor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

/**
 * A guest's way to the hosts' Homes (homes ADR 0007 §9 and §11): the link behind the QR code and what Homes gave this phone
 * for it (a cookie), both in the [Tresor]. Once a host said yes ([rein]) the link stands where the household's phones have
 * Homes' address and the cookie's value where they have the token: the app's own screens then ask below the link, and Homes
 * answers with what the invitation names; a friend's link (homes ADR 0012) stands one part deeper and opens from anywhere. Shown out ([raus]), nothing of it stays.
 */
object Gast {
    private const val LINK = "gast_link"
    private const val KEKS = "gast_keks"
    private const val PAUSE_MS = 9_000L
    private val FORM = Regex("https://[^/?#@]+(/[a-z]+)?/gast/[A-Za-z0-9_-]{20,}")

    /** When this phone was shown out last: not let in again in the same breath, whatever the page says. */
    @Volatile
    private var rausAm = -PAUSE_MS

    /** [text] as a guest's link, or null; only https, nothing behind it. */
    fun link(text: String): String? = text.trim().takeIf(FORM::matches)

    /** Whose guest this phone is; null when nobody's. */
    fun bei(ctx: Context): String? = Tresor.lesen(ctx, LINK)?.toUri()?.host

    /** A guest at [link] from now on; at another one than before as nobody yet. */
    fun merken(ctx: Context, link: String) {
        if (Tresor.lesen(ctx, LINK) != link) Tresor.schreiben(ctx, KEKS, null)
        Tresor.schreiben(ctx, LINK, link)
    }

    /** Nobody's guest any more. */
    fun vergessen(ctx: Context) = listOf(LINK, KEKS).forEach { Tresor.schreiben(ctx, it, null) }

    fun http(ctx: Context): OkHttpClient = HomesHttp.client(connect = 8, read = 35).newBuilder().followRedirects(false).addInterceptor { c ->
        val r = c.request().newBuilder().header("Accept", "application/json")
        Tresor.lesen(ctx, KEKS)?.let { r.header("Cookie", it) }
        c.proceed(r.build()).also { a -> a.header("Set-Cookie")?.let { Tresor.schreiben(ctx, KEKS, it.substringBefore(';')) } }
    }.build()

    /** The page behind the link, which has the name, the waiting and the reasons; with a [body] the name. */
    fun anfrage(ctx: Context, body: RequestBody?): Request? =
        Tresor.lesen(ctx, LINK)?.let { l -> Request.Builder().url(l).apply { body?.let(::post) }.build() }

    /** A host said yes: the app's screens are open. False: not kept, or shown out a moment ago. */
    fun rein(ctx: Context): Boolean {
        val link = Tresor.lesen(ctx, LINK)
        val wert = Tresor.lesen(ctx, KEKS)?.substringAfter('=')
        if (link == null || wert == null || SystemClock.elapsedRealtime() - rausAm < PAUSE_MS) return false
        return TokenStore.save(ctx, wert) && ServerStore.setBaseUrl(ctx, link)
    }

    /** Homes no longer takes the access asked with ([kopf], the header): the page says why, and what this phone kept goes. */
    fun raus(ctx: Context, kopf: String) {
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).post {
            if (!ServerStore.zuGast(app) || TokenStore.get(app)?.let(Napi::bearer) != kopf) return@post
            rausAm = SystemClock.elapsedRealtime()
            Abmelden.alles(app)
            runCatching { app.startActivity(GastActivity.intent(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
        }
    }
}
