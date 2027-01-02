package cloud.dopp.homes.data

import java.net.URLEncoder

/**
 * Every call the app makes to Homes, as data (laib ADR 0022: Homes' `/napi` is
 * this app's API). An [Endpoint] names its method, its path, the query
 * parameters and body fields it sends — in the order the client passes their
 * values — and the reply shapes whose keys the client reads. The client never
 * spells any of these itself: `NapiRequest.kt` turns an endpoint into a
 * request, and the parsers read keys through the `…Json` objects below.
 *
 * `NapiContractTest` holds all of it to Homes' handlers, file and line.
 */
object Napi {

    /** Homes reads the device token from this header, after this scheme (`bearerOf`). */
    const val AUTH_HEADER = "Authorization"

    /** A refused act from outside carries [KOPF_AUFGABE]; the phone signs it with the request ([KOPF_UNTERSCHRIFT]) and asks again. [KOPF_JEDES]: this act wants the finger each time (homes ADR 0009 §8). */
    const val KOPF_AUFGABE = "X-Homes-Aufgabe"
    const val KOPF_JEDES = "X-Homes-Jedes"
    const val KOPF_UNTERSCHRIFT = "X-Homes-Unterschrift"
    const val AUTH_SCHEME = "Bearer"

    /** The header value that carries [token] (`homes_device_…`). */
    fun bearer(token: String): String = "$AUTH_SCHEME $token"

    /** HEAD and PATCH are the resumable upload's (`/napi/sicherung/uploads/{id}`, #194); PUT and DELETE the Homes account's writes. */
    enum class Method { GET, POST, HEAD, PATCH, PUT, DELETE }

    /** The resumable upload's offset: a reply header of HEAD, a request header of PATCH (`/napi/sicherung/uploads/{id}`, #194). */
    const val UPLOAD_OFFSET = "Upload-Offset"

    /**
     * A restore's download (`/napi/sicherung/letzte/{quelle}/{pfad...}`, homes#209):
     * the request header that asks for the bytes from where the phone stopped
     * (`bytes=<n>-`), and the reply headers that say where they start and which
     * file they are of — a backup replaced on the box has another ETag.
     */
    const val RANGE = "Range"
    const val CONTENT_RANGE = "Content-Range"
    const val ETAG = "ETag"

    /** A PATCH's body: the next bytes of the file, as they stand on the phone. */
    const val OFFSET_STREAM = "application/offset+octet-stream"

    /**
     * Where a backup comes from, as Homes names it (`quelle`, #194). `sms` is
     * the phone's call log, age-encrypted on the phone (laib ADR 0029; no SMS any more).
     */
    enum class Quelle(val wire: String) { WHATSAPP("whatsapp"), SIGNAL("signal"), ANRUFE("sms"), SOZIAL("sozial") }

    /** The body of `POST /napi/kontakte`: the contacts as concatenated vCards. */
    const val VCARD = "text/vcard"

    /** The Homes account's request header: the state the phone has, Homes' last [ETAG] (#206); `*` on a write: a new entry. */
    const val IF_NONE_MATCH = "If-None-Match"

    /** A write of the Homes account: only over this version, the entry's [FeedIcal.ETAG] (owner, 2026-11-05). */
    const val IF_MATCH = "If-Match"

    /** An appointment the phone writes back, as one VCALENDAR. */
    const val ICAL = "text/calendar"

    /**
     * One call. [query] and [body] are the names the client sends, in the order
     * it passes the values; [allowed] closes a parameter to the values Homes
     * takes; [reply] lists the shapes whose keys the client reads.
     */
    class Endpoint(
        val method: Method,
        val path: String,
        val query: List<String> = emptyList(),
        val allowed: Map<String, List<String>> = emptyMap(),
        val body: List<String> = emptyList(),
        val reply: List<Any> = emptyList(),
        val accept: String? = null,
        val events: List<String> = emptyList(),
        /** Request headers the client sends, by name; [NapiRequest] sends no others. */
        val headers: List<String> = emptyList(),
        /** Reply headers the client reads. */
        val replyHeaders: List<String> = emptyList(),
    ) {
        /**
         * [path] with [values] for [query], in order; a null value leaves its
         * parameter out. A value outside [allowed] is refused here, before Homes
         * would refuse it.
         */
        fun target(vararg values: String?): String {
            require(values.size <= query.size) { "$path takes ${query.size} query values" }
            val q = query.zip(values.toList()).mapNotNull { (name, value) ->
                if (value == null) return@mapNotNull null
                allowed[name]?.let { require(value in it) { "$name=$value: Homes takes only $it" } }
                name + "=" + URLEncoder.encode(value, "UTF-8")
            }
            return if (q.isEmpty()) path else path + "?" + q.joinToString("&")
        }

        /** The body: [body]'s names with [values], in order; a null value leaves its field out. */
        fun fields(vararg values: Any?): Map<String, Any> {
            require(values.size == body.size) { "$path takes ${body.size} body fields" }
            val out = LinkedHashMap<String, Any>()
            body.zip(values.toList()).forEach { (name, value) -> if (value != null) out[name] = value }
            return out
        }

        /**
         * This endpoint at [concrete], one of its paths with every `{…}` filled; null when it is not one.
         * A last segment `{name...}` takes the rest of the path, one segment or more (Go's ServeMux).
         */
        private fun at(concrete: String): Endpoint? {
            val want = path.split('/')
            val have = concrete.substringBefore('?').split('/')
            val rest = want.last().let { it.startsWith("{") && it.endsWith("...}") }
            val fits = (want.size == have.size || (rest && have.size > want.size)) && want.indices.all { i ->
                want[i] == have[i] || (want[i].startsWith("{") && have[i].isNotEmpty())
            } && (!rest || have.drop(want.size).all { it.isNotEmpty() })
            return if (fits) Endpoint(method, concrete, query, allowed, body, reply, accept, events, headers, replyHeaders) else null
        }

        /**
         * This endpoint with its `{…}` segments filled by [values], in order, each one URL-encoded;
         * a `{name...}` value keeps its `/`, each segment between encoded.
         */
        fun with(vararg values: String): Endpoint {
            val rest = values.iterator()
            fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
            val filled = path.split('/').joinToString("/") { seg ->
                if (seg.startsWith("{")) {
                    require(rest.hasNext()) { "$path takes more values" }
                    val v = rest.next()
                    if (seg.endsWith("...}")) v.split('/').joinToString("/") { enc(it) } else enc(v)
                } else {
                    seg
                }
            }
            require(!rest.hasNext()) { "$path takes fewer values" }
            return requireNotNull(at(filled)) { "$filled is not $path" }
        }

        override fun toString() = "$method $path"
    }

    /** The domains Homes draws as a card. */
    val CARD_DOMAINS: Set<String> = setOf("sensor", "binary_sensor", "cover", "light", "switch", "climate", "media_player", "lock", "vacuum")

    // --- the replies, by the keys the app reads ---------------------------------

    /** `GET /napi/assistent`: the assistant's name, the box's one setting. */
    object AssistentJson {
        const val NAME = "name"
    }

    object BoxHomeJson { const val GUT = "gut" } // `GET /napi/box/home`'s: all is well on the box (owner 2026-11-27, the claim)
    /** `POST /napi/koppeln`'s reply: the device token, or Homes' sentence why not. */
    object KoppelnJson {
        const val TOKEN = "token"
        const val FEHLER = StandJson.FEHLER
    }

    /** One entity as a card: the state path, the active list and the stream's frames carry it. */
    object CardJson {
        const val ENTITY_ID = "entity_id"
        const val NAME = "name"
        const val DOMAIN = "domain"
        const val DEVICE_CLASS = "device_class"
        const val STATE = "state"
        const val UNIT = "unit"
        const val BRIGHTNESS = "brightness"
        const val CURRENT_POSITION = "current_position"
        const val CURRENT_TEMPERATURE = "current_temperature"
        const val SUPPORTED_FEATURES = "supported_features"
        const val TEMPERATURE = "temperature"
        const val MIN_TEMP = "min_temp"
        const val MAX_TEMP = "max_temp"
        const val TARGET_TEMP_STEP = "target_temp_step"
        const val SUPPORTED_COLOR_MODES = "supported_color_modes"

        /** A colour lamp's colour now (owner 2026-12-09): its mode, its white (kelvin, or HA's older mireds), its rgb. */
        const val COLOR_MODE = "color_mode"
        const val COLOR_TEMP_KELVIN = "color_temp_kelvin"
        const val COLOR_TEMP = "color_temp"
        const val RGB_COLOR = "rgb_color"

        /** The thing's own page on Homes, a path (`/raeume/<entity_id>`): what a tap opens. */
        const val PAGE = "page"

        /**
         * The state in the family's words, one line, as Homes' own pages say it and in the phone's
         * language (owner, 2026-11-14: „Bitte in der App und auf der Webseite gleich“; mdopp/homes
         * internal/geraetewort, the alignment of 2026-12-06): „an · 60 %“, „abgeschlossen“, a
         * printer's „druckt · Schwarz 42 %“. Shown instead of [STATE].
         */
        const val TEXT = "text"

        /** The state alone, in the same words („an“, „offen“): the line whose level is its own button. */
        const val WORT = "wort"

        /** Why it needs a look, a few German words („nicht erreichbar“, „Papier leer“; homes-android#290); absent while it needs none. */
        const val ACHTUNG = "achtung"

        /**
         * A robot vacuum's part of its card (owner 2026-12-15): `{tippen?, knoepfe?, batterie?, flaeche?, flaeche_einheit?}`.
         * [SAUGER_KNOEPFE] are the tile's buttons by its state (owner 2026-12-16, mdopp/homes `sauger.Knoepfe`):
         * `vacuum.pause` and `vacuum.return_to_base` while it cleans, `vacuum.pause` while it drives home,
         * `vacuum.start` and `vacuum.return_to_base` otherwise; absent while it is out of reach.
         * [SAUGER_GEMELDET_MS] is when it last reported, [SAUGER_STUMM_AB_MS] from when it counts as saying nothing
         * without a new report (absent docked and full), [SAUGER_STUMM] that it says nothing now (owner 2026-12-17,
         * mdopp/homes `sauger.Stumm`): then no `tippen`, `knoepfe`, `batterie`, `flaeche`, and its text „keine Antwort seit …“.
         */
        const val SAUGER = "sauger"
        const val SAUGER_KNOEPFE = "knoepfe"
        const val SAUGER_GEMELDET_MS = "gemeldet_ms"
        const val SAUGER_STUMM_AB_MS = "stumm_ab_ms"
        const val SAUGER_STUMM = "stumm"
    }

    /**
     * `GET /napi/geraet`: a device's sheet, as its page on Homes (owner 2026-12-15): `{ok, card,
     * automationen: [{entity_id, name, an, zuletzt_ms?, weg?}], automationen_fehlt?, sauger?}`; a vacuum's
     * `sauger` adds `erreichbar`, `pflege: [{name, prozent, bald, typ?, frage?}]` (a part with `typ` resets with
     * `vacuum.send_command {command: resetLifeSpan, params: {type}}` after its `frage`), `flaeche_text?`, `dauer_text?`, `mopp?`,
     * `letzte?: {zeit_ms, wie?}`, `karte?`, the map's picture at [GERAET_KARTE] with its `v` (owner 2026-12-16: a new picture,
     * a new path), and `karte_seite`, the web page's map.
     */
    object GeraetJson {
        const val CARD = "card"
        const val AUTOMATIONEN = "automationen"
        const val ENTITY_ID = "entity_id"
        const val NAME = "name"
        const val AN = "an"
        const val ZULETZT_MS = "zuletzt_ms"
        const val WEG = "weg"
        const val AUTOMATIONEN_FEHLT = "automationen_fehlt"
        const val SAUGER = "sauger"
        const val ERREICHBAR = "erreichbar"
        const val PFLEGE = "pflege"
        const val PROZENT = "prozent"
        const val BALD = "bald"
        const val TYP = "typ"
        const val FRAGE = "frage"
        const val FLAECHE_TEXT = "flaeche_text"
        const val DAUER_TEXT = "dauer_text"
        const val MOPP = "mopp"
        const val LETZTE = "letzte"
        const val ZEIT_MS = "zeit_ms"
        const val WIE = "wie"
        const val KARTE = KARTE_FRAME // the same word
        const val KARTE_SEITE = "karte_seite"

        /** Its rooms (owner 2026-12-15): can HA clean single ones, which ([AREA_ID] for vacuum.clean_area), the Hauskarte's page. */
        const val KANN_RAEUME = "kann_raeume"
        const val RAEUME = "raeume"
        const val AREA_ID = "area_id"
        const val HAUSKARTE = "hauskarte"

        /** A device's settings (owner 2026-12-16): each set by [DIENST] through /napi/ha/call with its one value. */
        const val EINSTELLUNGEN = "einstellungen"

        /** Its room, since when, a printer's inks: [TITEL] and [TEXT]. */
        const val ANGABEN = "angaben"
        const val TITEL = "titel"
        const val ART = "art"
        const val WERT = "wert"
        const val DIENST = "dienst"
        const val OPTIONEN = "optionen"
        const val TEXT = "text"
        const val MIN = "min"
        const val MAX = "max"
        const val SCHRITT = "schritt"
        const val EINHEIT = "einheit"
    }

    /** `GET /napi/portal/state`: `{ok, card}`. */
    object StateJson {
        const val CARD = "card"
    }

    /** `POST /napi/upload`: `{ok, id}` (the name Homes placed), or `{ok: false, error}`. */
    object PhotoJson {
        const val OK = "ok"
        const val ID = "id"
        const val ERROR = "error"
    }

    /** A refused `POST /napi/ha/call`: `{ok: false, error}`, from outside the house also `grund` (homes ADR 0009). */
    object CallJson {
        const val ERROR = PhotoJson.ERROR
        const val GRUND = StandortStandJson.GRUND
    }

    /** `GET /napi/portal/favorites`: `{ok, favorites: [card]}`, the person's ☆ things in their order. */
    object FavoritesJson {
        const val FAVORITES = "favorites"
    }

    /** `GET /napi/portal/start/addable`: `{ok, rooms: [{room, cards: [device]}]}`. */
    object AddableJson {
        const val ROOMS = "rooms"
        const val ROOM = "room"
        const val CARDS = "cards"
        const val ENTITY_ID = "entity_id"
        const val NAME = "name"
        const val DOMAIN = "domain"
        const val DEVICE_CLASS = "device_class"
    }

    /** The stream's frame: `card_state` `{entity_id, card}`. */
    object EventJson {
        const val ENTITY_ID = "entity_id"
        const val CARD = "card"
    }

    /** The frame the stream carries, by its SSE event name. */
    const val CARD_STATE = "card_state"

    /**
     * The stream's other frame (#209, homes#223): the household's shared data
     * changed, `{teil: kontakte|kalender}`; it carries no data, the Homes
     * account syncs that part.
     */
    const val GEMEINSAM_FRAME = "gemeinsam"

    /** A `gemeinsam` frame's payload. */
    object GemeinsamFrameJson {
        const val TEIL = "teil"
    }

    /**
     * The stream's third frame (field bug 2026-11-29, homes#409): a correction of the person's own
     * contacts was taken on Homes and waits for the phone, `{id}`; it carries no data, the app
     * fetches [KORREKTUREN] and writes them at once (`sicherung/KorrekturJetzt.kt`).
     */
    const val KORREKTUR_FRAME = "korrektur"

    /** A `korrektur` frame's payload. */
    object KorrekturFrameJson {
        const val ID = "id"
    }

    /**
     * The stream's fourth frame (owner 2026-12-01, frisch vor dem Schreiben): the person opened one of their contacts'
     * page on Homes, `{uid}`; the app sends that contact's card as the phone has it now ([KARTE], `sicherung/KorrekturJetzt.kt`).
     */
    const val KARTE_FRAME = "karte"
    private const val KARTE_FELD = KARTE_FRAME // the body field of one contact's card, the frame's own word

    /** A `karte` frame's payload. */
    object KarteFrameJson {
        const val UID = "uid"
    }

    /**
     * The stream's fifth frame (homes ADR 0006, owner 2026-12-03): a measurement for the Werkstatt waits for this phone,
     * `{id}`; it carries no data, the app fetches [MESSUNGEN] and asks its person (`messen/MessungFrage.kt`).
     */
    const val MESSUNG_FRAME = "messung"

    /**
     * The stream's sixth frame (owner 2026-12-10): a line of what matters now may have changed, `{}`, sent only to a
     * watch that says `jetzt: true`; it carries no data, the app asks [JETZT] (`zeile/LageLeser.kt`).
     */
    const val JETZT_FRAME = AuftragJson.JETZT // the same word

    /** The stream's seventh frame (owner 2026-12-27): the box saw a newer release of the app, `{}`; the app asks [KANN] (`neu/Meldung.kt`). */
    const val VERSION_FRAME = KorrekturenJson.VERSION

    /** The stream's eighth frame (owner 2026-12-28): what plays on the speakers at home changed, `{}`, sent only to a watch that says `laeuft: true`; the app asks [HOEREN_LAEUFT] (`hoeren/player/Haus.kt`). */
    const val LAEUFT_FRAME = Brett.LAEUFT

