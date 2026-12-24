#!/usr/bin/env python3
"""A fake Homes for the live-widget e2e (e2e/live_e2e.sh).

Serves over TLS what the app's live service and its widgets ask for, and logs
what the e2e asserts on, one timestamped line each:

  OPEN / CLOSE      an SSE stream on /napi/portal/events opened or went away
  WATCH <body>      a POST /napi/portal/watch
  UPLOAD ok|bad     a POST /napi/upload, whether it is Homes' multipart shape
  GEMEINSAM <part> <code>
                    a GET /napi/gemeinsam/kontakte|kalender (the Homes account, #206):
                    200 with the household's cards or calendars, 304 when the
                    phone named the ETag it has
  SCHREIBEN <method> <path> <code>
                    a PUT or DELETE of one entry of the Homes account (owner 2026-11-05,
                    homes#278): 201/200 with ETag "2" and the entry in the feed from then
                    on, 204 and out of the feed; „Müll raus“ (e2e-muell) changed on the
                    phone is 412, as if it had changed in the house meanwhile
  GEMEINSAM_FRAME <part> -> n
                    /ctl/gemeinsam?teil=kalender: the shared calendar gets a second
                    entry („Elternabend“) and a gemeinsam frame goes to n open streams
  GET <path>        every other authed GET
  FRAME <id> -> n   a card_state pushed through /ctl/frame to n open streams
  ACTIVE_SET <ids> -> n
                    an active_set pushed through /ctl/active_set to n open streams;
                    /napi/portal/active answers those ids from then on, as Homes would

  MESSUNG <id> <art> <ziel> -> n
                    /ctl/messung?art=…&ziel=…[&port=…]: a measurement for the Werkstatt (homes ADR 0006)
                    waits for the phone and a messung frame goes to n open streams
  MESSUNG_ANTWORT <id> erlaubt=<true|false>, MESSUNG_ERGEBNIS <id> ok=<true|false> <zusammenfassung>
                    the phone's answer and result (POST /napi/messen/{id}/antwort|ergebnis)
  AUFTRAG POST <path>
                    what the admin sends to the Aufträge (/napi/auftraege…, homes internal/napi/auftraege.go), served
                    from the sample board below once /ctl/kann?auftraege=1 named them in /napi/kann
  ZIEL <method> <path>
                    a request to the measured target on --ziel-port (plain HTTP): a small page at
                    every GET, an IPP printer's Get-Printer-Attributes answer at POST /ipp/print

The stream writes ": ping" every second and watches its socket, so a stream
the phone dropped shows as CLOSE within about 0.1 s. /ctl/* is the e2e's own control, unauthed, local.
Standard library only.
"""
import argparse
import json
import struct
import zlib
import select
import ssl
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, unquote, urlparse

TOKEN = "homes_device_E2E"
lock = threading.Lock()
streams = []  # (frames, wake) per open stream
log_file = None


def log(event):
    line = "%.3f %s" % (time.time(), event)
    with lock:
        log_file.write(line + "\n")
        log_file.flush()
    print(line, flush=True)


MESSUNGEN = {}  # id -> the request as Homes' /napi/messen lists it, while it waits


def ipp_antwort():
    """A printer's Get-Printer-Attributes answer: idle, no reason, one toner at 42 %."""
    out = struct.pack(">hhi", 0x0101, 0, 1) + b"\x01"

    def wert(tag, name, value):
        n = name.encode()
        return struct.pack(">bh", tag, len(n)) + n + struct.pack(">h", len(value)) + value

    out += wert(0x47, "attributes-charset", b"utf-8") + b"\x04"
    out += wert(0x23, "printer-state", struct.pack(">i", 3)) + wert(0x44, "printer-state-reasons", b"none")
    out += wert(0x41, "printer-make-and-model", b"E2E Drucker") + wert(0x42, "marker-names", b"Schwarz")
    out += wert(0x21, "marker-levels", struct.pack(">i", 42)) + b"\x03"
    return out


