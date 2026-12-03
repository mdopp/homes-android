package cloud.dopp.homes.messen

import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.MessungAntwortJson
import cloud.dopp.homes.data.Napi.MessungenJson
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.OkHttpClient
import org.json.JSONObject

/**
 * Homes' side of a measurement (homes ADR 0006 §6; homes `internal/napi/messen.go`): what waits for this device, the
 * person's answer, the result. Blocking; call it off the main thread.
 */
class MessenClient(
    private val base: String,
    private val token: String,
    private val http: OkHttpClient = HTTP,
) {

    sealed class Antwort {
        object Ok : Antwort()

        /** Refused: 409 taken by another phone or expired, 404 not this person's; [satz] Homes' sentence. */
        data class Abgelehnt(val code: Int, val satz: String?) : Antwort()
        object Zeit : Antwort()
        object Offline : Antwort()
    }

    /** What waits for this device; null when Homes was not reached or does not measure (an older Homes: 404). */
    fun offen(): List<Messung>? = HomesHttp.rufe(http, Napi.MESSUNGEN.request(base, token), null, null) { c, b ->
        if (c in 200..299) messungenAus(b) else null
    }

    /** The person's answer on this phone. */
    fun antworten(id: String, erlaubt: Boolean): Antwort {
        val e = Napi.MESSUNG_ANTWORT.with(id)
        return HomesHttp.rufe(http, e.request(base, token, body = e.json(erlaubt).asBody()), Antwort.Zeit, Antwort.Offline, ::antwortAus)
    }

    /** The result, from the phone that said yes. */
    fun ergebnis(id: String, r: Ergebnis): Antwort {
        val e = Napi.MESSUNG_ERGEBNIS.with(id)
        val body = e.json(r.ok, r.zusammenfassung, r.ms, r.fehler, r.daten).asBody()
        return HomesHttp.rufe(http, e.request(base, token, body = body), Antwort.Zeit, Antwort.Offline, ::antwortAus)
    }

    companion object {
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 15, write = 15) }

        /** A `messungen` reply: each request, one of an unknown kind or without an id left out. */
        fun messungenAus(body: String?): List<Messung> {
            val list = HomesHttp.json(body)?.optJSONArray(MessungenJson.MESSUNGEN) ?: return emptyList()
            return (0 until list.length()).mapNotNull { i -> list.optJSONObject(i)?.let(::messungAus) }
        }

        private fun messungAus(o: JSONObject): Messung? {
            val id = HomesHttp.text(o, MessungenJson.ID) ?: return null
            val art = Art.aus(o.optString(MessungenJson.ART)) ?: return null
            return Messung(
                id = id,
                art = art,
                ziel = o.optString(MessungenJson.ZIEL).trim(),
                port = o.optInt(MessungenJson.PORT, 0).takeIf { it > 0 },
                tls = o.optBoolean(MessungenJson.TLS, false),
                kopf = o.optBoolean(MessungenJson.KOPF, false),
                beschreibung = HomesHttp.text(o, MessungenJson.BESCHREIBUNG) ?: "${art.wire} ${o.optString(MessungenJson.ZIEL)}",
                von = HomesHttp.text(o, MessungenJson.VON) ?: "Laib",
                bisMs = o.optLong(MessungenJson.BIS_MS, 0L),
            )
        }

        /** An answer, by its status: ok, or refused with Homes' sentence. */
        fun antwortAus(code: Int, body: String?): Antwort {
            val o = HomesHttp.json(body)
            return if (code in 200..299 && o?.optBoolean(MessungAntwortJson.OK, false) == true) {
                Antwort.Ok
            } else {
                Antwort.Abgelehnt(code, HomesHttp.text(o, MessungAntwortJson.FEHLER))
            }
        }
    }
}