    /** A `messung` frame's payload. */
    object MessungFrameJson {
        const val ID = "id"
    }

    /**
     * `GET /napi/messen` (homes ADR 0006 §6): `{messungen: [{id, art, ziel, port, tls, kopf, beschreibung, von, bis_ms}]}`,
     * what waits for this device; `beschreibung` is Homes' one German sentence, shown as it is.
     */
    object MessungenJson {
        const val MESSUNGEN = "messungen"
        const val ID = "id"
        const val ART = "art"
        const val ZIEL = "ziel"
        const val PORT = "port"
        const val TLS = "tls"
        const val KOPF = "kopf"
        const val BESCHREIBUNG = "beschreibung"
        const val VON = "von"
        const val BIS_MS = "bis_ms"
    }

    /** `POST /napi/messen/{id}/antwort` and `/ergebnis`: `{ok}`, or `{fehler}` with Homes' sentence (409: taken or expired). */
    object MessungAntwortJson {
        const val OK = "ok"
        const val FEHLER = "fehler"
    }

    /** The values of a `gemeinsam` frame's `teil`. */
    const val TEIL_KONTAKTE = "kontakte"
    const val TEIL_KALENDER = "kalender"

    /**
     * `POST /napi/merken` (Share → Homes, homes#120): the note Homes kept, or
     * `{error}` with a German sentence when it kept none.
     */
    /** `art` of a kept recipe (owner 2026-11-27: shared recipes show in the app again). */
    const val ART_REZEPT = "rezept"

    object MerkenJson {
        const val TITLE = "titel"
        const val KIND = "art"
        const val SAID = "kurz"
        const val ALREADY = "schon"
        const val NOTE = "notiz"
        const val LINK = "link"
        const val ERROR = "error"
    }

    /** `art` of a podcast's page: [MerkenJson.LINK] is for the page that adds one, nothing is subscribed yet. */
    const val ART_PODCAST = "podcast"

    /**
     * `GET /napi/sicherung/stand` (#194): per source what reached the box,
     * `{quellen: {whatsapp: {zuletzt, dateien, bytes, wartend}, …}, frei_bytes}`;
     * `{fehler}` with a German sentence when the box has no archive (503).
     */
    object StandJson {
        const val QUELLEN = "quellen"
        const val ZULETZT = "zuletzt"
        const val DATEIEN = "dateien"
        const val BYTES = "bytes"
        const val WARTEND = "wartend"
        const val FREI_BYTES = "frei_bytes"
        const val FEHLER = "fehler"
    }

    /** `POST /napi/sicherung/fehlend`: the paths of the files Homes does not have yet. */
    object FehlendJson {
        const val FEHLEND = "fehlend"
        const val FEHLER = "fehler"
    }

    /** The body of `POST /napi/sicherung/fehlend`: one entry of `dateien`. */
    object DateiJson {
        const val PFAD = "pfad"
        const val GROESSE = "groesse"
    }

    /** `POST /napi/sicherung/uploads`: `{id, offset}`, or `{fehler}`. */
    object UploadJson {
        const val ID = "id"
        const val OFFSET = "offset"
        const val FEHLER = "fehler"
    }

    /**
     * A PATCH's reply: `{offset, fertig}`; `{fehler, offset}` on a mismatch (409)
     * or after a partial write (408, 507); `{fehler}` otherwise.
     */
    object TeilJson {
        const val OFFSET = "offset"
        const val FERTIG = "fertig"
        const val FEHLER = "fehler"
    }

    /** `GET /napi/sicherung/schluessel`: the person's archive key, `{empfaenger: "age1…"}`, or `{fehler}` (404). */
    object SchluesselJson {
        const val EMPFAENGER = "empfaenger"
        const val FEHLER = "fehler"
    }

    /**
     * `GET /napi/sicherung/letzte` (homes#209): what a new phone can get back,
     * `{quellen: {signal: [{pfad, groesse, geaendert}], whatsapp: […]}}`
     * (`geaendert` epoch ms; a WhatsApp medium as `Media/…`), or `{fehler}`.
     */
    object LetzteJson {
        const val QUELLEN = "quellen"
        const val PFAD = "pfad"
        const val GROESSE = "groesse"
        const val GEAENDERT = "geaendert"
        const val FEHLER = "fehler"
    }

    /** A restore's download refused: `{fehler}`, e.g. 423 while the archive is closed (a medium). */
    private object LetzteDateiJson {
        const val FEHLER = "fehler"
    }

    /** `POST /napi/kontakte`: `{kontakte, neu, geaendert, entfernt}`, or `{fehler}` (409 for no card). */
    object KontakteJson {
        const val KONTAKTE = "kontakte"
        const val NEU = "neu"
        const val GEAENDERT = "geaendert"
        const val ENTFERNT = "entfernt"
        const val FEHLER = "fehler"
    }

    /**
     * `GET /napi/kontakte/korrekturen` (Kontakt prüfen lassen, owner 2026-11-07):
     * the accepted changes of the person's own contacts, each with the UID the
     * app sent („Kontakte übertragen“: the lookup key) and per change its number
     * [NR], its field [ART], before and after; a number's or e-mail's kind and whether it is
     * the main one, an address's parts (the street one line), a photo's JPEG [BILD] (base64).
     */
    object KorrekturenJson {
        const val KORREKTUREN = "korrekturen"
        const val ID = "id"
        const val UID = "uid"
        const val NAME = "name"
        const val AENDERUNGEN = "aenderungen"
        const val NR = "nr"
        const val ART = "art"
        const val VORHER = "vorher"
        const val NACHHER = "nachher"
        const val VORHER_ART = "vorher_art"
        const val NACHHER_ART = "nachher_art"
        const val NACHHER_LABEL = "nachher_label"
        const val VORHER_HAUPT = "vorher_haupt"
        const val NACHHER_HAUPT = "nachher_haupt"
        const val VORHER_ADRESSE = "vorher_adresse"
        const val NACHHER_ADRESSE = "nachher_adresse"
        const val BILD = "bild"
        const val ERZWINGEN = "erzwingen"
        const val VORHER_TEILE = "vorher_teile"
        const val NACHHER_TEILE = "nachher_teile"
        const val PRAEFIX = "praefix"
        const val WEITERE = "weitere"
        const val SUFFIX = "suffix"
        const val PHON_VORNAME = "phon_vorname"
        const val PHON_WEITERE = "phon_weitere"
        const val PHON_NACHNAME = "phon_nachname"
        const val ZEILE = "zeile"
        const val VERSION = "version"
        const val VORNAME = "vorname"
        const val NACHNAME = "nachname"
        const val ANZEIGE = "anzeige"
        const val STRASSE = "strasse"
        const val PLZ = "plz"
        const val ORT = "ort"
        const val LAND = "land"
        const val FEHLER = "fehler"
    }

    /**
     * `POST /napi/kontakte/korrekturen/{id}/frisch` (owner 2026-12-01): `{korrektur}`, the correction as Homes checked it
     * against the card the phone has now — what is still right to write, in [KorrekturenJson]'s keys — or `{fehler}`
     * (404: nothing of it waits any more).
     */
    object KorrekturFrischJson {
        const val KORREKTUR = KORREKTUR_FRAME
        const val FEHLER = "fehler"
    }

    /** `POST /napi/kontakte/korrekturen/{id}`: `{ok}`, or `{fehler}` (404: nothing of it waits any more). */
    object KorrekturErledigtJson {
        const val OK = "ok"
        const val FEHLER = "fehler"
    }

    /**
     * `POST /napi/kontakte/fragen` (Daten erfragen, owner 2026-11-28; owner field test 2026-11-29): `{ok, wo,
     * kontakt, vorname, link, text, fehlt, telefon, mail, gueltig_bis}` — [WO] where Homes found the card
     * ([FragenWo]: one's own contacts first, then the household's book, else in none and asked all the same); 409
     * `{kandidaten: [{kontakt, uid}]}` more than one fits, any other refusal `{error}`, a German sentence.
     */
    object FragenJson {
        const val OK = KorrekturErledigtJson.OK
        const val WO = "wo"
        const val KONTAKT = "kontakt"
        const val VORNAME = "vorname"
        const val LINK = "link"
        const val TEXT = "text"
        const val FEHLT = "fehlt"
        const val TELEFON = "telefon"
        const val MAIL = "mail"
        const val KANDIDATEN = "kandidaten"
        const val UID = "uid"
        const val ERROR = MerkenJson.ERROR
    }

    /** [FragenJson.WO]'s values: one's own Handy-Kontakte, the household's book, none (a new person's link, prefilled). */
    object FragenWo {
        const val EIGEN = "eigen"
        const val HAUSHALT = "haushalt"
        const val NEU = "neu"
    }

    /**
     * `POST /napi/kontakte/einladen` (Link schicken, owner 2026-11-28): `{ok, link, text, gueltig_bis}`, a one-time
     * link a person fills in their own contact on, for the sender's own contacts; a refusal (403, 503) `{ok: false,
     * error}`, a German sentence. The app writes its own sentence around the link (the card's first name in it).
     */
    object EinladenJson {
        const val OK = KorrekturErledigtJson.OK
        const val LINK = FragenJson.LINK
        const val ERROR = MerkenJson.ERROR
    }

    /**
     * Kontakt austauschen (owner 2026-11-28; homes `internal/napi/teilen.go`): `POST /napi/teilen` → 201 `{ok, id,
     * link, gueltig_bis}`, `GET /napi/teilen/{id}` → `{ok, geoeffnet, eingetragen, gueltig_bis}`, `PUT` and `DELETE`
     * → `{ok}`; a refusal `{ok: false, error}` (403, 404 not the person's, 410 over, 429 too many, 400, 503).
     */
    object TeilenNeuJson {
        const val OK = KorrekturErledigtJson.OK
        const val ID = "id"
        const val LINK = FragenJson.LINK
        const val GUELTIG_BIS = "gueltig_bis"
        const val ERROR = MerkenJson.ERROR
    }

    /**
     * `GET /napi/teilen/{id}`; once the guest sent, [EINGANG] `{id, name, initialen, felder: [{art, wert}], kandidat?:
     * {uid, name, gruende}, stand}` (owner feedback 2026-11-28): the answer for the person's own contacts.
     */
    object TeilenStandJson {
        const val OK = KorrekturErledigtJson.OK
        const val GEOEFFNET = "geoeffnet"
        const val EINGETRAGEN = "eingetragen"
        const val GUELTIG_BIS = TeilenNeuJson.GUELTIG_BIS
        const val ERROR = MerkenJson.ERROR
        const val EINGANG = "eingang"
        const val ID = KorrekturenJson.ID
        const val NAME = KorrekturenJson.NAME
        const val INITIALEN = "initialen"
        const val FELDER = "felder"
        const val ART = KorrekturenJson.ART
        const val WERT = "wert"
        const val KANDIDAT = "kandidat"
        const val UID = KorrekturenJson.UID
        const val STAND = "stand"
    }

    /** An `eingang`'s `stand`, exactly these (wire values, not keys). */
    object TeilenEingangStand {
        const val OFFEN = EinrichtungJson.OFFEN // the same word
        const val WARTET = "wartet"
        const val FERTIG = TeilJson.FERTIG // the same word
        const val VERWORFEN = "verworfen"
    }

    /** `POST /napi/teilen/{id}/uebernehmen` `{ziel}`: `{ok, name, korrektur}`, the one correction the phone writes now. */
    object TeilenUebernehmenJson {
        const val OK = KorrekturErledigtJson.OK
        const val NAME = KorrekturenJson.NAME
        const val KORREKTUR = "korrektur"
        const val ERROR = MerkenJson.ERROR
    }

    /** `PUT` and `DELETE /napi/teilen/{id}`: `{ok}`, or the refusal. */
    object TeilenOkJson {
        const val OK = KorrekturErledigtJson.OK
        const val ERROR = MerkenJson.ERROR
    }

    /** A `PUT /napi/teilen/{id}`'s `karte`: exactly the released fields (`geburtstag` `YYYY-MM-DD` or `--MM-DD`). */
    object TeilenKarte {
        const val NAME = "name"
        const val MOBIL = "mobil"
        const val TELEFON = FragenJson.TELEFON
        const val MAIL = "mail"
        const val ADRESSE = "adresse"
        const val GEBURTSTAG = "geburtstag"
        const val FIRMA = "firma"

        /** Owner 2026-11-29: the nicknames, `["…"]`, and the gamer tags, `[{plattform, name}]` (homes#410). */
        const val SPITZNAMEN = "spitznamen"
        const val PROFILE = "profile"
        const val PLATTFORM = "plattform"
        const val PROFIL_NAME = "name"
    }

    /** A `PUT /napi/teilen/{id}`'s `wlan`. */
    object TeilenWlan {
        const val SSID = "ssid"
        const val KENNWORT = "kennwort"
        const val OFFEN = "offen"
    }

    /**
     * A refused `GET /napi/gemeinsam/…` (the Homes account, #206): `{fehler}`
     * with Homes' German sentence; the answer itself is vCard or iCalendar.
     */
    object GemeinsamJson {
        const val FEHLER = "fehler"
    }

    /**
     * The Homes account's calendar stream (#206): the properties of each
     * VCALENDAR beside the standard ones — the calendar's id (the last part
     * of its path in Radicale; [ERINNERUNGEN] for the reminders) and its kind.
     */
    object FeedIcal {
        const val NAME = "X-WR-CALNAME"
        const val KALENDER = "X-HAUS-KALENDER"
        const val ART = "X-HAUS-ART"
        const val ERINNERUNGEN = "erinnerungen"

        /** With [SCHREIBBAR_QUERY]: a calendar the phone writes into, and each entry's (and card's) version. */
        const val SCHREIBBAR = "X-HOMES-SCHREIBBAR"
        const val ETAG = "X-HOMES-ETAG"
    }

    /** The feeds as a phone that writes back reads them: series whole, each entry with its [FeedIcal.ETAG]. */
    private const val SCHREIBBAR_QUERY = "schreibbar"

    /**
     * `GET /napi/standort` (Standortverlauf, owner 2026-11-02): whether the
     * person connected Reitti on Homes, `{verbunden, seit}` (RFC 3339, absent
     * when not); `{fehler, grund}` when the box has no Reitti (503).
     */
    object StandortStandJson {
        const val VERBUNDEN = "verbunden"
        const val SEIT = "seit"
        const val FEHLER = "fehler"
        const val GRUND = "grund"
    }

    /**
     * `POST /napi/standort`: `{angenommen, verworfen}` once Reitti has the
     * points; else `{fehler, grund}` and the batch stays on the phone.
     */
    object StandortJson {
        const val ANGENOMMEN = "angenommen"
        const val VERWORFEN = "verworfen"
        const val FEHLER = "fehler"
        const val GRUND = "grund"
    }

    /** One entry of `punkte` in the body of `POST /napi/standort`. */
    object PunktJson {
        const val ZEIT = "zeit"
        const val BREITE = "breite"
        const val LAENGE = "laenge"
        const val GENAUIGKEIT = "genauigkeit"
        const val HOEHE = "hoehe"
        const val TEMPO = "tempo"
    }

    /** Why Homes kept nothing (`grund` of `/napi/standort`): no Reitti token on Homes yet. */
    const val GRUND_KEIN_SCHLUESSEL = "kein_schluessel"

    /** Reitti refused the person's token: a new one on Homes. */
    const val GRUND_SCHLUESSEL_ABGELEHNT = "schluessel_abgelehnt"

    /** Reitti did not take the points now. */
    const val GRUND_REITTI_WEG = "reitti_weg"

    /**
     * `POST /napi/standort/import` (a shared location history, owner
     * 2026-11-03): `{id, offset}`, or `{fehler, grund}` — 409
     * [GRUND_KEIN_SCHLUESSEL] before the person connected Reitti on Homes.
     */
    object ImportJson {
        const val ID = "id"
        const val OFFSET = "offset"
        const val FEHLER = "fehler"
        const val GRUND = "grund"
    }

    /**
     * `GET /napi/standort/import/{id}`: how far the import got. [STAND] is one
     * of `hochladen` (the file still arriving), [IMPORT_LAEUFT], [IMPORT_FERTIG], [IMPORT_FEHLER];
     * [GELESEN] of [GROESSE] bytes Homes has read, [PUNKTE] Reitti took;
     * at the end [TEXT] (done) or [FEHLER] with [GRUND], each one German sentence.
     */
    object ImportStandJson {
        const val STAND = "stand"
        const val GELESEN = "gelesen"
        const val GROESSE = "groesse"
        const val PUNKTE = "punkte"
        const val TEXT = "text"
        const val FEHLER = "fehler"
        const val GRUND = "grund"
    }

    /** Homes reads the file and hands it to Reitti. */
    const val IMPORT_LAEUFT = "laeuft"
    const val IMPORT_FERTIG = "fertig"
    const val IMPORT_FEHLER = "fehler"

    /**
     * `GET /napi/kann` (homes ADR 0001 §2, §10): what this box can do, `{version, module: [ModulJson], app: AngebotJson}`. Fields are only ever added (version 1); a Homes without the path answers 404 `not_found`.
     */
    object KannJson {
        const val VERSION = "version"
        const val MODULE = "module"
        const val APP = "app"

