package cloud.dopp.homes.einkauf

import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.EinkaufGesagtJson
import cloud.dopp.homes.data.Napi.EinkaufGetanJson
import cloud.dopp.homes.data.Napi.EinkaufJson
import cloud.dopp.homes.data.Napi.EinkaufWunsch
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** The lists and the changes to them (`/napi/einkauf`, homes `internal/napi/einkauf.go`). Blocking; call it off the main thread. */
class EinkaufClient(private val base: String, private val token: String, private val http: OkHttpClient = HTTP) {

    /** What Homes said: [code] 0 when nobody answered; [body] only when it holds the lists. */
    class Antwort(val code: Int, raw: String? = null) {
        private val o = HomesHttp.json(raw)
        val body: String? = raw.takeIf { code in 200..299 && einkaufAus(o) != null }

        /** The changes Homes has done, now or before; also in an answer that says it could not do the rest. */
        val getan: Set<String> = o?.optJSONArray(EinkaufGetanJson.GETAN)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().toSet()

        /** The changes Homes will never do, each with its sentence why. */
        val abgelehnt: Map<String, String> =
            objekte(o?.optJSONArray(EinkaufGetanJson.ABGELEHNT)).associate { it.optString(EinkaufJson.ID) to HomesHttp.text(it, EinkaufGetanJson.FEHLER).orEmpty() }
    }

    fun lesen(): Antwort = rufe(Napi.EINKAUF.request(base, token))

    /** [l] in their order; one Homes did before it does not do again. */
    fun senden(l: List<Aenderung>): Antwort = rufe(Napi.EINKAUF_AENDERN.request(base, token, body = aenderungen(l).asBody()))

    /** The recording [wav] for [liste] to its lines; in memory only, and the voice stays in the house. */
    fun gesagt(liste: String, wav: ByteArray): AuftraegeClient.Antwort<List<String>> {
        val e = Napi.EINKAUF_GESAGT
        return AuftraegeClient.rufe(LANGSAM, e.request(base, token, e.target(liste), wav.toRequestBody(Napi.WAV.toMediaType()))) { o ->
            o?.optJSONArray(EinkaufGesagtJson.ZEILEN)?.let { a -> (0 until a.length()).map { a.optString(it) } }
        }
    }

    private fun rufe(r: Request): Antwort = HomesHttp.rufe(http, r, Antwort(0), Antwort(0)) { code, body -> Antwort(code, body) }

    companion object {
        /** In the shop the net is often bad: better to try again soon, sending twice does no harm. */
        private val HTTP: OkHttpClient by lazy { HomesHttp.client(connect = 6, read = 20) }

        /** Whisper and the house's model take their seconds. */
        private val LANGSAM: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 120, write = 60) }

        private fun objekte(a: JSONArray?): List<JSONObject> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }

        /** The lists in Homes' answer; null when it holds none. */
        fun einkaufAus(o: JSONObject?): Einkauf? {
            val listen = o?.optJSONArray(EinkaufJson.LISTEN) ?: return null
            return Einkauf(
                objekte(listen).map { l ->
                    Zettel(
                        l.optString(EinkaufJson.ID), l.optString(EinkaufJson.NAME), l.optBoolean(EinkaufJson.MEINE),
                        objekte(l.optJSONArray(EinkaufJson.ZEILEN)).map { zeileAus(it) },
                    )
                },
                HomesHttp.text(o, EinkaufJson.REZEPTE),
                o.optBoolean(EinkaufJson.GESAGT),
            )
        }

        private fun zeileAus(z: JSONObject) = Zeile(
            z.optString(EinkaufJson.ID), z.optString(EinkaufJson.TEXT), HomesHttp.text(z, EinkaufJson.HERKUNFT), z.optBoolean(EinkaufJson.ERLEDIGT),
        )

        /** [l] as Homes takes them, and as the phone keeps them. */
        fun aenderungen(l: List<Aenderung>): JSONObject = Napi.EINKAUF_AENDERN.json(
            JSONArray(
                l.map {
                    JSONObject().put(EinkaufJson.ID, it.id).put(EinkaufWunsch.LISTE, it.liste).put(EinkaufWunsch.WAS, it.was.wire)
                        .put(EinkaufWunsch.ZEILE, it.zeile).putOpt(EinkaufJson.TEXT, it.text).putOpt(EinkaufJson.HERKUNFT, it.herkunft)
                },
            ),
        )

        fun aenderungenAus(raw: String?): List<Aenderung> = objekte(HomesHttp.json(raw)?.optJSONArray(EinkaufWunsch.AENDERUNGEN)).mapNotNull { o ->
            val was = Was.values().firstOrNull { it.wire == o.optString(EinkaufWunsch.WAS) } ?: return@mapNotNull null
            Aenderung(
                o.optString(EinkaufWunsch.LISTE), was, o.optString(EinkaufWunsch.ZEILE),
                HomesHttp.text(o, EinkaufJson.TEXT), HomesHttp.text(o, EinkaufJson.HERKUNFT), o.optString(EinkaufJson.ID),
            )
        }
    }
}
