package cloud.dopp.homes.data

import android.content.Context
import cloud.dopp.homes.data.Napi.AddableJson
import cloud.dopp.homes.data.Napi.CallJson
import cloud.dopp.homes.data.Napi.CardJson
import cloud.dopp.homes.data.Napi.FavoritesJson
import cloud.dopp.homes.data.Napi.GeraetJson
import cloud.dopp.homes.data.Napi.KoppelnJson
import cloud.dopp.homes.data.Napi.MerkenJson
import cloud.dopp.homes.data.Napi.StateJson
import cloud.dopp.homes.verbindung.Verbindung
import cloud.dopp.homes.unterwegs.Finger
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import kotlin.math.roundToInt

/**
 * The widgets' client for Homes' `/napi`, with the device token (`homes_device_…`)
 * from [TokenStore]. Every call is an endpoint of [Napi]; the request comes from
 * [request], the keys of the reply from Napi's `…Json` objects. All calls are
 * blocking and must run off the main thread (a widget provider's goAsync thread).
 */
class ApiClient(private val ctx: Context) {

    /** Each answer, and each request that got none, tells [Verbindung] about the line. */
    private val http = Verbindung.gemeldet(ctx, HTTP)

    /** No server configured yet — the app must be connected first. */
    class NotConfiguredException : Exception("no server configured")

    /** No device token stored yet — the app must be paired first. */
    class NotPairedException : Exception("no device token")

    /** Homes refused a sensitive action (garage/door open) without confirm. */
    class SensitiveException : Exception("sensitive action needs confirmation")

    /** Homes switches nothing for a phone that is not at home (homes ADR 0009); [satz] is its sentence. */
    class UnterwegsException(val satz: String) : Exception(satz) {
        /** What was asked, to ask it again where the finger can be asked for. */
        var dienst: String? = null
        var daten: String? = null
    }

    /**
     * What Share → Homes came to (homes#120): [Kept] — Homes has the note, [said]
     * is its line, [note] its page on Homes or null, [already] when the link
     * was kept before; [Refused] — Homes' own sentence why not; [NotPaired];
     * [Unreachable] — no answer in time.
     */
    sealed class Merken {
        /** Kept: Homes' line, its note's address, whether it was there already; [art] `rezept` for a recipe, its [titel]. */
        data class Kept(val said: String, val note: String?, val already: Boolean, val art: String = "", val titel: String = "") : Merken()
        data class Refused(val sentence: String) : Merken()

        /** The page of a podcast: to be added by its [link] (owner 2026-12-28: „Seite an Homes teilen startet den hinzufügen für Podcasts Prozess“). */
        data class Podcast(val link: String) : Merken()
        object NotPaired : Merken()
        object Unreachable : Merken()
    }

    /** What became of one photo shared to Homes (`POST /napi/upload`). */
    sealed class Upload {
        /** Homes placed it under [id] in the folder Paperless consumes. */
        data class Stored(val id: String) : Upload()
        data class Refused(val sentence: String) : Upload()
        object NotPaired : Upload()
        object Unreachable : Upload()
    }

    private fun base(): String =
        ServerStore.baseUrl(ctx)?.trimEnd('/') ?: throw NotConfiguredException()

    private fun token(): String = TokenStore.get(ctx) ?: throw NotPairedException()

    /** [endpoint]'s request to the paired Homes with the device token; none while the screen is off ([ScreenGate]). */
    private fun authed(endpoint: Napi.Endpoint, target: String = endpoint.path, body: okhttp3.RequestBody? = null): Request {
        ScreenGate.check(ctx)
        return endpoint.request(base(), token(), target, body)
    }