        const val BEREICHE = "bereiche" // the person's areas in Homes' one order, [BereichJson] each (homes ADR 0001 §13); an older Homes: none
    }

    /** `/napi/kann`'s alone, not `/napi/einrichtung`'s: the app's newest release, and Laib's list of the box's pages, what the area „apps“ opens (mdopp/homes#478); none: no list. */
    object KannAppsJson {
        const val APPS_URL = "apps_url"
        const val APP_VERSION = "app_version" // the app's newest fixed release (mdopp/homes#611); none: not known
        const val APP_VERSION_TEST = "app_version_test" // the newest of any kind, for who follows the test versions
    }

    /** One area of `/napi/kann`'s `bereiche` (owner 2026-12-06): its stable [ID], [NAME], picture, module, web place, page, tile, own screen. */
    object BereichJson {
        const val ID = "id"
        const val NAME = "name"
        const val ICON = "icon"
        const val MODUL = "modul"
        const val ORT = "ort"
        const val PFAD = "pfad"
        const val APP = "app"
        const val NUR_TELEFON = "nur_telefon"
    }

    /**
     * One module of `/napi/kann`, and the answer of `POST /napi/kann/anfordern`:
     * on or off, why not ([GRUND], German), what it would bring ([BIETET]),
     * and its trace ([SPUR_ID]: fehlt, aus, or its wish's state; [SPUR] the
     * German words beside it) and whether it offers „Hier anfordern“ ([ANFORDERN]).
     */
    object ModulJson {
        const val NAME = "name"
        const val TITEL = GeraetJson.TITEL
        const val AN = "an"
        const val GRUND = "grund"
        const val BIETET = "bietet"
        const val ADMINS = "admins"
        const val SPUR_ID = "spur_id"
        const val SPUR = "spur"
        const val ANFORDERN = "anfordern"
    }

    /** What a module offers the app, and `app`, the union of those on: the app's own keys per list. */
    object AngebotJson {
        const val WIDGETS = "widgets"
        const val TEILEN = "teilen"
        const val KONTO = "konto"
        const val SICHERUNG = "sicherung"
        const val MEHR = "mehr"
    }

    /** `GET /napi/einrichtung` (owner 2026-11-04), beside KannJson's version and module; an older Homes: 404. */
    object EinrichtungJson {
        const val OFFEN = "offen"
        const val ZIELE = "ziele"
        const val EINKAUF = "einkauf"
        const val ZEITLEISTE = "zeitleiste"
        const val SCANNEN = "scannen"

        /** The start screen's areas by key (owner 2026-11-27, homes-android#290): `{stand?, neu?}`. */
        const val BEREICHE = "bereiche"
        const val STAND = ImportStandJson.STAND
        const val NEU = "neu"
    }

    /** One module there: a [WEB] address, or its own app (KannJson's app: name, [PAKET], [STORE]) and [AUFGABE]. */
    object EinrichtungModulJson {
        const val NAME = "name"
        const val TITEL = ModulJson.TITEL
        const val ICON = "icon"
        const val OEFFNEN = "oeffnen" // the app lists it under „Öffnen“, in the answer's order (homes#300)
        const val WEB = "web"
        const val ZIEL = "ziel" // what the row's tap opens instead of WEB, per person: the timeline itself (homes#310)
        const val STAND = ImportStandJson.STAND // one line under the title: „Zuletzt aufgezeichnet heute 08:40“ (homes#310)
        const val NUR_WEB = "nur_web"
        const val PAKET = "paket"
        const val STORE = "store"
        const val AUFGABE = "aufgabe" // its TITEL, [ERLEDIGT] and [EINRICHTEN]
        const val ERLEDIGT = "erledigt"
        const val EINRICHTEN = "einrichten"
        const val NEU = EinrichtungJson.NEU // what is new in it in this release, one line
    }

    /** `POST /napi/musik` (owner 2026-11-04): `{ok, dateien}`, or `{ok: false, error, dateien}` with a German sentence. */
    object MusikJson {
        const val OK = PhotoJson.OK
        const val DATEIEN = StandJson.DATEIEN
        const val ERROR = MerkenJson.ERROR
    }

    /**
     * `GET /napi/start` (owner 2026-12-06: one Start for the web and the app): `{abschnitte}`, Start's sections in
     * Homes' one order (`jetzt`, `geraete`, `aufgaben`, `bereiche`, `spuren`); a Homes without the path answers 404.
     */
    object StartJson {
        const val ABSCHNITTE = "abschnitte"
    }

    /**
     * `GET /napi/jetzt` (owner 2026-12-07, 2026-12-10: the live notification and the badge): `{gut, zeilen: [{art, text,
     * seite?, id?}], wartet?: {anzahl, satz, liste, entscheidungen, fragen, inbox}}` (anzahl, satz, liste since
     * 2026-12-11: Homes' one count of what waits and its page `/fuer-dich`); at most three zeilen, ranked by Homes; `seite` a page
     * of Homes or Laib's Inbox as a whole `https://` address; `wartet` only for an admin. A Homes without the path
     * answers 404, one before 2026-12-10 without zeilen: the app keeps its neutral line.
     */
    object LageJson {
        const val GUT = "gut"
        const val ZEILEN = "zeilen"
        const val WARTET = TeilenEingangStand.WARTET // the same word
        const val ART = "art"
        const val TEXT = CardJson.TEXT
        const val SEITE = "seite"
        const val ID = "id"
        const val ANZAHL = "anzahl"
        const val SATZ = "satz"
        const val LISTE = "liste"
    }

    /** A refused `POST /napi/kann/anfordern`: `{error}`, a German sentence (401 says `unauthorized`). */
    object AnfordernJson {
        const val ERROR = MerkenJson.ERROR
    }

    /**
     * The app's keys in `/napi/kann`'s lists (homes ADR 0001 §2): the widget
     * types, the share targets, the Mehr rows.
     */
    object KannKey {
        const val GERAET = "geraet"
        const val ENERGIE = "energie"
        const val MERKEN = "merken"
        const val DOKUMENT = "dokument"
        const val STANDORT_IMPORT = "standort-import"
        const val MUSIK = "musik"
        const val PODCASTS = "podcasts"
        const val RADIO = "radio" // a guest's stations (homes ADR 0007 §11): the household's come with the podcasts
        const val MUSIK_FUER_DICH = "musik-fuer-dich" // Homes' row of the person's mix: here the whole collection
        const val PLATTE = "platte"
        const val DISCOGS = "discogs"
        const val DATEN_SICHERN = "daten-sichern"
        const val STANDORTVERLAUF = "standortverlauf"
        const val ARCHIV = "archiv"
        const val KONTAKT_FRAGEN = "kontakt-fragen" // „Daten erfragen“'s component key: on while the kontakte module is (kann/Teilen.kt)
        const val EINKAUF = "einkauf" // the area whose tile is the app's own screen (owner 2026-12-24)
        const val AUSLOESER = "ausloeser" // the geraete module's Mehr row: NFC tags and the charger (homes ADR 0004)
        const val APPS = "apps" // the area „apps“: Laib's list of the box's pages at apps.<domain>/ (owner 2026-12-09)
        const val GAESTE = "gaeste" // the tile „Gäste“, an admin's device only (homes ADR 0007 §8)
        const val ANZEIGEN = AnzeigenJson.ANZEIGEN // the household's displays, an admin's device only (homes#637)
        const val ZERTIFIKATE = "zertifikate" // the devices for the photos from anywhere, an admin's device only (homes ADR 0013)
        const val HOMES_SETUP = "homes-setup" // new devices, an admin's device only (homes ADR 0016)
        const val MITBEWOHNER = "mitbewohner" // who lives here, an admin's device only (owner 2026-12-29)
        const val PARTY = "party" // the party below the speakers, an admin's device only (owner 2026-12-27)
        const val LAEUFT = LAEUFT_FRAME // what plays in the house, for everybody (owner 2026-12-28)
        const val AUFTRAEGE = "auftraege" // the Aufträge, an admin's device only (laib ADR 0038 §4): the screen and „An die Werkstatt“
    }

    /**
     * The `/napi/ausloeser` calls' envelope (homes ADR 0004 §1, §2): `{ok: true, …}`; a refusal `{ok: false,
     * error}` with a German sentence (409 a name taken, 404 a tag HA lacks), a 404 `{ok: false, reason: not_found}`
     * when the box has no Home Assistant.
     */
    object AusloeserJson {
        const val OK = PhotoJson.OK
        const val ERROR = MerkenJson.ERROR
        const val REASON = "reason"
    }

    /**
     * `POST /napi/ausloeser`: `{ok, name}`, the tag's name in HA, `""` when HA does not know it; a tag with an
     * action of Homes' own (§4, §8) adds its [AKTION] and [TEXT], the sentence the phone shows („Der Scanner
     * startet …“); `scanner-fragen` adds [WAHL] `[{id, titel}]`, whom to scan for: the phone asks and sends the id as `fuer`.
     */
    object GemeldetJson {
        const val NAME = "name"
        const val AKTION = "aktion"
        const val TEXT = "text"
        const val WAHL = "wahl"
    }

    /** `POST /napi/ausloeser/tag`: `{ok, tag, uri, aktion}`, the tag's id in HA, what the phone writes onto it, what it does. */
    object NeuerTagJson {
        const val TAG = "tag"
        const val URI = "uri"
        const val AKTION = GemeldetJson.AKTION
    }

    /**
     * `GET /napi/ausloeser/tags`: `{ok, tags: [{tag, name, aktion, automationen: [{id, name}]}], vorschlaege,
     * aktionen: [{id, titel}]}`, HA's tag registry with the automations that trigger on each tag (§8), names to
     * offer (§2), and the actions this box offers a tag, in order, HA's (`""`) first (§4, §8); per tag its last
     * run [ZULETZT] `{wann, person?, text}` (§9), absent before the first.
     */
    object TagsJson {
        const val TAGS = "tags"
        const val TAG = NeuerTagJson.TAG
        const val NAME = GemeldetJson.NAME
        const val AKTION = GemeldetJson.AKTION
        const val AUTOMATIONEN = AutomationenJson.AUTOMATIONEN
        const val VORSCHLAEGE = "vorschlaege"
        const val AKTIONEN = "aktionen"
        const val ID = "id"
        const val TITEL = ModulJson.TITEL
        const val ZULETZT = "zuletzt"
        const val WANN = "wann"
        const val PERSON = "person"
        const val TEXT = GemeldetJson.TEXT
    }

    /** `GET /napi/automationen?q=` (§8): `{ok, automationen: [{id, name, an}]}`, HA's automations to link a tag to. */
    object AutomationenJson {
        const val AUTOMATIONEN = "automationen"
        const val ID = TagsJson.ID
        const val NAME = GemeldetJson.NAME
        const val AN = ModulJson.AN
    }

    /**
     * A tag's automation changed (§8, `…/verbinden|loesen|neu`): `{ok, satz}`; without `bestaetigt` the sentence to
     * show first and [BESTAETIGEN] (with [FREIGABE_NOETIG] for one who is no admin); confirmed by a non-admin
     * [WARTET] and the wish's id [FREIGABE]; an admin's new automation the Bote's reply [BOTE].
     */
    object AenderungJson {
        const val SATZ = "satz"
        const val BESTAETIGEN = "bestaetigen"
        const val FREIGABE_NOETIG = "freigabe_noetig"
        const val WARTET = "wartet"
        const val FREIGABE = "freigabe"
        const val BOTE = "bote"
    }

    /** `GET /napi/ausloeser/freigabe/{id}`: `{ok, stand, satz, wunsch}`, where a wish stands ([STAND_WARTET] …). */
    object FreigabeJson {
        const val STAND = ImportStandJson.STAND
        const val SATZ = AenderungJson.SATZ
        const val WUNSCH = "wunsch"
    }

    /** A wish's `stand`: still waiting; the others (`freigegeben`, `abgelehnt`, `verfallen`) are ends, said in its `satz`. */
    const val STAND_WARTET = AenderungJson.WARTET

    /** The body field that confirms a change (§8): absent, Homes only says what it would do. */
    private const val BESTAETIGT = "bestaetigt"
    private const val AUTOMATION = "automation"

    /** A 404's `reason`: here, the box has no Home Assistant (module geraete off). */
    const val REASON_NOT_FOUND = "not_found"

    /** What a report is (`art`); of the charger whether it charges now (`zustand`) and how (`ladeart`). */
    enum class Art(val wire: String) { NFC("nfc"), LADEN("laden") }
    enum class Ladeart(val wire: String) { KABELLOS("kabellos"), KABEL("kabel"), USB("usb"), UNBEKANNT("") }
    const val ZUSTAND_AN = "an"
    const val ZUSTAND_AUS = "aus"

    // --- the calls -------------------------------------------------------------

    /** The household assistant's name („Homes“ when the box sets none). */
    val ASSISTENT = Endpoint(Method.GET, "/napi/assistent", reply = listOf(AssistentJson))

    val BOX_HOME = Endpoint(Method.GET, "/napi/box/home", reply = listOf(BoxHomeJson)) // only whether all is well, for the claim
    /** The pairing: a one-time code and the app's secret for the device token; the one call without a token (homes ADR 0011). */
    val KOPPELN = Endpoint(Method.POST, "/napi/koppeln", body = listOf("code", "geheimnis"), reply = listOf(KoppelnJson))

    /** Switch one entity; a 403 asks for `confirmed`, a 409 with `grund` „draussen“ is a phone that is not at home. */
    val HA_CALL = Endpoint(Method.POST, "/napi/ha/call", body = listOf("entity_id", "service", "data", "confirmed"), reply = listOf(CallJson))

    /** One entity's card. */
    val STATE = Endpoint(Method.GET, "/napi/portal/state", query = listOf("entity_id"), reply = listOf(StateJson, CardJson))

    /** A device's sheet: its card, the automations that use it, a robot vacuum's care and last run (owner 2026-12-15). */
    val GERAET = Endpoint(Method.GET, "/napi/geraet", query = listOf("entity_id"), reply = listOf(GeraetJson, CardJson))

    /** The query parameter of [GERAET_KARTE] that changes with every new picture; the app reads it from the sheet's `karte`. */
    const val KARTE_STAND = "v"

    /**
     * A robot vacuum's map (owner 2026-12-16: „In der App gibt es keine Karte? Also für Robert“): the picture's bytes, one
     * an SVG or a PNG (an Ecovacs map is SVG), 404 while it has none; `v` only makes a new picture a new path.
     */
    val GERAET_KARTE = Endpoint(Method.GET, "/napi/geraet/karte", query = listOf("entity_id", KARTE_STAND))

    /** A map is a picture (Homes sends only SVG or PNG; `auftraege/Bild.kt`, the one place that draws an SVG, draws it). */
    const val KARTE_TYP = "image/"

    /** The person's favorite devices, the start screen's first rows. */
    val FAVORITES = Endpoint(Method.GET, "/napi/portal/favorites", reply = listOf(FavoritesJson, CardJson))

    /** What the app-icon menu offers. */
    val ADDABLE = Endpoint(Method.GET, "/napi/portal/start/addable", reply = listOf(AddableJson))

    /** Which entities this device's widgets show; 503 while HA is down. */
    val WATCH = Endpoint(Method.POST, "/napi/portal/watch", body = listOf("entity_ids", JETZT_FRAME, LAEUFT_FRAME)) // jetzt, laeuft: true asks for these frames

    /** The live stream: `card_state` frames, `gemeinsam` for the Homes account, `korrektur` and `karte` for the person's own contacts, `messung`, `jetzt`. */
    val EVENTS = Endpoint(
        Method.GET, "/napi/portal/events",
        reply = listOf(EventJson, CardJson, GemeinsamFrameJson, KorrekturFrameJson, KarteFrameJson, MessungFrameJson), accept = "text/event-stream",
        events = listOf(CARD_STATE, GEMEINSAM_FRAME, KORREKTUR_FRAME, KARTE_FRAME, MESSUNG_FRAME, JETZT_FRAME, VERSION_FRAME, LAEUFT_FRAME),
    )

    /**
     * Share → Homes, a photo (owner, 2026-11-02: „Foto machen und mit der Homes
     * App teilen“): multipart, the name, then the file; Homes puts it into the
     * share Paperless consumes. One file a request.
     */
    val UPLOAD = Endpoint(Method.POST, "/napi/upload", body = listOf("filename", "file"), reply = listOf(PhotoJson))

    /** Share → Homes: what the phone shared, kept as a note when a link is in it. */
    val MERKEN = Endpoint(Method.POST, "/napi/merken", body = listOf("text", GaesteJson.FRAGEN), reply = listOf(MerkenJson))

    // --- Daten sichern (#194, laib ADR 0029; Homes' side is homes#207) ---

    /** What reached the box per source, and the room left. */
    val SICHERUNG_STAND = Endpoint(Method.GET, "/napi/sicherung/stand", reply = listOf(StandJson))

    /** Which of these WhatsApp media Homes does not have yet: at most [FEHLEND_MAX] per call. */
    val SICHERUNG_FEHLEND = Endpoint(
        Method.POST, "/napi/sicherung/fehlend",
        body = listOf(QUELLE_FELD, "dateien"), reply = listOf(FehlendJson),
    )

