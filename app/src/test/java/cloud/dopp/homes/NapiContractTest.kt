package cloud.dopp.homes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * The app calls Homes the way Homes answers (#176, laib ADR 0022: Homes' /napi
 * is the app's API).
 *
 * `data/Napi.kt` declares every call as data — method, path, the query
 * parameters and body fields it sends, the reply keys it reads — and the
 * client builds its requests from that data alone. This test holds the data
 * to [HOMES], a copy of what Homes' handlers read and send, each row naming the
 * Homes file and lines it was copied from (mdopp/homes at 8c1251e). When Homes
 * changes a handler, the row changes with it, in the same breath.
 *
 * The rows of Daten sichern (`/napi/sicherung/…`, #194) are copied from
 * Homes' PR for homes#207 (mdopp/homes#208 at ad8c269, not merged yet): when it
 * merges, the commit above moves on and the lines are checked again. The
 * archive key and the contacts (laib ADR 0029) are copied from mdopp/homes
 * main at 7c88b6c (the merge of homes#210); Standortverlauf from main at
 * 145ec05 (the merge of homes#212). The favorites and the energy totals'
 * `today` (owner, 2026-11-02) from mdopp/homes#213 at a709b9f. A module's
 * `ziel` and `stand` of `/napi/einrichtung` from mdopp/homes#310 at 9a8d1f3.
 *
 * The declarations are read by reflection: every static field of `Napi` is
 * looked at, so a path declared outside an endpoint is caught too. The
 * sources are read as text for what reflection cannot see: that no other file
 * spells a path, a key or the auth header by hand, and which pages the app
 * opens in the browser.
 */
class NapiContractTest {

    /** What one Homes handler reads and sends. [query] maps a parameter to its closed set of values, or null for any. */
    class Route(
        val method: String,
        val path: String,
        val at: String,
        val query: Map<String, Set<String>?> = emptyMap(),
        val body: Set<String> = emptySet(),
        val required: Set<String> = emptySet(),
        val sends: Set<String> = emptySet(),
        val accept: String? = null,
        val events: List<String> = emptyList(),
        val headers: Set<String> = emptySet(),
    ) {
        override fun toString() = "$method $path ($at)"
    }

    companion object {
        /**
         * A card: internal/napi/home.go:113-136, its control attributes home.go:33-35. Its words (the
         * alignment of 2026-12-06, mdopp/homes#450, main at 001c223): `worte` home.go:143-154 puts `text`, `wort`
         * and `achtung` from internal/geraetewort in the request's language on every card (`state` :172-199,
         * `favorites` :206-244, `active` :248-283; the stream's `card_state` per listener language live.go:478-499,
         * the language live.go:169); a printer's own `withText` home.go:160-169. A colour lamp's
         * `color_temp_kelvin` (owner 2026-12-09, its sheet's chips; mdopp/homes#480): controlAttrs home.go:33.
         */
        val CARD = setOf(
            "entity_id", "name", "domain", "state", "page", "text", "wort", "achtung", "device_class", "unit", "updated_at_ms",
            "supported_features", "brightness", "color_temp", "color_temp_kelvin", "rgb_color", "color_mode", "supported_color_modes",
            "current_position", "temperature", "current_temperature", "hvac_action", "target_temp_step", "min_temp",
            "max_temp", "hvac_modes", "volume_level", "media_title", "media_artist",
            // a robot vacuum's "sauger" (owner 2026-12-15, mdopp/homes#498, main at ee57f6d): saugerKurz geraet.go:44-59,
            // put on the card by mitSauger geraet.go:62-70 in state home.go:195, favorites home.go:249, the stream live.go:390
            // the tile's "knoepfe" (owner 2026-12-16, mdopp/homes#504): saugerKurz geraet.go:61-63, sauger.Knoepfe
            "sauger", "tippen", "knoepfe", "batterie", "flaeche", "flaeche_einheit",
            // a silent robot (owner 2026-12-17, mdopp/homes#511, main at c7135d1): saugerKurz geraet.go:73-87, sauger.Stumm and StummAb
            "gemeldet_ms", "stumm_ab_ms", "stumm",
        )

        /**
         * What the board's laib_auftrag answers hold (laib ADR 0038 §4, the contract's „The door for Homes“), passed
         * through by Homes as they are: a card, its kontext, its verlauf with anhaenge and wahl, neu's id,
         * arbeiter's message, and any refusal's fehler; a running card's `jetzt` {text, seit, schritte, lauf_seit}
         * (internal/brett/karte.go `Jetzt`, mdopp/homes#460, main at 93ccd1e); a waiting card's `vor`, the cards ahead
         * of it in its lane (internal/brett/karte.go `Karte.Vor`, sent by internal/napi/auftraege.go liste and zeige; mdopp/homes#470, main at f528542);
         * a failed card's `grund` (internal/brett/karte.go `Karte.Grund`, laib Ablauf L-158);
         * `ruht`, a standing card that asks nothing (`Karte.Ruht`, mdopp/homes#556);
         * `skills` {gegeben, geoeffnet}, titles (internal/brett/karte.go `Skills`, mdopp/homes#559).
         */
        val BRETT = setOf(
            "karten", "id", "titel", "stand", "art", "arbeiter", "aktualisiert", "kontext", "modell", "modell_name", "verlauf", "message", "fehler",
            "benutzt", "fenster", "verdichtet_um", "von", "name", "zeit", "text", "anhaenge", "wahl", "typ", "groesse",
            "brief", "antwortet", "was", "fertig_wenn", "grenzen", "geweckt", "jetzt", "seit", "schritte", "lauf_seit", "skill", "probe", "vor",
            "grund", "ruht", "skills", "gegeben", "geoeffnet",
        )

        /** What GET /napi/skills sends per skill (laib ADR 0039 §6), and any refusal's fehler. */
        val SKILL = setOf(
            "skills", "name", "titel", "beschreibung", "art", "quelle", "hand", "ausloeser", "kopf", "werkzeuge", "text", "status",
            "zuletzt", "naechstes", "fehler",
        )

        /** One module of `/napi/kann`: `modul.KannEins`, internal/modul/modul.go:234-248, `Angebot` :41-47, `Wunsch` :181-184. */
        val KANN_MODUL = setOf(
            "name", "titel", "an", "backend", "standard", "warum", "grund", "bietet", "admins", "spur_id", "spur",
            "wunsch", "stand", "seit", "anfordern", "widgets", "teilen", "konto", "sicherung", "mehr",
        )

        /**
         * One area of `/napi/kann`'s `bereiche` (homes ADR 0001 §13, owner 2026-12-06): `modul.BereichJSON`,
         * internal/modul/bereich.go:91-100, sent at internal/napi/kann.go:44, the field modul.go:303 (mdopp/homes#451, #453; main at a285351).
         */
        val KANN_BEREICH = setOf("id", "name", "icon", "modul", "ort", "pfad", "app", "nur_telefon")

        /**
         * `/napi/einrichtung`'s answer: `einrichten.Antwort`, `NapiModul`, `NapiApp`, `NapiAufgabe` and the ziele's keys;
         * for the start screen (homes-android#290, mdopp/homes#391, main at 0ead43d) `bereiche` {key: `Bereich` {stand, neu}},
         * an entry's `neu` and a task's `dringend`.
         */
        val EINRICHTUNG = setOf(
            "version", "offen", "module", "ziele", "name", "titel", "icon", "oeffnen", "web", "ziel", "stand", "app", "nur_web",
            "aufgabe", "paket", "store", "erledigt", "am", "wie", "einrichten", "einkauf", "zeitleiste", "scannen",
            "dringend", "neu", "bereiche",
        )

        /** Every /napi route Homes serves, as its handler reads and answers it. */
        val HOMES = listOf(
            Route("GET", "/napi/assistent", "internal/napi/napi.go:104-106", sends = setOf("name")),
            // the pairing (homes ADR 0011, mdopp/homes#558), the one route without a login: a one-time code and the app's secret for the token
            Route(
                "POST", "/napi/koppeln", "internal/pages/pair.go, Koppeln", body = setOf("code", "geheimnis"), required = setOf("code"),
                sends = setOf("token", "id", "fehler"),
            ),
            Route(
                "GET", "/napi/box/home",
                // mdopp/homes feat/claim-gut at 70a501d (homes#389, not merged yet): gut :187, laib.Gut internal/laib/laib.go:117
                "internal/napi/napi.go:166-189 (prefix: internal/app/app.go:27; updates apart: napi.go:185, 381)",
                sends = setOf(
                    "servicesUp", "servicesFailed", "servicesDown", "pendingApprovals", "pendingUpdates",
                    "state", "drift", "lastHeard", "operator", "gut",
                ),
            ),
            Route(
                "GET", "/napi/box/services", "internal/napi/napi.go:109-127",
                sends = setOf("services", "name", "activeState", "subState", "health", "detail"),
            ),
            Route(
                "GET", "/napi/box/approvals", "internal/napi/napi.go:128-144, the row napi.go:238-244",
                sends = setOf("approvals", "id", "service", "title", "description", "created_at", "status"),
            ),
            Route(
                "GET", "/napi/box/upgrades", "internal/napi/napi.go:145-156, the row napi.go:238-244",
                sends = setOf("upgrades", "id", "service", "title", "description", "created_at"),
            ),
            Route(
                "POST", "/napi/box/services/{name}/operate", "internal/napi/napi.go:157-172",
                body = setOf("action"), required = setOf("action"), sends = setOf("ok", "name", "action"),
            ),
            Route("POST", "/napi/box/approvals/{id}/approve", "internal/napi/napi.go:176-179"),
            Route("POST", "/napi/box/approvals/{id}/deny", "internal/napi/napi.go:176-180"),
            Route(
                "POST", "/napi/ha/call", "internal/napi/home.go:84-140, from outside the house draussen.go (mdopp/homes#549)",
                body = setOf("entity_id", "service", "data", "confirmed"),
                required = setOf("entity_id", "service"), sends = setOf("ok", "error", "grund", "fehler", "seite"),
            ),
            Route(
                "GET", "/napi/portal/state", "internal/napi/home.go:172-199",
                query = mapOf("entity_id" to null), required = setOf("entity_id"),
                sends = setOf("ok", "error", "card") + CARD,
            ),
            Route(
                "GET", "/napi/geraet",
                "internal/napi/geraet.go:110-151, saugerRaeume :157-174, einstellungRows :179-203, automationRows :215-228, saugerBlatt :231-264, registered :55-58 (owners 2026-12-15 and -16, mdopp/homes#498, #499, #500; a care part's typ and frage :236-238, owner 2026-12-16, mdopp/homes#505; the map's karte with its v :261, owner 2026-12-16, mdopp/homes#510, main at deda4a3)",
                query = mapOf("entity_id" to null), required = setOf("entity_id"),
                sends = setOf("angaben", "titel", "text", 
                    "ok", "error", "card", "automationen", "an", "zuletzt_ms", "weg", "automationen_fehlt", "erreichbar", "pflege", "prozent", "bald",
                    "typ", "frage", "flaeche_text", "dauer_text", "mopp", "letzte", "zeit_ms", "wie", "karte", "karte_seite",
                    "kann_raeume", "raeume", "area_id", "hauskarte",
                    "einstellungen", "art", "wert", "dienst", "optionen", "text", "min", "max", "schritt", "einheit",
                ) + CARD,
            ),
            Route(
                "GET", "/napi/geraet/karte",
                "internal/napi/geraet.go:268-296, sauger.KarteSenden internal/sauger/karte.go:9-19 (SVG or PNG only), registered :57 (owner 2026-12-16, mdopp/homes#510, main at deda4a3): the bytes or {ok, error}",
                query = mapOf("entity_id" to null, "v" to null), required = setOf("entity_id"), sends = setOf("ok", "error"),
            ),
            Route(
                "GET", "/napi/portal/entity-history", "internal/napi/home.go:219-252, ranges home.go:47",
                query = mapOf("entity_id" to null, "range" to setOf("24h", "48h", "7d")),
                required = setOf("entity_id"), sends = setOf("ok", "error", "history", "t", "state"),
            ),
            Route(
                "GET", "/napi/portal/active", "internal/napi/home.go:248-283, the same set as active_set: live.go:324-350",
                sends = setOf("ok", "error", "active", "room") + CARD,
            ),
            Route(
                "GET", "/napi/portal/favorites", "internal/napi/home.go:206-244, registered :62 (homes#213)",
                sends = setOf("ok", "error", "favorites") + CARD,
            ),
            Route("GET", "/napi/portal/camera/{entity_id}/snapshot", "internal/napi/camera.go:27-53"),
            Route(
                "GET", "/napi/portal/start/addable", "internal/napi/camera.go:54-104",
                sends = setOf(
                    "ok", "error", "rooms", "room", "cards", "entity_id", "name", "domain", "state", "device_class",
                    "automations",
                ),
            ),
            Route(
                "POST", "/napi/portal/watch", "internal/napi/live.go:106-145",
                body = setOf("entity_ids", "active", "jetzt", "laeuft"), required = setOf("entity_ids"), sends = setOf("ok", "error"),
            ),
            Route(
                "GET", "/napi/portal/events",
                "internal/napi/live.go:147-180, card_state live.go:432-434, active_set live.go:376-397; " +
                    "gemeinsam {teil: kontakte|kalender} (mdopp/homes main at e5d208c, the merge of homes#224 for homes#223) live.go:471-518; " +
                    "korrektur {id} to the person's devices only (mdopp/homes#409 at 6d59a20, field bug 2026-11-29) live.go:540-566 (out, korrekturOut), " +
                    "the stream's person live.go:166, sent when a correction waits for the phone napi.go:179-186; " +
                    "karte {uid} to the person's devices only (owner 2026-12-01, mdopp/homes feat/frisch-vor-dem-schreiben) live.go karteOut, napi.go Rufen; " +
                    "messung {id} to the request's person (homes ADR 0006, mdopp/homes feat/telefon-misst) live.go:562-567 (messungOut), napi.go:193; " +
                    "jetzt {} to a watch with jetzt: true (owner 2026-12-10, mdopp/homes#483) live.go merk, jetztOut",
                sends = setOf("entity_id", "card", "entity_ids", "teil", "id", "uid") + CARD, accept = "text/event-stream",
                events = listOf("card_state", "active_set", "gemeinsam", "korrektur", "karte", "messung", "jetzt", "version", "laeuft"),
            ),
            // „Meine Dateien zu Hause“ (owner 2026-12-22; mdopp/homes#552): this phone's own account on the network drive
            Route(
                "POST", "/napi/netzlaufwerk", "internal/napi/laufwerk.go:29-53, the answer :52, {fehler} :37, :49; from outside {grund, fehler} draussen.go:33-48",
                sends = setOf("ok", "server", "benutzer", "passwort", "grund", "fehler"),
            ),
            // a phone that switches from outside with its owner's finger (homes ADR 0009 §8)
            Route("GET", "/napi/unterwegs", "internal/napi/unterwegs.go: sagen", sends = setOf("daheim", "geraete", "id", "name", "seit", "dieses", "fehler")),
            Route("POST", "/napi/unterwegs", "internal/napi/unterwegs.go: post", body = setOf("kurz", "jedes", "aus"), sends = setOf("daheim", "geraete", "id", "name", "seit", "dieses", "fehler")),
            // Einkauf on the phone (owner 2026-12-24; mdopp/homes#562): a change {id, liste, was, zeile, text?, herkunft?} internal/einkauf/nachtrag.go
            Route(
                "GET", "/napi/einkauf", "internal/napi/einkauf.go:63-67, a list :35-47, the answer :55-61, 503 {fehler} :103-112",
                sends = setOf("listen", "id", "name", "meine", "zeilen", "text", "herkunft", "erledigt", "rezepte", "gesagt", "fehler"),
            ),
            Route(
                "POST", "/napi/einkauf", "internal/napi/einkauf.go:72-100, getan and abgelehnt :49-61; 503 with what was done :95-97",
                body = setOf("aenderungen"), required = setOf("aenderungen"),
                sends = setOf("listen", "id", "name", "meine", "zeilen", "text", "herkunft", "erledigt", "rezepte", "gesagt", "getan", "abgelehnt", "fehler"),
            ),
            Route("POST", "/napi/einkauf/gesagt", "internal/napi/einkauf.go: gesagt; {fehler} with 410, 422, 503 and the dictation's", query = mapOf("liste" to null), sends = setOf("zeilen", "fehler")),
            Route("GET", "/napi/rezepte", "internal/napi/rezepte.go", sends = setOf("rezepte", "titel", "portionen", "zutaten", "pfad", "fehler")),
            Route(
                "POST", "/napi/wuensche", "internal/napi/wuensche.go: post; the list: lesen",
                body = setOf("tun", "titel", "art", "liste", "id"), required = setOf("tun"),
                sends = setOf("satz", "wuensche", "arten", "zeilen", "id", "liste", "titel", "text", "pfad", "stumm", "fehler"),
            ),
            // Musik and Gesehen & Gehört on the phone (owner 2026-12-24; mdopp/homes#564)
            Route(
                "GET", "/napi/musik", "internal/napi/musik.go: antworten; a file and a link internal/musik/eingang.go (Zeile, Link)",
                sends = setOf("dazu", "zeilen", "stand", "name", "text", "lauf", "loeschen", "links", "art", "titel", "pfad", "satz", "zurueck", "fehler", "wuensche", "arten", "id", "liste", "stumm"),
            ),
            Route(
                "POST", "/napi/musik/datei", "internal/napi/musik.go: tun; {fehler} with 400, 403, 409, 500, 503",
                body = setOf("tun", "lauf", "name", "id"), required = setOf("tun"),
                sends = setOf("dazu", "zeilen", "stand", "name", "text", "lauf", "loeschen", "links", "art", "titel", "pfad", "satz", "zurueck", "fehler"),
            ),
            Route(
                "GET", "/napi/gesehen", "internal/napi/gesehen.go: get; a card internal/gesehen/zuletzt.go (Karte, Eintrag)",
                sends = setOf("karten", "titel", "zeilen", "text", "satz", "stumm", "arten", "hinweis", "wunschliste", "wuensche", "id", "liste", "pfad", "fehler"),
            ),
            Route(
                "POST", "/napi/gesehen", "internal/napi/gesehen.go: wunsch",
                body = setOf("titel", "art"), required = setOf("titel"),
                sends = setOf("karten", "titel", "zeilen", "text", "satz", "stumm", "arten", "hinweis", "wunschliste", "fehler"),
            ),
            Route(
                "GET", "/napi/fuer-dich", "internal/pages/fuer_dich_app.go: fdAntwort",
                sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "stumm", "satz", "fehler"),
            ),
            Route(
                "POST", "/napi/fuer-dich", "internal/pages/fuer_dich_app.go: a fdKnopf back; {fehler} with 400, 403, 409, 502",
                body = setOf("tun", "id", "name"), required = setOf("tun"),
                sends = setOf("karten", "titel", "zu", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "stumm", "satz", "wartet", "fehler"),
            ),
            Route(
                "GET", "/napi/gaeste", "internal/pages/gaeste_app.go: gaAntwort; 403 for who is no admin",
                sends = setOf("displays", "anzeigen", "dosen", "stimmen", "leute", "raum", "dose", "akku", "gesehen", "gehoert", "wem", "kinder", "modelle", "woran", "geht", "pc", "karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "stumm", "satz", "raeume", "wert", "alles", "dinge", "musik", "feld", "fragen", "einladungen", "darf", "dabei", "vorbei", "fehler"),
            ),
            Route(
                "POST", "/napi/gaeste", "internal/pages/gaeste_app.go: gaFrage; {fehler} with 400, 403, 409",
                body = setOf("tun", "name", "raum", "geraet", "musik", "liste", "bis"), required = setOf("tun"),
                sends = setOf("displays", "anzeigen", "dosen", "stimmen", "leute", "raum", "dose", "akku", "gesehen", "gehoert", "wem", "kinder", "modelle", "woran", "geht", "pc", "karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "stumm", "satz", "raeume", "wert", "alles", "dinge", "musik", "feld", "fragen", "einladungen", "darf", "dabei", "vorbei", "fehler"),
            ),
            // who lives here, and the end of an access (owner 2026-12-29)
            Route("GET", "/napi/mitbewohner", "internal/pages/mitbewohner_app.go: mbAntwort; {fehler} with 403", sends = setOf("leute", "login", "name", "text", "zeilen", "titel", "beenden", "wort", "frage", "weg", "bleibt", "dazu", "wartet", "warum", "stumm", "inbox", "kind", "raeume", "fehler")),
            Route("POST", "/napi/mitbewohner", "internal/pages/mitbewohner_app.go: mbAntwort; {fehler} with 400, 403, 409, 502", body = setOf("login", "kind", "raeume"), required = setOf("login"), sends = setOf("leute", "login", "name", "text", "zeilen", "titel", "beenden", "wort", "frage", "weg", "bleibt", "dazu", "wartet", "warum", "stumm", "inbox", "kind", "raeume", "fehler")),
            // the devices for the photos from anywhere (homes ADR 0013)
            Route("GET", "/napi/zertifikate", "internal/pages/zertifikat.go: ZertifikateApp; {fehler} with 403", sends = setOf("geraete", "id", "name", "seit", "bis", "gesehen", "wartet", "adresse", "link", "passwort", "fehler")),
            Route("POST", "/napi/zertifikate", "internal/pages/zertifikat.go: ZertifikateApp; {fehler} with 400, 403, 409, 410", body = setOf("tun", "id", "name"), required = setOf("tun"), sends = setOf("geraete", "id", "name", "seit", "bis", "gesehen", "wartet", "adresse", "link", "passwort", "fehler")),
            // the household's displays (homes#637): a display's own key opens the first three, an admin's phone the others
            Route("POST", "/napi/anzeige/koppeln", "internal/pages/anzeige_app.go: Anzeige; {fehler} with 403, 410, 429", body = setOf("code"), required = setOf("code"), sends = setOf("token", "id", "fehler")),
            Route("GET", "/napi/anzeige", "internal/pages/anzeige_app.go: azAntwort; {fehler} with 401, 403", sends = setOf("raum", "raeume", "jetzt", "heute", "morgen", "einkauf", "laeuft", "strom", "wetter", "drinnen", "grad", "art", "wort", "an", "timer", "stoppt", "geraete", "sender", "box", "stufe", "folge", "zeigen", "was", "jemand", "licht", "app", "bild", "stumm", "text", "wann", "farbe", "id", "titel", "von", "spielt", "hier", "vor", "laut", "wartet", "film", "sonne", "haus", "netz", "akku", "name", "rest", "steht", "stimme", "fehler")),
            Route("GET", "/napi/anzeige/rezepte", "internal/pages/anzeige_rezepte.go: azRezept; {fehler} with 401, 403, 503", sends = setOf("rezepte", "titel", "portionen", "zutaten", "schritte", "fehler")),
            Route("GET", "/napi/anzeige/hoeren", "internal/pages/anzeige_musik.go: azHoeren; {fehler} with 401, 403", sends = setOf("box", "boxen", "listen", "dinge", "sender", "id", "text", "stumm", "fehler")),
            Route("GET", "/napi/anzeige/vorrat", "internal/pages/anzeige_raum.go: vorratSagen; {fehler} with 401, 403, 502", sends = setOf("vorrat", "fehler")),
            Route("GET", "/napi/anzeige/folge", "internal/pages/anzeige_folge.go: azFolge; {fehler} with 401, 403", sends = setOf("art", "an", "zeilen", "id", "text", "von", "lang", "stumm", "fehler")),
            Route("GET", "/napi/anzeige/wetter", "internal/pages/anzeige_wetterseite.go: azAusblick; {fehler} with 401, 403", sends = setOf("heute", "morgen", "tage", "wann", "art", "grad", "regen", "name", "von", "bis", "stumm", "fehler")),
            Route("GET", "/napi/anzeige/warten", "internal/pages/anzeige_wetterseite.go: anzeigeWarten; {fehler} with 401, 403", query = mapOf("stand" to null), sends = setOf("stand", "fehler")),
            Route("GET", "/napi/anzeige/cover", "internal/pages/anzeige_musik.go: raumCovers.sagen; a picture, {fehler} with 401, 403, 404", sends = emptySet()),
            Route("GET", "/napi/anzeige/bild.png", "internal/pages/anzeige_kinder.go: bildSagen; a PNG, 304, {fehler} with 401, 403", sends = emptySet()),
            Route("POST", "/napi/anzeige/tipp", "internal/pages/anzeige_kinder.go: kinderFinger; a PNG, {fehler} with 400, 401, 403", body = setOf("x", "y"), required = setOf("x", "y"), sends = emptySet()),
            Route("POST", "/napi/anzeige", "internal/pages/anzeige_app.go: azFrage; {fehler} with 400, 401, 403, 404", body = setOf("tun", "id", "name", "sekunden", "prozent"), required = setOf("tun"), sends = setOf("raum", "raeume", "jetzt", "heute", "morgen", "einkauf", "laeuft", "strom", "wetter", "drinnen", "grad", "art", "wort", "an", "timer", "stoppt", "geraete", "sender", "box", "stufe", "folge", "zeigen", "was", "jemand", "licht", "app", "bild", "stumm", "text", "wann", "farbe", "id", "titel", "von", "spielt", "hier", "vor", "laut", "wartet", "film", "sonne", "haus", "netz", "akku", "name", "rest", "steht", "stimme", "fehler")),
            Route("GET", "/napi/anzeigen", "internal/pages/anzeige_app.go: AnzeigenApp; {fehler} with 403", sends = setOf("modelle", "woran", "geht", "wort", "satz", "pc", "anzeigen", "id", "raum", "dose", "akku", "gesehen", "raeume", "dosen", "stimmen", "name", "fragen", "vorsicht", "leute", "text", "gehoert", "wem", "seite", "zahl", "kinder", "box", "laut", "dinge", "art", "titel", "unter", "gruppe", "reihe", "auswahl", "boxen", "stumm", "fehler")),
            Route("POST", "/napi/anzeigen", "internal/pages/anzeige_app.go: azFrage; {fehler} with 400, 403", body = setOf("tun", "id", "name", "kinder"), required = setOf("tun"), sends = setOf("modelle", "woran", "geht", "wort", "satz", "pc", "anzeigen", "id", "raum", "dose", "akku", "gesehen", "raeume", "dosen", "stimmen", "name", "fragen", "vorsicht", "leute", "text", "gehoert", "wem", "seite", "zahl", "kinder", "box", "laut", "dinge", "art", "titel", "unter", "gruppe", "reihe", "auswahl", "boxen", "stumm", "fehler")),
            // the lists as such and one music wish (owner 2026-12-27; mdopp/homes#624)
            // every page that asks something (owner 2026-12-27; internal/pages/seite_app.go)
            Route("GET", "/napi/seite", "internal/pages/seite_app.go: SeiteApp; {fehler} with 410 gone", query = mapOf("art" to null, "name" to null), required = setOf("art"), sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "stumm", "satz", "fehler", "art", "seite", "mit", "felder", "wert", "wahl", "an", "viele", "frei", "hinweis", "rueck", "dazu", "zurueck", "bilder")),
            Route("POST", "/napi/seite", "internal/pages/seite_app.go: SeiteApp; {fehler} with 400, 409, 410", body = setOf("art", "name", "mit"), required = setOf("art", "mit"), sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "stumm", "satz", "fehler", "art", "seite", "mit", "felder", "wert", "wahl", "an", "viele", "frei", "hinweis", "rueck", "dazu", "zurueck", "bilder")),
            Route("GET", "/napi/listen", "internal/pages/einkauf_app.go: ListenApp; {fehler} with 503", sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "wert", "stumm", "satz", "fehler")),
            Route("POST", "/napi/listen", "internal/pages/einkauf_app.go: ListenApp; {fehler} with 400, 409, 410", body = setOf("tun", "name", "wert"), required = setOf("tun"), sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "wert", "stumm", "satz", "fehler")),
            Route("GET", "/napi/wunsch", "internal/pages/einkauf_app.go: WunschApp; {fehler} with 410 gone", query = mapOf("name" to null), sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "wert", "stumm", "satz", "fehler")),
            Route("POST", "/napi/wunsch", "internal/pages/einkauf_app.go: WunschApp; {fehler} with 400, 409, 410, 502", body = setOf("tun", "name"), required = setOf("tun"), sends = setOf("karten", "titel", "zu", "wartet", "zeilen", "text", "mehr", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "id", "name", "wert", "stumm", "satz", "fehler")),
            Route("GET", "/napi/mix", "internal/pages/musik_mix_app.go: MixApp; {fehler} with 410 gone, 503", query = mapOf("id" to null), sends = setOf("gefragt", "an", "lieder", "wann", "bands", "vorschlaege", "verlauf", "band", "id", "name", "bild", "mag", "da", "wunsch", "neuheiten", "charts", "text", "satz", "fehler")),
            Route("POST", "/napi/mix", "internal/pages/musik_mix_app.go: MixApp; {fehler} with 400, 409, 410, 503", body = setOf("tun", "name", "id", "lieder"), required = setOf("tun"), sends = setOf("gefragt", "an", "lieder", "wann", "bands", "vorschlaege", "verlauf", "band", "id", "name", "bild", "mag", "da", "wunsch", "neuheiten", "charts", "text", "satz", "fehler")),
            Route("GET", "/napi/mix/bild", "internal/pages/musik_mix_app.go: MixBildApp; a band's picture, 404 none", query = mapOf("i" to null)),
            // Notizen, Dokumente, Energie as the app's own screens (owner 2026-12-26; mdopp/homes#595)
            Route("GET", "/napi/notizen", "internal/pages/notizen_app.go: noListe; one by name; 410 gone", query = mapOf("q" to null, "art" to null, "name" to null), sends = setOf("notizen", "name", "titel", "text", "art", "suche", "hinweis", "satz", "korb", "tags", "weg", "id", "html", "stand", "quelle", "fest", "rezept", "portionen", "zutaten", "fehler")),
            Route(
                "POST", "/napi/notizen", "internal/pages/notizen_app.go: noFrage; {fehler} with 400, 409, 410",
                body = setOf("tun", "name", "titel", "text", "stand", "tags", "id"), required = setOf("tun"), sends = setOf("notizen", "name", "titel", "text", "art", "suche", "hinweis", "satz", "korb", "tags", "weg", "id", "html", "stand", "quelle", "fest", "rezept", "portionen", "zutaten", "fehler"),
            ),
            Route("GET", "/napi/kontakte", "internal/pages/kontakte_app.go: koAntwort; {fehler} with 503", sends = setOf("wege", "fehlt", "teile", "titel", "kontakte", "hinweis", "fragen", "gaeste", "uid", "name", "text", "seite", "zeilen", "art", "wert", "gruppen", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "antwort", "hinweise", "nr", "vorher", "bild", "an", "satz", "fehler")),
            Route(
                "POST", "/napi/kontakte/tun", "internal/pages/kontakte_app.go: koFrage; {fehler} with 400, 409",
                body = setOf("tun", "name", "wert", "nimm"), required = setOf("tun", "name"), sends = setOf("wege", "fehlt", "teile", "titel", "kontakte", "hinweis", "fragen", "gaeste", "uid", "name", "text", "seite", "zeilen", "art", "wert", "gruppen", "knoepfe", "wort", "haupt", "laeuft", "frage", "link", "tun", "antwort", "hinweise", "nr", "vorher", "bild", "an", "satz", "fehler"),
            ),
            Route(
                "GET", "/napi/dokumente", "internal/pages/dokumente_app.go: doAntwort",
                query = mapOf("q" to null, "bereich" to null, "typ" to null, "person" to null, "nur" to null, "tut" to null, "seit" to null), sends = setOf("wege", "seite", "knoepfe", "mail", "adresse", "dokumente", "titel", "text", "link", "suche", "hinweis", "teile", "wahl", "wort", "feld", "wert", "ablegen", "scan", "laeuft", "tun", "eins", "satz", "tut", "seit", "fehler"),
            ),
            Route(
                "POST", "/napi/dokumente", "internal/pages/dokumente_app.go: doFrage; {fehler} with 400",
                body = setOf("tun", "fuer", "wie", "titel"), required = setOf("tun"), sends = setOf("wege", "seite", "knoepfe", "mail", "adresse", "dokumente", "titel", "text", "link", "suche", "hinweis", "teile", "wahl", "wort", "feld", "wert", "ablegen", "scan", "laeuft", "tun", "eins", "satz", "tut", "seit", "fehler"),
            ),
            Route(
                "GET", "/napi/energie", "internal/pages/energie_app.go: enAntwort", query = mapOf("zeitraum" to setOf("tag", "woche", "monat", "jahr")),
                sends = setOf("hinweis", "jetzt", "titel", "knoten", "id", "zahl", "text", "mehr", "voll", "wege", "von", "nach", "teil", "autarkie", "zeitraum", "summe", "wahl", "balken", "kurz", "lang", "haus", "dinge", "kwh", "solar", "bezug", "einsp", "geladen", "geschaetzt", "vorjahr", "heute", "vergleich", "zeilen", "name", "gegen", "gut", "netz", "akku", "satz", "nacht", "watt", "eigen", "woher", "gestern", "jahr", "ist", "rest", "vorjahr_rest"),
            ),
            Route("GET", "/napi/geraete", "internal/napi/raeume.go: raeume", sends = setOf("ok", "error", "lichter", "raeume", "room", "cards", "stern") + CARD),
            Route(
                "POST", "/napi/geraete", "internal/napi/raeume.go: raeumeTun; {error} with 400, 409, 500, 502",
                body = setOf("tun", "entity_id", "an"), required = setOf("tun"), sends = setOf("ok", "error", "lichter", "raeume", "room", "cards", "stern"),
            ),
            // Platte erfassen and one's Discogs (owner 2026-12-24; mdopp/homes#567)
            Route("GET", "/napi/discogs", "internal/napi/platte.go: stand", sends = setOf("verbunden", "name", "seit", "weiter", "satz", "fehler")),
            Route("POST", "/napi/discogs", "internal/napi/platte.go: konto", body = setOf("tun"), required = setOf("tun"), sends = setOf("verbunden", "name", "seit", "weiter", "satz", "fehler")),
            Route(
                "POST", "/napi/platte", "internal/napi/platte.go: suchen; internal/platte (Gefunden, Treffer)", body = setOf("barcode", "katalognummer", "foto"),
                sends = setOf("notizen", "gelesen", "treffer", "release", "name", "kuenstler", "titel", "text", "grund", "fehler"),
            ),
            Route("POST", "/napi/platte/dazu", "internal/napi/platte.go: dazu", body = setOf("release", "kuenstler", "titel"), required = setOf("release"), sends = setOf("satz", "fehler")),
            Route("GET", "/napi/platte/bild", "internal/napi/platte.go: routes; internal/platte: Bild", query = mapOf("r" to null)),
            // the player (owner 2026-12-24; mdopp/homes#563): an episode's place, {feed, folge, …} internal/player/player.go:41-50; {fehler} hoeren.go:71-91
            Route("GET", "/napi/hoeren/podcasts", "internal/napi/hoeren.go:102-124", sends = setOf("podcasts", "feed", "titel", "stellen", "folge", "sekunden", "dauer", "fertig", "am_ms", "fehler")),
            Route("POST", "/napi/hoeren/podcasts", "internal/napi/hoeren.go:126-141", body = setOf("link"), required = setOf("link"), sends = setOf("titel", "satz", "schon", "fehler")),
            Route("POST", "/napi/hoeren/podcasts/beenden", "internal/napi/hoeren.go:143-156", body = setOf("feed"), required = setOf("feed"), sends = setOf("satz", "fehler")),
            Route(
                "POST", "/napi/hoeren/stelle", "internal/napi/hoeren.go:160-170, the fields internal/player/player.go:41-50",
                body = setOf("feed", "folge", "buch", "titel", "sekunden", "dauer", "fertig", "am_ms"), required = setOf("sekunden", "am_ms"),
                sends = setOf("stelle", "feed", "folge", "buch", "titel", "sekunden", "dauer", "fertig", "am_ms", "fehler"),
            ),
            Route(
                "GET", "/napi/hoeren/buecher", "internal/napi/hoeren.go:172-191",
                sends = setOf("buecher", "id", "titel", "autor", "dauer", "groesse", "dazu_ms", "stelle", "buch", "sekunden", "fertig", "am_ms", "fehler"),
            ),
            Route("GET", "/napi/hoeren/buecher/{id}", "internal/napi/hoeren.go:193-208", sends = setOf("id", "titel", "autor", "dauer", "groesse", "dazu_ms", "dateien", "kapitel", "start", "fehler")),
            Route("GET", "/napi/hoeren/buecher/{id}/bild", "internal/napi/hoeren.go, homes#565"),
            Route("GET", "/napi/hoeren/buecher/{id}/datei/{datei}", "internal/napi/hoeren.go:212-235, Range :215", headers = setOf("Range")),
            Route("GET", "/napi/hoeren/ueber", "internal/napi/hoeren.go: SagUeber, homes#639", query = mapOf("band" to null, "autor" to null, "sender" to null), sends = setOf("text", "von", "link", "fehler")),
            Route("GET", "/napi/hoeren/radio", "internal/napi/hoeren.go, homes#575", sends = setOf("sender", "url", "name", "bild", "text", "strom", "web", "da", "fehler")),
            Route("GET", "/napi/hoeren/podcasts/suche", "internal/napi/hoeren.go, homes#643", query = mapOf("q" to null), sends = setOf("treffer", "feed", "titel", "von", "bild", "folgen", "zuletzt", "da", "fehler")),
            Route("GET", "/napi/hoeren/podcasts/bild", "internal/napi/hoeren.go, homes#643", query = mapOf("i" to null)),
            Route("GET", "/napi/hoeren/radio/suche", "internal/napi/hoeren.go, homes#575", query = mapOf("q" to null), sends = setOf("sender", "url", "name", "bild", "text", "strom", "web", "da", "fehler")),
            Route("POST", "/napi/hoeren/radio", "internal/napi/hoeren.go, homes#575", body = setOf("url", "name", "bild", "text"), required = setOf("url", "name"), sends = setOf("satz", "fehler")),
            Route("POST", "/napi/hoeren/radio/weg", "internal/napi/hoeren.go, homes#575", body = setOf("url"), required = setOf("url"), sends = setOf("ok", "satz", "fehler")),
            Route("GET", "/napi/hoeren/lautsprecher", "internal/napi/hoeren.go:240-254", sends = setOf("lautsprecher", "entity_id", "name", "raum", "spielt", "weg", "google", "grund", "fehler")),
            Route("POST", "/napi/hoeren/lautsprecher", "internal/napi/hoeren.go:256-277", body = setOf("entity_id", "url", "sekunden", "titel", "von", "bild"), required = setOf("entity_id", "url"), sends = setOf("sprung", "grund", "fehler")),
            Route("POST", "/napi/hoeren/lautsprecher/holen", "internal/napi/hoeren.go:281-302", body = setOf("entity_id", "url", "sekunden"), required = setOf("entity_id", "url"), sends = setOf("ok", "sekunden", "grund", "fehler")),
            Route("POST", "/napi/hoeren/lautsprecher/steuern", "internal/napi/hoeren.go: steuern, homes#566", body = setOf("entity_id", "url", "was", "wert"), required = setOf("entity_id", "url", "was"), sends = setOf("da", "spielt", "springt", "sekunden", "laut", "schlaf", "grund", "fehler")),
            // the party for guests, an admin's (owner 2026-12-27, homes#616)
            Route("GET", "/napi/hoeren/party", "internal/napi/party.go", sends = setOf("an", "bis", "link", "grund", "fehler")),
            Route("POST", "/napi/hoeren/party", "internal/napi/party.go", body = setOf("an"), required = setOf("an"), sends = setOf("an", "bis", "link", "grund", "fehler")),
            // what plays in every room, for everybody at home (owner 2026-12-28, homes#634, #635)
            Route("GET", "/napi/hoeren/laeuft", "internal/napi/laeuft.go: raeume", sends = setOf("raeume", "entity_id", "name", "google", "art", "titel", "von", "bild", "wer", "spielt", "springt", "sekunden", "dauer", "laut", "schlaf", "seit", "liste", "umzug", "fehler")),
            Route("POST", "/napi/hoeren/laeuft", "internal/napi/laeuft.go: steuern", body = setOf("entity_id", "was", "wert"), required = setOf("entity_id", "was"), sends = setOf("ok", "grund", "fehler")),
            Route("POST", "/napi/hoeren/laeuft/umziehen", "internal/napi/laeuft.go: umziehen", body = setOf("entity_id", "nach"), required = setOf("entity_id", "nach"), sends = setOf("ok", "grund", "fehler")),
            Route("GET", "/napi/hoeren/laeuft/liste", "internal/napi/laeuft.go: liste", query = mapOf("entity_id" to null), required = setOf("entity_id"), sends = setOf("stelle", "lieder", "id", "titel", "von", "dauer", "wer", "grund", "fehler")),
            Route("POST", "/napi/hoeren/laeuft/liste", "internal/napi/laeuft.go: aendern", body = setOf("entity_id", "was", "id", "um", "lieder"), required = setOf("entity_id", "was"), sends = setOf("stelle", "lieder", "id", "titel", "von", "dauer", "wer", "grund", "fehler")),
            // the household's music in the player (homes ADR 0001 §17, homes#578)
            Route(
                "GET", "/napi/hoeren/musik", "internal/napi/musik_spieler.go: alles", headers = setOf("If-None-Match", "ETag"),
                sends = setOf(
                    "lieder", "id", "titel", "von", "band", "album", "album_id", "band_id", "cd", "nr", "jahr", "genre", "dauer", "groesse", "dazu_ms", "mal", "zuletzt_ms", "herz", "db",
                    "herz_alben", "playlists", "name", "eigen", "mix", "fehler",
                ),
            ),
            Route("GET", "/napi/hoeren/musik/lied/{id}", "internal/napi/musik_spieler.go: lied", query = mapOf("klein" to setOf("1")), headers = setOf("Range")),
            Route("GET", "/napi/hoeren/musik/bild/{id}", "internal/napi/musik_spieler.go: bild"),
            // the time bar's wave, the words and the mix from one song (owner 2026-12-26; mdopp/homes#585)
            Route("GET", "/napi/hoeren/musik/welle/{id}", "internal/napi/musik_spieler.go: welle", sends = setOf("welle", "fehler")),
            Route("GET", "/napi/hoeren/musik/text/{id}", "internal/napi/musik_spieler.go: text", sends = setOf("zeilen", "ab", "text", "fehler")),
            Route("GET", "/napi/hoeren/musik/mix/{id}", "internal/napi/musik_spieler.go: ausLied", sends = setOf("lieder", "fehler")),
            Route("POST", "/napi/hoeren/musik/herz", "internal/napi/musik_spieler.go: herz", body = setOf("id", "an"), required = setOf("id", "an"), sends = setOf("ok", "fehler")),
            Route("POST", "/napi/hoeren/musik/gehoert", "internal/napi/musik_spieler.go: gehoert", body = setOf("lieder"), required = setOf("lieder"), sends = setOf("genommen", "fehler")),
            Route("POST", "/napi/hoeren/musik/nicht", "internal/napi/musik_spieler.go: nicht", body = setOf("id"), required = setOf("id"), sends = setOf("ok", "fehler")),
            Route("POST", "/napi/hoeren/musik/playlist", "internal/napi/musik_spieler.go: playlist", body = setOf("was", "id", "name", "lied", "lieder", "nach"), required = setOf("was"), sends = setOf("id", "fehler")),
            Route("GET", "/napi/hoeren/musik/lautsprecher", "internal/napi/musik_spieler.go: lautsprecher", sends = setOf("lautsprecher", "entity_id", "name", "raum", "spielt", "weg", "google", "grund", "fehler")),
            Route("POST", "/napi/hoeren/musik/lautsprecher", "internal/napi/musik_spieler.go: spielen", body = setOf("entity_id", "lieder", "sekunden"), required = setOf("entity_id", "lieder"), sends = setOf("da", "spielt", "springt", "sekunden", "laut", "schlaf", "titel", "von", "grund", "fehler")),
            Route("POST", "/napi/hoeren/musik/lautsprecher/steuern", "internal/napi/musik_spieler.go: steuern", body = setOf("entity_id", "was", "wert"), required = setOf("entity_id", "was"), sends = setOf("da", "spielt", "springt", "sekunden", "laut", "schlaf", "titel", "von", "grund", "fehler")),
            // Das Telefon misst für die Werkstatt (homes ADR 0006 §6, owner 2026-12-03; mdopp/homes feat/telefon-misst, registered messen.go:43-50)
            Route(
                "GET", "/napi/messen", "internal/napi/messen.go:66-73, a request messen.go:30-40",
                sends = setOf("messungen", "id", "art", "ziel", "port", "tls", "kopf", "beschreibung", "von", "bis_ms", "fehler"),
            ),
            Route(
                "POST", "/napi/messen/{id}/antwort", "internal/napi/messen.go:75-85, the answer :97-108 (409 ErrWeg, 404 ErrFremd), 400 :81",
                body = setOf("erlaubt"), required = setOf("erlaubt"), sends = setOf("ok", "fehler"),
            ),
            Route(
                "POST", "/napi/messen/{id}/ergebnis", "internal/napi/messen.go:87-95, the body internal/messen/messen.go:75-81, the answer messen.go:97-108",
                body = setOf("ok", "zusammenfassung", "ms", "fehler", "daten"), sends = setOf("ok", "fehler"),
            ),
            // Aufträge (laib ADR 0038 §4, owner 2026-12-04; mdopp/homes feat/auftraege, registered auftraege.go:58-69): the board's
            // laib_auftrag answers passed through as they are (BRETT), any refusal {fehler}; admins only (403 auftraege.go:73-87)
            Route("GET", "/napi/auftraege", "internal/napi/auftraege.go:59, liste passed through :111-129, the board's cards only (mdopp/homes#449)", sends = BRETT),
            Route(
                "POST", "/napi/auftraege", "internal/napi/auftraege.go:238-275, {titel, text, sofort, still} :239-242, still :265 (mdopp/homes#447, #476)",
                body = setOf("titel", "text", "sofort", "still"), sends = BRETT,
            ),
            // „Mit der Box besprechen“ (laib#1429, mdopp/homes#462, registered napi.go:293 and auftraege_inbox.go:43)
            Route(
                "POST", "/napi/auftraege/besprechen", "internal/napi/auftraege_inbox.go:48-78, {inbox} :49-51, {id} :77",
                body = setOf("inbox"), required = setOf("inbox"), sends = BRETT, // {"id"} or {"fehler"}, read as a new card's answer (AuftragJson)
            ),
            // the Besprechung (owner 2026-12-05, mdopp/homes#447, registered auftraege.go:85-87)
            Route("POST", "/napi/auftraege/{id}/los", "internal/napi/auftraege_besprechung.go:196-201, {id, stand} :227", sends = BRETT),
            Route("POST", "/napi/auftraege/{id}/anhalten", "internal/napi/auftraege_besprechung.go:203-205, {id, stand} :227", sends = BRETT),
            // „Wegräumen“ (owner 2026-12-07, mdopp/homes#468, registered auftraege.go:88): the card archived, never deleted
            Route("DELETE", "/napi/auftraege/{id}", "internal/napi/auftraege_weg.go:20-30, {id, stand} :28, a running card 409 :23-24", sends = BRETT),
            Route(
                "POST", "/napi/auftraege/{id}/brief", "internal/napi/auftraege_besprechung.go:233-256, the fields :238, {id, brief} :255",
                body = setOf("was", "fertig_wenn", "grenzen"), required = setOf("was"), sends = BRETT,
            ),
            Route("GET", "/napi/auftraege/{id}", "internal/napi/auftraege.go:62-64, zeige passed through :111-129", sends = BRETT),
            Route(
                "POST", "/napi/auftraege/{id}/nachricht", "internal/napi/auftraege.go:304-332, {id, geweckt, antwortet} :324, :331 (mdopp/homes#447)",
                body = setOf("text", "wahl"), sends = BRETT,
            ),
            Route(
                "POST", "/napi/auftraege/{id}/anhang", "internal/napi/auftraege.go:176-208, the part \"datei\" :180, haenge-an",
                body = setOf("datei"), required = setOf("datei"), sends = BRETT,
            ),
            Route("GET", "/napi/auftraege/{id}/anhang/{aid}", "internal/napi/auftraege.go:210-231, the bytes or {fehler}", sends = setOf("fehler")),
            // a card's model (laib ADR 0038 amendment 2026-12-05; mdopp/homes#445, registered auftraege.go:85-86)
            Route(
                "GET", "/napi/auftraege/modelle", "internal/napi/auftraege_modell.go:86-98, the rows modellWahl :31-38",
                sends = setOf("modelle", "id", "name", "label", "zeile", "fenster", "box", "hinweis", "fehler"),
            ),
            Route(
                "POST", "/napi/auftraege/{id}/modell", "internal/napi/auftraege_modell.go:124-173, {modell} :125-130, the answer :172",
                body = setOf("modell"), required = setOf("modell"), sends = BRETT,
            ),
            Route(
                "POST", "/napi/auftraege/diktat", "internal/napi/auftraege.go:233-266, a WAV to HA's STT, {text} :265",
                sends = setOf("text", "fehler"),
            ),
            // the Skills tab (laib ADR 0039 §6, owner 2026-12-06; mdopp/homes#461, registered skills.go:64-69, admins only like the Aufträge)
            Route("GET", "/napi/skills", "internal/napi/skills.go:65, skillListe :95-111, skillAntwort :31-45 (mdopp/homes#461)", sends = SKILL),
            Route("POST", "/napi/skills/{name}/bearbeiten", "internal/napi/skills.go:67, skillBearbeiten :135-165, {probe} :136 (mdopp/homes#461)", body = setOf("probe"), sends = setOf("id", "fehler")),
            Route("POST", "/napi/skills/{name}/ausprobieren", "internal/napi/skills.go:68, skillProbe :169-182 (mdopp/homes#461)", sends = setOf("id", "fehler")),
            Route("POST", "/napi/skills/neu", "internal/napi/skills.go:66, skillNeu :187-198 (mdopp/homes#461)", sends = setOf("id", "fehler")),
            // Sprechen on the start screen (the owner's field test 2026-12-06: the tile listens in place; mdopp/homes#458 at
            // a24733f, main at 0835ffd registered sprechen.go:50-52, the module sprechen)
            Route("POST", "/napi/sprechen/hoeren", "internal/napi/sprechen.go:52, hoeren shared with the dictation, {text} or {fehler}", sends = setOf("text", "fehler")),
            // a followed turn (owner 2026-12-07, 23:40: „… gewisse Transparenz zum User“; mdopp/homes#474, main at 0835ffd,
            // registered sprechen.go:50-51)
            Route(
                "POST", "/napi/sprechen",
                "internal/napi/sprechen.go:68-111, {text, verfolgen} :69-72, HA's own intents first {antwort, erledigt?} :87-93, " +
                    "verfolgen :96-99 → sprechen_zug.go:92-101 202 {zug, stand} :100, 429 {fehler} :95; {antwort, wahl?, hinweis?} " +
                    "sprechen_zug.go:125-143, refusals {fehler}",
                body = setOf("text", "verfolgen"), required = setOf("text"),
                // from outside the house 409 draussen.go nurDaheim, and an answer with grund and seite (mdopp/homes#550)
                sends = setOf("antwort", "erledigt", "wahl", "hinweis", "fehler", "zug", "stand", "grund", "seite"),
            ),
            Route(
                "GET", "/napi/sprechen/zug/{id}",
                "internal/napi/sprechen_zug.go:150-184, {zug, stand, sekunden, schritt} :157, jetzt :166, zuletzt :169, " +
                    "the end's fields :172-179 (zugAntwort :125-143), lang :181, 404 {fehler} :153",
                sends = setOf("zug", "stand", "sekunden", "schritt", "jetzt", "zuletzt", "lang", "antwort", "wahl", "hinweis", "fehler", "grund", "seite"),
            ),
            // the tool widget's calls (/napi/defs/tool, /napi/action-callback, /napi/portal/{tool}): it went (owner 2026-11-28)
            Route(
                "POST", "/napi/upload", "internal/napi/upload.go:144-145, the parts upload.go:214-232",
                body = setOf("filename", "file"), required = setOf("file"), sends = setOf("ok", "error", "id", "files"),
            ),
            Route(
                "POST", "/napi/merken", "internal/napi/merken.go:49-94, registered napi.go:233 (homes#120)",
                body = setOf("text", "fragen"), required = setOf("text"),
                sends = setOf("titel", "art", "kurz", "schon", "teilweise", "notiz", "link", "error"),
            ),
            // Daten sichern (homes#208 at ad8c269, routes sicherung.go:112-118; errors {fehler} :121-124).
            Route(
                "GET", "/napi/sicherung/stand", "internal/napi/sicherung.go:283-291, the shape :208-220; sozial since homes#341",
                sends = setOf("quellen", "whatsapp", "signal", "sms", "sozial", "zuletzt", "dateien", "bytes", "wartend", "frei_bytes", "fehler"),
            ),
            Route(
                "POST", "/napi/sicherung/fehlend", "internal/napi/sicherung.go:301-339, an entry :294-297",
                body = setOf("quelle", "dateien", "pfad", "groesse"), required = setOf("quelle", "dateien"),
                sends = setOf("fehlend", "fehler"),
            ),
            Route(
                "POST", "/napi/sicherung/uploads", "internal/napi/sicherung.go:479-539",
                body = setOf("quelle", "pfad", "groesse", "geaendert"), required = setOf("quelle", "pfad", "groesse"),
                sends = setOf("id", "offset", "fehler"),
            ),
            Route(
                "HEAD", "/napi/sicherung/uploads/{id}", "internal/napi/sicherung.go:541-555",
                headers = setOf("Upload-Offset"),
            ),
            Route(
                "PATCH", "/napi/sicherung/uploads/{id}", "internal/napi/sicherung.go:588-676",
                sends = setOf("offset", "fertig", "fehler"), headers = setOf("Upload-Offset"),
            ),
            // The archive key and the contacts (mdopp/homes main at 7c88b6c, the merge of homes#210).
            Route(
                "GET", "/napi/sicherung/schluessel", "internal/napi/sicherung.go:304-318, registered :129",
                sends = setOf("empfaenger", "fehler"),
            ),
            Route(
                "POST", "/napi/kontakte",
                "internal/napi/kontakte.go:49-122 (text/vcard :65-69), registered napi.go:242, the reply internal/caldav/spiegel.go:277-282",
                sends = setOf("kontakte", "neu", "geaendert", "entfernt", "fehler"),
            ),
            // Daten erfragen (owner 2026-11-28; owner field test 2026-11-29: one's own contacts first, a contact in no
            // book asked at once, prefilled): mdopp/homes#405 at c219465, not merged yet.
            Route(
                "POST", "/napi/kontakte/fragen",
                "internal/napi/kontakte_fragen.go:107-125, the body :59-66, registered :51-57 (module kontakte); where :130-178 " +
                    "(409 kandidaten :159, 404 a uid gone :164), the answer :210-212; refusals {ok:false,error} refuse: darf :76-88 " +
                    "(403 :81, 503 :83), 400 :116, :118, 502 :140, 503 :196",
                body = setOf("name", "telefon", "mail", "uid"),
                sends = setOf("ok", "wo", "kontakt", "vorname", "link", "text", "fehlt", "telefon", "mail", "gueltig_bis", "error", "kandidaten", "uid"),
            ),
            // „Link schicken“ / „Kontaktdaten erfragen“ (owner 2026-11-28): mdopp/homes main at c37aa28, the merge of #402
            // (the answer into the sender's own contacts, any paired person); no body read.
            Route(
                "POST", "/napi/kontakte/einladen",
                "internal/napi/kontakte_fragen.go:91-105 (mdopp/homes#405 at c219465), the answer :104, registered :56 (module kontakte); " +
                    "refusals {ok:false,error} refuse: darf :76-88 (403 :81; 503 :83), 503 :100",
                sends = setOf("ok", "link", "text", "gueltig_bis", "error"),
            ),
            // Kontakt austauschen (owner 2026-11-28): mdopp/homes#398 at 1a55a21, not merged yet; registered teilen.go:45-48
            // (module kontakte); refusals {ok:false,error} teilenNein :70-88 (404, 410, 400, 429 + Retry-After), person :52-67 (403, 503).
            Route(
                "POST", "/napi/teilen", "internal/napi/teilen.go:101-117, the body :106-109, the answer :116",
                body = setOf("vorname"), sends = setOf("ok", "id", "link", "gueltig_bis", "error"),
            ),
            Route(
                "PUT", "/napi/teilen/{id}", "internal/napi/teilen.go:140-182 at mdopp/homes#402 (2c1d71e; eintragen any person's, no 403), the body :133-138 (karte, wlan internal/teilen/teilen.go:53-91 at mdopp/homes#410: karte.spitznamen, karte.profile [{plattform, name}] :65-73)",
                body = setOf("vorname", "karte", "wlan", "eintragen"), sends = setOf("ok", "error"),
            ),
            // Kontakt austauschen rund (owner feedback 2026-11-28): mdopp/homes#402 at 2c1d71e, not merged yet; eingang :211-231, its kandidat :217-221.
            Route(
                "GET", "/napi/teilen/{id}", "internal/napi/teilen.go:184-199, the answer :194-198, eingang :235-265",
                sends = setOf(
                    "ok", "geoeffnet", "eingetragen", "gueltig_bis", "error",
                    "eingang", "id", "name", "initialen", "felder", "art", "wert", "kandidat", "uid", "gruende", "stand",
                ),
            ),
            Route(
                "POST", "/napi/teilen/{id}/uebernehmen", "internal/napi/teilen.go:299-349, the body :305-307, the answer :323, :345-348 (korrektur korrekturVon, korrekturen.go:64), 400 :320, 409 :326, :336",
                body = setOf("ziel"), sends = setOf("ok", "name", "korrektur", "error"),
            ),
            Route("DELETE", "/napi/teilen/{id}", "internal/napi/teilen.go:194-205", sends = setOf("ok", "error")),
            // Kontakt prüfen lassen (owner 2026-11-07 and 2026-11-08; mdopp/homes feat/kontakt-v2, homes#304; registered korrekturen.go:101-107, napi.go:329)
            Route(
                "GET", "/napi/kontakte/korrekturen",
                "internal/napi/korrekturen.go:53-84, a correction :36-41 and its change :31-34, the change internal/kontaktantwort/felder.go:243-263 (art spitzname, profil since mdopp/homes#410; ueber, gruppe, zusatz since mdopp/homes#411; nachher_label since mdopp/homes#416, main at 8df2018; art name, vorher_name, nachher_name, erzwingen since mdopp/homes#429 at 2c956f8, a whole name internal/kontaktantwort/name.go:25-30), an address felder.go:15-22 (strasse the one street line, Zeilenweise)",
                sends = setOf(
                    "korrekturen", "id", "uid", "name", "aenderungen", "nr", "art", "vorher", "nachher", "vorher_art", "nachher_art", "nachher_label",
                    "vorher_haupt", "nachher_haupt", "vorher_adresse", "nachher_adresse", "strasse", "plz", "ort", "land", "bild", "fehler",
                    "erzwingen", "vorname", "nachname", "anzeige",
                    // a name 1:1 (the folded vorher_name/nachher_name and zusatz gone with mdopp/homes PR 8) (mdopp/homes#433 at 03cd744: internal/kontaktantwort/felder.go:270-275, the name internal/namen/name.go:12-24)
                    "vorher_teile", "nachher_teile", "praefix", "weitere", "suffix", "phon_vorname", "phon_weitere", "phon_nachname", "zeile", "version",
                ),
            ),
            Route(
                "POST", "/napi/kontakte/korrekturen/{id}", "internal/napi/korrekturen.go (namen and karte since mdopp/homes#433; abweichend gone with mdopp/homes PR 8)",
                body = setOf("geschrieben", "namen", "karte"), sends = setOf("ok", "fehler"),
            ),
            // frisch vor dem Schreiben (owner 2026-12-01; mdopp/homes feat/frisch-vor-dem-schreiben): internal/napi/korrekturen.go frisch and
            // eineKarte, the card read by karte; the answer's korrektur korrekturVon, the keys of GET /napi/kontakte/korrekturen's one
            Route(
                "POST", "/napi/kontakte/korrekturen/{id}/frisch", "internal/napi/korrekturen.go (frisch, karte), kontaktantwort/frisch.go (Store.Frisch, Passt)",
                body = setOf("karte"), required = setOf("karte"),
                sends = setOf(
                    "korrektur", "fehler", "id", "uid", "name", "aenderungen", "nr", "art", "vorher", "nachher", "vorher_art", "nachher_art", "nachher_label",
                    "vorher_haupt", "nachher_haupt", "vorher_adresse", "nachher_adresse", "strasse", "plz", "ort", "land", "bild", "erzwingen",
                    "vorname", "nachname", "anzeige", "vorher_teile", "nachher_teile", "praefix", "weitere", "suffix", "phon_vorname", "phon_weitere",
                    "phon_nachname", "zeile", "version",
                ),
            ),
            Route(
                "POST", "/napi/kontakte/karte", "internal/napi/korrekturen.go (eineKarte, karte); asked by live.go karteOut",
                body = setOf("karte"), required = setOf("karte"), sends = setOf("ok", "fehler"),
            ),
            // Sicherung zurückholen (mdopp/homes main at 433fb1a, the merge of homes#219 for homes#209; registered sicherung.go:131-132).
            Route(
                "GET", "/napi/sicherung/letzte", "internal/napi/sicherung_letzte.go:211-220, an entry :105-109",
                sends = setOf("quellen", "signal", "whatsapp", "pfad", "groesse", "geaendert", "fehler"),
            ),
            Route(
                "GET", "/napi/sicherung/letzte/{quelle}/{pfad...}",
                "internal/napi/sicherung_letzte.go:222-256 (http.ServeContent: Range, Content-Range; ETag :254), media :258-307",
                sends = setOf("fehler"), headers = setOf("Range", "Content-Range", "ETag"),
            ),
            // The Homes account (mdopp/homes main at 7adc744, the merge of homes#220, homes#218): vCard and iCalendar, refusals {fehler}.
            // Writable (owner 2026-11-05): mdopp/homes main at 2b48e4a, the merge of homes#278; ?schreibbar=1 and the writes; the app reads the ETag header.
            // Pictures (owner 2026-11-05): mdopp/homes main at b587744, the merge of homes#287; a card's Immich face (homes-foto.PHOTO,
            // X-HOMES=immich) and the Fotos link added internal/pages/kontakt_sprung.go:185-241, dropped again on a write :255-277.
            Route(
                "GET", "/napi/gemeinsam/kontakte",
                "internal/napi/gemeinsam.go:85-105 (schreibbar :86, each card through Karte :100), the person and refusals :63-82, " +
                    "ETag :198-213, registered :54, napi.go:328; the face and links internal/pages/kontakt_sprung.go:185-241",
                query = mapOf("schreibbar" to setOf("1")), sends = setOf("fehler"), headers = setOf("If-None-Match", "ETag"),
            ),
            Route(
                "GET", "/napi/gemeinsam/kalender",
                "internal/napi/gemeinsam.go:109-120 (schreibbar :111), the stream internal/caldav/gemeinsam.go, ETag :198-213, registered :55",
                query = mapOf("schreibbar" to setOf("1")), sends = setOf("fehler"), headers = setOf("If-None-Match", "ETag"),
            ),
            Route(
                "PUT", "/napi/gemeinsam/kalender/{kalender}/{uid}",
                "internal/napi/gemeinsam.go:130-176 (412 :155-159), internal/caldav/schreiben.go, registered :56-59",
                sends = setOf("fehler"), headers = setOf("If-Match", "If-None-Match", "ETag"),
            ),
            Route(
                "PUT", "/napi/gemeinsam/kontakte/{uid}", "internal/napi/gemeinsam.go:130-176, registered :56-59",
                sends = setOf("fehler"), headers = setOf("If-Match", "If-None-Match", "ETag"),
            ),
            Route(
                "DELETE", "/napi/gemeinsam/kalender/{kalender}/{uid}", "internal/napi/gemeinsam.go:130-176, the Papierkorb :180-196",
                sends = setOf("fehler"), headers = setOf("If-Match"),
            ),
            Route(
                "DELETE", "/napi/gemeinsam/kontakte/{uid}", "internal/napi/gemeinsam.go:130-176, the Papierkorb :180-196",
                sends = setOf("fehler"), headers = setOf("If-Match"),
            ),
            // Standortverlauf (mdopp/homes main at 145ec05, the merge of homes#212).
            Route(
                "GET", "/napi/standort",
                "internal/napi/standort.go:115-122 (refusals :88-112), registered :84, napi.go:249",
                sends = setOf("verbunden", "seit", "fehler", "grund"),
            ),
            Route(
                "POST", "/napi/standort",
                "internal/napi/standort.go:126-177, the point :49-56, registered :85, napi.go:249",
                body = setOf("punkte"), sends = setOf("angenommen", "verworfen", "fehler", "grund"),
            ),
            // Standortverlauf übernehmen (mdopp/homes#234 at adc0e27, not merged yet; registered standort_import.go:109-117,
            // standort.go:90; refusals {fehler} sicherung.go, {fehler, grund} standort.go standortFehler).
            Route(
                "POST", "/napi/standort/import", "internal/napi/standort_import.go:190-257",
                body = setOf("name", "groesse"), required = setOf("name", "groesse"),
                sends = setOf("id", "offset", "fehler", "grund"),
            ),
            Route(
                "HEAD", "/napi/standort/import/{id}", "internal/napi/standort_import.go:260-276",
                headers = setOf("Upload-Offset"),
            ),
            Route(
                "PATCH", "/napi/standort/import/{id}", "internal/napi/standort_import.go:280-356",
                sends = setOf("offset", "fertig", "fehler"), headers = setOf("Upload-Offset"),
            ),
            Route(
                "GET", "/napi/standort/import/{id}", "internal/napi/standort_import.go:426-441, the state :75-89",
                sends = setOf(
                    "name", "groesse", "stand", "format", "gelesen", "punkte", "besuche", "von", "bis",
                    "text", "fehler", "grund", "geaendert",
                ),
            ),
            // What the box can do (homes ADR 0001 §2, §10): GET mdopp/homes main at 572fb33 (the merge of homes#254),
            // with bietet, spur_id, spur, wunsch, anfordern and the POST from mdopp/homes#256 at 4936cb1, not merged yet;
            // registered napi.go:226-227, the entry internal/modul/modul.go:222-248, a refused device napi.go:236.
            Route(
                "GET", "/napi/kann", "internal/napi/kann.go:30-62 (ETag :43-49), not_found without modules :31-34 and napi.go:275-277",
                // dokumente_adresse, the device's person's own (owner 2026-11-10): mdopp/homes#338, kann.go:36-38 and modul.go's Kann
                // bereiche, the areas in Homes' one order (homes ADR 0001 §13): mdopp/homes#451
                // apps_url, Laib's list of the box's pages (owner 2026-12-09): mdopp/homes#478, kann.go's c.AppsURL and modul.go's Kann
                // app_version, the app's newest fixed release (owner 2026-12-27): mdopp/homes#611, internal/appversion; app_version_test, the newest of any kind, beside it
                sends = setOf("version", "module", "app", "dokumente_adresse", "bereiche", "apps_url", "app_version", "app_version_test") + KANN_MODUL + KANN_BEREICH + setOf("ok", "reason"),
                headers = setOf("If-None-Match", "ETag"),
            ),
            // Start's order (owner 2026-12-06: one Start for the web and the app): the homes PR feat/start-wie-app;
            // registered napi.go:184, the list modul.Start (internal/modul/bereich.go); an older Homes: 404.
            Route("GET", "/napi/start", "internal/napi/start.go:14-16", sends = setOf("abschnitte")),
            // what matters now (owner 2026-12-07, 2026-12-10: the live notification and the badge; mdopp/homes#483); wartet's
            // anzahl, satz, liste the one count of what waits (owner 2026-12-11, mdopp/homes#484, internal/warten)
            Route(
                "GET", "/napi/jetzt", "internal/napi/jetzt.go jetztAntwort, jetztZeile, jetztWartet (wartet for an admin only)",
                sends = setOf("gut", "zeilen", "wartet", "art", "text", "seite", "id", "anzahl", "satz", "liste", "entscheidungen", "fragen", "inbox"),
            ),
            Route(
                "POST", "/napi/kann/anfordern", "internal/napi/kann.go:85-127, the reply the module's entry :122-126",
                body = setOf("modul"), required = setOf("modul"),
                sends = KANN_MODUL + setOf("ok", "reason", "error"),
            ),
            // Teilen → Musik (owner 2026-11-04): mdopp/homes main at e46de44 (the merge of homes#270);
            // registered with the musik module, 404 without it.
            Route(
                "POST", "/napi/musik", "internal/napi/napi.go:317, the handler internal/musik/musik.go:96-148",
                body = setOf("file"), required = setOf("file"), sends = setOf("ok", "dateien", "error", "reason"),
            ),
            // The person's modules and setup tasks (owner 2026-11-04): mdopp/homes main at cc8a5ea (the merge of homes#269);
            // the start screen's fields at mdopp/homes main 0ead43d (the merge of homes#391): registered
            // napi.go:264-265.
            Route(
                "GET", "/napi/einrichtung",
                "internal/napi/einrichtung.go:18-41, the answer internal/einrichten/einrichten.go:345-389 (Antwort, NapiModul, " +
                    "NapiAufgabe with dringend :388), built :393-443, bereiche :446-457 from Bereich :137-140 and Neu :145-148, " +
                    "their lines cmd/homes/module.go:395-428 (auftraege: mdopp/homes#465)",
                sends = EINRICHTUNG + setOf("ok", "reason"),
            ),
            Route(
                "POST", "/napi/einrichtung/apps", "internal/napi/einrichtung.go:28-44, the GET's answer :44",
                body = setOf("pakete"), sends = EINRICHTUNG + setOf("ok", "reason", "error"),
            ),
            // Auslöser (homes ADR 0004 §1, §2, §4, §5, §8, §9, owner 2026-11-26/27): mdopp/homes feat/tag-ergebnis at
            // 5ce5585 (homes#387, not merged yet); registered with the geraete module, internal/napi/napi.go:327, routes
            // ausloeser.go:101-107 and ausloeser_automationen.go:25-31; refusals {ok:false, error} ausloeser.go:109-111;
            // 404 without HA.
            Route(
                "POST", "/napi/ausloeser",
                // a tag :73-99 ({aktion, text} :85-87, scanner-fragen's wahl, answered with fuer; §9: ergebnisse and its text
                // :91-97, only for a tag with automations, else no text and the app says „<Name> – gemeldet“)
                "internal/napi/ausloeser.go:119-154, a tag :73-99",
                body = setOf("art", "tag", "zustand", "ladeart", "fuer"), required = setOf("art"),
                sends = setOf("ok", "name", "aktion", "text", "oeffnen", "wahl", "id", "titel", "ergebnisse", "automation", "lief", "grund", "error", "reason"),
            ),
            Route(
                // §5: uri is <HOMES_PUBLIC_URL>/tag/<id> (:214, tagaktion's URI)
                "POST", "/napi/ausloeser/tag", "internal/napi/ausloeser.go:159-215, aktion :163, :169-172, :207-214",
                // §2: an optional tag names or renames that id; 409 a name taken, 400 an empty or too long one;
                // §4: an optional aktion, absent unchanged, "" back to HA, 400 for one the box lacks
                body = setOf("name", "tag", "aktion"), required = setOf("name"),
                sends = setOf("ok", "tag", "uri", "aktion", "error", "reason"),
            ),
            Route(
                "DELETE", "/napi/ausloeser/tag/{tag}", "internal/napi/ausloeser.go:217-232",
                sends = setOf("ok", "error", "reason"),
            ),
            Route(
                "GET", "/napi/ausloeser/tags", "internal/napi/ausloeser.go:237-264, a tag's automationen {id, name} :251",
                // §9: a tag's zuletzt {wann RFC 3339 UTC, person? a login, text} :247-258
                sends = setOf(
                    "ok", "tags", "tag", "name", "aktion", "automationen", "id", "vorschlaege", "aktionen", "titel",
                    "zuletzt", "wann", "person", "text", "error", "reason",
                ),
            ),
            // A tag's automations (§8): internal/napi/ausloeser_automationen.go; the sentence first, then bestaetigt.
            Route(
                "GET", "/napi/automationen", "internal/napi/ausloeser_automationen.go:36-53",
                query = mapOf("q" to null),
                sends = setOf("ok", "automationen", "id", "entity_id", "name", "an", "zuletzt_ms", "weg", "error", "reason"),
            ),
            Route(
                "POST", "/napi/ausloeser/tag/{tag}/verbinden", "internal/napi/ausloeser_automationen.go:51-83",
                body = setOf("automation", "satz", "bestaetigt"),
                sends = setOf("ok", "satz", "bestaetigen", "freigabe_noetig", "wartet", "freigabe", "bote", "error", "reason"),
            ),
            Route(
                "POST", "/napi/ausloeser/tag/{tag}/loesen", "internal/napi/ausloeser_automationen.go:51-83",
                body = setOf("automation", "satz", "bestaetigt"),
                sends = setOf("ok", "satz", "bestaetigen", "freigabe_noetig", "wartet", "freigabe", "bote", "error", "reason"),
            ),
            Route(
                "POST", "/napi/ausloeser/tag/{tag}/neu", "internal/napi/ausloeser_automationen.go:51-83, bote :78-80",
                body = setOf("automation", "satz", "bestaetigt"),
                sends = setOf("ok", "satz", "bestaetigen", "freigabe_noetig", "wartet", "freigabe", "bote", "error", "reason"),
            ),
            Route(
                "GET", "/napi/ausloeser/freigabe/{id}", "internal/napi/ausloeser_automationen.go:86-93",
                sends = setOf("ok", "stand", "satz", "wunsch", "error", "reason"),
            ),
        )

        /** Where Homes reads the token: `bearerOf`, internal/napi/napi.go:208-211. */
        const val HOMES_AUTH_HEADER = "Authorization"
        const val HOMES_AUTH_SCHEME = "Bearer"

        /** The domains Homes draws as a card: `cards.Domains`, internal/cards/pages.go:27-28 (a robot vacuum since mdopp/homes#498). */
        val HOMES_CARD_DOMAINS = setOf("sensor", "binary_sensor", "cover", "light", "switch", "climate", "media_player", "lock", "vacuum")

        /**
         * Homes' pages (cmd/homes/main.go:61-75). Not "/" and not "/healthz": "/"
         * and every path Homes does not serve land on Start (main.go:77), so a
         * wrong page would never fail loudly — only this list catches it.
         */
        val PAGES = setOf("/start", "/gast/display", "/raeume", "/energie", "/kalender", "/notizen", "/dokumente", "/box", "/box/geraete", "/pair-device", "/standort", "/daten-sichern", "/meine-daten", "/fuer-dich", "/einkauf", "/musik", "/gesehen", "/musik-fuer-dich", "/platte", "/rezepte", "/einkauf/rezepte", "/kontakte", "/hoeren-sehen", "/familie", "/box/gaeste", "/box/personen")

        /** What the widgets and the pairing need: each must be declared. */
        val NEEDED = setOf(
            "GET /napi/assistent", "POST /napi/koppeln", "GET /napi/box/home",
            "POST /napi/ha/call", "GET /napi/portal/state", "GET /napi/geraet", "GET /napi/geraet/karte",
            "GET /napi/portal/favorites", "GET /napi/portal/start/addable",
            "POST /napi/portal/watch", "GET /napi/portal/events",
            "POST /napi/upload",
            "POST /napi/merken",
            "GET /napi/sicherung/stand", "POST /napi/sicherung/fehlend", "POST /napi/sicherung/uploads",
            "HEAD /napi/sicherung/uploads/{id}", "PATCH /napi/sicherung/uploads/{id}",
            "GET /napi/sicherung/schluessel", "POST /napi/kontakte", "POST /napi/kontakte/korrekturen/{id}/frisch", "POST /napi/kontakte/karte", "POST /napi/kontakte/fragen", "POST /napi/kontakte/einladen", "POST /napi/teilen", "PUT /napi/teilen/{id}", "GET /napi/teilen/{id}", "DELETE /napi/teilen/{id}",
            "POST /napi/teilen/{id}/uebernehmen",
            "GET /napi/sicherung/letzte", "GET /napi/sicherung/letzte/{quelle}/{pfad...}",
            "GET /napi/standort", "POST /napi/standort",
            "POST /napi/standort/import", "HEAD /napi/standort/import/{id}",
            "PATCH /napi/standort/import/{id}", "GET /napi/standort/import/{id}",
            "GET /napi/gemeinsam/kontakte", "GET /napi/gemeinsam/kalender",
            "PUT /napi/gemeinsam/kalender/{kalender}/{uid}", "PUT /napi/gemeinsam/kontakte/{uid}",
            "DELETE /napi/gemeinsam/kalender/{kalender}/{uid}", "DELETE /napi/gemeinsam/kontakte/{uid}",
            "GET /napi/kann", "GET /napi/start", "POST /napi/kann/anfordern",
            "GET /napi/einrichtung", "POST /napi/einrichtung/apps", "POST /napi/musik",
            "POST /napi/ausloeser", "POST /napi/ausloeser/tag", "GET /napi/ausloeser/tags",
            "DELETE /napi/ausloeser/tag/{tag}",
            "GET /napi/automationen", "POST /napi/ausloeser/tag/{tag}/verbinden", "POST /napi/ausloeser/tag/{tag}/loesen",
            "POST /napi/ausloeser/tag/{tag}/neu", "GET /napi/ausloeser/freigabe/{id}",
            "POST /napi/netzlaufwerk", "GET /napi/unterwegs", "POST /napi/unterwegs", "GET /napi/einkauf", "POST /napi/einkauf", "POST /napi/einkauf/gesagt",
            "GET /napi/musik", "POST /napi/musik/datei", "GET /napi/gesehen", "GET /napi/fuer-dich", "POST /napi/fuer-dich", "GET /napi/gaeste", "POST /napi/gaeste", "POST /napi/anzeige/koppeln", "GET /napi/anzeige", "POST /napi/anzeige", "GET /napi/anzeige/bild.png", "POST /napi/anzeige/tipp", "GET /napi/anzeigen", "POST /napi/anzeigen", "GET /napi/notizen", "POST /napi/notizen", "GET /napi/kontakte", "POST /napi/kontakte/tun", "GET /napi/dokumente", "POST /napi/dokumente", "GET /napi/energie", "GET /napi/geraete", "POST /napi/geraete", "GET /napi/rezepte", "POST /napi/wuensche",
            "GET /napi/discogs", "POST /napi/discogs", "POST /napi/platte", "POST /napi/platte/dazu", "GET /napi/platte/bild",
            "GET /napi/messen", "POST /napi/messen/{id}/antwort", "POST /napi/messen/{id}/ergebnis",
            "GET /napi/auftraege", "POST /napi/auftraege", "GET /napi/auftraege/{id}", "POST /napi/auftraege/{id}/nachricht",
            "POST /napi/auftraege/{id}/anhang", "GET /napi/auftraege/{id}/anhang/{aid}", "GET /napi/auftraege/modelle", "POST /napi/auftraege/{id}/modell",
            "POST /napi/auftraege/diktat", "POST /napi/auftraege/{id}/los", "POST /napi/auftraege/{id}/anhalten", "POST /napi/auftraege/{id}/brief",
            "DELETE /napi/auftraege/{id}",
            "POST /napi/sprechen/hoeren", "POST /napi/sprechen", "GET /napi/sprechen/zug/{id}",
            "GET /napi/hoeren/podcasts", "POST /napi/hoeren/podcasts", "POST /napi/hoeren/podcasts/beenden", "GET /napi/hoeren/podcasts/suche", "GET /napi/hoeren/podcasts/bild", "POST /napi/hoeren/stelle",
            "GET /napi/hoeren/buecher", "GET /napi/hoeren/buecher/{id}", "GET /napi/hoeren/buecher/{id}/datei/{datei}",
            "GET /napi/hoeren/ueber", "GET /napi/hoeren/radio", "GET /napi/hoeren/radio/suche", "POST /napi/hoeren/radio", "POST /napi/hoeren/radio/weg",
            "GET /napi/hoeren/lautsprecher", "POST /napi/hoeren/lautsprecher", "POST /napi/hoeren/lautsprecher/holen", "POST /napi/hoeren/lautsprecher/steuern",
            "GET /napi/hoeren/party", "POST /napi/hoeren/party",
            "GET /napi/hoeren/laeuft", "POST /napi/hoeren/laeuft", "POST /napi/hoeren/laeuft/umziehen", "GET /napi/hoeren/laeuft/liste", "POST /napi/hoeren/laeuft/liste",
            "GET /napi/skills", "POST /napi/skills/{name}/bearbeiten", "POST /napi/skills/{name}/ausprobieren", "POST /napi/skills/neu",
        )

        const val NAPI = "cloud.dopp.homes.data.Napi"
        const val NAPI_FILE = "app/src/main/java/cloud/dopp/homes/data/Napi.kt"

        /** The one OkHttpClient, copied per caller's timeouts. */
        const val HTTP_FILE = "app/src/main/java/cloud/dopp/homes/data/HomesHttp.kt"

        /** The one file that turns an endpoint into an HTTP request. */
        const val REQUEST_FILE = "app/src/main/java/cloud/dopp/homes/data/NapiRequest.kt"
        const val BILDER_FILE = "app/src/main/java/cloud/dopp/homes/seite/Bilder.kt"
        const val GAST_FILE = "app/src/main/java/cloud/dopp/homes/ui/Gast.kt"
        const val HOLEN_FILE = "app/src/main/java/cloud/dopp/homes/neu/Herunterladen.kt"

        /** The files that read Homes' replies: their keys come from Napi, never spelled here. */
        val PARSERS = listOf(
            "app/src/main/java/cloud/dopp/homes/data/ApiClient.kt",
            "app/src/main/java/cloud/dopp/homes/data/BoxApiClient.kt",
            "app/src/main/java/cloud/dopp/homes/data/Assistent.kt",
            "app/src/main/java/cloud/dopp/homes/realtime/RealtimeProtocol.kt",
            "app/src/main/java/cloud/dopp/homes/data/SicherungClient.kt",
            "app/src/main/java/cloud/dopp/homes/data/StandortClient.kt",
            "app/src/main/java/cloud/dopp/homes/data/StandortImportClient.kt",
            "app/src/main/java/cloud/dopp/homes/data/GemeinsamClient.kt",
            "app/src/main/java/cloud/dopp/homes/data/KannClient.kt",
            "app/src/main/java/cloud/dopp/homes/kann/Kann.kt",
            "app/src/main/java/cloud/dopp/homes/kann/KannStore.kt",
            "app/src/main/java/cloud/dopp/homes/einrichtung/Einrichtung.kt",
            "app/src/main/java/cloud/dopp/homes/einrichtung/EinrichtungLeser.kt",
            "app/src/main/java/cloud/dopp/homes/hochladen/MusikClient.kt",
            "app/src/main/java/cloud/dopp/homes/ausloeser/AusloeserClient.kt",
            "app/src/main/java/cloud/dopp/homes/fragen/FragenClient.kt",
            "app/src/main/java/cloud/dopp/homes/teilen/AustauschClient.kt",
            "app/src/main/java/cloud/dopp/homes/teilen/EinladenClient.kt",
            "app/src/main/java/cloud/dopp/homes/teilen/Austausch.kt",
            "app/src/main/java/cloud/dopp/homes/messen/MessenClient.kt",
            "app/src/main/java/cloud/dopp/homes/laufwerk/LaufwerkClient.kt",
            "app/src/main/java/cloud/dopp/homes/einkauf/EinkaufClient.kt",
            "app/src/main/java/cloud/dopp/homes/ui/Blatt.kt",
            "app/src/main/java/cloud/dopp/homes/hoeren/MusikDateienActivity.kt",
            "app/src/main/java/cloud/dopp/homes/hoeren/SehenActivity.kt",
            "app/src/main/java/cloud/dopp/homes/hoeren/WuenscheActivity.kt",
            "app/src/main/java/cloud/dopp/homes/hoeren/PlatteActivity.kt",
            "app/src/main/java/cloud/dopp/homes/auftraege/AuftraegeClient.kt",
            "app/src/main/java/cloud/dopp/homes/auftraege/Skill.kt",
            "app/src/main/java/cloud/dopp/homes/sprechen/SprechenClient.kt",
            "app/src/main/java/cloud/dopp/homes/hoeren/player/HoerenClient.kt",
        )

        private val literal = Regex(""""((?:[^"\\]|\\.)*)"""")

        /** Two paths are the same route: equal segments, a `{…}` on either side matches one segment. */
        fun same(a: String, b: String): Boolean {
            val x = a.substringBefore('?').trimEnd('/').split('/')
            val y = b.substringBefore('?').trimEnd('/').split('/')
            return x.size == y.size && x.indices.all { i ->
                x[i] == y[i] || (x[i].startsWith("{") && y[i].isNotEmpty()) || (y[i].startsWith("{") && x[i].isNotEmpty())
            }
        }

        /** A line without its comment: KDoc and `//` lines quote JSON for the reader, not the wire. */
        fun code(line: String): String {
            val t = line.trim()
            if (t.startsWith("*") || t.startsWith("/*") || t.startsWith("//")) return ""
            val i = line.indexOf("// ")
            return if (i >= 0) line.substring(0, i) else line
        }

        /** Every string literal in the main sources' code, with where it stands. */
        fun literals(files: List<File> = RepoFiles.mainKotlin()): List<Pair<String, String>> = files.flatMap { f ->
            f.readLines().flatMapIndexed { i, line ->
                literal.findAll(code(line)).map { "${RepoFiles.relative(f)}:${i + 1}" to it.groupValues[1] }.toList()
            }
        }

        fun file(rel: String) = File(RepoFiles.root, rel)
    }

    // --- Napi's declarations, read by reflection --------------------------------

    /** One declared call, as plain values. */
    class Declared(
        val name: String,
        val method: String,
        val path: String,
        val query: List<String>,
        val allowed: Map<String, List<String>>,
        val body: List<String>,
        val reads: Set<String>,
        val accept: String?,
        val events: List<String>,
        val headers: List<String>,
        val replyHeaders: List<String>,
    ) {
        override fun toString() = "$name ($method $path)"
    }

    private val napi: Class<*> by lazy { Class.forName(NAPI) }

    /** Every static field of [c] but its INSTANCE, by name. */
    private fun statics(c: Class<*> = napi): Map<String, Any?> =
        c.declaredFields.filter { Modifier.isStatic(it.modifiers) && it.name != "INSTANCE" }
            .associate { f -> f.isAccessible = true; f.name to f.get(null) }

    /** The keys a reply shape names: its constant strings. */
    private fun keysOf(shape: Any): Set<String> =
        statics(shape.javaClass).values.filterIsInstance<String>().toSet()

    @Suppress("UNCHECKED_CAST")
    private val declared: List<Declared> by lazy {
        statics().filter { (_, v) -> v != null && v.javaClass.simpleName == "Endpoint" }.map { (name, e) ->
            e!!
            Declared(
                name = name,
                method = Reach.get(e, "method").toString(),
                path = Reach.get(e, "path") as String,
                query = Reach.get(e, "query") as List<String>,
                allowed = Reach.get(e, "allowed") as Map<String, List<String>>,
                body = Reach.get(e, "body") as List<String>,
                reads = (Reach.get(e, "reply") as List<Any>).flatMap { keysOf(it) }.toSet(),
                accept = Reach.get(e, "accept") as String?,
                events = runCatching { Reach.get(e, "events") as List<String> }.getOrDefault(emptyList()),
                headers = Reach.get(e, "headers") as List<String>,
                replyHeaders = Reach.get(e, "replyHeaders") as List<String>,
            )
        }
    }

    /**
     * The Homes routes a declared call reaches: its own; for a path with a `{…}`
     * Homes does not have as such, the routes it is filled in to.
     */
    private fun routesOf(d: Declared): List<Route> {
        val exact = HOMES.filter { it.method == d.method && it.path == d.path }
        if (exact.isNotEmpty()) return exact
        return HOMES.filter { it.method == d.method && same(d.path, it.path) }
    }

    private fun failures(check: (Declared, Route) -> List<String>): List<String> =
        declared.flatMap { d -> routesOf(d).flatMap { r -> check(d, r).map { "$d against $r: $it" } } }

    @Test
    fun napiDeclaresItsCallsAsEndpoints() {
        assertTrue("Napi declares no endpoint (method, path, query, body, reply)", declared.isNotEmpty())
    }

    @Test
    fun everyCallIsAHomesRouteWithItsMethod() {
        assertTrue("no endpoints", declared.isNotEmpty())
        val wrong = declared.filter { routesOf(it).isEmpty() }
        assertTrue("not served by Homes with that method:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun everyQueryParameterIsOneHomesReads() {
        assertTrue("no endpoints", declared.isNotEmpty())
        val wrong = failures { d, r ->
            val out = mutableListOf<String>()
            d.query.filter { it !in r.query.keys }.forEach { out += "Homes reads no query parameter '$it'" }
            r.required.filter { it in r.query.keys && it !in d.query }.forEach { out += "Homes needs '$it'" }
            for ((k, values) in r.query) {
                if (values == null || k !in d.query) continue
                val sent = d.allowed[k]
                if (sent == null) {
                    out += "'$k' takes only $values in Homes; the app must declare which it sends"
                } else {
                    sent.filter { it !in values }.forEach { out += "Homes refuses $k=$it" }
                }
            }
            out
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun everyBodyFieldIsOneHomesReads() {
        assertTrue("no endpoints", declared.isNotEmpty())
        val wrong = failures { d, r ->
            d.body.filter { it !in r.body }.map { "Homes reads no body field '$it'" } +
                r.required.filter { it in r.body && it !in d.body }.map { "Homes needs body field '$it'" }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun everyReplyKeyTheAppReadsIsOneHomesSends() {
        assertTrue("no endpoints", declared.isNotEmpty())
        val wrong = failures { d, r -> d.reads.filter { it !in r.sends }.map { "Homes never sends '$it'" } }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** The resumable upload's offset header goes and comes where Homes reads and sends it. */
    @Test
    fun everyHeaderIsOneHomesReadsOrSends() {
        assertTrue("no endpoints", declared.isNotEmpty())
        val wrong = failures { d, r -> (d.headers + d.replyHeaders).filter { it !in r.headers }.map { "Homes has no header '$it' here" } }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
        val upload = declared.filter { it.path.startsWith("/napi/sicherung/uploads/") }.associateBy { it.method }
        assertEquals(setOf("HEAD", "PATCH"), upload.keys)
        assertEquals("HEAD reads the offset", listOf("Upload-Offset"), upload.getValue("HEAD").replyHeaders)
        assertEquals("PATCH sends the offset", listOf("Upload-Offset"), upload.getValue("PATCH").headers)
    }

    @Test
    fun theStreamAsksForAndReadsWhatHomesSends() {
        val events = declared.singleOrNull { it.method == "GET" && it.path == "/napi/portal/events" }
        assertTrue("no events endpoint", events != null)
        val route = HOMES.single { it.path == "/napi/portal/events" }
        assertEquals(route.accept, events!!.accept)
        // Homes also sends active_set, but only to a watch that asks for it; the app no longer does
        assertEquals("the frames the app reads", listOf("card_state", "gemeinsam", "korrektur", "karte", "messung", "jetzt", "version", "laeuft"), events.events)
        assertTrue("a frame Homes does not send", route.events.containsAll(events.events))
    }

    /**
     * What Homes added for the app (#178, homes#30, homes#213) is read: the card's
     * page and a favorite's page.
     */
    @Test
    fun theAppReadsHomesNewFields() {
        val byName = declared.associateBy { it.name }
        assertTrue("a card's page is not read", "page" in byName.getValue("STATE").reads)
        assertTrue("a favorite's page is not read", "page" in byName.getValue("FAVORITES").reads)
    }

    @Test
    fun theAppDeclaresEveryCallItNeeds() {
        val have = declared.map { "${it.method} ${it.path}" }.toSet()
        val missing = NEEDED.filter { it !in have }
        assertTrue("not declared in Napi: $missing", missing.isEmpty())
    }

    @Test
    fun theDeviceWidgetOffersOnlyWhatHomesDrawsAsACard() {
        assertEquals(HOMES_CARD_DOMAINS, statics()["CARD_DOMAINS"])
    }

    /** No path hides in Napi outside an endpoint. */
    @Test
    fun napiHoldsNoPathOutsideAnEndpoint() {
        val stray = statics().filter { (_, v) -> v is String && v.startsWith("/napi") }
        assertTrue("paths that are not endpoints: $stray", stray.isEmpty())
    }

    @Test
    fun theTokenGoesWhereHomesReadsIt() {
        val s = statics()
        assertEquals(HOMES_AUTH_HEADER, s["AUTH_HEADER"])
        assertEquals(HOMES_AUTH_SCHEME, s["AUTH_SCHEME"])
    }

    // --- the sources, read as text ----------------------------------------------

    /** One file builds every request from an endpoint: its method, its auth header, its target. */
    @Test
    fun onlyNapiRequestBuildsARequest() {
        val req = file(REQUEST_FILE)
        assertTrue("$REQUEST_FILE does not exist", req.isFile)
        val text = req.readText()
        assertTrue("the method is not the endpoint's", text.contains(".method(method.name"))
        assertTrue("the token is not sent the way Homes reads it", text.contains(".header(Napi.AUTH_HEADER, Napi.bearer("))
        // A request is built from a builder (new or copied) or not at all, and only
        // NapiRequest holds one; the auth header's name and scheme live in Napi.
        // Teilen → Homes (owner 2026-12-08): seite/Bilder.kt asks no Homes at all — a shared page's own picture hosts, with
        // the phone browser's cookies, never the device token (bilderTragenKeinenSchluessel below)
        // Zu Gast (homes ADR 0007 §9): ui/Gast.kt asks the page behind a guest's link with its cookie; once in, the app's own
        // calls go below that link through NapiRequest like everybody's
        // The new version (owner 2026-12-27): neu/Herunterladen.kt asks GitHub's releases, without any key (HerunterladenTest)
        val elsewhere = RepoFiles.mainKotlin().filter { RepoFiles.relative(it) !in setOf(REQUEST_FILE, BILDER_FILE, GAST_FILE, HOLEN_FILE) }.flatMap { f ->
            val rel = RepoFiles.relative(f)
            // HomesHttp copies the one OkHttpClient with newBuilder(), a client and no request
            val banned = listOf(".header(", ".addHeader(", ".method(") +
                (if (rel == HTTP_FILE) emptyList() else listOf(".newBuilder()")) +
                (if (rel == NAPI_FILE) emptyList() else listOf("\"Bearer", "\"Authorization\""))
            // OkHttp's Request.Builder; WorkManager's WorkRequest.Builder (the backup job) is no HTTP request
            val builder = Regex("""(?<![A-Za-z])Request\.Builder""")
            f.readLines().mapIndexedNotNull { i, line ->
                val c = code(line)
                (banned.firstOrNull { c.contains(it) } ?: builder.find(c)?.value)?.let { "$rel:${i + 1}: $it" }
            }
        }
        assertTrue("requests built by hand:\n" + elsewhere.joinToString("\n"), elsewhere.isEmpty())
    }

    /** The one request built outside NapiRequest goes to a web page's pictures: no token, no Homes address, no Napi. */
    @Test
    fun bilderTragenKeinenSchluessel() {
        val text = file(BILDER_FILE).readText()
        listOf("Napi", "TokenStore", "ServerStore", "bearer", "AUTH_HEADER", "HomesHttp").forEach { assertFalse(it, text.contains(it)) }
    }

    @Test
    fun noFileButNapiSpellsAPath() {
        val wrong = literals().filter { (at, s) -> s.contains("/napi") && !at.startsWith("$NAPI_FILE:") }
            .map { (at, s) -> "$at: \"$s\"" }
        assertTrue("paths spelled outside Napi:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * No tail waits to be glued to a prefix: a directory of Homes' (`portal/`,
     * with or without its slash) or a leaf with its slash (`/upload`). A bare
     * word such as `upload` may be a file name; a path glued from it could still
     * not be called, since only an endpoint becomes a request. HomesPages holds whole pages, checked below.
     */
    @Test
    fun noPathIsGluedFromAPrefixAndATail() {
        val dirs = listOf("portal/", "box/", "defs/", "ha/")
        val leaves = listOf("/upload", "/action-callback", "/assistent", "/koppeln")
        val glued = literals().filterNot { (at, _) -> "/widget/HomesPages.kt:" in at }.filter { (_, s) -> dirs.any { s.startsWith(it) || s.startsWith("/$it") } || leaves.any { s.startsWith(it) } }
            .map { (at, s) -> "$at: \"$s\"" }
        assertTrue("relative /napi tails:\n" + glued.joinToString("\n"), glued.isEmpty())
    }

    /** The parsers read and write keys through Napi's names; a key spelled by hand is unchecked. */
    @Test
    fun theClientNeverSpellsAKeyItself() {
        val keys = HOMES.flatMap { it.sends + it.body + it.query.keys }.toSet()
        val access = Regex("""\.(opt\w*|put|has|get(String|Int|Long|Double|Boolean|JSONObject|JSONArray))\(\s*"""")
        val wrong = PARSERS.map(::file).flatMap { f ->
            f.readLines().flatMapIndexed { i, line ->
                val c = code(line)
                val at = "${RepoFiles.relative(f)}:${i + 1}"
                val byAccess = if (access.containsMatchIn(c)) listOf("$at: ${c.trim()}") else emptyList()
                val byName = literal.findAll(c).map { it.groupValues[1] }.filter { it in keys }
                    .map { "$at: \"$it\"" }.toList()
                byAccess + byName
            }
        }.distinct()
        assertTrue("keys spelled by hand:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** No query string is written by hand either: it comes from the endpoint's parameters. */
    @Test
    fun noQueryIsWrittenByHand() {
        val wrong = literals().filter { (_, s) -> Regex("""[?&][a-z_]+=""").containsMatchIn(s) && !s.startsWith("geo:") } // a map's, not Homes'
            .map { (at, s) -> "$at: \"$s\"" }
        assertTrue("query strings by hand:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * Every page the app opens is one Homes serves. A page path may stand only
     * in HomesPages and HomesConfig, and each one there must be Homes'.
     */
    @Test
    fun thePagesTheAppOpensAreHomes() {
        val page = Regex("""^/[a-z][a-z0-9_-]*(/[a-z0-9_-]+)*$""")
        val homes = setOf(
            "app/src/main/java/cloud/dopp/homes/widget/HomesPages.kt",
            "app/src/main/java/cloud/dopp/homes/HomesConfig.kt",
        )
        val pages = literals().filter { (_, s) -> page.matches(s) && !s.startsWith("/napi") }
        assertTrue("no page found at all", pages.isNotEmpty())
        val misplaced = pages.filter { (at, _) -> homes.none { at.startsWith("$it:") } }
        assertTrue("pages outside HomesPages/HomesConfig: $misplaced", misplaced.isEmpty())
        val foreign = pages.filter { (_, s) -> s !in PAGES }
        assertTrue("pages Homes does not serve: $foreign", foreign.isEmpty())
        assertTrue("the pairing page is not opened", pages.any { it.second == "/pair-device" })
    }

    @Test
    fun theTableItselfReadsAsHomesWritesIt() {
        HOMES.forEach { r ->
            assertTrue(r.toString(), r.method in setOf("GET", "POST", "HEAD", "PATCH", "PUT", "DELETE"))
            assertTrue(r.toString(), r.path.startsWith("/napi/"))
            assertTrue(r.toString(), r.at.startsWith("internal/napi/") || r.path in setOf("/napi/koppeln", "/napi/fuer-dich", "/napi/seite", "/napi/gaeste", "/napi/anzeige", "/napi/anzeige/koppeln", "/napi/anzeige/rezepte", "/napi/anzeige/hoeren", "/napi/anzeige/vorrat", "/napi/anzeige/folge", "/napi/anzeige/wetter", "/napi/anzeige/warten", "/napi/anzeige/cover", "/napi/anzeige/bild.png", "/napi/anzeige/tipp", "/napi/anzeigen", "/napi/listen", "/napi/wunsch", "/napi/mix", "/napi/mix/bild", "/napi/notizen", "/napi/kontakte", "/napi/kontakte/tun", "/napi/dokumente", "/napi/energie", "/napi/zertifikate", "/napi/mitbewohner"))
        }
        assertEquals(HOMES.size, HOMES.map { "${it.method} ${it.path}" }.toSet().size)
        assertTrue(same("/napi/portal/camera/{x}/snapshot", "/napi/portal/camera/{entity_id}/snapshot"))
        assertTrue(!same("/napi/portal/camera/snapshot", "/napi/portal/camera/{entity_id}/snapshot"))
        assertTrue(same("/napi/portal/{tool}", "/napi/portal/tasks"))
        assertTrue(!same("/napi/portal/{tool}", "/napi/portal/start/addable"))
    }
}
