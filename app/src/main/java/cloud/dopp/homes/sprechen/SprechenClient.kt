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

/**
 * What the assistant said: its reply (Markdown), the choices its last line offered, Homes' line when it broke off, and
 * [erledigt] when Home Assistant switched something at once (field report 2026-12-07: „Bürolicht ist aus.“ with a check).
 */
data class Erwiderung(val antwort: String, val wahl: List<String>, val hinweis: String?, val erledigt: Boolean = false)

/**
 * Homes' `/napi/sprechen` (the start screen's mic listens at once, owner 2026-12-07): the recording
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
            val antwort = HomesHttp.text(o, SprechenJson.ANTWORT)?.let(::ohneUmschreibung)?.takeIf { it.isNotBlank() } ?: return null
            val w = o.optJSONArray(SprechenJson.WAHL)
            val wahl = if (w == null) emptyList() else (0 until w.length()).map { w.optString(it) }.filter { it.isNotBlank() }
            val hinweis = HomesHttp.text(o, SprechenJson.HINWEIS)?.takeIf { it.isNotBlank() }
            return Erwiderung(antwort, wahl, hinweis, o.optBoolean(SprechenJson.ERLEDIGT, false))
        }

        /**
         * Hermes' notice that a plugin rewrote a streamed reply („[Response transformed after streaming]“, in the box's
         * language), with the streamed text before it, as an older Homes passed it on (field report 2026-12-07: „OK
         * [Response transformed after streaming] Licht ausgeschaltet“): only the rewrite after it is the reply.
         */
        private val UMSCHREIBUNG = Regex("""\n\s*\[[^\]\n]*(?i:transform)[^\]\n]*]\s*\n""")

        /** [antwort] without Hermes' rewrite notice and what came before it; as it is without one. */
        fun ohneUmschreibung(antwort: String): String {
            val m = UMSCHREIBUNG.findAll(antwort).lastOrNull() ?: return antwort
            return antwort.substring(m.range.last + 1).trim().ifBlank { antwort.substring(0, m.range.first).trim() }
        }
    }
}
