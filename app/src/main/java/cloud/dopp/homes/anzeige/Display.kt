package cloud.dopp.homes.anzeige

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.net.toUri
import cloud.dopp.homes.HomesConfig
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.AnzeigeJson
import cloud.dopp.homes.data.Napi.AnzeigeKeyJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import cloud.dopp.homes.teilen.Tresor
import cloud.dopp.homes.widget.HomesPages
import java.net.HttpURLConnection
import okhttp3.ConnectionPool
import okhttp3.Request
import org.json.JSONObject

/**
 * This tablet as one of the household's displays (homes#637): nobody's, with a key of its own that opens `/napi/anzeige` and
 * nothing else. Both the key and Homes' address stay in the [Tresor], away from where a person's phone has theirs, so nothing
 * else in the app ever asks with them.
 */
object Display {
    private const val SERVER = "anzeige_server"
    private const val KEY = "anzeige_key"
    private const val HOST = "display"

    /** A display's own connections, to be thrown away together. */
    private class Leitung {
        private val pool = ConnectionPool()
        val http = HomesHttp.client(connect = 5, read = 15).newBuilder().connectionPool(pool).build()
        val geduldig = HomesHttp.client(connect = 5, read = 40).newBuilder().connectionPool(pool).dispatcher(http.dispatcher).build() // Homes answers a wait after 25 s
    }

    @Volatile
    private var leitung = Leitung()
    private val http get() = leitung.http
    private val geduldig get() = leitung.geduldig

    /**
     * New connections from now on: those from before a sleep or on another network are dead, and nothing says so until a
     * request on one ran out of time (owner 2026-12-30: „30-60 sekunden bis der screen wieder da ist“).
     */
    fun frisch() {
        val alt = leitung
        leitung = Leitung()
        alt.http.dispatcher.cancelAll()
    }

    /** What a display's QR code names. */
    data class Code(val server: String, val code: String)

    /** Homes' answer: the page, or the sentence why not; [weg]: this display was sent away. */
    class Antwort(val seite: JSONObject?, val satz: String?, val weg: Boolean = false) {
        /** It is a child's player: [bild] is what to show. */
        val kinder get() = seite?.optBoolean(AnzeigeJson.BILD) == true
    }

    fun da(ctx: Context): Boolean = Tresor.lesen(ctx, KEY) != null

    /**
     * [text] as `cloud.dopp.homes://display?server=…&code=…`, or as the page that hands a tablet the app,
     * `https://…/gast/display#<code>` (owner 2026-12-28); null when it is none, or not https.
     */
    fun code(text: String): Code? = runCatching {
        val u = text.trim().toUri()
        if (u.scheme == "https" && u.path == HomesPages.DISPLAY) {
            return Code(ServerStore.normalize("https://${u.authority}") ?: return null, u.fragment?.ifBlank { null } ?: return null)
        }
        if (u.scheme != HomesConfig.SCHEME || u.host != HOST) return null
        val server = u.getQueryParameter(HomesConfig.SETUP_SERVER_PARAM)?.let(ServerStore::normalize) ?: return null
        Code(server, u.getQueryParameter(HomesConfig.PAIR_CODE_PARAM)?.ifBlank { null } ?: return null)
    }.getOrNull()

    /** The code for a key, blocking; null once it is a display, else why not ("" when Homes was not reached). */
    fun koppeln(ctx: Context, c: Code): String? {
        val r = Napi.ANZEIGE_KOPPELN.request(c.server, "", body = Napi.ANZEIGE_KOPPELN.json(c.code).asBody())
        return HomesHttp.rufe(http, r, "", "") { _, body ->
            val key = HomesHttp.satz(body, AnzeigeKeyJson.TOKEN) ?: return@rufe HomesHttp.satz(body, AnzeigeJson.FEHLER).orEmpty()
            Tresor.schreiben(ctx, SERVER, c.server)
            Tresor.schreiben(ctx, KEY, key)
            start(ctx, true)
            null
        }
    }

    /** A code for this very device, on the word of the admin whose phone it is until then; blocking, null when Homes gave none. */
    fun eigener(ctx: Context): Code? {
        val server = ServerStore.baseUrl(ctx) ?: return null
        val r = Napi.ANZEIGEN_TUN.request(server, TokenStore.get(ctx) ?: return null, body = Napi.ANZEIGEN_TUN.json("neu", null, null, null).asBody())
        return HomesHttp.rufe(http, r, null, null) { _, body -> HomesHttp.satz(body, Napi.AnzeigenJson.SEITE)?.substringAfter('#', "")?.ifEmpty { null }?.let { Code(server, it) } }
    }

    fun lesen(ctx: Context): Antwort = fragen(ctx, null)

    /** One thing done on the display, blocking: the page as it is then. */
    fun tun(ctx: Context, tun: String, id: String? = null, name: String? = null, sekunden: Int? = null, prozent: Int? = null): Antwort =
        fragen(ctx, Napi.ANZEIGE_TUN.json(tun, id, name, sekunden, prozent))