    /** One entity's live card via `/napi/portal/state`; null on any refusal. */
    fun getCard(entityId: String): Card? {
        http.newCall(authed(Napi.STATE, Napi.STATE.target(entityId))).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val card = JSONObject(body).optJSONObject(StateJson.CARD) ?: return null
            return parseCardJson(card)
        }
    }

    /**
     * What a device widget can show, for the config picker and the app-icon menu
     * via `/napi/portal/start/addable`: only what Homes draws as a card — Homes
     * offers cameras there too, but a device widget could never render one.
     */
    fun listAddable(): List<Device> {
        http.newCall(authed(Napi.ADDABLE)).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            return DeviceSearch.pickable(parseAddable(JSONObject(body)))
        }
    }

    /**
     * Run a scoped HA service on one entity. `service` is dotted
     * (`light.toggle`, `cover.open_cover`). Throws [SensitiveException] on
     * Homes' 403 confirm gate, [UnterwegsException] when the phone is not at
     * home and its owner's finger did not help ([wer]: what its window says); returns true on success.
     */
    fun call(
        entityId: String,
        service: String,
        confirmed: Boolean = false,
        data: JSONObject? = null,
        wer: Finger.Wer? = null,
    ): Boolean {
        val body = Napi.HA_CALL.json(entityId, service, data, if (confirmed) true else null).asBody()
        http.newCall(authed(Napi.HA_CALL, body = body).fuer(wer)).execute().use { resp ->
            if (resp.code == 403 && ServerStore.zuGast(ctx)) throw UnterwegsException(HomesHttp.satz(resp.body?.string(), Napi.BlattJson.FEHLER).orEmpty())
            if (resp.code == 403) throw SensitiveException()
            if (resp.code == HttpURLConnection.HTTP_CONFLICT) unterwegs(resp.body?.string())?.let {
                it.dienst = service
                it.daten = data?.toString()
                throw it
            }
            return resp.isSuccessful
        }
    }

    /** [entityId] a favourite, or [an] false: no more; whether Homes took it. Blocking; never throws. */
    fun favorit(entityId: String, an: Boolean): Boolean = runCatching {
        val body = JSONObject().put(Napi.RaeumeTunJson.TUN, Napi.RaeumeTunJson.STERN).put(Napi.RaeumeTunJson.ENTITY_ID, entityId).put(Napi.RaeumeTunJson.AN, an)
        http.newCall(authed(Napi.GERAETE_TUN, body = body.asBody())).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    /**
     * Register this device's watch set via `POST /napi/portal/watch` ([watchBody]):
     * Homes then streams `card_state` for exactly these entities over
     * `/napi/portal/events`.
     *
     * Returns Homes' status (503 while Home Assistant is down, which
     * [cloud.dopp.homes.realtime.RealtimeProtocol.watchRetryMs] retries), or 0
     * when no request went out (no server, no token, no network). Never throws.
     */
    fun postWatch(body: JSONObject): Int {
        return try {
            http.newCall(authed(Napi.WATCH, body = body.asBody())).execute().use { it.code }
        } catch (e: Exception) {
            0
        }
    }

    /**
     * Share → Homes (homes#120): [text] as the phone shared it, to `POST /napi/merken`;
     * Homes finds the link in it and keeps the page as a note. Blocking, up to
     * 90 s (Homes reads the page, then its model sums it up): call off the main
     * thread. Never throws.
     */
    fun merken(text: String): Merken = try {
        val body = Napi.MERKEN.json(text, true).asBody()
        slow.newCall(authed(Napi.MERKEN, body = body)).execute().use { resp -> merkenOutcome(resp.code, resp.body?.string()) }
    } catch (e: NotPairedException) {
        Merken.NotPaired
    } catch (e: NotConfiguredException) {
        Merken.NotPaired
    } catch (e: Exception) {
        Merken.Unreachable
    }

    /**
     * A photo shared to Homes: [bytes] as [filename] of type [mime], one
     * `POST /napi/upload`. Blocking, up to 90 s for the answer; call off the
     * main thread. Never throws.
     */
    fun upload(bytes: ByteArray, filename: String, mime: String): Upload = try {
        slow.newCall(authed(Napi.UPLOAD, body = uploadBody(bytes, filename, mime))).execute()
            .use { resp -> uploadOutcome(resp.code, resp.body?.string()) }
    } catch (e: NotPairedException) {
        Upload.NotPaired
    } catch (e: NotConfiguredException) {
        Upload.NotPaired
    } catch (e: Exception) {
        Upload.Unreachable
    }

    /**
     * The person's favorite devices via `GET /napi/portal/favorites`: the
     * things they pinned with ☆ on Homes, as cards in their order — the start
     * screen's first rows. The raw body, so the screen can keep it for its next
     * start; parse it with [parseFavorites]. Null on any failure — never throws.
     */
    fun favoritesBody(): String? = getBody(Napi.FAVORITES, Napi.FAVORITES.path)

    /** A device's sheet (`/napi/geraet`, owner 2026-12-15); null on any failure. */
    fun geraet(entityId: String): Geraet? = getBody(Napi.GERAET, Napi.GERAET.target(entityId))?.let { parseGeraet(it) }

    /** What came of a robot vacuum's map: its picture, none yet (Homes' 404), or no answer. */
    sealed class Karte {
        class Bild(val bytes: ByteArray, val typ: String) : Karte()
        object Keine : Karte()
        object Fehlt : Karte()
    }

    /** The map of [entityId] at its [stand] (`/napi/geraet/karte`, owner 2026-12-16): a picture, which Homes sends only as SVG or PNG; never throws. */
    fun saugerKarte(entityId: String, stand: String): Karte = runCatching {
        http.newCall(authed(Napi.GERAET_KARTE, Napi.GERAET_KARTE.target(entityId, stand))).execute().use { r ->
            val typ = r.body?.contentType()?.let { it.type + "/" + it.subtype }.orEmpty()
            when {
                r.code == HttpURLConnection.HTTP_NOT_FOUND -> Karte.Keine
                r.isSuccessful && typ.startsWith(Napi.KARTE_TYP) -> Karte.Bild(r.body!!.bytes(), typ)
                else -> Karte.Fehlt
            }
        }
    }.getOrDefault(Karte.Fehlt)

    /** GET [endpoint] at [target], returning the body, or null on any failure. */
    private fun getBody(endpoint: Napi.Endpoint, target: String): String? {
        return try {
            http.newCall(authed(endpoint, target)).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** addable: `{ ok, rooms: [ {room, cards:[ {entity_id, name, domain, device_class} ]} ] }`. */
    private fun parseAddable(root: JSONObject): List<Device> {
        val out = mutableListOf<Device>()
        val rooms = root.optJSONArray(AddableJson.ROOMS) ?: return out
        for (i in 0 until rooms.length()) {
            val roomObj = rooms.optJSONObject(i) ?: continue
            val room = roomObj.optString(AddableJson.ROOM).ifBlank { null }
            val cards = roomObj.optJSONArray(AddableJson.CARDS) ?: continue
            for (j in 0 until cards.length()) {
                val c = cards.optJSONObject(j) ?: continue
                val eid = c.optString(AddableJson.ENTITY_ID)
                if (eid.isBlank()) continue
                out.add(
                    Device(
                        entityId = eid,
                        name = c.optString(AddableJson.NAME).ifBlank { eid },
                        domain = c.optString(AddableJson.DOMAIN).ifBlank { eid.substringBefore(".") },
                        deviceClass = c.optString(AddableJson.DEVICE_CLASS).ifBlank { null },
                        room = room,
                    ),
                )
            }
        }
        return out.sortedWith(compareBy({ it.room ?: "￿" }, { it.name }))
    }

    companion object {
        /** A 409's body as „not at home“; null for any other conflict. */
        fun unterwegs(body: String?): UnterwegsException? = HomesHttp.json(body)
            ?.takeIf { HomesHttp.text(it, CallJson.GRUND) == Napi.DRAUSSEN }
            ?.let { UnterwegsException(HomesHttp.text(it, CallJson.ERROR).orEmpty()) }

        /** One client per process: its connection pool and threads are shared by every call. */
        private val HTTP: OkHttpClient by lazy {
            // Uploads (camera #36) can be a few MB; give the write side room.
            HomesHttp.client(connect = 10, read = 15, write = 30)
        }

        /** Share → Homes waits for a page and the house model: a longer read. */
        private val slow: OkHttpClient by lazy {
            HomesHttp.client(connect = 10, read = 90, write = 30)
        }

        /**
         * The pairing's one call, without a token: the Homes at [server] gives it for [code] and the
         * [geheimnis] whose fingerprint opened the page. Null when nothing came back.
         */
        fun koppeln(server: String, code: String, geheimnis: String): Pairing.Antwort? {
            val r = Napi.KOPPELN.request(server, "", body = Napi.KOPPELN.json(code, geheimnis).asBody())
            return HomesHttp.rufe(HTTP, r, null, null) { _, body ->
                val o = HomesHttp.json(body)
                Pairing.Antwort(HomesHttp.text(o, KoppelnJson.TOKEN), HomesHttp.text(o, KoppelnJson.FEHLER))
            }
        }

        /**
         * Build a [Card] from Homes' card JSON (the same shape on
         * `/napi/portal/state`, `/napi/portal/active` and the stream's
         * `card_state` frame, #48). Pure (only `org.json`), so the stream and JVM
         * tests can call it without an [ApiClient] instance or the network.
         */
        fun parseCardJson(o: JSONObject): Card = Card(
            entityId = o.optString(CardJson.ENTITY_ID),
            name = o.optString(CardJson.NAME).ifBlank { o.optString(CardJson.ENTITY_ID) },
            domain = o.optString(CardJson.DOMAIN).ifBlank { o.optString(CardJson.ENTITY_ID).substringBefore(".") },
            deviceClass = o.optString(CardJson.DEVICE_CLASS).ifBlank { null },
            state = o.optString(CardJson.STATE).ifBlank { null },
            unit = o.optString(CardJson.UNIT).ifBlank { null },
            brightness = o.optInt(CardJson.BRIGHTNESS, -1).takeIf { it >= 0 },
            position = o.optInt(CardJson.CURRENT_POSITION, -1).takeIf { it in 0..100 },
            temperature = o.optDouble(CardJson.CURRENT_TEMPERATURE, Double.NaN).takeIf { !it.isNaN() },
            // HA's capability bitmask (#92). Absent ⇒ null ⇒ "capability unproven",
            // which the lock chooser reads as "no latch".
            supportedFeatures = o.optInt(CardJson.SUPPORTED_FEATURES, -1).takeIf { it >= 0 },
            page = o.optString(CardJson.PAGE).ifBlank { null },
            setpoint = o.optDouble(CardJson.TEMPERATURE, Double.NaN).takeIf { !it.isNaN() },
            minTemp = o.optDouble(CardJson.MIN_TEMP, Double.NaN).takeIf { !it.isNaN() },
            maxTemp = o.optDouble(CardJson.MAX_TEMP, Double.NaN).takeIf { !it.isNaN() },
            tempStep = o.optDouble(CardJson.TARGET_TEMP_STEP, Double.NaN).takeIf { !it.isNaN() && it > 0 },
            colorModes = stringList(o.optJSONArray(CardJson.SUPPORTED_COLOR_MODES)),
            colorMode = o.optString(CardJson.COLOR_MODE).trim().ifBlank { null },
            colorTempK = o.optInt(CardJson.COLOR_TEMP_KELVIN, -1).takeIf { it > 0 }
                ?: o.optDouble(CardJson.COLOR_TEMP, Double.NaN).takeIf { it > 0 }?.let { (1e6 / it).roundToInt() },
            rgb = o.optJSONArray(CardJson.RGB_COLOR)?.takeIf { it.length() == 3 }?.let { a -> List(3) { a.optInt(it, -1) } }?.takeIf { c -> c.all { it in 0..255 } },
            text = o.optString(CardJson.TEXT).trim().ifBlank { null },
            wort = o.optString(CardJson.WORT).trim().ifBlank { null },
            achtung = HomesHttp.text(o, CardJson.ACHTUNG),
            saugerKnoepfe = stringList(o.optJSONObject(CardJson.SAUGER)?.optJSONArray(CardJson.SAUGER_KNOEPFE)),
            saugerGemeldetMs = o.optJSONObject(CardJson.SAUGER)?.optLong(CardJson.SAUGER_GEMELDET_MS, -1)?.takeIf { it > 0 },
            saugerStummAbMs = o.optJSONObject(CardJson.SAUGER)?.optLong(CardJson.SAUGER_STUMM_AB_MS, -1)?.takeIf { it > 0 },
            saugerStumm = o.optJSONObject(CardJson.SAUGER)?.optBoolean(CardJson.SAUGER_STUMM) == true,
        )

        /** `/napi/geraet`'s reply as a [Geraet]; null when it is not Homes' answer (no card). */
        internal fun parseGeraet(body: String): Geraet? {
            val root = runCatching { JSONObject(body.trim()) }.getOrNull() ?: return null
            val card = root.optJSONObject(GeraetJson.CARD)?.takeIf { it.optString(CardJson.ENTITY_ID).isNotBlank() } ?: return null
            return Geraet(
                parseCardJson(card), parseAutomationen(root), HomesHttp.text(root, GeraetJson.AUTOMATIONEN_FEHLT), root.optJSONObject(GeraetJson.SAUGER)?.let(::parseSaugerblatt),
                parseEinstellungen(root.optJSONArray(GeraetJson.EINSTELLUNGEN)),
                root.optJSONArray(GeraetJson.ANGABEN).let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) } }
                    .map { it.optString(GeraetJson.TITEL) to it.optString(GeraetJson.TEXT) },
            )
        }

        /** The automations in [o], of a device's sheet or of the whole house: those with something to switch. */
        internal fun parseAutomationen(o: JSONObject): List<Automation> {
            val autos = o.optJSONArray(GeraetJson.AUTOMATIONEN)
            return (0 until (autos?.length() ?: 0)).mapNotNull { i ->
                val a = autos!!.optJSONObject(i) ?: return@mapNotNull null
                val id = a.optString(GeraetJson.ENTITY_ID).takeIf { it.startsWith("automation.") } ?: return@mapNotNull null
                Automation(
                    id, a.optString(GeraetJson.NAME).ifBlank { id }, a.optBoolean(GeraetJson.AN),
                    a.optLong(GeraetJson.ZULETZT_MS, 0).takeIf { it > 0 }, a.optBoolean(GeraetJson.WEG),
                )
            }
        }

        private fun parseEinstellungen(a: org.json.JSONArray?): List<Einstellung> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            val e = a!!.optJSONObject(i) ?: return@mapNotNull null
            val id = HomesHttp.text(e, GeraetJson.ENTITY_ID) ?: return@mapNotNull null
            val dienst = HomesHttp.text(e, GeraetJson.DIENST) ?: return@mapNotNull null
            val os = e.optJSONArray(GeraetJson.OPTIONEN)
            Einstellung(
                id, HomesHttp.text(e, GeraetJson.NAME) ?: id, e.optString(GeraetJson.ART), e.optString(GeraetJson.WERT), dienst,
                e.optBoolean(GeraetJson.ERREICHBAR, true),
                (0 until (os?.length() ?: 0)).mapNotNull { j ->
                    val o = os!!.optJSONObject(j) ?: return@mapNotNull null
                    HomesHttp.text(o, GeraetJson.WERT)?.let { Einstellung.Option(it, HomesHttp.text(o, GeraetJson.TEXT) ?: it) }
                },
                e.optDouble(GeraetJson.MIN, 0.0), e.optDouble(GeraetJson.MAX, 0.0), e.optDouble(GeraetJson.SCHRITT, 1.0), HomesHttp.text(e, GeraetJson.EINHEIT),
            )
        }

        /** The `v` of Homes' map path, "" when it has none; null for a path that is not [Napi.GERAET_KARTE]'s. */
        internal fun kartenStand(pfad: String): String? {
            val url = (KARTE_BASIS + pfad).toHttpUrlOrNull()?.takeIf { it.encodedPath == Napi.GERAET_KARTE.path } ?: return null
            return url.queryParameter(Napi.KARTE_STAND).orEmpty()
        }

        /** Only to read the map path's query: never called. */
        private const val KARTE_BASIS = "https://homes.invalid"

        private fun parseSaugerblatt(o: JSONObject): Saugerblatt {
            val teile = o.optJSONArray(GeraetJson.PFLEGE)
            val letzte = o.optJSONObject(GeraetJson.LETZTE)
            return Saugerblatt(
                erreichbar = o.optBoolean(GeraetJson.ERREICHBAR, true),
                pflege = (0 until (teile?.length() ?: 0)).mapNotNull { i ->
                    val t = teile!!.optJSONObject(i) ?: return@mapNotNull null
                    Pflegeteil(
                        t.optString(GeraetJson.NAME), t.optInt(GeraetJson.PROZENT).coerceIn(0, 100), t.optBoolean(GeraetJson.BALD),
                        HomesHttp.text(t, GeraetJson.TYP), HomesHttp.text(t, GeraetJson.FRAGE),
                    )
                },
                flaecheText = HomesHttp.text(o, GeraetJson.FLAECHE_TEXT),
                dauerText = HomesHttp.text(o, GeraetJson.DAUER_TEXT),
                mopp = HomesHttp.text(o, GeraetJson.MOPP),
                letzteMs = letzte?.optLong(GeraetJson.ZEIT_MS, 0)?.takeIf { it > 0 },
                letzteWie = HomesHttp.text(letzte, GeraetJson.WIE),
                karteSeite = HomesHttp.text(o, GeraetJson.KARTE_SEITE),
                karteStand = HomesHttp.text(o, GeraetJson.KARTE)?.let(::kartenStand),
                kannRaeume = o.optBoolean(GeraetJson.KANN_RAEUME),
                raeume = o.optJSONArray(GeraetJson.RAEUME).let { a ->
                    (0 until (a?.length() ?: 0)).mapNotNull { i ->
                        val r = a!!.optJSONObject(i) ?: return@mapNotNull null
                        HomesHttp.text(r, GeraetJson.AREA_ID)?.let { Raum(it, HomesHttp.text(r, GeraetJson.NAME) ?: it) }
                    }
                },
                hauskarte = HomesHttp.text(o, GeraetJson.HAUSKARTE),
            )
        }

        /**
         * The `/napi/portal/favorites` reply, `{ok, favorites: [card]}`, as
         * [Card]s in the person's order; a row without an `entity_id` is
         * skipped. Anything else is not Homes' answer: null.
         */
        internal fun parseFavorites(body: String): List<Card>? {
            val arr = runCatching { JSONObject(body.trim()).optJSONArray(FavoritesJson.FAVORITES) }.getOrNull()
                ?: return null
            val out = ArrayList<Card>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString(CardJson.ENTITY_ID).isBlank()) continue
                out.add(parseCardJson(o))
            }
            return out
        }

        /** A JSON string array (e.g. `supported_color_modes`) as a lower-case list. */
        internal fun stringList(a: JSONArray?): List<String> {
            if (a == null) return emptyList()
            val out = ArrayList<String>(a.length())
            for (i in 0 until a.length()) {
                val s = a.optString(i).trim().lowercase()
                if (s.isNotEmpty()) out.add(s)
            }
            return out
        }

        /** The `POST /napi/portal/watch` body, `{"entity_ids":[…],"jetzt":true,"laeuft":true}` (#48; jetzt frames, owner 2026-12-10). */
        fun watchBody(entityIds: List<String>): JSONObject = Napi.WATCH.json(JSONArray(entityIds), true, true)

        /** What Homes' answer to Share → Homes ([Napi.MERKEN]) came to, in words for the person. */
        fun merkenOutcome(code: Int, body: String?): Merken {
            val o = HomesHttp.json(body)
            if (code in 200..299 && o != null) {
                HomesHttp.text(o, MerkenJson.LINK)?.takeIf { o.optString(MerkenJson.KIND) == Napi.ART_PODCAST }?.let { return Merken.Podcast(it) }
                val note = o.optString(MerkenJson.NOTE).takeIf { it.startsWith("https://") }
                return Merken.Kept(
                    o.optString(MerkenJson.SAID), note, o.optBoolean(MerkenJson.ALREADY),
                    HomesHttp.text(o, MerkenJson.KIND).orEmpty(), HomesHttp.text(o, MerkenJson.TITLE).orEmpty(),
                )
            }
            val sentence = o?.optString(MerkenJson.ERROR).orEmpty()
            return when {
                code == 401 -> Merken.NotPaired // Homes' {"error":"unauthorized"} is no sentence for a person
                sentence.isNotBlank() -> Merken.Refused(sentence)
                code == 404 -> Merken.Refused("Diese Box merkt sich noch keine geteilten Links.")
                else -> Merken.Refused("Homes konnte das gerade nicht merken ($code). Später noch einmal teilen.")
            }
        }

        /** The multipart body of `POST /napi/upload`: the name, then the file (Homes' `upload.go`). */
        fun uploadBody(bytes: ByteArray, filename: String, mime: String): MultipartBody {
            val (nameField, fileField) = Napi.UPLOAD.body
            return MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(nameField, filename)
                .addFormDataPart(fileField, filename, bytes.toRequestBody(mime.toMediaType()))
                .build()
        }

        /**
         * Homes' answer to one upload, in words for the person. Homes says why
         * in a code (`busy`, `insufficient_storage` …), so the sentence comes
         * from the status.
         */
        fun uploadOutcome(code: Int, body: String?): Upload {
            val o = HomesHttp.json(body)
            if (code in 200..299 && o != null && o.optBoolean(Napi.PhotoJson.OK)) {
                return Upload.Stored(o.optString(Napi.PhotoJson.ID))
            }
            return when (code) {
                401 -> Upload.NotPaired
                403 -> Upload.Refused("Homes nimmt von diesem Telefon nichts an. Koppel es in der App neu.")
                404 -> Upload.Refused("Diese Box hat keinen Ablageordner für Fotos eingerichtet.")
                408 -> Upload.Refused("Das Hochladen hat zu lange gedauert. Teile das Foto im WLAN noch einmal.")
                413 -> Upload.Refused("Das Foto ist zu groß für Homes (höchstens 25 MB).")
                415 -> Upload.Refused("Dieses Bildformat nimmt Homes nicht an.")
                429 -> Upload.Refused("Homes legt gerade andere Dateien ab. Teile das Foto gleich noch einmal.")
                503 -> Upload.Refused("Der Ablageordner auf der Box ist gerade nicht erreichbar. Später noch einmal teilen.")
                507 -> Upload.Refused("Auf der Box ist kein Platz mehr für Fotos.")
                else -> Upload.Refused("Homes konnte das Foto nicht ablegen ($code). Später noch einmal teilen.")
            }
        }
    }
}
