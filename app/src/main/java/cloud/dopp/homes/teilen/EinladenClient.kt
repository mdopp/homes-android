package cloud.dopp.homes.teilen

import androidx.core.net.toUri
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.EinladenJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.OkHttpClient

/**
 * „Link schicken“ (owner 2026-11-28; homes `internal/napi/kontakte_fragen.go`): `POST /napi/kontakte/einladen`
 * answers a one-time link to Homes' public form, where a person fills in their own contact details for the sender's
 * own contacts. Made only when tapped (each link is good once). Blocking; call it off the main thread.
 */
class EinladenClient(
    private val base: String,
    private val token: String,
    private val http: OkHttpClient = HTTP,
) {

    sealed class Ausgang {
        /** The [link] (https). */
        data class Link(val link: String) : Ausgang()

        /** Refused, in Homes' sentence, or null when it sent none. */
        data class Abgelehnt(val code: Int, val satz: String?) : Ausgang()

        object NichtGekoppelt : Ausgang()
        object Zeit : Ausgang()
        object Offline : Ausgang()
    }

    fun einladen(): Ausgang {
        val r = Napi.KONTAKT_EINLADEN.request(base, token, body = Napi.KONTAKT_EINLADEN.json().asBody())
        return HomesHttp.rufe(http, r, Ausgang.Zeit, Ausgang.Offline) { c, b -> ausgangAus(c, b) }
    }

    companion object {
        /** Homes makes one link; the answer comes in a moment. */
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 15, write = 8) }

        private const val HTTP_401 = 401

        /** A reply, by its status: the link, or why not. A link that is not https is no link. */
        fun ausgangAus(code: Int, body: String?): Ausgang {
            val o = HomesHttp.json(body)
            val link = HomesHttp.text(o, EinladenJson.LINK)?.takeIf { it.toUri().scheme == "https" }
            return when {
                code == HTTP_401 -> Ausgang.NichtGekoppelt
                code in 200..299 && o?.optBoolean(EinladenJson.OK, false) == true && link != null -> Ausgang.Link(link)
                else -> Ausgang.Abgelehnt(code, HomesHttp.text(o, EinladenJson.ERROR))
            }
        }
    }
}