    /** The most files one `fehlend` call asks about. */
    const val FEHLEND_MAX = 5000

    /**
     * Start a resumable upload, or resume the partial one of the same source, path, size and
     * mtime (`geaendert`, epoch ms): WhatsApp's msgstore keeps its name daily and can keep its size.
     */
    val SICHERUNG_UPLOADS = Endpoint(
        Method.POST, "/napi/sicherung/uploads",
        body = listOf(QUELLE_FELD, "pfad", "groesse", "geaendert"), reply = listOf(UploadJson),
    )

    /** How far an upload got: 204 with [UPLOAD_OFFSET], 404 when Homes does not know it. */
    val SICHERUNG_UPLOAD_STAND = Endpoint(
        Method.HEAD, "/napi/sicherung/uploads/{id}", replyHeaders = listOf(UPLOAD_OFFSET),
    )

    /** The next bytes of an upload, at [UPLOAD_OFFSET]: at most 16 MiB a request. */
    val SICHERUNG_UPLOAD_TEIL = Endpoint(
        Method.PATCH, "/napi/sicherung/uploads/{id}", reply = listOf(TeilJson), headers = listOf(UPLOAD_OFFSET),
    )

    /**
     * The person's archive Briefkasten as an age X25519 recipient: the
     * calls are encrypted to it on the phone before they go up as `quelle`
     * `sms` (laib ADR 0029). 404 with Homes' sentence when there is none.
     */
    val SICHERUNG_SCHLUESSEL = Endpoint(Method.GET, "/napi/sicherung/schluessel", reply = listOf(SchluesselJson))

    /** Sicherung zurückholen (homes#209): the newest backup per source the box keeps for a new phone. */
    val SICHERUNG_LETZTE = Endpoint(Method.GET, "/napi/sicherung/letzte", reply = listOf(LetzteJson))

    /**
     * One of those files from [RANGE] on: 206 with [CONTENT_RANGE] (200 when Homes
     * sends it whole), and its [ETAG]. A WhatsApp medium comes only while the
     * person's archive is open (423 with Homes' sentence).
     */
    val SICHERUNG_LETZTE_DATEI = Endpoint(
        Method.GET, "/napi/sicherung/letzte/{quelle}/{pfad...}",
        reply = listOf(LetzteDateiJson), headers = listOf(RANGE), replyHeaders = listOf(CONTENT_RANGE, ETAG),
    )

    /**
     * The phone's contacts into the person's own address book „Handy-Kontakte“
     * on the box: every card, each with a UID, as [VCARD]; Homes mirrors the set.
     */
    val KONTAKTE = Endpoint(Method.POST, "/napi/kontakte", reply = listOf(KontakteJson))

    /**
     * Daten erfragen (owner 2026-11-28; owner field test 2026-11-29): a shared or picked card's name, numbers and
     * addresses; Homes finds the contact in one's own contacts, then the household's book ([FragenJson.UID] the one
     * picked), or asks it all the same, and answers the link that asks its person to check and complete, with the
     * words to send.
     */
    val KONTAKT_FRAGEN = Endpoint(
        Method.POST, "/napi/kontakte/fragen", body = listOf("name", "telefon", "mail", "uid"), reply = listOf(FragenJson),
    )

    /** „Link schicken“ / „Kontaktdaten erfragen“: a one-time link to Homes' form, made only when tapped (no body). */
    val KONTAKT_EINLADEN = Endpoint(Method.POST, "/napi/kontakte/einladen", reply = listOf(EinladenJson))

    /** Kontakt austauschen: a session, its link for the other phone; `vorname` the name its page shows. */
    val TEILEN_NEU = Endpoint(Method.POST, "/napi/teilen", body = listOf(FragenJson.VORNAME), reply = listOf(TeilenNeuJson))

    /** What the session's page shows, all of it each time: a part left out or null is taken back. */
    val TEILEN_SETZEN = Endpoint(
        Method.PUT, "/napi/teilen/{id}", body = listOf(FragenJson.VORNAME, "karte", "wlan", "eintragen"), reply = listOf(TeilenOkJson),
    )

    /** Whether the page was opened and the form sent. */
    val TEILEN_STAND = Endpoint(Method.GET, TEILEN_SETZEN.path, reply = listOf(TeilenStandJson))

    /** „Beenden“: the page says it ended. */
    val TEILEN_ENDE = Endpoint(Method.DELETE, TEILEN_SETZEN.path, reply = listOf(TeilenOkJson))

    /** „In meine Kontakte“: the guest's answer taken, `ziel` the own contact it joins ("" a new one); `korrektur` as [KORREKTUREN]'s. */
    val TEILEN_UEBERNEHMEN = Endpoint(Method.POST, "/napi/teilen/{id}/uebernehmen", body = listOf("ziel"), reply = listOf(TeilenUebernehmenJson))

    /**
     * The Homes account (#206): the household's shared contacts, as [VCARD].
     * 304 when [IF_NONE_MATCH] names the state Homes has.
     */
    /** The accepted corrections of the person's own contacts, for the phone to write (owner 2026-11-07). */
    val KORREKTUREN = Endpoint(Method.GET, "/napi/kontakte/korrekturen", reply = listOf(KorrekturenJson))

    /**
     * What the phone wrote of one: `{geschrieben: [nr…], namen: [{nr, name}], karte}`; every other accepted change of it it
     * could not; a name 1:1 not written (`namen`): its row as the phone has it now; `karte`: the contact's card after the
     * run (homes Namen-Entwurf 2026-11-30).
     */
    val KORREKTUR_ERLEDIGT = Endpoint(
        Method.POST, "/napi/kontakte/korrekturen/{id}", body = listOf("geschrieben", "namen", KARTE_FELD), reply = listOf(KorrekturErledigtJson),
    )

    /** Before the phone writes correction `{id}` (owner 2026-12-01): the contact's card now; Homes answers what is still right to write. */
    val KORREKTUR_FRISCH = Endpoint(Method.POST, "/napi/kontakte/korrekturen/{id}/frisch", body = listOf(KARTE_FELD), reply = listOf(KorrekturFrischJson))

    /** One contact's card as the phone has it now, asked for by the stream's `karte` frame: into Homes' mirror. */
    val KARTE = Endpoint(Method.POST, "/napi/kontakte/karte", body = listOf(KARTE_FELD), reply = listOf(KorrekturErledigtJson))

    val GEMEINSAM_KONTAKTE = Endpoint(
        Method.GET, "/napi/gemeinsam/kontakte", query = listOf(SCHREIBBAR_QUERY), allowed = mapOf(SCHREIBBAR_QUERY to listOf("1")),
        reply = listOf(GemeinsamJson), headers = listOf(IF_NONE_MATCH), replyHeaders = listOf(ETAG),
    )

    /**
     * The Homes account: the household's shared calendars and the reminders,
     * as iCalendar, `text/calendar`, one VCALENDAR per calendar ([FeedIcal]); a month back and
     * a year ahead, series whole with their changed instances and alarms ([SCHREIBBAR_QUERY]).
     */
    val GEMEINSAM_KALENDER = Endpoint(
        Method.GET, "/napi/gemeinsam/kalender", query = listOf(SCHREIBBAR_QUERY), allowed = mapOf(SCHREIBBAR_QUERY to listOf("1")),
        reply = listOf(GemeinsamJson), headers = listOf(IF_NONE_MATCH), replyHeaders = listOf(ETAG),
    )

    /**
     * The Homes account, writable (owner, 2026-11-05): one appointment ([ICAL]) or card ([VCARD]) by its UID, new
     * ([IF_NONE_MATCH] `*`) or over its [FeedIcal.ETAG] ([IF_MATCH]); Homes' new [ETAG]. 412: Homes' version wins.
     */
    val GEMEINSAM_TERMIN = Endpoint(
        Method.PUT, "/napi/gemeinsam/kalender/{kalender}/{uid}", reply = listOf(GemeinsamJson),
        headers = listOf(IF_MATCH, IF_NONE_MATCH), replyHeaders = listOf(ETAG),
    )
    val GEMEINSAM_KARTE = Endpoint(
        Method.PUT, "/napi/gemeinsam/kontakte/{uid}", reply = listOf(GemeinsamJson),
        headers = listOf(IF_MATCH, IF_NONE_MATCH), replyHeaders = listOf(ETAG),
    )

    /** A delete from the Homes account, over its version: into Homes' Papierkorb (30 days). */
    val GEMEINSAM_TERMIN_WEG = Endpoint(
        Method.DELETE, "/napi/gemeinsam/kalender/{kalender}/{uid}", reply = listOf(GemeinsamJson), headers = listOf(IF_MATCH),
    )
    val GEMEINSAM_KARTE_WEG = Endpoint(Method.DELETE, "/napi/gemeinsam/kontakte/{uid}", reply = listOf(GemeinsamJson), headers = listOf(IF_MATCH))

    /** Standortverlauf: whether the person connected Reitti on Homes. */
    val STANDORT_STAND = Endpoint(Method.GET, "/napi/standort", reply = listOf(StandortStandJson))

    /**
     * Standortverlauf: a batch of points, `{punkte: [PunktJson]}`, which Homes
     * passes on to the person's Reitti.
     */
    val STANDORT = Endpoint(Method.POST, "/napi/standort", body = listOf("punkte"), reply = listOf(StandortJson))

    // --- Standortverlauf übernehmen (owner 2026-11-03): a history shared to the app ---

    /**
     * Start the upload of a shared history file ([name] as the phone has it,
     * its size in bytes), or resume the one of the same name and size: its id
     * and how much Homes has. While its import runs the offset is the size.
     */
    val STANDORT_IMPORT = Endpoint(
        Method.POST, "/napi/standort/import", body = listOf("name", "groesse"), reply = listOf(ImportJson),
    )

    /** How far the upload got: 204 with [UPLOAD_OFFSET], 404 when Homes does not know it. */
    val STANDORT_IMPORT_OFFSET = Endpoint(
        Method.HEAD, "/napi/standort/import/{id}", replyHeaders = listOf(UPLOAD_OFFSET),
    )

    /** The next bytes, at [UPLOAD_OFFSET]: at most 16 MiB a request; the last starts the import. */
    val STANDORT_IMPORT_TEIL = Endpoint(
        Method.PATCH, "/napi/standort/import/{id}", reply = listOf(TeilJson), headers = listOf(UPLOAD_OFFSET),
    )

    /** How far the import got, and at the end what came over or why not. */
    val STANDORT_IMPORT_STAND = Endpoint(Method.GET, "/napi/standort/import/{id}", reply = listOf(ImportStandJson))

    // --- what the box can do (homes ADR 0001) ---

    /**
     * The box's modules and what the app may offer; [ETAG] for next time,
     * 304 when [IF_NONE_MATCH] names it.
     */
    val KANN = Endpoint(
        Method.GET, "/napi/kann", reply = listOf(KannJson, ModulJson, AngebotJson, BereichJson, KannAppsJson),
        headers = listOf(IF_NONE_MATCH), replyHeaders = listOf(ETAG),
    )

    /** Start's sections in Homes' order, the web's and the app's (homes `modul.Start`). */
    val START = Endpoint(Method.GET, "/napi/start", reply = listOf(StartJson))

    /** What matters now for the device's person: the live notification's lines and the badge's number (owner 2026-12-07). */
    val JETZT = Endpoint(Method.GET, "/napi/jetzt", reply = listOf(LageJson))

    /** A wish for an off module, for the device's person: the module's entry with its new state. */
    val KANN_ANFORDERN = Endpoint(
        Method.POST, "/napi/kann/anfordern", body = listOf("modul"),
        reply = listOf(ModulJson, AngebotJson, AnfordernJson),
    )

    /** Songs and ZIPs shared to Homes' music, one `file` part each (the Hochladen job); up to 4 GB a file. */
    val MUSIK = Endpoint(Method.POST, "/napi/musik", body = listOf("file"), reply = listOf(MusikJson))

    /** The person's modules and setup tasks (owner 2026-11-04); `/apps` ticks those whose app the phone has. */
    val EINRICHTUNG = Endpoint(Method.GET, "/napi/einrichtung", reply = listOf(KannJson, EinrichtungJson, EinrichtungModulJson))
    val EINRICHTUNG_APPS = Endpoint(Method.POST, "/napi/einrichtung/apps", body = listOf("pakete"), reply = EINRICHTUNG.reply)

    // --- Auslöser (homes ADR 0004 §1): the phone reports, HA runs the automation ---

    /** An NFC tag touched (`art`, `tag`, to a tag that asks also `fuer`) or the charger (`art`, `zustand`, `ladeart`); Homes fires HA's event. */
    val AUSLOESER = Endpoint(
        Method.POST, "/napi/ausloeser", body = listOf("art", "tag", "zustand", "ladeart", "fuer"), reply = listOf(AusloeserJson, GemeldetJson),
    )

    /**
     * A tag named in HA's registry (§2): without `tag` a new id, with it that id named or renamed (the tag
     * itself is not written again); its id and the URI the phone writes onto a new one.
     */
    val AUSLOESER_TAG = Endpoint(
        Method.POST, "/napi/ausloeser/tag", body = listOf("name", "tag", "aktion"), reply = listOf(AusloeserJson, NeuerTagJson),
    )

    /** A tag removed from HA, name and id: automations that use it no longer run. */
    val AUSLOESER_TAG_WEG = Endpoint(Method.DELETE, "/napi/ausloeser/tag/{tag}", reply = listOf(AusloeserJson))

    /** HA's tags, each `{tag, name}`, and the names to offer, for the Auslöser screen. */
    val AUSLOESER_TAGS = Endpoint(
        Method.GET, "/napi/ausloeser/tags", reply = listOf(AusloeserJson, TagsJson),
    )

    // --- a tag's automations (homes ADR 0004 §8): the sentence first, then confirmed ---

    /** HA's automations by name, [q] a part of it, to link a tag to. */
    val AUTOMATIONEN = Endpoint(Method.GET, "/napi/automationen", query = listOf("q"), reply = listOf(AusloeserJson, AutomationenJson))

    /** The tag as one more trigger of an automation; Homes keeps the config before for „Lösen“. */
    val TAG_VERBINDEN = Endpoint(
        Method.POST, "/napi/ausloeser/tag/{tag}/verbinden", body = listOf(AUTOMATION, BESTAETIGT), reply = listOf(AusloeserJson, AenderungJson),
    )

    /** The tag out of an automation: its config before back. */
    val TAG_LOESEN = Endpoint(
        Method.POST, "/napi/ausloeser/tag/{tag}/loesen", body = listOf(AUTOMATION, BESTAETIGT), reply = listOf(AusloeserJson, AenderungJson),
    )

    /** A new automation for the tag, as one sentence, passed to the Bote. */
    val TAG_NEU = Endpoint(
        Method.POST, "/napi/ausloeser/tag/{tag}/neu", body = listOf(AenderungJson.SATZ, BESTAETIGT), reply = listOf(AusloeserJson, AenderungJson),
    )

    /** Where a wish stands that waits for an admin; polled while the Auslöser screen is open, never in the background. */
    val TAG_FREIGABE = Endpoint(Method.GET, "/napi/ausloeser/freigabe/{id}", reply = listOf(AusloeserJson, FreigabeJson))

    // --- Das Telefon misst für die Werkstatt (homes ADR 0006, owner 2026-12-03) ---

    /** What waits for this device: none expired, none another phone took. */
    val MESSUNGEN = Endpoint(Method.GET, "/napi/messen", reply = listOf(MessungenJson))

    /** The person's answer on this phone: the first phone to answer takes it; 409 when another did or it expired. */
    val MESSUNG_ANTWORT = Endpoint(Method.POST, "/napi/messen/{id}/antwort", body = listOf("erlaubt"), reply = listOf(MessungAntwortJson))

    /** The result, only from the phone that said yes: at most 16 KB; `daten` as homes ADR 0006 §2 names them per kind. */
    val MESSUNG_ERGEBNIS = Endpoint(
        Method.POST, "/napi/messen/{id}/ergebnis", body = listOf("ok", "zusammenfassung", "ms", "fehler", "daten"), reply = listOf(MessungAntwortJson),
    )

    // --- Aufträge (laib ADR 0038 §4): the Auftragsbrett, passed through by Homes for the admins ---

