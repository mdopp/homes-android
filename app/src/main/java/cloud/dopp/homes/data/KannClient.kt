package cloud.dopp.homes.data

import cloud.dopp.homes.data.Napi.AnfordernJson
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * What the box can do (homes ADR 0001 §2, §10): `GET /napi/kann` with the
 * ETag of the answer the app keeps, and `POST /napi/kann/anfordern`, a wish
 * for an off module. Blocking; call it off the main thread.
 */
class KannClient(
    private val base: String,
    private val token: String,
    private val http: OkHttpClient = HTTP,
) {

    /** What a read came to. */
    sealed class Antwort {
        /** A new answer: its [body], and its [etag] for next time. */
        data class Neu(val body: String, val etag: String?) : Antwort()

        /** 304: the app has this answer already. */
        object Gleich : Antwort()

        /** 404: an older Homes without `/napi/kann`; the app shows everything, as before. */
        object Fehlt : Antwort()

        /** Anything else, or no answer: the kept answer stays. */
        object Nichts : Antwort()
    }

    /** What a wish came to. */
    sealed class Wunsch {
        /** Homes filed it, or one was open: the module's entry with its new state, as JSON. */
        data class Angenommen(val eintrag: String) : Wunsch()

        /** Homes refused with [code], in its sentence [satz] when it sent one (401 sends none). */
        data class Abgelehnt(val code: Int, val satz: String?) : Wunsch()

        /** No answer in time: Homes may have filed it all the same. */
        object Zeit : Wunsch()

        /** No connection to Homes. */
        object Offline : Wunsch()
    }

    // No answer is an answer here: the kept state stays, the caller says it in its words.
    @Suppress("SwallowedException")
    fun lesen(etag: String?): Antwort = try {
        val req = Napi.KANN.request(base, token, headers = mapOf(Napi.IF_NONE_MATCH to etag.orEmpty()))
        http.newCall(req).execute().use { resp ->
            when {
                resp.code == 304 -> Antwort.Gleich
                resp.code == 404 -> Antwort.Fehlt
                resp.isSuccessful -> Antwort.Neu(resp.body?.string().orEmpty(), resp.replyHeader(Napi.KANN, Napi.ETAG))
                else -> Antwort.Nichts
            }
        }
    } catch (e: IOException) {
        Antwort.Nichts
    }

    /**
     * Start's sections in Homes' order (`GET /napi/start`, owner 2026-12-06); empty from an older Homes (404), whose
     * order the app keeps as its own; null without an answer: the kept order stays.
     */
    @Suppress("SwallowedException")
    fun abschnitte(): List<String>? = try {
        http.newCall(Napi.START.request(base, token)).execute().use { resp ->
            when {
                resp.code == 404 -> emptyList()
                !resp.isSuccessful -> null
                else -> ids(resp.body?.string())
            }
        }
    } catch (e: IOException) {
        null
    }

    /** The ids of `/napi/start`'s answer [body]; null when it is no answer. */
    private fun ids(body: String?): List<String>? {
        val a = HomesHttp.json(body)?.optJSONArray(Napi.StartJson.ABSCHNITTE) ?: return null
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
    }

    /** A socket timeout is [Wunsch.Zeit]: Homes waits up to 20 s for Laib. */
    fun anfordern(modul: String): Wunsch {
        val req = Napi.KANN_ANFORDERN.request(base, token, body = Napi.KANN_ANFORDERN.json(modul).asBody())
        return HomesHttp.rufe(http, req, Wunsch.Zeit, Wunsch.Offline) { code, body ->
            if (code in 200..299) Wunsch.Angenommen(body.orEmpty()) else Wunsch.Abgelehnt(code, if (code == 401) null else HomesHttp.satz(body, AnfordernJson.ERROR))
        }
    }

    companion object {
        /** Homes gives Laib 20 s to file a wish; the read waits a little longer. */
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 10, read = 30) }
    }
}