class Ziel(BaseHTTPRequestHandler):
    """The measured target: plain HTTP, what a printer in the house serves."""

    def log_message(self, *args):
        pass

    def antwort(self, ctype, body):
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Server", "E2E-Drucker")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        log("ZIEL GET " + self.path)
        self.antwort("text/html", b"<h1>Drucker E2E</h1>")

    def do_HEAD(self):
        log("ZIEL HEAD " + self.path)
        self.antwort("text/html", b"")

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        log("ZIEL POST " + self.path)
        self.antwort("application/ipp", ipp_antwort())


def card(entity_id, state):
    return {"entity_id": entity_id, "name": "E2E", "domain": entity_id.split(".")[0], "state": state}


REPLIES = {
    "/napi/assistent": {"name": "Homes"},
    "/napi/portal/active": {"ok": True, "active": []},
    "/napi/portal/favorites": {"ok": True, "favorites": []},
    "/napi/portal/energy": {"ok": True, "energy": {
        "flow": [{"entity_id": "sensor.e2e_power", "name": "E2E", "state": "812", "unit": "W", "label": "PV", "sense": "supply"}],
        "totals": [{"entity_id": "sensor.e2e_total", "name": "E2E", "state": "5012.4", "unit": "kWh", "label": "PV-Erzeugung", "today": 12.4}],
        "circuits": []}},
    "/napi/portal/start/addable": {"ok": True, "rooms": [], "automations": []},
    "/napi/defs/tool": {"ok": True, "kind": "tool", "defs": []},
    "/napi/box/home": {"servicesUp": 1, "servicesFailed": 0, "servicesDown": 0, "pendingApprovals": 0, "pendingUpdates": 0},
    "/napi/box/services": {"services": []},
    # what matters now (owner 2026-12-10, homes#483): the live notification's lines (Homes ranks them) and the badge's number
    "/napi/jetzt": {"gut": True, "zeilen": [
        {"art": "wartet", "text": "Wartet auf dich: 2 Entscheidungen · 1 Frage", "seite": "https://laib.homes.example/inbox"},
        {"art": "an", "text": "An: Küche, Wohnzimmer", "seite": "/raeume"}],
        "wartet": {"anzahl": 3, "satz": "2 Freigaben · 1 Auftrag fragt dich", "liste": "/fuer-dich",
                   "entscheidungen": 2, "fragen": 1, "inbox": "https://laib.homes.example/inbox"}},
}


# The Homes account (#206): what Homes' /napi/gemeinsam serves (homes#218), in its shapes.
# Oma Erna is also the person's own contact on the phone (LiveE2EKonto), with the same mobile number.
GEMEINSAM = {
    "kontakte": ("text/vcard; charset=utf-8",
                 "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:urn:uuid:e2e-oma\r\nFN:Oma Erna\r\nN:Müller;Erna;;;\r\n"
                 "TEL;TYPE=CELL:+49 170 1111111\r\nTEL;TYPE=HOME:+49 89 2222222\r\nEMAIL;TYPE=HOME:erna@homes.example\r\n"
                 "X-HOMES-ETAG:\"1\"\r\nEND:VCARD\r\n"
                 "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:urn:uuid:e2e-klempner\r\nFN:Klempner Huber\r\nTEL;TYPE=WORK:+49 89 3333333\r\n"
                 "ORG:Huber Sanitär\r\nX-HOMES-ETAG:\"1\"\r\nEND:VCARD\r\n"),
    "kalender": ("text/calendar; charset=utf-8",
                 "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nX-WR-CALNAME:Haushalt\r\nX-HAUS-KALENDER:haushalt\r\nX-HAUS-ART:haushalt\r\n"
                 "X-HOMES-SCHREIBBAR:TRUE\r\n"
                 "BEGIN:VEVENT\r\nUID:e2e-muell\r\nDTSTART:20300105T060000Z\r\nDTEND:20300105T063000Z\r\nX-HOMES-ETAG:\"1\"\r\n"
                 "SUMMARY:Müll raus\r\nEND:VEVENT\r\n"
                 "END:VCALENDAR\r\n"
                 "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nX-WR-CALNAME:Erinnerungen\r\nX-HAUS-KALENDER:erinnerungen\r\nX-HAUS-ART:erinnerungen\r\n"
                 "BEGIN:VEVENT\r\nUID:e2e-arzt\r\nDTSTART:20300106T080000Z\r\nDTEND:20300106T080000Z\r\nSUMMARY:Arzt anrufen\r\n"
                 "BEGIN:VALARM\r\nACTION:DISPLAY\r\nTRIGGER:PT0S\r\nEND:VALARM\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"),
}