    /**
     * A card as the board says it (laib_auftrag, passed through by Homes' `internal/napi/auftraege.go`): the list's
     * `{karten: [{id, titel, stand, art, arbeiter, aktualisiert, kontext, modell, modell_name, brief, antwortet, jetzt, vor, grund, skills}]}`,
     * one card with its `verlauf`; `neu`'s `{id}`, `modell`'s effect `message`; any refusal `{fehler}` with a German
     * sentence (403 not an admin, 409 not in that state, 422 the board's own, 503 no board yet, 502 Laib away, 504 too slow).
     * `brief` is the card's brief while it has one (Besprechung, laib ADR 0038 amendment 2026-12-05), `antwortet` that
     * the box's household model is writing its answer in the Besprechung now, `vor` the cards ahead of a waiting one in its lane,
     * `grund` a failed card's (`blockiert`, the state „Fehler“) one sentence, said as it is (laib Ablauf L-158).
     */
    object AuftragJson {
        const val KARTEN = "karten"
        const val ID = "id"
        const val TITEL = MerkenJson.TITLE
        const val STAND = TeilenStandJson.STAND
        const val ART = "art"
        const val ARBEITER = "arbeiter"
        const val AKTUALISIERT = "aktualisiert"
        const val KONTEXT = "kontext"
        const val VERLAUF = "verlauf"
        const val MESSAGE = "message"
        const val MODELL = "modell"
        const val MODELL_NAME = "modell_name"
        const val BRIEF = "brief"
        const val ANTWORTET = "antwortet"
        const val JETZT = "jetzt"
        const val VOR = "vor"
        const val SKILL = "skill"
        const val RUHT = "ruht"
        const val GRUND = "grund"
        const val SKILLS = "skills" // the Werkstatt's „Anleitungen“ of this card: {gegeben: [title], geoeffnet: [title]} (laib Ablauf L-219)
        const val GEGEBEN = "gegeben"
        const val GEOEFFNET = "geoeffnet"
        const val FEHLER = StandJson.FEHLER
    }

    /**
     * A running card's one live line (laib Ablauf L-111, mdopp/homes#460): what its worker is doing now, as laib's
     * laib-kontext writes it before every tool call — the step, when it began, the run's steps so far, when the run began.
     */
    object JetztJson {
        const val TEXT = "text"
        const val SEIT = "seit"
        const val SCHRITTE = "schritte"
        const val LAUF_SEIT = "lauf_seit"
    }

    /**
     * A card's brief (the owner 2026-12-05, „Besprechung als Normalfall“): what the worker gets when he says „Los“ —
     * `{was, fertig_wenn, grenzen}`, kept by the household model in the Besprechung, changed by him.
     */
    object BriefJson {
        const val WAS = "was"
        const val FERTIG_WENN = "fertig_wenn"
        const val GRENZEN = "grenzen"
    }

    /**
     * The models a card may work on (laib ADR 0038, amendment 2026-12-05): `{modelle: [{id, name, label, zeile, fenster,
     * box}], hinweis}` — every model the box's llama lists, its own words, then Claude; the app lists none of its own.
     */
    object ModellJson {
        const val MODELLE = "modelle"
        const val ID = "id"
        const val NAME = "name"
        const val LABEL = "label"
        const val ZEILE = "zeile"
        const val FENSTER = KontextJson.FENSTER
        const val BOX = "box"
        const val HINWEIS = "hinweis"
        const val FEHLER = StandJson.FEHLER
    }

    /** A card's `kontext`: tokens used against the worker's window, and when Hermes compressed it. */
    object KontextJson {
        const val BENUTZT = "benutzt"
        const val FENSTER = "fenster"
        const val VERDICHTET_UM = "verdichtet_um"
    }

    /** One entry of a card's `verlauf`: who (`du`, `arbeiter`, `hausmodell`, `bote`, `laib`), when, the text, its files, its choices. */
    object VerlaufJson {
        const val ID = "id" // stable per entry (a comment's, a run's, a file's): the app draws and dedupes by it
        const val VON = "von"
        const val NAME = "name"
        const val ZEIT = "zeit"
        const val TEXT = "text"
        const val ANHAENGE = "anhaenge"
        const val WAHL = "wahl"
    }

    /** One attachment of an entry: `{id, name, typ, groesse}`; its bytes from [AUFTRAG_ANHANG]. */
    object AnhangJson {
        const val ID = "id"
        const val NAME = "name"
        const val TYP = "typ"
        const val GROESSE = DateiJson.GROESSE
    }

    /** The dictation's answer: `{text}`, or `{fehler}`. */
    object DiktatJson {
        const val TEXT = "text"
        const val FEHLER = StandJson.FEHLER
    }

    /** The values of a card's `stand`, `art` and `arbeiter`, as the board writes them. */
    object Brett {
        const val BESPRECHUNG = "besprechung"
        const val BEREIT = "bereit"
        const val LAEUFT = "laeuft"
        const val RUECKFRAGE = "rueckfrage"
        const val PRUEFUNG = "pruefung"
        const val FERTIG = IMPORT_FERTIG
        const val BLOCKIERT = "blockiert"
        const val ARCHIVIERT = "archiviert"
        const val AUFTRAG = "auftrag"
        const val QWEN = "qwen"
        const val CLAUDE = "claude"
        const val HAUSMODELL = "hausmodell"
    }

    /** The board's cards (only those, owner 2026-12-06: „Es bleibt getrennt.“); polled only while the screen is open. */
    val AUFTRAEGE = Endpoint(Method.GET, "/napi/auftraege", reply = listOf(AuftragJson, KontextJson, JetztJson, SkillMarkeJson))

    /** One card with its thread. */
    val AUFTRAG = Endpoint(Method.GET, "/napi/auftraege/{id}", reply = listOf(AuftragJson, KontextJson, JetztJson, VerlaufJson, AnhangJson, SkillMarkeJson))

    /** A new card from the admin: its title and his text; in the Besprechung, with `sofort` at work at once, with `still` (a share) without a line yet. */
    val AUFTRAG_NEU = Endpoint(Method.POST, "/napi/auftraege", body = listOf(AuftragJson.TITEL, "text", "sofort", "still"), reply = listOf(AuftragJson))

    /**
     * „Mit der Box besprechen“ from Laib's Inbox (laib#1429): the card that talks entry `inbox` through, filed by Homes
     * or the one filed before for it; its id.
     */
    val AUFTRAG_BESPRECHEN = Endpoint(Method.POST, "/napi/auftraege/besprechen", body = listOf("inbox"), reply = listOf(AuftragJson))

    /** „Los“: a card in the Besprechung goes to its worker, with its brief. */
    val AUFTRAG_LOS = Endpoint(Method.POST, "/napi/auftraege/{id}/los", reply = listOf(AuftragJson))

    /** „Anhalten“: a running, asking or waiting card back into the Besprechung, its worker stopped. */
    val AUFTRAG_ANHALTEN = Endpoint(Method.POST, "/napi/auftraege/{id}/anhalten", reply = listOf(AuftragJson))

    /** „Wegräumen“ (owner 2026-12-07): the card archived on the board, never deleted; it stays under „Erledigt“. */
    val AUFTRAG_WEGRAEUMEN = Endpoint(Method.DELETE, "/napi/auftraege/{id}", reply = listOf(AuftragJson))

    /** His brief, as he changed it; only in the Besprechung. */
    val AUFTRAG_BRIEF = Endpoint(
        Method.POST, "/napi/auftraege/{id}/brief", body = listOf(BriefJson.WAS, BriefJson.FERTIG_WENN, BriefJson.GRENZEN), reply = listOf(AuftragJson, BriefJson),
    )

    /** His message, or the choice button he tapped, onto the card. */
    val AUFTRAG_NACHRICHT = Endpoint(Method.POST, "/napi/auftraege/{id}/nachricht", body = listOf("text", "wahl"), reply = listOf(AuftragJson))

    /** A file onto the card (a photo, a screenshot, a sketch, any file), multipart, at most 25 MB. */
    val AUFTRAG_ANHAENGEN = Endpoint(Method.POST, "/napi/auftraege/{id}/anhang", body = listOf("datei"), reply = listOf(AuftragJson))

    /** A refusal of the attachment's bytes: only `{fehler}` (the bytes themselves are no JSON). */
    object AnhangFehlerJson {
        const val FEHLER = StandJson.FEHLER
    }

    /** One attachment's bytes, its type in `Content-Type`; a refusal `{fehler}`. */
    val AUFTRAG_ANHANG = Endpoint(Method.GET, "/napi/auftraege/{id}/anhang/{aid}", reply = listOf(AnhangFehlerJson))

    /** The models a card may work on, llama's list and Claude. */
    val AUFTRAG_MODELLE = Endpoint(Method.GET, "/napi/auftraege/modelle", reply = listOf(ModellJson))

    /** The card's model: one id of [AUFTRAG_MODELLE]; the answer says the effect. */
    val AUFTRAG_MODELL = Endpoint(Method.POST, "/napi/auftraege/{id}/modell", body = listOf(AuftragJson.MODELL), reply = listOf(AuftragJson))

    /** The dictation: a 16-bit mono PCM WAV to the box's Whisper, the words back; nothing kept. */
    val AUFTRAG_DIKTAT = Endpoint(Method.POST, "/napi/auftraege/diktat", reply = listOf(DiktatJson))

    /** The dictation's body type. */
    const val WAV = "audio/wav"

    /**
     * The skills on the Aufträge screen (laib ADR 0039 §6, owner 2026-12-06): `{skills: [{name, titel, beschreibung, art,
     * quelle, hand, ausloeser, kopf, werkzeuge, text, status, zuletzt, naechstes}]}`, Homes' words from Laib's list,
     * sorted; a card made from one carries `skill: {name, titel, probe}`. An edit, a trial or a new skill is a new card
     * (`{id}`); Homes decides nothing, the Inbox does. Any refusal `{fehler}`, a German sentence.
     */
    object SkillJson {
        const val SKILLS = "skills"
        const val NAME = "name"
        const val TITEL = AuftragJson.TITEL
        const val BESCHREIBUNG = "beschreibung"
        const val ART = AuftragJson.ART
        const val QUELLE = QUELLE_FELD
        const val HAND = "hand"
        const val AUSLOESER = "ausloeser"
        const val KOPF = "kopf"
        const val WERKZEUGE = "werkzeuge"
        const val TEXT = "text"
        const val STATUS = "status"
        const val ZULETZT = StandJson.ZULETZT
        const val NAECHSTES = "naechstes"
        const val FEHLER = StandJson.FEHLER
    }

    /** A card's `skill` (the card made from one): `{name, titel, probe}`; and the trial an edit links (`probe`, its id). */
    object SkillMarkeJson {
        const val NAME = SkillJson.NAME
        const val TITEL = AuftragJson.TITEL
        const val PROBE = "probe"
    }

    /** What Bearbeiten, Ausprobieren and Neuer Skill answer: the new card's `{id}`, or `{fehler}`. */
    object SkillKarteJson {
        const val ID = AuftragJson.ID
        const val FEHLER = StandJson.FEHLER
    }

    /** `quelle`: where a backup comes from in its body, where a skill comes from (laib | box) in its reply. */
    private const val QUELLE_FELD = "quelle"

    /** A skill's `status` while Laib does not run it. */
    const val SKILL_RUHT = "ruht"

    /** A skill's `art`, in the order the list groups them. */
    object SkillArt {
        const val PFLICHT = "pflicht"
        const val GRUNDSATZ = "grundsatz"
        const val WISSEN = "wissen"
    }

    /** Every skill the box knows, Laib's, the box's and the Werkstatt's guide skills; asked when the Skills tab shows. */
    val SKILLS = Endpoint(Method.GET, "/napi/skills", reply = listOf(SkillJson))

    /** „Bearbeiten“: a card „Skill bearbeiten: …“ with the skill's text; `probe` links the trial it comes from. */
    val SKILL_BEARBEITEN = Endpoint(Method.POST, "/napi/skills/{name}/bearbeiten", body = listOf(SkillMarkeJson.PROBE), reply = listOf(SkillKarteJson))

    /** „Ausprobieren“: a card „Probe: …“ with the skill loaded, marked as a trial. */
    val SKILL_AUSPROBIEREN = Endpoint(Method.POST, "/napi/skills/{name}/ausprobieren", reply = listOf(SkillKarteJson))

    /** „Neuer Skill“: a card for the guided interview, ending in one proposal. */
    val SKILL_NEU = Endpoint(Method.POST, "/napi/skills/neu", reply = listOf(SkillKarteJson))

    /**
     * Sprechen on the start screen (the owner's field test 2026-12-06: the tile listens at once, no page of its own):
     * `{antwort, wahl?, hinweis?}` — the assistant's reply as Markdown, the choices its last line offered, and
     * Homes' line when the reply broke off; a refusal `{fehler}`, a German sentence.
     */
    object SprechenJson {
        const val ANTWORT = "antwort"
        const val WAHL = VerlaufJson.WAHL
        const val HINWEIS = "hinweis"
        const val ERLEDIGT = "erledigt"
        const val FEHLER = StandJson.FEHLER

        /** Asked to switch while not at home: Homes' page where that goes (homes ADR 0009). */
        const val SEITE = "seite"

        /** A turn to follow instead (202): its id and `stand`, [SprechenZugJson]'s first two. */
        const val ZUG = SprechenZugJson.ZUG
        const val STAND = SprechenZugJson.STAND
    }

    /** The tile's recording (16 kHz mono WAV, held in memory only) to the box's speech-to-text: `{text}` or `{fehler}`. */
    val SPRECHEN_HOEREN = Endpoint(Method.POST, "/napi/sprechen/hoeren", reply = listOf(DiktatJson))

    /**
     * A followed turn (owner 2026-12-07, 23:40: „Aber auch eine gewisse Transparenz zum User hilft.“): `{zug, stand}`
     * at the start (202), then `{zug, stand, sekunden, schritt, jetzt?, zuletzt?, lang?}` and at the end
     * [SprechenJson]'s fields or `{fehler}`; [ZugStand] its values.
     */
    object SprechenZugJson {
        const val ZUG = "zug"
        const val STAND = ImportStandJson.STAND
        const val SEKUNDEN = "sekunden"
        const val SCHRITT = "schritt"
        const val JETZT = "jetzt"
        const val ZULETZT = StandJson.ZULETZT
        const val LANG = "lang"

        /** The end's fields, as [SprechenJson] (never `erledigt`: Home Assistant's answers are not followed). */
        const val ANTWORT = SprechenJson.ANTWORT
        const val WAHL = SprechenJson.WAHL
        const val HINWEIS = SprechenJson.HINWEIS
        const val FEHLER = SprechenJson.FEHLER
        const val SEITE = SprechenJson.SEITE
    }

    /** The values of a followed turn's `stand`. */
    object ZugStand {
        const val LAEUFT = Brett.LAEUFT
        const val FERTIG = IMPORT_FERTIG
        const val FEHLER = StandJson.FEHLER
    }

    /** One sentence to the box's assistant as this person: HA's reply at once, or a followed turn's id ([SPRECHEN_ZUG]). */
    val SPRECHEN = Endpoint(Method.POST, "/napi/sprechen", body = listOf("text", "verfolgen"), reply = listOf(SprechenJson))

    /** Where a followed turn is: its steps, then its answer; kept an hour on Homes, the asker's only. */
    val SPRECHEN_ZUG = Endpoint(Method.GET, "/napi/sprechen/zug/{id}", reply = listOf(SprechenZugJson))

    /** This phone's own account on the box's network drive (owner 2026-12-22; docs/CONTRACT.md (t)); [GRUND] `draussen`: not at home. */
    object LaufwerkJson {
        const val SERVER = "server"
        const val BENUTZER = "benutzer"
        const val PASSWORT = "passwort"
        const val GRUND = ModulJson.GRUND
        const val FEHLER = StandJson.FEHLER
    }

    /** A value of [LaufwerkJson.GRUND]. */
    const val DRAUSSEN = "draussen"

    /** Makes the account, or gives it a new password; at home or over the VPN only. */
    val LAUFWERK = Endpoint(Method.POST, "/napi/netzlaufwerk", reply = listOf(LaufwerkJson))

    /** The person's phones that may switch from outside with a finger (homes ADR 0009 §8), and whether this one is at home, where it is switched on. */
    object UnterwegsJson {
        const val DAHEIM = "daheim"
        const val GERAETE = "geraete"
        const val ID = "id"
        const val NAME = "name"
        const val SEIT = "seit"
        const val DIESES = "dieses"
        const val FEHLER = StandJson.FEHLER
    }
    val UNTERWEGS = Endpoint(Method.GET, "/napi/unterwegs", reply = listOf(UnterwegsJson))

    /** This phone's two public keys, at home only; or [UnterwegsJson.ID] of one that is locked, from anywhere. */
    val UNTERWEGS_TUN = Endpoint(Method.POST, "/napi/unterwegs", body = listOf("kurz", "jedes", "aus"), reply = listOf(UnterwegsJson))

    /** The shopping list and the other lists the person may see (owner 2026-12-24; docs/CONTRACT.md (v)). */
    object EinkaufJson {
        const val LISTEN = "listen"
        const val REZEPTE = "rezepte"
        const val ID = "id"
        const val NAME = "name"
        const val MEINE = "meine"
        const val ZEILEN = "zeilen"
        const val TEXT = "text"
        const val HERKUNFT = "herkunft"
        const val ERLEDIGT = EinrichtungModulJson.ERLEDIGT
        const val GESAGT = "gesagt" // Homes understands a recording for the list ([EINKAUF_GESAGT])
    }

    /** The lines of what was said; the phone puts them on the list. */
    object EinkaufGesagtJson {
        const val ZEILEN = EinkaufJson.ZEILEN
    }

    /** What came of each change sent, by its `id`. */
    object EinkaufGetanJson {
        const val GETAN = "getan"
        const val ABGELEHNT = "abgelehnt"
        const val FEHLER = StandJson.FEHLER
    }

