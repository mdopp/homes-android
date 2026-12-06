package cloud.dopp.homes.sprechen

import android.content.Context
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.DiktatJson
import cloud.dopp.homes.data.Napi.SprechenJson
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.asBody
import cloud.dopp.homes.data.json
import cloud.dopp.homes.data.request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** What the assistant said: its reply (Markdown), the choices its last line offered, Homes' line when it broke off. */
data class Erwiderung(val antwort: String, val wahl: List<String>, val hinweis: String?)

/**
 * Homes' `/napi/sprechen` (the owner's field test 2026-12-06: the start screen's tile listens at once): the recording
 * to words through the box's speech-to-text — the voice stays in the house, nothing is kept — and the words to the
 * box's assistant as this person. Blocking; call it off the main thread.
 */
class SprechenClient(private val base: String, private val token: String, private val http: OkHttpClient = LANGSAM) {

    /** A 16-bit mono WAV, in memory only, to its words. */
    fun hoeren(wav: ByteArray): Antwort<String> =
        rufe(Napi.SPRECHEN_HOEREN.request(base, token, body = wav.toRequestBody(Napi.WAV.toMediaType()))) { o -> HomesHttp.text(o, DiktatJson.TEXT) }

    /** [text] to the assistant: its reply. */
    fun sagen(text: String): Antwort<Erwiderung> {
        val e = Napi.SPRECHEN
        return rufe(e.request(base, token, body = e.json(text).asBody())) { o -> o?.let(::erwiderungAus) }
    }

    private fun <T> rufe(r: Request, aus: (JSONObject?) -> T?): Antwort<T> =
        HomesHttp.rufe(http, r, Antwort.Zeit, Antwort.Offline) { code, body -> AuftraegeClient.antwortAus(code, body, aus) }

    companion object {
        /** The assistant may take two and a half minutes for its first word (Homes' boteWait), the whole turn five. */
        private val LANGSAM: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 320, write = 60) }

        /** The client of the paired Homes; null when the phone is not paired. */
        fun fuer(ctx: Context): SprechenClient? {
            val base = ServerStore.baseUrl(ctx) ?: return null
            val token = TokenStore.get(ctx) ?: return null
            return SprechenClient(base, token)
        }

        /** The reply; none without its `antwort`. */
        fun erwiderungAus(o: JSONObject): Erwiderung? {
            val antwort = HomesHttp.text(o, SprechenJson.ANTWORT)?.takeIf { it.isNotBlank() } ?: return null
            val w = o.optJSONArray(SprechenJson.WAHL)
            val wahl = if (w == null) emptyList() else (0 until w.length()).map { w.optString(it) }.filter { it.isNotBlank() }
            return Erwiderung(antwort, wahl, HomesHttp.text(o, SprechenJson.HINWEIS)?.takeIf { it.isNotBlank() })
        }
    }
}