    private fun fragen(ctx: Context, tat: JSONObject?): Antwort {
        val server = Tresor.lesen(ctx, SERVER)
        val key = Tresor.lesen(ctx, KEY)
        if (server == null || key == null) return Antwort(null, null, weg = true)
        val r = if (tat == null) Napi.ANZEIGE.request(server, key) else Napi.ANZEIGE_TUN.request(server, key, body = tat.asBody())
        val offline = Antwort(null, null)
        return HomesHttp.rufe(http, r, offline, offline) { status, body ->
            val o = HomesHttp.json(body)
            when (status) {
                HttpURLConnection.HTTP_OK -> Antwort(o?.takeIf { it.has(AnzeigeJson.RAEUME) }, null)
                else -> Antwort(null, HomesHttp.text(o, AnzeigeJson.FEHLER), status == HttpURLConnection.HTTP_UNAUTHORIZED)
            }
        }
    }

    /** The household's recipes, blocking; null when Homes gave none. */
    fun rezepte(ctx: Context): List<Rezept>? = lesen(ctx, Napi.ANZEIGE_REZEPTE, Rezept::alle)

    /** What there is to hear in the room, blocking; null when Homes gave nothing. */
    fun hoeren(ctx: Context): Lage.Hoeren? = lesen(ctx, Napi.ANZEIGE_HOEREN, Lage::Hoeren)

    /** What was bought before, blocking; null when Homes gave nothing. */
    fun vorrat(ctx: Context): List<String>? = lesen(ctx, Napi.ANZEIGE_VORRAT) { o -> with(Lage) { o.optJSONArray(Napi.AnzeigeVorratJson.VORRAT).texte() } }

    /** The chapters or songs of what plays in the room, blocking; null when Homes gave nothing. */
    fun folge(ctx: Context): Folge? = lesen(ctx, Napi.ANZEIGE_FOLGE) { o -> o.takeIf { !it.optBoolean(Napi.AnzeigeFolgeJson.STUMM) }?.let(::Folge) }

    /** What the weather will be, blocking; null when Homes gave nothing. */
    fun wetter(ctx: Context): Ausblick? = lesen(ctx, Napi.ANZEIGE_WETTER, ::Ausblick)

    /** Blocks until the household is further than [stand], or for a while; null when Homes did not answer. */
    fun warten(ctx: Context, stand: Long): Long? {
        val r = Napi.ANZEIGE_WARTEN.request(Tresor.lesen(ctx, SERVER) ?: return null, Tresor.lesen(ctx, KEY) ?: return null, Napi.ANZEIGE_WARTEN.target(stand.toString()))
        return HomesHttp.rufe(geduldig, r, null, null) { status, body -> if (status == HttpURLConnection.HTTP_OK) HomesHttp.json(body)?.optLong(Napi.AnzeigeWartenJson.STAND) else null }
    }

    private fun <T> lesen(ctx: Context, was: Napi.Endpoint, f: (JSONObject) -> T?): T? {
        val r = was.request(Tresor.lesen(ctx, SERVER) ?: return null, Tresor.lesen(ctx, KEY) ?: return null)
        return HomesHttp.rufe(http, r, null, null) { status, body -> if (status == HttpURLConnection.HTTP_OK) HomesHttp.json(body)?.let(f) else null }
    }

    /** The picture of what plays in the room, blocking; null without one. */
    fun cover(ctx: Context): Bitmap? {
        return gemalt(Napi.ANZEIGE_COVER.request(Tresor.lesen(ctx, SERVER) ?: return null, Tresor.lesen(ctx, KEY) ?: return null))
    }

    /** A child's player as Homes draws it, after a finger was at [wo]; blocking, null when there is none. */
    fun bild(ctx: Context, wo: Pair<Int, Int>? = null): Bitmap? {
        val server = Tresor.lesen(ctx, SERVER) ?: return null
        val key = Tresor.lesen(ctx, KEY) ?: return null
        val r = if (wo == null) Napi.ANZEIGE_BILD.request(server, key) else Napi.ANZEIGE_TIPP.request(server, key, body = Napi.ANZEIGE_TIPP.json(wo.first, wo.second).asBody())
        return gemalt(r)
    }

    private fun gemalt(r: Request): Bitmap? =
        runCatching { http.newCall(r).execute().use { a -> a.body?.byteStream()?.takeIf { a.isSuccessful }?.let(BitmapFactory::decodeStream) } }.getOrNull()

    /** No display any more. */
    fun vergessen(ctx: Context) {
        listOf(SERVER, KEY).forEach { Tresor.schreiben(ctx, it, null) }
        start(ctx, false)
    }

    /**
     * The kitchen view as this tablet's start screen, there again after a restart: since Android 10 no app may open itself then,
     * but the start screen always comes. Only a display offers itself as one.
     */
    private fun start(ctx: Context, an: Boolean) = ctx.packageManager.setComponentEnabledSetting(
        ComponentName(ctx.packageName, "${HomesConfig.SCHEME}.anzeige.Start"),
        if (an) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )

    fun intent(ctx: Context): Intent = Intent(ctx, KuecheActivity::class.java)
}
