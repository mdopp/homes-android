package cloud.dopp.homes.hoeren.musik

import android.content.Context
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.GehoertJson
import cloud.dopp.homes.data.Napi.GenommenJson
import cloud.dopp.homes.data.Napi.LautsprecherJson
import cloud.dopp.homes.data.Napi.MusikDortJson
import cloud.dopp.homes.data.Napi.PlaylistJson
import cloud.dopp.homes.data.Napi.SammlungJson
import cloud.dopp.homes.data.Napi.TextJson
import cloud.dopp.homes.data.Napi.WelleJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import cloud.dopp.homes.hoeren.player.Befehl
import cloud.dopp.homes.hoeren.player.Box
import cloud.dopp.homes.hoeren.player.Dort
import cloud.dopp.homes.hoeren.player.objekte
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.util.Locale

/** Homes' `/napi/hoeren/musik…` (docs/CONTRACT.md). Blocking; call it off the main thread. */
class MusikClient(private val base: String, private val token: String, private val http: OkHttpClient = HTTP) {

    /** Brings [s] up to date; Ok also when nothing changed. */
    fun holen(s: Sammlung): Antwort<Boolean> = try {
        http.newCall(Napi.SAMMLUNG.request(base, token, headers = mapOf(Napi.IF_NONE_MATCH to s.marke.orEmpty()))).execute().use { r ->
            val da = r.code == HttpURLConnection.HTTP_NOT_MODIFIED || r.isSuccessful && s.vonHomes(r.body!!.byteStream(), r.headers[Napi.ETAG])
            if (da) Antwort.Ok(true) else AuftraegeClient.antwortAus(r.code, r.takeUnless { it.isSuccessful }?.body?.string()) { null }
        }
    } catch (ignored: InterruptedIOException) {
        Antwort.Zeit
    } catch (ignored: IOException) {
        Antwort.Offline
    }

    /** Sends what was done without a net: hearts one by one, then the plays. False: some is left. */
    fun nachreichen(s: Sammlung): Boolean {
        s.herzenOffen().forEach { (id, an) ->
            val a = herz(id, an)
            if (a !is Antwort.Ok && (a as? Antwort.Nein)?.code != HttpURLConnection.HTTP_NOT_FOUND) return false
            s.herzDa(id, an) // a song that is gone has no heart to set
        }
        while (true) {
            val offen = s.gehoertOffen().take(AUF_EINMAL)
            if (offen.isEmpty()) return true
            val a = gehoert(offen)
            val n = when {
                a is Antwort.Ok -> a.wert
                a is Antwort.Nein && a.code == HttpURLConnection.HTTP_NOT_FOUND -> 1 // the first is gone from the collection
                else -> 0
            }
            if (n <= 0) return false
            s.gezaehlt(n)
        }
    }

    fun herz(id: String, an: Boolean): Antwort<Boolean> = Napi.MUSIK_HERZ.let { e -> rufe(e.request(base, token, body = e.json(id, an).asBody())) { true } }

    private fun gehoert(was: List<Pair<String, Long>>): Antwort<Int> = Napi.MUSIK_GEHOERT.let { e ->
        val lieder = JSONArray(was.map { (id, am) -> JSONObject().put(GehoertJson.ID, id).put(GehoertJson.AM, am) })
        rufe(e.request(base, token, body = e.json(lieder).asBody())) { o -> o.optInt(GenommenJson.GENOMMEN) }
    }

    /** Not in the person's next mixes. */
    fun nicht(id: String): Antwort<Boolean> = Napi.MUSIK_NICHT.let { e -> rufe(e.request(base, token, body = e.json(id).asBody())) { true } }

    /** One change ([was], a [Napi.PlaylistWort]); the answer is the playlist's id, a new one after a new name. */
    fun playlist(was: String, id: String? = null, name: String? = null, lied: String? = null, lieder: List<String>? = null, nach: Int? = null): Antwort<String> =
        Napi.MUSIK_PLAYLIST.let { e -> rufe(e.request(base, token, body = e.json(was, id, name, lied, lieder?.let(::JSONArray), nach).asBody())) { o -> o.optString(PlaylistJson.ID) } }

    fun welle(id: String): Antwort<List<Int>> = rufe(Napi.MUSIK_WELLE.with(id).request(base, token)) { o -> o.optJSONArray(WelleJson.WELLE)?.let { a -> (0 until a.length()).map(a::optInt) } }

    fun text(id: String): Antwort<List<Pair<Double?, String>>> = rufe(Napi.MUSIK_TEXT.with(id).request(base, token)) { o ->
        o.optJSONArray(TextJson.ZEILEN).objekte().map { z -> z.optDouble(TextJson.AB).takeUnless { it.isNaN() } to z.optString(TextJson.TEXT) }
    }

    /** Songs that go with [id], itself first. */
    fun ausLied(id: String): Antwort<List<String>> = rufe(Napi.MUSIK_AUS_LIED.with(id).request(base, token)) { o -> o.optJSONArray(SammlungJson.LIEDER)?.let { a -> (0 until a.length()).map(a::optString) } }

    /** The wishes, and the music files that were sent to the box. */
    fun seite(): Antwort<JSONObject> = rufe(Napi.MUSIK_SEITE.request(base, token)) { it }

    fun boxen(): Antwort<List<Box>> = rufe(Napi.MUSIK_BOXEN.request(base, token)) { o ->
        o.optJSONArray(LautsprecherJson.LAUTSPRECHER)?.objekte()?.map { Box(it.optString(LautsprecherJson.ENTITY_ID), it.optString(LautsprecherJson.NAME), it.optBoolean(LautsprecherJson.GOOGLE, true)) }
    }

    fun auf(box: String, lieder: List<String>, sekunden: Double): Antwort<Dort> =
        Napi.MUSIK_AUF.let { e -> rufe(e.request(base, token, body = e.json(box, JSONArray(lieder), sekunden).asBody()), ::dort) }

    fun steuern(box: String, was: Befehl, wert: Double? = null): Antwort<Dort> =
        Napi.MUSIK_STEUERN.let { e -> rufe(e.request(base, token, body = e.json(box, was.name.lowercase(Locale.ROOT), wert).asBody()), ::dort) }

    private fun dort(o: JSONObject): Dort? {
        val zahl = { k: String -> o.optDouble(k).takeUnless { it.isNaN() } }
        if (!o.has(MusikDortJson.DA)) return null
        return Dort(
            o.optBoolean(MusikDortJson.DA), o.optBoolean(MusikDortJson.SPIELT), o.optBoolean(MusikDortJson.SPRINGT),
            zahl(MusikDortJson.SEKUNDEN), zahl(MusikDortJson.LAUT), o.optString(MusikDortJson.TITEL),
            zahl(MusikDortJson.SCHLAF)?.toInt(),
        )
    }

    private fun <T> rufe(r: Request, aus: (JSONObject) -> T?): Antwort<T> =
        HomesHttp.rufe(http, r, Antwort.Zeit, Antwort.Offline) { code, body -> AuftraegeClient.antwortAus(code, body) { o -> o?.let(aus) } }

    companion object {
        private const val AUF_EINMAL = 100

        /** A speaker is asked until it plays. */
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 65) }

        fun fuer(ctx: Context): MusikClient? {
            val base = ServerStore.baseUrl(ctx) ?: return null
            return TokenStore.get(ctx)?.let { MusikClient(base, it) }
        }
    }
}