def ohne(text, kind, uid):
    """text without the BEGIN:<kind> … END:<kind> blocks of that UID."""
    begin, end, out = "BEGIN:%s\r\n" % kind, "END:%s\r\n" % kind, ""
    while begin in text:
        i = text.index(begin)
        j = text.index(end, i) + len(end)
        block = text[i:j]
        out += text[:i] + ("" if ("\r\nUID:%s\r\n" % uid) in block else block)
        text = text[j:]
    return out + text


# The Aufträge (laib ADR 0038 §4; homes-android docs/CONTRACT.md (p)): a sample board in the shapes of
# homes internal/napi/auftraege.go, German, for e2e/auftraege_bilder.sh's pictures. The times are fixed at
# start, so a look every few seconds finds the same board and the screen does not redraw.
BEGINN = time.time()


def vor(minuten):
    return time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(BEGINN - minuten * 60))


def png(breite, hoehe, punkte):
    """A grey-on-paper PNG of breite x hoehe, the pixels of punkte(x, y) dark: a pencil sketch, standard library only."""
    zeilen = b"".join(
        b"\x00" + b"".join(b"\x33\x33\x3a" if punkte(x, y) else b"\xfb\xf8\xf0" for x in range(breite)) for y in range(hoehe))

    def stueck(art, daten):
        return struct.pack(">I", len(daten)) + art + daten + struct.pack(">I", zlib.crc32(art + daten) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + stueck(b"IHDR", struct.pack(">IIBBBBB", breite, hoehe, 8, 2, 0, 0, 0))
            + stueck(b"IDAT", zlib.compress(zeilen, 9)) + stueck(b"IEND", b""))