    /** A change's own keys, beside `id`, `text` and `herkunft` of [EinkaufJson]. */
    object EinkaufWunsch {
        const val AENDERUNGEN = "aenderungen"
        const val LISTE = "liste"
        const val WAS = "was"
        const val ZEILE = ModellJson.ZEILE
    }

    /** Every list with its lines, so the phone has them all without a net. */
    val EINKAUF = Endpoint(Method.GET, "/napi/einkauf", reply = listOf(EinkaufJson))

    /** The changes made on the phone, in order; Homes does each once, however often it is sent. */
    val EINKAUF_AENDERN = Endpoint(Method.POST, "/napi/einkauf", body = listOf(EinkaufWunsch.AENDERUNGEN), reply = listOf(EinkaufJson, EinkaufGetanJson))

    /** A recording (as [SPRECHEN_HOEREN]'s) for the list `liste` to its lines, as the household writes them (owner 2026-12-28). */
    val EINKAUF_GESAGT = Endpoint(Method.POST, "/napi/einkauf/gesagt", query = listOf(EinkaufWunsch.LISTE), reply = listOf(EinkaufGesagtJson))

    /** The household's recipes with their ingredients (owner 2026-12-24; docs/CONTRACT.md (v)); [PFAD] is a recipe's page. */
    object RezeptJson {
        const val REZEPTE = EinkaufJson.REZEPTE
        const val TITEL = ModulJson.TITEL
        const val PORTIONEN = "portionen"
        const val ZUTATEN = "zutaten"
        const val PFAD = "pfad"
        const val FEHLER = StandJson.FEHLER
    }

    /** The same on a display, with its steps instead of its page. */
    object AnzeigeRezeptJson {
        const val REZEPTE = RezeptJson.REZEPTE
        const val TITEL = RezeptJson.TITEL
        const val PORTIONEN = RezeptJson.PORTIONEN
        const val ZUTATEN = RezeptJson.ZUTATEN
        const val SCHRITTE = JetztJson.SCHRITTE
        const val FEHLER = StandJson.FEHLER
    }

    val REZEPTE = Endpoint(Method.GET, "/napi/rezepte", reply = listOf(RezeptJson))

    /** What „Hören“ and „Sehen“ share (owner 2026-12-24; docs/CONTRACT.md (w)): titled rows, what was done, why not. */
    object BlattJson {
        const val ZEILEN = EinkaufJson.ZEILEN
        const val TITEL = ModulJson.TITEL
        const val TEXT = "text"
        const val SATZ = "satz"
        const val FEHLER = StandJson.FEHLER
    }

    /** The files ([STAND] wartet, nicht or fertig; [LOESCHEN]: this person may), how music gets in. */
    object MusikSeiteJson {
        const val DAZU = "dazu"
        const val NAME = "name"
        const val STAND = ImportStandJson.STAND
        const val LAUF = "lauf"
        const val LOESCHEN = "loeschen"
    }

    object MusikDateiJson {
        const val ZURUECK = "zurueck" // the id that brings a deleted file back
    }

    /** The words in them: where a file stands, what is done with it (`tun`). */
    object MusikWort {
        const val WARTET = TeilenEingangStand.WARTET
        const val NICHT = "nicht"
        const val NOCHMAL = "nochmal"
        const val LOESCHEN = MusikSeiteJson.LOESCHEN
        const val ZURUECKHOLEN = "zurueckholen"
    }

    /** The one wish list, music, films and books ([ARTEN]); [STUMM]: a part of it did not answer. */
    object WunschJson {
        const val WUENSCHE = "wuensche"
        const val ARTEN = "arten"
        const val ID = "id"
        const val LISTE = EinkaufWunsch.LISTE
        const val PFAD = "pfad"
        const val STUMM = GesehenJson.STUMM
    }

    object WunschWort {
        const val MUSIK = "Musik"
        const val MUSIKLISTE = "liste-musik"
        const val BUCH = "Buch"
        const val DAZU = "dazu"
        const val HAKEN = "haken"
        const val OFFEN = TeilenWlan.OFFEN
    }

    val WUENSCHE = Endpoint(
        Method.POST, "/napi/wuensche", body = listOf("tun", ModulJson.TITEL, "art", WunschJson.LISTE, WunschJson.ID), reply = listOf(BlattJson, WunschJson),
    )

    val MUSIK_SEITE = Endpoint(Method.GET, "/napi/musik", reply = listOf(BlattJson, MusikSeiteJson, WunschJson))

    /** One file the box did not take: again, deleted, or brought back. */
    val MUSIK_DATEI = Endpoint(
        Method.POST, "/napi/musik/datei", body = listOf("tun", MusikSeiteJson.LAUF, MusikSeiteJson.NAME, "id"),
        reply = listOf(BlattJson, MusikSeiteJson, MusikDateiJson),
    )

    /** A card a service ([STUMM]: it did not answer). */
    object GesehenJson {
        const val KARTEN = "karten"
        const val STUMM = "stumm"
    }

    /** What the device's person watched and listened to last; never anybody else's. */
    val GESEHEN = Endpoint(Method.GET, "/napi/gesehen", reply = listOf(BlattJson, GesehenJson, WunschJson))

    /** „Für dich“: the parts, each row's buttons; one with [LINK] opens it, one with [TUN] goes back, after its [FRAGE]. */
    object FuerDichJson {
        const val KARTEN = GesehenJson.KARTEN
        const val STUMM = GesehenJson.STUMM
        const val ZU = "zu"
        const val MEHR = "mehr"
        const val KNOEPFE = "knoepfe"
        const val WORT = "wort"
        const val HAUPT = "haupt"
        const val FRAGE = "frage"
        const val LINK = "link"
        const val TUN = "tun"
        const val ID = "id"
        const val NAME = "name"
        const val WARTET = TeilenEingangStand.WARTET
    }

    val FUER_DICH = Endpoint(Method.GET, "/napi/fuer-dich", reply = listOf(BlattJson, FuerDichJson))
    val FUER_DICH_TUN = Endpoint(Method.POST, "/napi/fuer-dich", body = listOf(FuerDichJson.TUN, FuerDichJson.ID, FuerDichJson.NAME), reply = listOf(BlattJson, FuerDichJson))

    /** What a button of an asking page asks for and sends ([MIT] with the [FELDER] filled in), or which page it opens. */
    object FrageJson {
        const val ART = "art"
        const val NAME = FuerDichJson.NAME
        const val SEITE = SprechenJson.SEITE
        const val MIT = "mit"
        const val FELDER = "felder"
        const val WORT = FuerDichJson.WORT
        const val WERT = "wert"
        const val WAHL = "wahl"
        const val AN = "an"
        const val VIELE = "viele"
        const val FREI = "frei"
        const val HINWEIS = SprechenJson.HINWEIS
        const val LAEUFT = Brett.LAEUFT
        const val RUECK = "rueck"

        /** On a part: the ways something is added; one button under the thumb has them. */
        const val DAZU = "dazu"
        const val ZURUECK = "zurueck"
        const val BILDER = "bilder"
    }

    /** Those pages, by [FrageJson.ART]; a group or somebody of Familie by its name too. */
    object FrageSeite {
        const val AUFRAEUMEN = "aufraeumen"
        const val GRUPPEN = "gruppen"
        const val WER = "wer-ist-wer"
        const val GESICHTER = "gesichter"
        const val TELEFONBUCH = "telefonbuch"
        const val SCANS = "scans"
        const val FAMILIE = "familie"
    }

    val SEITE = Endpoint(Method.GET, "/napi/seite", query = listOf(FrageJson.ART, FrageJson.NAME), reply = listOf(BlattJson, FuerDichJson, FrageJson))
    val SEITE_TUN = Endpoint(Method.POST, "/napi/seite", body = listOf(FrageJson.ART, FrageJson.NAME, FrageJson.MIT), reply = listOf(BlattJson, FuerDichJson, FrageJson))

    /** The lists of Einkauf as such: made ([ListenTun]), deleted, brought back (owner 2026-12-27, instead of Homes' page). */
    object ListenTun {
        const val NEU = "neu"
        const val WERT = "wert"
        const val MICH = "mich"
        const val HAUSHALT = "haushalt"
    }

    val LISTEN = Endpoint(Method.GET, "/napi/listen", reply = listOf(BlattJson, FuerDichJson))
    val LISTEN_TUN = Endpoint(Method.POST, "/napi/listen", body = listOf(FuerDichJson.TUN, FuerDichJson.NAME, ListenTun.WERT), reply = listOf(BlattJson, FuerDichJson))

    /** One music wish by its id: how far it is, its steps, where it is to be had. */
    val WUNSCH = Endpoint(Method.GET, "/napi/wunsch", query = listOf(FuerDichJson.NAME), reply = listOf(BlattJson, FuerDichJson))
    val WUNSCH_TUN = Endpoint(Method.POST, "/napi/wunsch", body = listOf(FuerDichJson.TUN, FuerDichJson.NAME), reply = listOf(BlattJson, FuerDichJson))

    /** „Musik für dich“: the person's mix, the bands to choose from, and those to find ([BAND]: the one asked for). */
    object MixJson {
        const val GEFRAGT = "gefragt"
        const val AN = "an"
        const val LIEDER = "lieder"
        const val WANN = "wann"
        const val BANDS = "bands"
        const val VORSCHLAEGE = "vorschlaege"
        const val VERLAUF = "verlauf"
        const val BAND = "band"
        const val ID = "id"
        const val NAME = "name"
        const val BILD = "bild"
        const val MAG = "mag"
        const val DA = "da"
        const val WUNSCH = "wunsch"
        const val NEUHEITEN = "neuheiten"
        const val CHARTS = "charts"
        const val TEXT = BlattJson.TEXT
        const val SATZ = BlattJson.SATZ
        const val FEHLER = BlattJson.FEHLER
    }

    /** What `POST /napi/mix` does. */
    object MixWort {
        const val BAND = "band"
        const val MEHR = "mehr"
        const val SUCHEN = "suchen"
        const val MISCHEN = "mischen"
        const val AUS = "aus"
        const val JA = "ja"
        const val NEIN = "nein"
        const val WUNSCH = MixJson.WUNSCH
        const val VERLAUF = MixJson.VERLAUF
        const val VERGESSEN = "vergessen"
    }

    val MIX = Endpoint(Method.GET, "/napi/mix", query = listOf(MixJson.ID), reply = listOf(MixJson))
    val MIX_TUN = Endpoint(Method.POST, "/napi/mix", body = listOf(FuerDichJson.TUN, MixJson.NAME, MixJson.ID, MixJson.LIEDER), reply = listOf(MixJson))
    val MIX_BILD = Endpoint(Method.GET, "/napi/mix/bild", query = listOf("i"))

    /** „Einladen“ (homes ADR 0007 §8): the invitations as [FuerDichJson]'s parts, what the form offers, a new [FuerDichJson.LINK] once. */
    object GaesteJson {
        const val RAEUME = RaeumeJson.RAEUME
        const val DINGE = "dinge"

        /** What GET /napi/anzeigen says, beside the guests ([AnzeigenJson]). */
        const val DISPLAYS = "displays"
        const val EINLADUNGEN = "einladungen"
        const val FRAGEN = "fragen"
        const val DARF = "darf"
        const val DABEI = "dabei"
        const val VORBEI = "vorbei"
        const val WERT = "wert"
        const val FELD = "feld"
    }

    /** What a new one says ([NEU] as `tun`): the ticked, each under its field, and the last day. */
    object GastNeu {
        const val NEU = "neu"
        const val NEUER = "neuer"
        const val BEENDEN = "beenden"
        const val RAUM = "raum"
        const val GERAET = "geraet"
        const val MUSIK = "musik"
        const val LISTE = EinkaufWunsch.LISTE
        const val BIS = "bis"
    }

    val GAESTE = Endpoint(Method.GET, "/napi/gaeste", reply = listOf(BlattJson, FuerDichJson, GaesteJson))
    val GAESTE_TUN = Endpoint(
        Method.POST, "/napi/gaeste",
        body = listOf(FuerDichJson.TUN, FuerDichJson.NAME, GastNeu.RAUM, GastNeu.GERAET, GastNeu.MUSIK, GastNeu.LISTE, GastNeu.BIS),
        reply = listOf(BlattJson, FuerDichJson, GaesteJson),
    )

    /** The household's displays (homes#637, `internal/pages/anzeige_app.go`): what one shows, and what an admin's phone says of them. */
    object AnzeigeJson {
        const val RAUM = GastNeu.RAUM
        const val RAEUME = RaeumeJson.RAEUME
        const val HEUTE = "heute"
        const val MORGEN = "morgen"
        const val EINKAUF = KannKey.EINKAUF
        const val LAEUFT = Brett.LAEUFT
        const val STROM = "strom"
        const val WETTER = "wetter"
        const val DRINNEN = "drinnen"
        const val GRAD = "grad"
        const val ART = NotizJson.ART
        const val WORT = "wort"
        const val AN = "an"
        const val TIMER = "timer"
        const val JEMAND = "jemand"
        const val LICHT = "licht"
        const val APP = "app"
        const val BILD = "bild"
        const val STUMM = FuerDichJson.STUMM
        const val TEXT = BlattJson.TEXT
        const val WANN = "wann"
        const val FARBE = "farbe"
        const val ID = FuerDichJson.ID
        const val TITEL = ModulJson.TITEL
        const val VON = "von"
        const val SPIELT = "spielt"
        const val HIER = "hier"
        const val VOR = "vor"
        const val LAUT = "laut"
        const val WARTET = TeilenEingangStand.WARTET
        const val FILM = "film"
        const val SONNE = "sonne"
        const val HAUS = "haus"
        const val NETZ = "netz"
        const val AKKU = "akku"
        const val NAME = FuerDichJson.NAME
        const val REST = "rest"
        const val STEHT = "steht"
        const val STIMME = "stimme"
        const val SENDER = AnzeigeHoerenJson.SENDER
        const val BOX = AnzeigeHoerenJson.BOX
        const val STUFE = "stufe"
        const val STOPPT = "stoppt"
        const val FOLGE = "folge"
        const val ZEIGEN = "zeigen"
        const val WAS = "was"
        const val GERAETE = UnterwegsJson.GERAETE
        const val FEHLER = StandJson.FEHLER
    }

    /** What a display does, beside its [AnzeigeJson.ID] and [AnzeigeJson.NAME]. */
    object AnzeigeTat {
        const val SEKUNDEN = "sekunden"
        const val PROZENT = "prozent"
        const val X = "x"
        const val Y = "y"
    }

    /** The stations a display's room can hear on [BOX], its speaker, each with [ID] and [TEXT]. */
    object AnzeigeHoerenJson {
        const val BOX = KinderJson.BOX
        const val BOXEN = KinderJson.BOXEN
        const val LISTEN = EinkaufJson.LISTEN
        const val DINGE = KinderJson.DINGE
        const val SENDER = SenderJson.SENDER
        const val STUMM = AnzeigeJson.STUMM
        const val ID = AnzeigeJson.ID
        const val TEXT = AnzeigeJson.TEXT
        const val FEHLER = AnzeigeJson.FEHLER
    }

    /** What plays in parts, a book's chapters or a playlist's songs: [ART] says which, [AN] which one is on, [LANG] seconds. */
    object AnzeigeFolgeJson {
        const val ART = AnzeigeJson.ART
        const val AN = AnzeigeJson.AN
        const val ZEILEN = BlattJson.ZEILEN
        const val ID = AnzeigeJson.ID
        const val TEXT = AnzeigeJson.TEXT
        const val VON = AnzeigeJson.VON
        const val LANG = "lang"
        const val STUMM = AnzeigeJson.STUMM
        const val FEHLER = AnzeigeJson.FEHLER
    }

    /** The outlook: today and tomorrow by the hour, then the days that follow. */
    object AnzeigeWetterJson {
        const val HEUTE = AnzeigeJson.HEUTE
        const val MORGEN = AnzeigeJson.MORGEN
        const val TAGE = "tage"
        const val WANN = AnzeigeJson.WANN
        const val ART = AnzeigeJson.ART
        const val GRAD = AnzeigeJson.GRAD
        const val REGEN = "regen"
        const val NAME = AnzeigeJson.NAME
        const val VON = AnzeigeJson.VON
        const val BIS = ZertifikateJson.BIS
        const val STUMM = AnzeigeJson.STUMM
        const val FEHLER = AnzeigeJson.FEHLER
    }

    /** How far the household is: another number, and a display asks its page. */
    object AnzeigeWartenJson {
        const val STAND = MusikSeiteJson.STAND
        const val FEHLER = AnzeigeJson.FEHLER
    }

    /** What was bought before and is not on the list, words, most often first. */
    object AnzeigeVorratJson {
        const val VORRAT = "vorrat"
        const val FEHLER = AnzeigeJson.FEHLER
    }

    /** The key of a tablet let in, once. */
    object AnzeigeKeyJson {
        const val TOKEN = "token"
        const val FEHLER = AnzeigeJson.FEHLER
    }

