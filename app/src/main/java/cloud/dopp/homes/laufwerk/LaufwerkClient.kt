package cloud.dopp.homes.laufwerk

import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.LaufwerkJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.OkHttpClient

/**
 * This phone's own account on the box's network drive (`POST /napi/netzlaufwerk`, homes `internal/napi/laufwerk.go`):
 * each ask makes a new password, and only at home or over the VPN. Blocking; call it off the main thread.
 */
class LaufwerkClient(private val base: String, private val token: String, private val http: OkHttpClient = HTTP) {

    sealed class Antwort {
        data class Da(val zugang: Zugang) : Antwort()

        /** Away from home: Homes gives it only there. */
        object Draussen : Antwort()

        /** This phone is not paired any more. */
        object Entkoppelt : Antwort()

        /** Homes' sentence why not; null: it said none, or it knows no such path yet. */
        data class Nein(val satz: String?) : Antwort()
        object Offline : Antwort()
    }

    fun holen(): Antwort = HomesHttp.rufe(http, Napi.LAUFWERK.request(base, token, body = Napi.LAUFWERK.json().asBody()), Antwort.Offline, Antwort.Offline, ::antwortAus)

    companion object {
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 20) }
        private const val ENTKOPPELT = 401

        fun antwortAus(code: Int, body: String?): Antwort {
            val o = HomesHttp.json(body)
            return when {
                code == ENTKOPPELT -> Antwort.Entkoppelt
                HomesHttp.text(o, LaufwerkJson.GRUND) == Napi.DRAUSSEN -> Antwort.Draussen
                code in 200..299 -> zugangAus(body)?.let { Antwort.Da(it) } ?: Antwort.Nein(null)
                else -> Antwort.Nein(HomesHttp.text(o, LaufwerkJson.FEHLER))
            }
        }

        /** The access in Homes' answer, as the phone keeps it too; null when a part is missing. */
        fun zugangAus(body: String?): Zugang? {
            val o = HomesHttp.json(body)
            val (server, benutzer, passwort) = listOf(LaufwerkJson.SERVER, LaufwerkJson.BENUTZER, LaufwerkJson.PASSWORT).map { HomesHttp.text(o, it) }
            return if (server == null || benutzer == null || passwort == null) null else Zugang(server, benutzer, passwort)
        }
    }
}
