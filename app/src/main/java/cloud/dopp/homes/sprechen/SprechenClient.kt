package cloud.dopp.homes.sprechen

import android.content.Context
import cloud.dopp.homes.auftraege.AuftraegeClient
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.DiktatJson
import cloud.dopp.homes.data.Napi.SprechenJson
import cloud.dopp.homes.data.Napi.SprechenZugJson
import cloud.dopp.homes.data.Napi.ZugStand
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
import java.net.HttpURLConnection

/**
 * What the assistant said: its reply (Markdown), the choices its last line offered, Homes' line when it broke off, and
 * [erledigt] when Home Assistant switched something at once (field report 2026-12-07: „Bürolicht ist aus.“ with a check);
 * [seite] when he asked to switch something while not at home: Homes' page where that goes (homes ADR 0009).
 */
data class Erwiderung(val antwort: String, val wahl: List<String>, val hinweis: String?, val erledigt: Boolean = false, val seite: String? = null)

/**
 * Where a followed turn is (owner 2026-12-07, 23:40: a research question ran minutes, „Aber auch eine gewisse
 * Transparenz zum User hilft.“): its [id] (null: Home Assistant answered at once), [stand] ([ZugStand]), how long it
 * ran, the step now and the count, the up to three before it (oldest first), Homes' sentence past half a minute, and at
 * the end the reply ([ende]) or why not ([fehler]).
 */
data class Zug(
    val id: String?,
    val stand: String,
    val sekunden: Int = 0,
    val schritt: Int = 0,
    val jetzt: String? = null,
    val zuletzt: List<String> = emptyList(),
    val lang: String? = null,
    val ende: Erwiderung? = null,
    val fehler: String? = null,
)

/**
 * Homes' `/napi/sprechen` (the start screen's mic listens at once, owner 2026-12-07): the recording
 * to words through the box's speech-to-text — the voice stays in the house, nothing is kept — and the words to the
 * box's assistant as this person. Blocking; call it off the main thread.
 */
class SprechenClient(
    private val base: String,
    private val token: String,
    private val http: OkHttpClient = LANGSAM,
    private val kurz: OkHttpClient = KURZ,
) {

    /** A 16-bit mono WAV, in memory only, to its words. */
    fun hoeren(wav: ByteArray): Antwort<String> =
        rufe(Napi.SPRECHEN_HOEREN.request(base, token, body = wav.toRequestBody(Napi.WAV.toMediaType()))) { o -> HomesHttp.text(o, DiktatJson.TEXT) }

    /** [text] to the assistant, followed: Home Assistant's reply at once (a [Zug] without id), or the turn's id. */
    fun sagen(text: String): Antwort<Zug> {
        val e = Napi.SPRECHEN
        return HomesHttp.rufe(http, e.request(base, token, body = e.json(text, true).asBody()), Antwort.Zeit, Antwort.Offline) { code, body ->
            unterwegsAus(code, body)?.let { Antwort.Ok(it) } ?: AuftraegeClient.antwortAus(code, body) { o -> o?.let(::zugAus) }
        }
    }

    /** Where turn [id] is now; its end once it ended. */
    fun zug(id: String): Antwort<Zug> =
        HomesHttp.rufe(kurz, Napi.SPRECHEN_ZUG.with(id).request(base, token), Antwort.Zeit, Antwort.Offline) { code, body ->
            AuftraegeClient.antwortAus(code, body) { o -> o?.let(::zugAus) }
        }

    private fun <T> rufe(r: Request, aus: (JSONObject?) -> T?): Antwort<T> =
        HomesHttp.rufe(http, r, Antwort.Zeit, Antwort.Offline) { code, body -> AuftraegeClient.antwortAus(code, body, aus) }

    companion object {
        /** The assistant may take two and a half minutes for its first word (Homes' boteWait), the whole turn five. */
        private val LANGSAM: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 320, write = 60) }

        /** A poll asks about once a second: an answer within ten. */
        private val KURZ: OkHttpClient by lazy { HomesHttp.client(connect = 8, read = 10, write = 10) }

        /** The client of the paired Homes; null when the phone is not paired. */
        fun fuer(ctx: Context): SprechenClient? {
            val base = ServerStore.baseUrl(ctx) ?: return null
            val token = TokenStore.get(ctx) ?: return null
            return SprechenClient(base, token)
        }

        /** Homes' 409 to a switch from outside the house, as a reply: its sentence and the page; null for any other answer. */
        fun unterwegsAus(code: Int, body: String?): Zug? {
            val nein = if (code == HttpURLConnection.HTTP_CONFLICT) ApiClient.unterwegs(body) else null
            return nein?.let { Zug(null, ZugStand.FERTIG, ende = Erwiderung(it.satz, emptyList(), null, seite = HomesHttp.text(HomesHttp.json(body), SprechenJson.SEITE))) }
        }

        /** The reply; none without its `antwort`. */
        fun erwiderungAus(o: JSONObject): Erwiderung? {
            val antwort = HomesHttp.text(o, SprechenJson.ANTWORT)?.let(::ohneUmschreibung)?.takeIf { it.isNotBlank() } ?: return null
            val w = o.optJSONArray(SprechenJson.WAHL)
            val wahl = if (w == null) emptyList() else (0 until w.length()).map { w.optString(it) }.filter { it.isNotBlank() }
            val hinweis = HomesHttp.text(o, SprechenJson.HINWEIS)?.takeIf { it.isNotBlank() }
            return Erwiderung(antwort, wahl, hinweis, o.optBoolean(SprechenJson.ERLEDIGT, false), HomesHttp.text(o, SprechenJson.SEITE))
        }

        /**
         * A turn as POST or GET `/napi/sprechen` says it: without `zug` Home Assistant's reply, ended; with it, its
         * state, and at its end the reply or Homes' sentence why not. None when an end says neither.
         */
        fun zugAus(o: JSONObject): Zug? {
            val id = HomesHttp.text(o, SprechenZugJson.ZUG)
            val stand = if (id == null) ZugStand.FERTIG else HomesHttp.text(o, SprechenZugJson.STAND) ?: ZugStand.LAEUFT
            val z = Zug(
                id = id,
                stand = stand,
                sekunden = o.optInt(SprechenZugJson.SEKUNDEN, 0).coerceAtLeast(0),
                schritt = o.optInt(SprechenZugJson.SCHRITT, 0).coerceAtLeast(0),
                jetzt = HomesHttp.text(o, SprechenZugJson.JETZT),
                zuletzt = o.optJSONArray(SprechenZugJson.ZULETZT)?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty(),
                lang = HomesHttp.text(o, SprechenZugJson.LANG),
            )
            return when (stand) {
                ZugStand.FERTIG -> erwiderungAus(o)?.let { z.copy(ende = it) }
                ZugStand.FEHLER -> HomesHttp.text(o, SprechenZugJson.FEHLER)?.let { z.copy(fehler = it) }
                else -> z
            }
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