    object AnzeigenJson {
        const val ANZEIGEN = "anzeigen"
        const val MODELLE = "modelle"
        const val WORAN = "woran"
        const val GEHT = "geht"
        const val WORT = FuerDichJson.WORT
        const val SATZ = BlattJson.SATZ
        const val PC = "pc"
        const val ID = AnzeigeJson.ID
        const val NAME = AnzeigeJson.NAME
        const val RAUM = AnzeigeJson.RAUM
        const val RAEUME = AnzeigeJson.RAEUME
        const val STIMMEN = "stimmen"
        const val DOSEN = "dosen"
        const val DOSE = "dose"
        const val FRAGEN = GaesteJson.FRAGEN
        const val VORSICHT = "vorsicht"
        const val LEUTE = MitbewohnerJson.LEUTE
        const val TEXT = AnzeigeJson.TEXT
        const val GEHOERT = "gehoert"
        const val WEM = "wem"
        const val SEITE = LageJson.SEITE
        const val ZAHL = "zahl"
        const val AKKU = AnzeigeJson.AKKU
        const val FEHLER = AnzeigeJson.FEHLER
    }

    /** A display as a child's player (homes#647): what a parent chose, and what there is to choose from. */
    object KinderJson {
        const val KINDER = "kinder"
        const val AUSWAHL = "auswahl"
        const val BOX = "box"
        const val BOXEN = "boxen"
        const val LAUT = "laut"
        const val DINGE = "dinge"
        const val UNTER = "unter"
        const val GRUPPE = "gruppe"
        const val REIHE = "reihe"
        const val ART = NotizJson.ART
        const val TITEL = BlattJson.TITEL
        const val STUMM = AnzeigeJson.STUMM
    }

    private val ANZEIGE_TAT = listOf(FuerDichJson.TUN, AnzeigeJson.ID, AnzeigeJson.NAME, AnzeigeTat.SEKUNDEN, AnzeigeTat.PROZENT)
    val ANZEIGE_KOPPELN = Endpoint(Method.POST, "/napi/anzeige/koppeln", body = listOf("code"), reply = listOf(AnzeigeKeyJson))
    val ANZEIGE = Endpoint(Method.GET, "/napi/anzeige", reply = listOf(AnzeigeJson))
    val ANZEIGE_TUN = Endpoint(Method.POST, "/napi/anzeige", body = ANZEIGE_TAT, reply = listOf(AnzeigeJson))
    val ANZEIGE_REZEPTE = Endpoint(Method.GET, "/napi/anzeige/rezepte", reply = listOf(AnzeigeRezeptJson))
    val ANZEIGE_HOEREN = Endpoint(Method.GET, "/napi/anzeige/hoeren", reply = listOf(AnzeigeHoerenJson))
    val ANZEIGE_VORRAT = Endpoint(Method.GET, "/napi/anzeige/vorrat", reply = listOf(AnzeigeVorratJson))
    val ANZEIGE_FOLGE = Endpoint(Method.GET, "/napi/anzeige/folge", reply = listOf(AnzeigeFolgeJson))
    val ANZEIGE_WETTER = Endpoint(Method.GET, "/napi/anzeige/wetter", reply = listOf(AnzeigeWetterJson))
    val ANZEIGE_WARTEN = Endpoint(Method.GET, "/napi/anzeige/warten", query = listOf(AnzeigeWartenJson.STAND), reply = listOf(AnzeigeWartenJson))
    val ANZEIGE_COVER = Endpoint(Method.GET, "/napi/anzeige/cover")
    val ANZEIGE_BILD = Endpoint(Method.GET, "/napi/anzeige/bild.png")
    val ANZEIGE_TIPP = Endpoint(Method.POST, "/napi/anzeige/tipp", body = listOf(AnzeigeTat.X, AnzeigeTat.Y))
    val ANZEIGEN = Endpoint(Method.GET, "/napi/anzeigen", reply = listOf(AnzeigenJson))
    val ANZEIGEN_TUN = Endpoint(Method.POST, "/napi/anzeigen", body = listOf(FuerDichJson.TUN, AnzeigeJson.ID, AnzeigeJson.NAME, KinderJson.KINDER), reply = listOf(AnzeigenJson, KinderJson))

    /** The devices that open Immich from anywhere (homes ADR 0013); [LINK] and [PASSWORT] are a new one's, said once. */
    object ZertifikateJson {
        const val GERAETE = "geraete"
        const val ID = AnzeigeJson.ID
        const val NAME = AnzeigeJson.NAME
        const val BIS = "bis"
        const val GESEHEN = "gesehen"
        const val WARTET = TeilenEingangStand.WARTET
        const val ADRESSE = DokumenteJson.ADRESSE
        const val LINK = "link"
        const val PASSWORT = "passwort"
    }

    val ZERTIFIKATE = Endpoint(Method.GET, "/napi/zertifikate", reply = listOf(ZertifikateJson))
    val ZERTIFIKATE_TUN = Endpoint(Method.POST, "/napi/zertifikate", body = listOf(FuerDichJson.TUN, AnzeigeJson.ID, AnzeigeJson.NAME), reply = listOf(ZertifikateJson))

    /** Who lives here (owner 2026-12-29); of [BEENDEN], [WARTET] and [WARUM] a person has one. */
    object MitbewohnerJson {
        const val LEUTE = "leute"
        const val LOGIN = "login"
        const val NAME = AnzeigeJson.NAME
        const val TITEL = BlattJson.TITEL
        const val TEXT = BlattJson.TEXT
        const val ZEILEN = LeuteJson.ZEILEN
        const val BEENDEN = "beenden"
        const val WARTET = TeilenEingangStand.WARTET
        const val WARUM = "warum"
        const val STUMM = AnzeigeJson.STUMM
        const val INBOX = "inbox"

        /** Familie or Kind with its rooms, `{kind, raeume}` (homes ADR 0015); an admin has none. Beside the people: all rooms. */
        const val KIND = "kind"
        const val RAEUME = RaeumeJson.RAEUME
    }

    /** What the end of an access asks first: what goes, what stays. */
    object BeendenJson {
        const val WORT = FuerDichJson.WORT
        const val FRAGE = FuerDichJson.FRAGE
        const val WEG = NotizJson.WEG
        const val BLEIBT = "bleibt"
        const val DAZU = MusikSeiteJson.DAZU
    }

    val MITBEWOHNER = Endpoint(Method.GET, "/napi/mitbewohner", reply = listOf(MitbewohnerJson, BeendenJson))
    val MITBEWOHNER_ENDE = Endpoint(Method.POST, "/napi/mitbewohner", body = listOf(MitbewohnerJson.LOGIN), reply = listOf(MitbewohnerJson, BeendenJson))

    /** What Notizen, Dokumente and Energie say alike (owner 2026-12-26): [HINWEIS] why there is nothing, [SUCHE] what was looked for. */
    object SeiteJson {
        const val TITEL = BlattJson.TITEL
        const val TEXT = BlattJson.TEXT
        const val HINWEIS = ModellJson.HINWEIS
    }

    /** The household's notes (homes `internal/pages/notizen_app.go`): the list, or one of them. */
    object NotizJson {
        const val NOTIZEN = "notizen"
        const val SUCHE = "suche"
        const val HINWEIS = SeiteJson.HINWEIS
        const val SATZ = BlattJson.SATZ
        const val ZUTATEN = RezeptJson.ZUTATEN
        const val NAME = ModulJson.NAME
        const val ART = "art"
        const val HTML = "html"
        const val STAND = ImportStandJson.STAND
        const val QUELLE = "quelle"
        const val FEST = "fest"
        const val REZEPT = ART_REZEPT
        const val KORB = "korb"
        const val TAGS = "tags"
        const val WEG = "weg"
    }

    /** What is done with one: its [NEU], [SPEICHERN], [LOESCHEN] or [HOLEN] as `tun`. */
    object NotizTun {
        const val NEU = "neu"
        const val SPEICHERN = "speichern"
        const val LOESCHEN = MusikSeiteJson.LOESCHEN
        const val HOLEN = "zurueckholen"
    }

    val NOTIZEN_LISTE = Endpoint(Method.GET, "/napi/notizen", query = listOf("q"), reply = listOf(SeiteJson, NotizJson))
    val NOTIZ = Endpoint(Method.GET, NOTIZEN_LISTE.path, query = listOf(NotizJson.NAME), reply = listOf(SeiteJson, NotizJson))
    val NOTIZ_TUN = Endpoint(
        Method.POST, NOTIZEN_LISTE.path, body = listOf(FuerDichJson.TUN, NotizJson.NAME, BlattJson.TITEL, BlattJson.TEXT, NotizJson.STAND, NotizJson.TAGS, FuerDichJson.ID),
        reply = listOf(SeiteJson, NotizJson),
    )

    /** Kontakte (owner 2026-12-26, homes `internal/pages/kontakte_app.go`): the house's, one's own, an admin's guests, each with all that is known. */
    object LeuteJson {
        const val TEILE = "teile"
        const val TITEL = BlattJson.TITEL
        const val HINWEIS = SeiteJson.HINWEIS
        const val KONTAKTE = KontakteJson.KONTAKTE
        const val FRAGEN = "fragen"
        const val GAESTE = KannKey.GAESTE
        const val UID = FragenJson.UID
        const val NAME = NotizJson.NAME
        const val TEXT = BlattJson.TEXT
        const val ZEILEN = BlattJson.ZEILEN
        const val ART = NotizJson.ART
        const val WERT = GaesteJson.WERT
        const val GRUPPEN = "gruppen"
        const val KNOEPFE = FuerDichJson.KNOEPFE
        const val ANTWORT = "antwort"
        const val HINWEISE = "hinweise"
        const val NR = "nr"
        const val VORHER = "vorher"
        const val BILD = "bild"
        const val AN = "an"
        const val WEGE = "wege"
        const val FEHLT = "fehlt"
        const val SEITE = FrageJson.SEITE
    }

    /** What a button on somebody's page does: a group ([GRUPPE_DAZU], [GRUPPE_WEG]), or an answer's own `tun` with what is ticked. */
    object LeuteTun {
        const val TUN = FuerDichJson.TUN
        const val NAME = NotizJson.NAME
        const val WERT = GaesteJson.WERT
        const val NIMM = "nimm"
        const val GRUPPE_DAZU = "gruppe-dazu"
        const val GRUPPE_WEG = "gruppe-weg"
    }
    val KONTAKTE_LISTE = Endpoint(Method.GET, "/napi/kontakte", reply = listOf(LeuteJson))
    val KONTAKTE_TUN = Endpoint(
        Method.POST, "/napi/kontakte/tun", body = listOf(LeuteTun.TUN, LeuteTun.NAME, LeuteTun.WERT, LeuteTun.NIMM), reply = listOf(LeuteJson, BlattJson),
    )

    /** The documents, what narrows them, the scanner (owner 2026-12-26, homes `internal/pages/dokumente_app.go`). */
    object DokumenteJson {
        const val DOKUMENTE = "dokumente"
        const val SUCHE = NotizJson.SUCHE
        const val SATZ = BlattJson.SATZ
        const val LINK = FuerDichJson.LINK
        const val WORT = FuerDichJson.WORT
        const val TUN = FuerDichJson.TUN
        const val TEILE = "teile"
        const val WAHL = "wahl"
        const val FELD = GaesteJson.FELD
        const val WERT = GaesteJson.WERT
        const val ABLEGEN = "ablegen"
        const val SCAN = "scan"
        const val LAEUFT = Brett.LAEUFT
        const val EINS = "eins"
        const val TUT = "tut"
        const val SEIT = "seit"
        const val WEGE = LeuteJson.WEGE
        const val SEITE = FrageJson.SEITE
        const val MAIL = "mail"
        const val ADRESSE = "adresse"
    }

    /** What the scanner is told: [START] as `tun`, for [MICH] alone, the stack as [DokumenteJson.EINS]. */
    object ScanTun {
        const val START = "start"
        const val MICH = "mich"
    }

    val DOKUMENTE = Endpoint(
        Method.GET, "/napi/dokumente", query = listOf("q", "bereich", "typ", "person", "nur", DokumenteJson.TUT, DokumenteJson.SEIT),
        reply = listOf(SeiteJson, DokumenteJson),
    )
    val DOKUMENTE_TUN = Endpoint(
        Method.POST, "/napi/dokumente", body = listOf(FuerDichJson.TUN, "fuer", "wie"), reply = listOf(SeiteJson, DokumenteJson),
    )

    /** The house's power (owner 2026-12-26, homes `internal/pages/energie_app.go`): now, a span's bars, what they compare to. */
    object EnergieJson {
        const val JETZT = AuftragJson.JETZT
        const val ZEITRAUM = "zeitraum"
        const val SUMME = "summe"
        const val GESTERN = "gestern"
        const val BALKEN = "balken"
        const val GEGEN = "gegen"
        const val ZEILEN = BlattJson.ZEILEN
        const val KNOTEN = "knoten"
        const val ID = FuerDichJson.ID
        const val ZAHL = "zahl"
        const val WATT = "watt"
        const val VOLL = "voll"
        const val NACHT = "nacht"
        const val EIGEN = FragenWo.EIGEN
        const val KURZ = "kurz"
        const val WOHER = "woher"
        const val DINGE = GaesteJson.DINGE
        const val KWH = "kwh"
        const val GESCHAETZT = "geschaetzt"
        const val VORJAHR = "vorjahr"
        const val VORJAHR_REST = "vorjahr_rest"
        const val HEUTE = "heute"
        const val JAHR = "jahr"
        const val IST = "ist"
        const val REST = "rest"
        const val GUT = "gut"
        const val HAUS = "haus"
        const val SOLAR = "solar"
        const val BEZUG = "bezug"
        const val EINSP = "einsp"
        const val GELADEN = "geladen"
        const val NETZ = "netz"
        const val AKKU = "akku"
    }

    val ENERGIE = Endpoint(Method.GET, "/napi/energie", query = listOf(EnergieJson.ZEITRAUM), allowed = mapOf(EnergieJson.ZEITRAUM to listOf("tag", "woche", "monat", "jahr")), reply = listOf(SeiteJson, EnergieJson))

    /** „Alle Geräte“: the rooms with the favourites' cards, each with its [STERN]; [LICHTER] lamps are on. */
    object RaeumeJson {
        const val LICHTER = "lichter"
        const val RAEUME = "raeume"
        const val ROOM = AddableJson.ROOM
        const val CARDS = AddableJson.CARDS
        const val STERN = "stern"
    }

    /** What „Alle Geräte“ asks for: [LICHT_AUS], or [STERN] with the device and whether it is [AN] the start screen. */
    object RaeumeTunJson {
        const val TUN = "tun"
        const val LICHT_AUS = "licht_aus"
        const val STERN = RaeumeJson.STERN
        const val ENTITY_ID = AddableJson.ENTITY_ID
        const val AN = "an"
    }

    val GERAETE = Endpoint(Method.GET, "/napi/geraete", reply = listOf(RaeumeJson, CardJson))
    val GERAETE_TUN = Endpoint(Method.POST, "/napi/geraete", body = listOf(RaeumeTunJson.TUN, RaeumeTunJson.ENTITY_ID, RaeumeTunJson.AN), reply = listOf(RaeumeJson))

    /** The device's person's own Discogs: connected as whom, and [WEITER], where the browser goes to say yes. */
    object DiscogsJson {
        const val VERBUNDEN = "verbunden"
        const val NAME = "name"
        const val SEIT = "seit"
        const val WEITER = "weiter"
    }

    object DiscogsWort {
        const val VERBINDEN = "verbinden"
        const val TRENNEN = "trennen"
    }

    /** What a record's barcode, number or photo found; each pressing is added only when the person says it is the one. */
    object PlatteJson {
        const val NOTIZEN = "notizen"
        const val GELESEN = "gelesen"
        const val TREFFER = "treffer"
        const val RELEASE = "release"
        const val NAME = "name"
        const val KUENSTLER = "kuenstler"
        const val GRUND = "grund"
        const val TITEL = BlattJson.TITEL
        const val TEXT = BlattJson.TEXT
        const val FEHLER = BlattJson.FEHLER
    }

    /** What was done, or why not, as a sentence. */
    object SatzJson {
        const val SATZ = BlattJson.SATZ
        const val FEHLER = BlattJson.FEHLER
    }

    val DISCOGS = Endpoint(Method.GET, "/napi/discogs", reply = listOf(SatzJson, DiscogsJson))
    val DISCOGS_TUN = Endpoint(Method.POST, "/napi/discogs", body = listOf("tun"), reply = DISCOGS.reply)

    /** A form: the barcode, the catalogue number or photos; reading a photo takes up to a minute and a half. */
    val PLATTE = Endpoint(Method.POST, "/napi/platte", body = listOf("barcode", "katalognummer", "foto"), reply = listOf(PlatteJson))
    val PLATTE_DAZU = Endpoint(Method.POST, "/napi/platte/dazu", body = listOf(PlatteJson.RELEASE, PlatteJson.KUENSTLER, BlattJson.TITEL), reply = listOf(SatzJson))
    val PLATTE_BILD = Endpoint(Method.GET, "/napi/platte/bild", query = listOf("r"))

    // --- the player: podcasts and audiobooks (owner 2026-12-24; docs/CONTRACT.md (x)) ---

