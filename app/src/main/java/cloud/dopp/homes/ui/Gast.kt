package cloud.dopp.homes.ui

import android.content.Context
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.GaesteJson
import cloud.dopp.homes.data.Napi.GastMusikJson
import cloud.dopp.homes.data.Napi.GastNeu
import cloud.dopp.homes.data.Napi.GastSpieltJson
import cloud.dopp.homes.data.Napi.TextJson
import cloud.dopp.homes.data.Napi.WelleJson
import cloud.dopp.homes.hoeren.musik.Dazu
import cloud.dopp.homes.hoeren.player.Box
import cloud.dopp.homes.hoeren.player.Spielstand
import cloud.dopp.homes.hoeren.player.Stueck
import cloud.dopp.homes.hoeren.player.Teil
import cloud.dopp.homes.hoeren.player.objekte
import cloud.dopp.homes.teilen.Tresor
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject

/**
 * A guest's way to the hosts' Homes (homes ADR 0007 §9 and §10): the link behind the QR code and what Homes gave this phone
 * for it (a cookie), both in the [Tresor]; no device token is involved. What plays comes as the player's own [Spielstand].
 */
object Gast {
    private const val LINK = "gast_link"
    private const val KEKS = "gast_keks"
    private const val COOKIE = "Cookie"
    private const val SCHEMA = "gast"
    const val STEUERN = "musik.steuern"
    const val LISTE = "musik.liste"
    private val FORM = Regex("https://[^/?#@]+/gast/[A-Za-z0-9_-]{20,}")

    /** What Homes said last, for the player to begin with. */
    @Volatile
    var zuletzt: JSONObject? = null

    /** [text] as a guest's link, or null; only https, nothing behind it. */
    fun link(text: String): String? = text.trim().takeIf(FORM::matches)

    /** Whose guest this phone is; null when nobody's. */
    fun bei(ctx: Context): String? = Tresor.lesen(ctx, LINK)?.toUri()?.host

    /** A guest at [link] from now on; at another one than before as nobody yet. */
    fun merken(ctx: Context, link: String) {
        if (Tresor.lesen(ctx, LINK) != link) Tresor.schreiben(ctx, KEKS, null)
        Tresor.schreiben(ctx, LINK, link)
    }

    fun http(ctx: Context): OkHttpClient = HomesHttp.client(connect = 8, read = 35).newBuilder().followRedirects(false).addInterceptor { c ->
        val r = c.request().newBuilder().header("Accept", "application/json")
        Tresor.lesen(ctx, KEKS)?.let { r.header(COOKIE, it) }
        c.proceed(r.build()).also { a -> a.header("Set-Cookie")?.let { Tresor.schreiben(ctx, KEKS, it.substringBefore(';')) } }
    }.build()

    /** The page, or what lies [unter] it; with a [body] a tap. */
    fun anfrage(ctx: Context, body: RequestBody? = null, unter: String = ""): Request? =
        Tresor.lesen(ctx, LINK)?.let { l -> Request.Builder().url(l + unter).apply { body?.let(::post) }.build() }

    /** Where a picture below the page is, and the cookie it needs; null: [uri] is none of a guest's. */
    fun bild(ctx: Context, uri: String): Pair<String, Map<String, String>>? {
        if (!uri.startsWith("$SCHEMA:")) return null
        val l = Tresor.lesen(ctx, LINK) ?: return null
        return "$l/${uri.substringAfter(':')}" to Tresor.lesen(ctx, KEKS)?.let { mapOf(COOKIE to it) }.orEmpty()
    }

    /** One tap: [was] with the thing [id]. */
    fun tipp(id: String, was: String, wert: String = ""): RequestBody = FormBody.Builder().add(GastNeu.GERAET, id).add(FuerDichJson.TUN, was).add(GaesteJson.WERT, wert).build()

    /** The pictures of [o], a station's or a playlist's: those below the page are asked for with the cookie. */
    fun bilder(o: JSONObject): List<String> {
        val a = o.optJSONArray(GastMusikJson.BILDER)
        val viele = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }.map { if (it.startsWith("http")) it else "$SCHEMA:$it" }
        return viele.ifEmpty { listOfNotNull(HomesHttp.text(o, GastMusikJson.BILD)) }
    }

    /** What this guest started and still plays, out of Homes' answer [o]. */
    fun spielt(o: JSONObject): JSONObject? = o.optJSONObject(GastNeu.MUSIK)?.optJSONObject(GastMusikJson.SPIELT)

    fun boxen(o: JSONObject): List<Box> = o.optJSONObject(GastNeu.MUSIK)?.optJSONArray(GastMusikJson.BOXEN).objekte().map { Box(it.optString(FuerDichJson.ID), it.optString(FuerDichJson.NAME)) }

    /** [s] ([spielt]) as the player shows it, [seit] seconds after Homes said it; the way to another speaker only with several [boxen]. */
    fun stand(s: JSONObject, boxen: Int, seit: Double = 0.0, dazu: Dazu? = null): Spielstand {
        val lied = s.optString(GastSpieltJson.LIED)
        val titel = s.optString(BlattJson.TITEL)
        val von = s.optString(GastSpieltJson.VON)
        val dauer = s.optDouble(GastSpieltJson.DAUER, 0.0)
        val wo = s.optDouble(GastSpieltJson.SEKUNDEN)
        val laeuft = s.optBoolean(GastMusikJson.SPIELT)
        val stueck = if (lied.isEmpty()) Stueck.radio(s.optString(GaesteJson.WERT), titel, null, null, von) else Stueck(Stueck.musikId(lied), titel, von, dauer, 0, emptyList<Teil>())
        return Spielstand(
            stueck, if (wo.isNaN()) 0.0 else (wo + if (laeuft) seit else 0.0).coerceAtMost(dauer), dauer, laeuft,
            box = Box(s.optString(GastSpieltJson.BOX), s.optString(FuerDichJson.NAME)), bild = bilder(s), springt = lied.isNotEmpty() && !wo.isNaN() && s.optBoolean(GastSpieltJson.SPRINGT),
            laut = s.optDouble(GastSpieltJson.LAUT).takeUnless(Double::isNaN), dazu = dazu, wohin = R.string.hoeren_lautsprecher.takeIf { boxen > 1 },
        )
    }

    /** The wave and the words of [lied]. Blocking. */
    fun dazu(ctx: Context, http: OkHttpClient, lied: String): Dazu? {
        val r = anfrage(ctx, unter = "/lied/$lied") ?: return null
        val o = HomesHttp.rufe(http, r, null, null) { c, b -> HomesHttp.json(b).takeIf { c == 200 } } ?: return null
        val w = o.optJSONArray(WelleJson.WELLE)
        val zeilen = o.optJSONArray(TextJson.ZEILEN).objekte().map { z -> z.optDouble(TextJson.AB).takeUnless(Double::isNaN) to z.optString(TextJson.TEXT) }
        return Dazu.aus(lied, (0 until (w?.length() ?: 0)).map { w!!.optInt(it) }, zeilen)
    }
}