def skizze(x, y):
    """The game's screen as the person drew it: a frame, the score and lives up top, three rows of invaders, the cannon."""
    if x in (4, 5, 354, 355) or y in (4, 5, 234, 235):
        return 4 <= x <= 355 and 4 <= y <= 235
    if 14 <= y <= 22 and (20 <= x <= 90 and (x // 6) % 2 == 0):  # „Punkte“
        return True
    if 14 <= y <= 22 and any(abs(x - c) <= 4 for c in (300, 315, 330)):  # three lives
        return True
    for reihe in range(3):
        for spalte in range(7):
            cx, cy = 60 + spalte * 40, 50 + reihe * 30
            if abs(x - cx) <= 10 and abs(y - cy) <= 6 and not (abs(x - cx) <= 4 and y - cy >= 2):
                return True
    if 200 <= y <= 214 and abs(x - 180) <= (16 if y >= 207 else 3):  # the cannon
        return True
    return x == 180 and 150 <= y <= 196 and y % 8 < 5  # its shot


SKIZZE_PNG = png(360, 240, skizze)

WEG_SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 220" font-family="sans-serif" font-size="15">
<defs><marker id="p" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto">
<path d="M0,0 L10,5 L0,10 z" fill="#555"/></marker></defs>
<rect width="640" height="220" fill="#fff"/>
<g stroke="#555" stroke-width="2" fill="none" marker-end="url(#p)">
<line x1="140" y1="60" x2="228" y2="60"/><line x1="412" y1="60" x2="498" y2="60"/><line x1="320" y1="90" x2="320" y2="138"/></g>
<g stroke="#4a6fa5" stroke-width="2" fill="#eaf0fa">
<rect x="16" y="34" width="124" height="52" rx="8"/><rect x="230" y="34" width="180" height="52" rx="8"/>
<rect x="500" y="34" width="124" height="52" rx="8"/><rect x="230" y="140" width="180" height="52" rx="8"/></g>
<g fill="#222" text-anchor="middle">
<text x="78" y="65">Handy / PC</text><text x="320" y="58">apps.dopp.cloud</text><text x="320" y="76" font-size="12">/space</text>
<text x="562" y="58">Container</text><text x="562" y="76" font-size="12">nginx, statisch</text>
<text x="320" y="164">spiel.js</text><text x="320" y="182" font-size="12">Canvas, Wischen</text></g>
<text x="184" y="52" font-size="11" fill="#555" text-anchor="middle">HTTPS</text>
</svg>""".encode()

PDF = b"%PDF-1.4\n% Testseite E2E\n%%EOF\n"

KARTEN = [
    {"id": "a-20", "titel": "Seite mit unseren Urlaubsfotos", "stand": "besprechung", "art": "auftrag",
     "arbeiter": "qwen", "aktualisiert": vor(1), "kontext": None, "link": None, "modell": None, "modell_name": None,
     "antwortet": False, "brief": {"was": "Eine Seite unter apps.dopp.cloud/urlaub mit den Fotos aus dem Album „Urlaub 2026“, "
                                          "nach Tagen geordnet.",
                                   "fertig_wenn": "Die Seite öffnet auf dem Handy, jedes Foto lädt, und nur die Familie kommt hinein.",
                                   "grenzen": "Nur dieses Album, nichts wird gelöscht oder verschoben."}},
    {"id": "a-17", "titel": "Space-Invader-Spiel unter apps.dopp.cloud/space", "stand": "laeuft", "art": "auftrag",
     "arbeiter": "qwen", "aktualisiert": vor(3), "kontext": {"benutzt": 48213, "fenster": 131072, "verdichtet_um": None},
     "link": None, "modell": "qwen4-35b-a3b", "modell_name": "Qwen 4"},
    {"id": "a-18", "titel": "Einkaufsliste nach Läden sortieren", "stand": "rueckfrage", "art": "auftrag",
     "arbeiter": "qwen", "aktualisiert": vor(12), "kontext": {"benutzt": 11904, "fenster": 131072, "verdichtet_um": None},
     "link": None, "modell": "gemma-4-12b", "modell_name": "Gemma 4 12B"},
    {"id": "inbox-41", "titel": "Neuer Dienst „space“ unter apps.dopp.cloud/space", "stand": "rueckfrage", "art": "freigabe",
     "arbeiter": None, "aktualisiert": vor(20), "kontext": None, "link": "https://laib.e2e.example/inbox/41"},
    {"id": "box-update", "titel": "Nächtliches Update: Immich wartet auf Speicherplatz", "stand": "blockiert",
     "art": "box-aufgabe", "arbeiter": None, "aktualisiert": vor(310), "kontext": None,
     "link": "https://laib.e2e.example/aufgaben/update"},
    {"id": "a-12", "titel": "Drucker-Fehler prüfen", "stand": "fertig", "art": "auftrag", "arbeiter": "claude",
     "aktualisiert": vor(26 * 60), "kontext": {"benutzt": 151000, "fenster": 200000, "verdichtet_um": vor(27 * 60)},
     "link": None, "modell": "claude", "modell_name": "Claude"},
]

# GET /napi/auftraege/modelle as Homes answers it from laib-lease's catalogue with laib's presets.json (homes
# internal/napi/auftraege_modell.go; the app lists no model of its own)
MODELLE = {"hinweis": None, "modelle": [
    {"id": "qwen3.6-35b-a3b", "name": "Qwen 3.6", "label": "Qwen 3.6 35B-A3B", "fenster": 131072, "box": True,
     "zeile": "131k Kontext · das Hausmodell, teilt die Grafikkarte mit der Sprache"},
    {"id": "gemma-4-e4b", "name": "Gemma 4 E4B", "label": "Gemma 4 E4B", "fenster": 32768, "box": True,
     "zeile": "33k Kontext · teilt die Grafikkarte mit der Sprache"},
    {"id": "gemma-4-12b", "name": "Gemma 4 12B", "label": "Gemma 4 12B", "fenster": 131072, "box": True,
     "zeile": "131k Kontext · teilt die Grafikkarte mit der Sprache"},
    {"id": "qwen3.8-27b", "name": "Qwen 3.8 27B", "label": "Qwen 3.8 27B", "fenster": 81920, "box": True,
     "zeile": "82k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer"},
    {"id": "qwen4-35b-a3b", "name": "Qwen 4", "label": "Qwen 4 35B-A3B (Test)", "fenster": 32768, "box": True,
     "zeile": "33k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer"},
    {"id": "claude", "name": "Claude", "label": "Claude Code", "fenster": None, "box": False,
     "zeile": "Verlässt das Haus · über das Abo bei Anthropic"},
]}


def eintrag(von, name, minuten, text, anhaenge=(), wahl=None):
    return {"von": von, "name": name, "zeit": vor(minuten), "text": text, "anhaenge": list(anhaenge), "wahl": wahl}


ANHAENGE = {  # (card, id) -> (type, bytes)
    ("a-17", "weg"): ("image/svg+xml", WEG_SVG),
    ("a-17", "skizze"): ("image/png", SKIZZE_PNG),
    ("a-12", "testseite"): ("application/pdf", PDF),
}


def anhang(karte, aid, name):
    typ, daten = ANHAENGE[(karte, aid)]
    return {"id": aid, "name": name, "typ": typ, "groesse": len(daten)}


VERLAEUFE = {
    "a-20": [
        eintrag("du", "Du", 3, "Bau eine Seite mit unseren Urlaubsfotos"),
        eintrag("hausmodell", "Homes", 2, "Gern. Welche Fotos sollen drauf: das ganze Album „Urlaub 2026“ oder nur deine "
                "Favoriten? Und wer soll die Seite sehen dürfen?"),
        eintrag("du", "Du", 1, "Das ganze Album, nur die Familie."),
        eintrag("hausmodell", "Homes", 1, "Steht im Brief. Passt er so, tipp auf „Los“."),
    ],
    "a-17": [
        eintrag("du", "Du", 55, "Bau den Kindern ein kleines Space-Invader-Spiel, erreichbar unter apps.dopp.cloud/space. "
                "Am PC mit den Pfeiltasten, am Handy mit Wischen."),
        eintrag("arbeiter", "Qwen 4", 52, "Mach ich. Plan: eine statische Seite mit Canvas, ausgeliefert von einem kleinen "
                "nginx-Container unter apps.dopp.cloud/space. So läuft es:", [anhang("a-17", "weg", "weg.svg")]),
        eintrag("du", "Du", 40, "So soll der Bildschirm aussehen: Punkte oben links, Leben oben rechts.",
                [anhang("a-17", "skizze", "skizze.png")]),
        eintrag("arbeiter", "Qwen 4", 30, "Verstanden. Die Spielfläche steht, die Invader bewegen sich und schießen zurück. "
                "Als Nächstes: Punkte, Leben und das Wischen."),
        eintrag("arbeiter", "Qwen 4", 3, "Das Wischen ist eingebaut, ich teste es gerade auf einem kleinen Bildschirm."),
    ],
    "a-18": [
        eintrag("du", "Du", 15, "Sortier die Einkaufsliste nach den Läden, in denen wir einkaufen."),
        eintrag("arbeiter", "Qwen 4", 12, "Auf der Liste stehen 23 Dinge für vier Läden: Edeka, dm, Aldi und den "
                "Wochenmarkt. Soll ich nur nach Laden sortieren, oder im Edeka auch nach Gang, so wie ihr durch den Laden geht?",
                wahl=["Nach Laden", "Nach Gang", "Beides"]),
    ],
    "inbox-41": [
        eintrag("laib", "Laib", 20, "Qwen 4 schlägt vor: ein neuer Dienst „space“, öffentlich unter apps.dopp.cloud/space, "
                "ohne Anmeldung. Das entscheidest du in der Inbox."),
    ],
    "box-update": [
        eintrag("laib", "Laib", 310, "Das nächtliche Update hat Immich nicht erneuert: auf /srv sind nur noch 2 GB frei, "
                "das neue Image braucht 5 GB. Die anderen 11 Dienste sind erneuert."),
    ],
    "a-12": [
        eintrag("du", "Du", 27 * 60, "Der Drucker im Büro druckt seit gestern nicht mehr vom Handy."),
        eintrag("arbeiter", "Claude Code", 26 * 60, "Gefunden: der Drucker hat nach dem Stromausfall eine neue Adresse "
                "bekommen, die Handys suchten ihn noch unter der alten. Er hat jetzt eine feste; eine Testseite ist "
                "gedruckt.", [anhang("a-12", "testseite", "testseite.pdf")]),
    ],
}


class Homes(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, code, obj):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def authed(self):
        return self.headers.get("Authorization") == "Bearer " + TOKEN

    def do_GET(self):
        url = urlparse(self.path)
        if url.path.startswith("/ctl/"):
            return self.control(url)
        log("GET " + url.path)
        if not self.authed():
            return self.reply(401, {"error": "unauthorized"})
        if url.path == "/napi/portal/events":
            return self.events()
        if url.path == "/napi/portal/state":
            entity = parse_qs(url.query).get("entity_id", ["light.e2e"])[0]
            return self.reply(200, {"ok": True, "card": card(entity, "on")})
        if url.path.startswith("/napi/gemeinsam/") and url.path.rsplit("/", 1)[1] in GEMEINSAM:
            return self.gemeinsam(url.path.rsplit("/", 1)[1])
        if url.path.startswith("/napi/auftraege"):
            return self.auftraege_lesen(url.path)
        if url.path == "/napi/messen":
            with lock:
                return self.reply(200, {"messungen": list(MESSUNGEN.values())})
        if url.path in REPLIES:
            return self.reply(200, REPLIES[url.path])
        return self.reply(404, {"ok": False, "error": "no_such_path"})

    def auftraege_lesen(self, path):
        """The list, one card with its thread, or an attachment's bytes."""
        teile = path.split("/")[3:]  # [] | [id] | [id, anhang, aid]
        if not teile:
            return self.reply(200, {"karten": KARTEN})
        if teile == ["modelle"]:
            return self.reply(200, MODELLE)
        karte = next((k for k in KARTEN if k["id"] == teile[0]), None)
        if karte is None:
            return self.reply(422, {"fehler": "Diesen Auftrag gibt es nicht."})
        if len(teile) == 3 and teile[1] == "anhang" and (teile[0], teile[2]) in ANHAENGE:
            typ, daten = ANHAENGE[(teile[0], teile[2])]
            self.send_response(200)
            self.send_header("Content-Type", typ)
            self.send_header("Content-Length", str(len(daten)))
            self.end_headers()
            self.wfile.write(daten)
            return
        if len(teile) != 1:
            return self.reply(404, {"fehler": "Diesen Anhang gibt es nicht."})
        return self.reply(200, dict(karte, verlauf=VERLAEUFE.get(karte["id"], [])))

    def auftraege_schreiben(self, path, body):
        """What the admin sends: logged, answered as the board would; the sample board stays as it is."""
        log("AUFTRAG POST " + path)
        if path == "/napi/auftraege":
            return self.reply(200, {"id": "a-19"})
        if path.endswith("/los") or path.endswith("/anhalten"):
            return self.reply(200, {"id": path.split("/")[3], "stand": "bereit" if path.endswith("/los") else "besprechung"})
        if path.endswith("/brief"):
            return self.reply(200, {"id": path.split("/")[3], "brief": json.loads(body or "{}")})
        if path == "/napi/auftraege/diktat":
            return self.reply(200, {"text": "Mach die Invader am Anfang etwas langsamer."})
        if path.endswith("/modell"):
            return self.reply(200, {"id": path.split("/")[3], "modell": "claude", "modell_name": "Claude", "arbeiter": "claude",
                                    "message": "Claude arbeitet jetzt daran: die Aufgabe verlässt das Haus und geht über das Abo an Anthropic."})
        return self.reply(200, {"ok": True})

    def gemeinsam(self, part):
        ctype, text = GEMEINSAM[part]
        body = text.encode()
        etag = '"%s-%d"' % (part, len(body))
        if self.headers.get("If-None-Match") == etag:
            log("GEMEINSAM %s 304" % part)
            self.send_response(304)
            self.send_header("ETag", etag)
            self.end_headers()
            return
        log("GEMEINSAM %s 200" % part)
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("ETag", etag)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_PUT(self):
        self.schreiben()

    def do_DELETE(self):
        self.schreiben()

    def schreiben(self):
        """One entry of the Homes account written back (homes#278), kept in the feed as Homes would."""
        url = urlparse(self.path)
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        teile = url.path.split("/")  # '', napi, gemeinsam, kalender|kontakte, [kalender,] uid
        if not self.authed() or len(teile) < 5 or teile[3] not in GEMEINSAM:
            return self.reply(404, {"fehler": "nicht hier"})
        part, uid = teile[3], unquote(teile[-1])
        kind = "VEVENT" if part == "kalender" else "VCARD"
        code = 204 if self.command == "DELETE" else (201 if self.headers.get("If-None-Match") == "*" else 200)
        if uid == "e2e-muell" and self.command == "PUT":
            code = 412
        with lock:
            ctype, text = GEMEINSAM[part]
            if code in (200, 201, 204):
                text = ohne(text, kind, uid)
            if code in (200, 201):
                block = body[body.index("BEGIN:" + kind):body.index("END:%s\r\n" % kind)] + "X-HOMES-ETAG:\"2\"\r\nEND:%s\r\n" % kind
                text = text.replace("END:VCALENDAR\r\n", block + "END:VCALENDAR\r\n", 1) if kind == "VEVENT" else text + block
            GEMEINSAM[part] = (ctype, text)
        log("SCHREIBEN %s %s %d" % (self.command, url.path, code))
        if code == 204:
            self.send_response(204)
            self.end_headers()
            return
        if code == 412:
            return self.reply(412, {"fehler": "anders im Haus"})
        self.send_response(code)
        self.send_header("ETag", '"2"')
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_POST(self):
        url = urlparse(self.path)
        if url.path.startswith("/ctl/"):
            return self.control(url)
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode(errors="replace")
        if not self.authed():
            log("POST " + url.path + " 401")
            return self.reply(401, {"error": "unauthorized"})
        if url.path == "/napi/portal/watch":
            log("WATCH " + body)
            return self.reply(200, {"ok": True})
        if url.path == "/napi/upload":
            # Homes' upload.go reads a "filename" part, then a "file" part
            good = 'name="filename"' in body and 'name="file"; filename="Foto-' in body and "PNG" in body
            log("UPLOAD " + ("ok" if good else "bad"))
            return self.reply(200, {"ok": True, "id": "Foto.png"})
        if url.path.startswith("/napi/messen/"):
            return self.messung(url.path, body)
        if url.path.startswith("/napi/auftraege"):
            return self.auftraege_schreiben(url.path, body)
        log("POST " + url.path)
        return self.reply(200, {"ok": True})

    def messung(self, path, body):
        _, _, _, mid, was = path.split("/")
        o = json.loads(body or "{}")
        with lock:
            offen = MESSUNGEN.pop(mid, None) if was == "antwort" else True
        if offen is None:
            return self.reply(409, {"fehler": "Ein anderes Telefon hat schon geantwortet, oder die Anfrage ist abgelaufen."})
        if was == "antwort":
            log("MESSUNG_ANTWORT %s erlaubt=%s" % (mid, str(o.get("erlaubt")).lower()))
        else:
            log("MESSUNG_ERGEBNIS %s ok=%s %s" % (mid, str(o.get("ok")).lower(), o.get("zusammenfassung")))
        return self.reply(200, {"ok": True})

    def events(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        frames, wake = [], threading.Event()
        mine = (frames, wake)
        with lock:
            streams.append(mine)
        log("OPEN")
        try:
            self.wfile.write(b": hello\n\n")
            self.wfile.flush()
            next_ping = time.time() + 1.0
            while not self.gone():
                wake.wait(0.1)
                wake.clear()
                with lock:
                    out = frames[:]
                    frames.clear()
                for f in out:
                    self.wfile.write(f)
                if time.time() >= next_ping:
                    self.wfile.write(b": ping\n\n")
                    next_ping = time.time() + 1.0
                self.wfile.flush()
        except (OSError, ssl.SSLError):
            pass
        finally:
            with lock:
                streams.remove(mine)
            log("CLOSE")

    def gone(self):
        """The phone closed the stream: its end is readable and reads as nothing."""
        conn = self.connection
        if not select.select([conn], [], [], 0)[0]:
            return False
        try:
            return conn.recv(1) == b""
        except ssl.SSLWantReadError:
            return False
        except (OSError, ssl.SSLError):
            return True

    def push(self, event, data):
        """Hand one SSE frame to every open stream; how many took it."""
        frame = ("event: %s\ndata: %s\n\n" % (event, json.dumps(data))).encode()
        with lock:
            for frames, wake in streams:
                frames.append(frame)
                wake.set()
            return len(streams)

    def control(self, url):
        q = parse_qs(url.query)
        if url.path == "/ctl/frame":
            entity = q.get("entity_id", ["light.e2e"])[0]
            n = self.push("card_state", {"entity_id": entity, "card": card(entity, q.get("state", ["on"])[0])})
            log("FRAME %s -> %d" % (entity, n))
            return self.reply(200, {"streams": n})
        if url.path == "/ctl/active_set":
            ids = sorted(i for i in q.get("ids", [""])[0].split(",") if i)
            with lock:
                REPLIES["/napi/portal/active"] = {"ok": True, "active": [card(i, "on") for i in ids]}
            n = self.push("active_set", {"entity_ids": ids})
            log("ACTIVE_SET %s -> %d" % (",".join(ids), n))
            return self.reply(200, {"streams": n})
        if url.path == "/ctl/gemeinsam":
            teil = q.get("teil", ["kalender"])[0]
            with lock:
                ctype, text = GEMEINSAM[teil]
                if teil == "kalender" and "Elternabend" not in text:
                    text = text.replace("SUMMARY:Müll raus\r\nEND:VEVENT\r\n",
                                        "SUMMARY:Müll raus\r\nEND:VEVENT\r\nBEGIN:VEVENT\r\nUID:e2e-eltern\r\n"
                                        "DTSTART:20300107T170000Z\r\nDTEND:20300107T183000Z\r\nSUMMARY:Elternabend\r\nEND:VEVENT\r\n", 1)
                    GEMEINSAM[teil] = (ctype, text)
            n = self.push("gemeinsam", {"teil": teil})
            log("GEMEINSAM_FRAME %s -> %d" % (teil, n))
            return self.reply(200, {"streams": n})
        if url.path == "/ctl/messung":
            with lock:
                mid = "e2e-%d" % (len(MESSUNGEN) + int(time.time() * 1000))
                port = int(q.get("port", ["0"])[0])
                MESSUNGEN[mid] = {"id": mid, "art": q["art"][0], "ziel": q["ziel"][0], "port": port, "tls": False, "kopf": False,
                                  "beschreibung": "E2E: %s %s" % (q["art"][0], q["ziel"][0]), "von": "claude:e2e",
                                  "bis_ms": int((time.time() + 600) * 1000)}
            n = self.push("messung", {"id": mid})
            log("MESSUNG %s %s %s -> %d" % (mid, q["art"][0], q["ziel"][0], n))
            return self.reply(200, {"id": mid, "streams": n})
        if url.path == "/ctl/kann":
            # the Aufträge named for this device, an admin's (homes ADR 0001 §2): Mehr's tile and the screen
            with lock:
                REPLIES["/napi/kann"] = {"version": 1, "module": [], "app": {"mehr": ["ausloeser", "auftraege"]}, "bereiche": [
                    {"id": "auftraege", "name": "Werkstatt", "icon": "auftraege", "ort": "kachel", "app": True, "nur_telefon": True}]}
            log("KANN auftraege")
            return self.reply(200, {"ok": True})
        if url.path == "/ctl/streams":
            with lock:
                return self.reply(200, {"streams": len(streams)})
        return self.reply(404, {})


def main():
    global log_file
    p = argparse.ArgumentParser()
    p.add_argument("--port", type=int, default=8443)
    p.add_argument("--cert", required=True)
    p.add_argument("--key", required=True)
    p.add_argument("--log", default="homes.log")
    p.add_argument("--ziel-port", type=int, default=8631)
    a = p.parse_args()
    log_file = open(a.log, "a")
    ziel = ThreadingHTTPServer(("0.0.0.0", a.ziel_port), Ziel)
    ziel.daemon_threads = True
    threading.Thread(target=ziel.serve_forever, daemon=True).start()
    server = ThreadingHTTPServer(("0.0.0.0", a.port), Homes)
    server.daemon_threads = True
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(a.cert, a.key)
    server.socket = ctx.wrap_socket(server.socket, server_side=True)
    log("LISTEN %d" % a.port)
    server.serve_forever()


if __name__ == "__main__":
    main()
