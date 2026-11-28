package cloud.dopp.homes.teilen

import androidx.core.net.toUri
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.TeilenNeuJson
import cloud.dopp.homes.data.Napi.TeilenOkJson
import cloud.dopp.homes.data.Napi.TeilenStandJson
import cloud.dopp.homes.data.Napi.TeilenUebernehmenJson
import cloud.dopp.homes.data.SicherungClient
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * „Kontakt austauschen“ (owner approved 2026-11-28; homes `internal/napi/teilen.go`): a session on Homes whose
 * link the other phone opens; what its page shows is set here, all of it each time, and followed. Homes keeps it
 * in memory, 30 minutes at most. Blocking; call it off the main thread.
 */
class AustauschClient(
    private val base: String,
    private val token: String,
    private val http: OkHttpClient = HTTP,
) {

    sealed class Antwort {
        /** Started: its [id], the [link] (https) for the other phone, until when ([bis], RFC 3339). */
        data class Neu(val id: String, val link: String, val bis: String?) : Antwort()

        /** The page was opened, the form sent; [eingang] what the guest sent, once they did. */
        data class Stand(val geoeffnet: Boolean, val eingetragen: Boolean, val eingang: Eingang? = null) : Antwort()

        /** „In meine Kontakte“ taken: the one [korrektur] the phone writes now; null: nothing new to write. */
        data class Uebernommen(val name: String, val korrektur: Korrektur?) : Antwort()

        object Ok : Antwort()

        /** 410 or 404: over, or never this person's; [satz] Homes' words. */
        data class Vorbei(val satz: String?) : Antwort()

        /** Any other refusal (403, 400, 429, 503), in Homes' sentence or null. */
        data class Abgelehnt(val code: Int, val satz: String?) : Antwort()

        object NichtGekoppelt : Antwort()
        object Zeit : Antwort()
        object Offline : Antwort()
    }

    /**
     * What the guest sent (owner feedback 2026-11-28): [name], [initialen], the fields as one line each
     * ([felder], `art` to `wert`), the person's own contact it may be ([kandidat]), and its [stand]:
     * [OFFEN], [WARTET] (taken, for the phone to write), [FERTIG] (written), [VERWORFEN].
     */
    data class Eingang(
        val id: String,
        val name: String,
        val initialen: String,
        val felder: List<Pair<String, String>>,
        val kandidat: Kandidat?,
        val stand: String,
    )

    /** One of the person's own contacts the answer may be: its lookup key and name. */
    data class Kandidat(val uid: String, val name: String)

    /** A new session whose page names [vorname] (null: Homes takes the login's). */
    fun neu(vorname: String?): Antwort = rufe(Napi.TEILEN_NEU.request(base, token, body = Napi.TEILEN_NEU.json(vorname).asBody())) { o ->
        val id = HomesHttp.text(o, TeilenNeuJson.ID)
        val link = HomesHttp.text(o, TeilenNeuJson.LINK)?.takeIf { it.toUri().scheme == HTTPS }
        if (id == null || link == null) null else Antwort.Neu(id, link, HomesHttp.text(o, TeilenNeuJson.GUELTIG_BIS))
    }

    /** The page shows exactly [karte], [wlan] (null: not) and the form ([eintragen]). */
    fun setzen(id: String, vorname: String?, karte: JSONObject?, wlan: JSONObject?, eintragen: Boolean): Antwort {
        val e = Napi.TEILEN_SETZEN.with(id)
        val body = e.json(vorname.orEmpty(), karte ?: JSONObject.NULL, wlan ?: JSONObject.NULL, eintragen)
        return rufe(e.request(base, token, body = body.asBody())) { Antwort.Ok }
    }

    fun stand(id: String): Antwort = rufe(Napi.TEILEN_STAND.with(id).request(base, token)) { o ->
        Antwort.Stand(o.optBoolean(TeilenStandJson.GEOEFFNET, false), o.optBoolean(TeilenStandJson.EINGETRAGEN, false), eingangAus(o))
    }

    /** „In meine Kontakte“: the answer into [ziel] (a [Kandidat]'s uid) or, "" , a new contact. */
    fun uebernehmen(id: String, ziel: String): Antwort {
        val e = Napi.TEILEN_UEBERNEHMEN.with(id)
        return rufe(e.request(base, token, body = e.json(ziel).asBody())) { o ->
            val k = o.optJSONObject(TeilenUebernehmenJson.KORREKTUR)
            val korrektur = k?.let(SicherungClient::korrekturAus)
            if (k != null && korrektur == null) null else Antwort.Uebernommen(o.optString(TeilenUebernehmenJson.NAME), korrektur)
        }
    }

    fun beenden(id: String): Antwort = rufe(Napi.TEILEN_ENDE.with(id).request(base, token)) { Antwort.Ok }

    private fun rufe(r: Request, gut: (JSONObject) -> Antwort?): Antwort =
        HomesHttp.rufe(http, r, Antwort.Zeit, Antwort.Offline) { code, body -> antwortAus(code, body, gut) }

    companion object {
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 15, write = 8) }

        private const val HTTPS = "https"
        const val OFFEN = Napi.TeilenEingangStand.OFFEN
        const val WARTET = Napi.TeilenEingangStand.WARTET
        const val FERTIG = Napi.TeilenEingangStand.FERTIG
        const val VERWORFEN = Napi.TeilenEingangStand.VERWORFEN

        /** A stand's `eingang`; null when none came or it is unreadable. */
        fun eingangAus(o: JSONObject): Eingang? {
            val e = o.optJSONObject(TeilenStandJson.EINGANG) ?: return null
            val id = HomesHttp.text(e, TeilenStandJson.ID) ?: return null
            val felder = e.optJSONArray(TeilenStandJson.FELDER)?.let { a ->
                (0 until a.length()).mapNotNull { i ->
                    val f = a.optJSONObject(i)
                    val wert = f?.let { HomesHttp.text(it, TeilenStandJson.WERT) }
                    if (f == null || wert == null) null else f.optString(TeilenStandJson.ART) to wert
                }
            }.orEmpty()
            val k = e.optJSONObject(TeilenStandJson.KANDIDAT)?.let { k ->
                HomesHttp.text(k, TeilenStandJson.UID)?.let { Kandidat(it, k.optString(TeilenStandJson.NAME)) }
            }
            val name = e.optString(TeilenStandJson.NAME)
            return Eingang(id, name, e.optString(TeilenStandJson.INITIALEN).ifBlank { name.take(1) }, felder, k, e.optString(TeilenStandJson.STAND, OFFEN))
        }
        private const val HTTP_401 = 401
        private const val HTTP_404 = 404
        private const val HTTP_410 = 410

        /** A reply, by its status: [gut] reads a 2xx `{ok: true}` (null: unreadable). */
        fun antwortAus(code: Int, body: String?, gut: (JSONObject) -> Antwort?): Antwort {
            val o = HomesHttp.json(body)
            val satz = HomesHttp.text(o, TeilenOkJson.ERROR)
            return when {
                code == HTTP_401 -> Antwort.NichtGekoppelt
                code == HTTP_404 || code == HTTP_410 -> Antwort.Vorbei(satz)
                code in 200..299 && o?.optBoolean(TeilenOkJson.OK, false) == true -> gut(o) ?: Antwort.Abgelehnt(code, null)
                else -> Antwort.Abgelehnt(code, satz)
            }
        }
    }
}