    /** Where the person stopped, in an episode ([FEED], [FOLGE]) or a book ([BUCH]): seconds over the whole, and when. */
    object StelleJson {
        const val STELLE = "stelle"
        const val FEED = "feed"
        const val FOLGE = "folge"
        const val BUCH = "buch"
        const val SEKUNDEN = SprechenZugJson.SEKUNDEN
        const val DAUER = "dauer"
        const val FERTIG = TeilJson.FERTIG
        const val AM = "am_ms"
        const val FEHLER = StandJson.FEHLER
    }

    /** `GET /napi/hoeren/podcasts`: the subscriptions, and the [StelleJson]s of their episodes. */
    object HoerenPodcastsJson {
        const val PODCASTS = "podcasts"
        const val STELLEN = "stellen"
        const val FEED = StelleJson.FEED
        const val FOLGE = StelleJson.FOLGE
        const val TITEL = MerkenJson.TITLE
    }

    /** What came of a subscription, in Homes' words. */
    object HoerenSatzJson {
        const val SATZ = "satz"
        const val FEHLER = StandJson.FEHLER
    }

    /** A book of the box, its length in seconds; in the list with its [STELLE]. */
    object HoerbuchJson {
        const val ID = "id"
        const val TITEL = HoerenPodcastsJson.TITEL
        const val AUTOR = "autor"
        const val DAUER = StelleJson.DAUER

        /** When it came to the box. */
        const val DAZU = "dazu_ms"
    }

    /** `GET /napi/hoeren/buecher`: [HoerbuchJson]s. */
    object HoerbuecherJson {
        const val BUECHER = "buecher"
        const val STELLE = StelleJson.STELLE
    }

    /** `GET /napi/hoeren/buecher/{id}`: the book's audio files in order. */
    object HoerbuchDateienJson {
        const val DATEIEN = StandJson.DATEIEN
        const val ID = HoerbuchJson.ID
        const val DAUER = StelleJson.DAUER
        const val GROESSE = "groesse"
        const val KAPITEL = "kapitel"
    }

    /** The house's radio stations; [STROM]: the secure address, absent when only a speaker can play it; [TEXT]: what it plays, from where; [WEB]: its website; [DA] of one found: in the list already. */
    object SenderJson {
        const val SENDER = "sender"
        const val URL = "url"
        const val NAME = "name"
        const val BILD = "bild"
        const val STROM = "strom"
        const val TEXT = "text"
        const val WEB = "web"
        const val DA = "da"
        const val FEHLER = StandJson.FEHLER
    }

    /** The speakers at home that take an address. */
    object LautsprecherJson {
        const val LAUTSPRECHER = "lautsprecher"
        const val ENTITY_ID = "entity_id"
        const val NAME = "name"

        /** It left the network seconds ago; Homes waits for it when something is to play there. */
        const val WEG = "weg"

        /** Google shows on every phone itself what plays there. */
        const val GOOGLE = "google"
        const val FEHLER = StandJson.FEHLER
    }

    /** What came of an episode on a speaker: whether it went to the position. */
    object SprungJson {
        const val SPRUNG = "sprung"
        const val FEHLER = StandJson.FEHLER
    }

    /** Back from the speaker: how far it was; absent when it does not say. */
    object GeholtJson {
        const val SEKUNDEN = StelleJson.SEKUNDEN
        const val FEHLER = StandJson.FEHLER
    }

    /** How an episode stands on a speaker; [SEKUNDEN] and [LAUT] (0 to 1) absent when it does not say or cannot. */
    object DortJson {
        const val DA = "da"
        const val SPIELT = "spielt"
        const val SPRINGT = "springt"
        const val SEKUNDEN = StelleJson.SEKUNDEN
        const val LAUT = "laut"

        /** Seconds until its sleep timer stops it; -1: at the end of the song or chapter. */
        const val SCHLAF = "schlaf"
        const val FEHLER = StandJson.FEHLER
    }

    /** The party for guests: whether it is open, when it ends by itself (seconds since 1970; absent: never), what a guest's camera opens. */
    object PartyJson {
        const val AN = "an"
        const val BIS = "bis"
        const val LINK = "link"
        const val FEHLER = StandJson.FEHLER
    }

    /** [SprungJson.SPRUNG]: the speaker went to the position; it did not. Anything else: it does not say. */
    const val SPRUNG_JA = "ja"
    const val SPRUNG_NEIN = "nein"

    /** The person's podcasts and where they stopped in episodes. */
    val HOEREN_PODCASTS = Endpoint(Method.GET, "/napi/hoeren/podcasts", reply = listOf(HoerenPodcastsJson))
    val HOEREN_ABONNIEREN = Endpoint(Method.POST, "/napi/hoeren/podcasts", body = listOf("link"), reply = listOf(HoerenSatzJson))

    /** A podcast found by its name ([TREFFER]); [BILD] goes into [HOEREN_FUND_BILD], [DA]: subscribed already. */
    object PodcastFundJson {
        const val TREFFER = "treffer"
        const val FEED = StelleJson.FEED
        const val TITEL = GeraetJson.TITEL
        const val VON = "von"
        const val BILD = "bild"
        const val FOLGEN = "folgen"
        const val ZULETZT = StandJson.ZULETZT
        const val DA = "da"
        const val FEHLER = StandJson.FEHLER
    }

    val HOEREN_PODCAST_SUCHE = Endpoint(Method.GET, "/napi/hoeren/podcasts/suche", query = listOf("q"), reply = listOf(PodcastFundJson))
    val HOEREN_FUND_BILD = Endpoint(Method.GET, "/napi/hoeren/podcasts/bild", query = listOf("i"))
    val HOEREN_BEENDEN = Endpoint(Method.POST, "/napi/hoeren/podcasts/beenden", body = listOf(StelleJson.FEED), reply = listOf(HoerenSatzJson))

    /** Where the person stopped, in an episode (`feed`, `folge`) or a book (`buch`): the later one stands and is answered. */
    val HOEREN_STELLE = Endpoint(
        Method.POST, "/napi/hoeren/stelle",
        body = listOf(
            StelleJson.FEED, StelleJson.FOLGE, StelleJson.BUCH, HoerenPodcastsJson.TITEL,
            StelleJson.SEKUNDEN, StelleJson.DAUER, StelleJson.FERTIG, StelleJson.AM,
        ), reply = listOf(StelleJson),
    )
    val HOEREN_BUECHER = Endpoint(Method.GET, "/napi/hoeren/buecher", reply = listOf(HoerbuecherJson, HoerbuchJson))
    val HOEREN_BUCH = Endpoint(Method.GET, "/napi/hoeren/buecher/{id}", reply = listOf(HoerbuchJson, HoerbuchDateienJson))

    /** A book's cover, a JPEG; 404 without one. */
    val HOEREN_BILD = Endpoint(Method.GET, "/napi/hoeren/buecher/{id}/bild")

    /** A book's audio file, a part of it by [RANGE]: the player and the download read it, media3 sends the header. */
    val HOEREN_DATEI = Endpoint(Method.GET, "/napi/hoeren/buecher/{id}/datei/{datei}", headers = listOf(RANGE))

    /** The house's radio stations, found, added and taken out for everybody (homes#575); 404 where Homes has no folder for them. */
    /** Who a band or an author is, what a station plays; nothing known: none of it (owner 2026-12-28, homes#639). */
    object UeberJson {
        const val TEXT = "text"
        const val VON = "von"
        const val LINK = "link"
    }

    /** One of the three. */
    val HOEREN_UEBER = Endpoint(Method.GET, "/napi/hoeren/ueber", query = listOf("band", "autor", "sender"), reply = listOf(UeberJson))

    val HOEREN_RADIO = Endpoint(Method.GET, "/napi/hoeren/radio", reply = listOf(SenderJson))
    val HOEREN_RADIO_SUCHE = Endpoint(Method.GET, "/napi/hoeren/radio/suche", query = listOf("q"), reply = listOf(SenderJson))
    val HOEREN_RADIO_DAZU = Endpoint(Method.POST, "/napi/hoeren/radio", body = listOf(SenderJson.URL, SenderJson.NAME, SenderJson.BILD, SenderJson.TEXT), reply = listOf(HoerenSatzJson))
    val HOEREN_RADIO_WEG = Endpoint(Method.POST, "/napi/hoeren/radio/weg", body = listOf(SenderJson.URL), reply = listOf(HoerenSatzJson))

    /** The speakers at home, an episode on one from a position, and back to the phone. */
    val HOEREN_LAUTSPRECHER = Endpoint(Method.GET, "/napi/hoeren/lautsprecher", reply = listOf(LautsprecherJson))
    val HOEREN_AUF = Endpoint(Method.POST, "/napi/hoeren/lautsprecher", body = listOf("entity_id", "url", StelleJson.SEKUNDEN, LiedJson.TITEL, LiedJson.VON, SenderJson.BILD), reply = listOf(SprungJson))
    val HOEREN_HOLEN = Endpoint(Method.POST, "/napi/hoeren/lautsprecher/holen", body = listOf("entity_id", "url"), reply = listOf(GeholtJson))
    val HOEREN_STEUERN = Endpoint(Method.POST, "/napi/hoeren/lautsprecher/steuern", body = listOf("entity_id", "url", "was", "wert"), reply = listOf(DortJson))

    /** What plays on the speakers at home, the same for every phone of the household ([KannKey.LAEUFT], owner 2026-12-28), and one song of a room's list. */
    object LaeuftJson {
        const val RAEUME = GeraetJson.RAEUME
        const val ENTITY_ID = LautsprecherJson.ENTITY_ID
        const val NAME = SenderJson.NAME
        const val GOOGLE = LautsprecherJson.GOOGLE
        const val ART = GeraetJson.ART
        const val TITEL = LiedJson.TITEL
        const val VON = LiedJson.VON
        const val BILD = SenderJson.BILD
        const val WER = "wer"
        const val SPIELT = DortJson.SPIELT
        const val SPRINGT = DortJson.SPRINGT
        const val SEKUNDEN = DortJson.SEKUNDEN
        const val DAUER = StelleJson.DAUER
        const val LAUT = DortJson.LAUT
        const val SCHLAF = DortJson.SCHLAF

        /** When somebody last laid something on through Homes, in ms. */
        const val SEIT = "seit"

        /** It has a list everybody may change; [UMZUG]: it can go on in another room. */
        const val LISTE = LageJson.LISTE
        const val UMZUG = "umzug"
        const val FEHLER = StandJson.FEHLER
    }

    /** `GET`/`POST /napi/hoeren/laeuft/liste`: a room's songs, the one at [STELLE] plays; [WER] added it. */
    object HauslisteJson {
        const val STELLE = StelleJson.STELLE
        const val LIEDER = SammlungJson.LIEDER
        const val ID = LiedJson.ID
        const val TITEL = LiedJson.TITEL
        const val VON = LiedJson.VON
        const val DAUER = StelleJson.DAUER
        const val WER = LaeuftJson.WER
        const val FEHLER = StandJson.FEHLER
    }

    val HOEREN_LAEUFT = Endpoint(Method.GET, "/napi/hoeren/laeuft", reply = listOf(LaeuftJson))
    val HOEREN_LAEUFT_TUN = Endpoint(Method.POST, "/napi/hoeren/laeuft", body = listOf("entity_id", "was", "wert"))
    val HOEREN_UMZIEHEN = Endpoint(Method.POST, "/napi/hoeren/laeuft/umziehen", body = listOf("entity_id", "nach"))
    val HOEREN_LISTE = Endpoint(Method.GET, "/napi/hoeren/laeuft/liste", query = listOf("entity_id"), reply = listOf(HauslisteJson))
    val HOEREN_LISTE_TUN = Endpoint(Method.POST, "/napi/hoeren/laeuft/liste", body = listOf("entity_id", "was", LiedJson.ID, "um", SammlungJson.LIEDER), reply = listOf(HauslisteJson))

    /** The party for guests on Music Assistant, an admin's at home ([KannKey.PARTY]). */
    val HOEREN_PARTY = Endpoint(Method.GET, "/napi/hoeren/party", reply = listOf(PartyJson))
    val HOEREN_PARTY_TUN = Endpoint(Method.POST, "/napi/hoeren/party", body = listOf(PartyJson.AN), reply = listOf(PartyJson))

    // --- the household's music in the player (owner 2026-12-25, homes ADR 0001 §17) ---

    /** `GET /napi/hoeren/musik`: everything the person may hear; [MIX] is „Dein Mix“ among the playlists. */
    object SammlungJson {
        const val LIEDER = "lieder"
        const val HERZ_ALBEN = "herz_alben"
        const val PLAYLISTS = "playlists"
        const val NAME = "name"
        const val EIGEN = "eigen"
        const val MIX = "mix"
    }

    object LiedJson {
        const val ID = "id"
        const val TITEL = ModulJson.TITEL
        const val VON = "von"
        const val BAND = "band"
        const val ALBUM = "album"
        const val ALBUM_ID = "album_id"
        const val BAND_ID = "band_id"
        const val CD = "cd"
        const val NR = "nr"
        const val JAHR = "jahr"
        const val GENRE = "genre"
        const val DAUER = "dauer"
        const val DAZU = "dazu_ms"
        const val MAL = "mal"
        const val ZULETZT = "zuletzt_ms"
        const val HERZ = "herz"

        /** By how much to change it to be as loud as the others. */
        const val DB = "db"
    }

    /** A song's loudness over its length, 0 to 100. */
    object WelleJson {
        const val WELLE = "welle"
    }

    /** A song's words, a line each; [AB], in seconds, where it is known. */
    object TextJson {
        const val ZEILEN = LageJson.ZEILEN
        const val AB = "ab"
        const val TEXT = "text"
    }

    /** One play that is counted later: which song and when. */
    object GehoertJson {
        const val ID = LiedJson.ID
        const val AM = "am_ms"
    }

    object GenommenJson {
        const val GENOMMEN = "genommen"
    }

    /** What is changed on a playlist of the person's own. */
    object PlaylistWort {
        const val NEU = "neu"
        const val DAZU = "dazu"
        const val RAUS = "raus"
        const val SCHIEBEN = "schieben"
        const val NENNEN = "nennen"
        const val WEG = "weg"
    }

    object PlaylistJson {
        const val ID = LiedJson.ID
    }

    /** How the music stands on a speaker, with the song's words. */
    object MusikDortJson {
        const val DA = DortJson.DA
        const val SPIELT = DortJson.SPIELT
        const val SPRINGT = DortJson.SPRINGT
        const val SEKUNDEN = DortJson.SEKUNDEN
        const val LAUT = DortJson.LAUT
        const val SCHLAF = DortJson.SCHLAF
        const val TITEL = LiedJson.TITEL
        const val VON = LiedJson.VON
    }

    /** The whole collection; 304 while it is as [IF_NONE_MATCH] names it, 409 for somebody Jellyfin does not know. */
    val SAMMLUNG = Endpoint(
        Method.GET, "/napi/hoeren/musik", reply = listOf(SammlungJson, LiedJson), headers = listOf(IF_NONE_MATCH), replyHeaders = listOf(ETAG),
    )

    /** A song's file (media3 sends [RANGE]); `klein`: an MP3 for a metered net. */
    val MUSIK_LIED = Endpoint(Method.GET, "/napi/hoeren/musik/lied/{id}", query = listOf("klein"), allowed = mapOf("klein" to listOf("1")), headers = listOf(RANGE))
    val MUSIK_BILD = Endpoint(Method.GET, "/napi/hoeren/musik/bild/{id}")
    val MUSIK_WELLE = Endpoint(Method.GET, "/napi/hoeren/musik/welle/{id}", reply = listOf(WelleJson))
    val MUSIK_TEXT = Endpoint(Method.GET, "/napi/hoeren/musik/text/{id}", reply = listOf(TextJson))

    /** Songs that go with one, itself first. */
    val MUSIK_AUS_LIED = Endpoint(Method.GET, "/napi/hoeren/musik/mix/{id}")
    val MUSIK_HERZ = Endpoint(Method.POST, "/napi/hoeren/musik/herz", body = listOf(LiedJson.ID, "an"))
    val MUSIK_GEHOERT = Endpoint(Method.POST, "/napi/hoeren/musik/gehoert", body = listOf(SammlungJson.LIEDER), reply = listOf(GenommenJson))
    val MUSIK_NICHT = Endpoint(Method.POST, "/napi/hoeren/musik/nicht", body = listOf(LiedJson.ID))
    val MUSIK_PLAYLIST = Endpoint(
        Method.POST, "/napi/hoeren/musik/playlist", body = listOf("was", PlaylistJson.ID, SammlungJson.NAME, "lied", SammlungJson.LIEDER, "nach"), reply = listOf(PlaylistJson),
    )
    val MUSIK_BOXEN = Endpoint(Method.GET, "/napi/hoeren/musik/lautsprecher", reply = listOf(LautsprecherJson))
    val MUSIK_AUF = Endpoint(Method.POST, "/napi/hoeren/musik/lautsprecher", body = listOf("entity_id", SammlungJson.LIEDER, StelleJson.SEKUNDEN), reply = listOf(MusikDortJson))
    val MUSIK_STEUERN = Endpoint(Method.POST, "/napi/hoeren/musik/lautsprecher/steuern", body = listOf("entity_id", "was", "wert"), reply = listOf(MusikDortJson))
}
