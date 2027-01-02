# CONTRACT — the interface with Homes

The seam between this repo (the Homes app) and its server, **Homes**
(`mdopp/homes`, served at `https://homes.<domain>`). Homes is the contract: the
app calls exactly the paths Homes serves, under the names Homes'
`internal/app` declares (laib ADR 0022). One set of names, nothing older next
to them. Any change here is a **cross-repo change** with `mdopp/homes`.

| | Value | Homes |
|---|---|---|
| package id | `cloud.dopp.homes` | — |
| device-token prefix | `homes_device_` | `app.TokenPrefix` |
| pair deep link | `cloud.dopp.homes://pair#code=…` | `app.Scheme`, `pages/pair.go` |
| setup QR content | `cloud.dopp.homes://setup?server=…&code=…` | `pages/geraete.go` |
| setup QR content of an invitation | the same with `&name=…`: the greeting; pairs somebody new without a password (homes ADR 0011 §6) | `pages/einladen_code.go` |

The scheme is named after the domain on purpose: a bare `homes://` could be
registered by any other app on the phone. Any app can register this one too:
what the link carries is therefore worth nothing alone (homes ADR 0011).

## (a) Pairing

- The person enters Homes' address (or scans the QR on Box → Telefone). The app
  makes a fresh random secret (32 bytes, base64url) and opens
  `<homes>/pair-device?pruefsumme=<its SHA-256, base64url>` in a Custom Tab,
  where their Authelia session is; they confirm; Homes redirects to the pair
  deep link with a one-time **code** in the fragment.
- The app shows code and secret once: `POST /napi/koppeln {code, geheimnis}`,
  the one call without a token → `{token, id}`. The code is good once, for 10
  minutes, for that secret and the person who confirmed. Refused: `{fehler}`,
  Homes' sentence in the phone's language, said as it is; no answer or no
  sentence: the app's own. Either way the secret is used up and the next
  pairing starts anew.
- A token in a link is not taken (Homes sent it there before the code, and
  still does to an app that names no `pruefsumme`): the app says that Homes is
  too old for it.
- Only `https://` addresses: an `http://` one is refused with a message, typed
  or scanned.
- The pair link is taken only while a pairing the app started is pending (it
  opened `/pair-device` less than 15 minutes ago). Any other pair link pairs
  nothing.
- Nothing replaces server or token without a dialog that names the host: the
  pair link, a scanned address and a scanned setup QR all ask first.
- The token must start with `homes_device_`; it is stored encrypted on the
  device; if that write fails, the app says so and stays unpaired.
- The setup QR is QR content, not a link: the manifest has an intent filter for
  `cloud.dopp.homes://pair` only, so no web page can point the app at a foreign
  server. `server` is required; `code` is optional (present → paired once
  confirmed, with no secret: Homes made it before it knew the phone, homes ADR
  0011 §4; absent → the app opens `/pair-device` there).
- The assistant's name comes from `GET /napi/assistent` → `{"name": "Homes"}`
  (the box's one setting, Laib's box.yml `assistant`; „Homes“ when unset). The
  app keeps the last name in plain prefs, forgets it on unpairing and shows
  „Homes“ until Homes answered. Nothing else about the assistant comes from the
  box: its colours are fixed in the app (`terminal_green` `#3DDC84` on
  `terminal_ground` `#0C120E`) and its icon is the app's own launcher icon.
  (This replaced the per-box persona of laib ADR 0020, owner 2026-11-02.)

## (b) The `/napi` paths the app calls

Every request carries `Authorization: Bearer homes_device_…`; Homes answers 401
without one and a JSON 404 for a path it does not serve. Every request also
carries the phone's languages as `Accept-Language` (`data/Sprache.kt`, the
owner's call of 2026-11-18): Homes answers its words — `/napi/kann`'s titles
and traces first — in de, en, es or fr by those weights, German otherwise, and
says `Vary: Accept-Language` (mdopp/homes#380). Each call is declared
as data in `app/src/main/java/cloud/dopp/homes/data/Napi.kt` — method, path,
query parameters (and the values Homes takes), body fields, the reply keys the
app reads — and `data/NapiRequest.kt` is the one place a request is built from
it. `NapiContractTest` holds every declaration to a copy of Homes' handlers,
each row naming the Homes file and lines it came from.

| Widget | Path |
|---|---|
| pairing | `POST /napi/koppeln`, `GET /napi/assistent` |
| the start screen's claim | `GET /napi/box/home`, read for its `gut` alone (owner 2026-11-27, mdopp/homes#389): „Deinem Zuhause geht es gut.“ under the logo only for `gut: true` — Laib ready, no problem, every service green; `false`, absent (an older Homes) or a failed read leave the neutral „Dein Zuhause, klar im Blick.“, which also stands until Homes answered. Read when the start screen opens or comes back, with the screen on (`ScreenGate`); never in the background |
| the start screen's devices | `GET /napi/portal/favorites` (the person's ☆ things on Homes, as cards in their order; homes#213), `POST /napi/ha/call`, `GET /napi/portal/state` (a cover's or a lock's state before its toggle) |
| one device (widget, restored 2026-11-03) | `GET /napi/portal/state`, `POST /napi/ha/call`; its picker `GET /napi/portal/start/addable` |
| app-icon shortcuts | Garagentor, Einkaufsliste, Zeitleiste, Dokument scannen: see (i); the garage among the favourites, else `GET /napi/portal/start/addable` (without cameras: Homes draws no card for one), `POST /napi/ha/call` |
| Daten sichern | `GET /napi/sicherung/stand`, `POST /napi/sicherung/fehlend`, `POST /napi/sicherung/uploads`, `HEAD`/`PATCH /napi/sicherung/uploads/{id}`, `GET /napi/sicherung/schluessel`, `POST /napi/kontakte`, `GET /napi/kontakte/korrekturen`, `POST /napi/kontakte/korrekturen/{id}`, `POST /napi/kontakte/korrekturen/{id}/frisch`, `POST /napi/kontakte/karte`, `GET /napi/sicherung/letzte`, `GET /napi/sicherung/letzte/{quelle}/{pfad...}`: see (e) |
| Standortverlauf | `GET /napi/standort`, `POST /napi/standort`, `…/standort/import…`: see (f) |
| Homes-Konto | `GET /napi/gemeinsam/kontakte`, `GET /napi/gemeinsam/kalender` (`?schreibbar=1`), `PUT\|DELETE /napi/gemeinsam/kalender/{kalender}/{uid}`, `PUT\|DELETE /napi/gemeinsam/kontakte/{uid}`: see (g) |
| what the box can do | `GET /napi/kann`, `POST /napi/kann/anfordern`, Start's order `GET /napi/start`: see (h) |
| Öffnen, Für dich | `GET /napi/einrichtung`, `POST /napi/einrichtung/apps`: see (i) |
| Einkauf | `GET /napi/einkauf`, `POST /napi/einkauf`, `GET /napi/rezepte`: the lists, and the changes made on the phone: see (v) |
| Für dich (the screen) | `GET /napi/fuer-dich`, `POST /napi/fuer-dich`: see (w) |
| Displays, and the display itself | `GET`/`POST /napi/anzeigen`; `POST /napi/anzeige/koppeln`, `GET`/`POST /napi/anzeige`, `GET /napi/anzeige/rezepte`, `GET /napi/anzeige/hoeren`, `GET /napi/anzeige/vorrat`, `GET /napi/anzeige/folge`, `GET /napi/anzeige/wetter`, `GET /napi/anzeige/warten`, `GET /napi/anzeige/cover`, `GET /napi/anzeige/bild.png`, `POST /napi/anzeige/tipp`: see (an) |
| Einladen | `GET /napi/gaeste`, `POST /napi/gaeste`: see (w) |
| Kontakte | `GET /napi/kontakte`: see (w) |
| Notizen, Rezepte | `GET /napi/notizen`, `POST /napi/notizen`: see (w) |
| Dokumente | `GET /napi/dokumente`, `POST /napi/dokumente`: see (w) |
| Energie | `GET /napi/energie`: see (w) |
| Alle Geräte | `GET /napi/geraete`, `POST /napi/geraete`: see (w) |
| Hören, Sehen | `GET /napi/musik`, `POST /napi/musik/datei`, `GET /napi/gesehen`, `POST /napi/wuensche`: see (w) |
| Share → Musik, Hochladen | `POST /napi/musik`, multipart, one `file` part a request, streamed from the app's copy: see (j) |
| Share → Homes, photos | `POST /napi/upload`, multipart `filename` then `file`, one photo a request → `{ok, id}`: the camera app's photos (one or several, `image/*`) into the folder Paperless consumes (owner, 2026-11-02). JPEG, PNG, WebP and GIF of at most 25 MB go as they are; HEIC/HEIF or anything larger is made a JPEG on the phone (long edge ≤ 4096). At most 20 a share. Homes' refusals are codes; the app says them in German by status (404 no folder, 413, 415, 429 busy, 503, 507 full) |
| Daten erfragen (Share, or „Kontakt fragen“'s picker) | `POST /napi/kontakte/fragen` `{name, telefon: [...], mail: [...], uid?}`: a contact's vCard, shared from the contacts app or picked, Homes answers the link that asks its person to check and complete: see (l) |
| Kontakt austauschen | `POST /napi/teilen` `{vorname}`, `PUT\|GET\|DELETE /napi/teilen/{id}`, `POST /napi/teilen/{id}/uebernehmen` `{ziel}`: a live share session, its link for the other phone, the guest's answer into the person's own contacts: see (n) |
| Messungen | `GET /napi/messen`, `POST /napi/messen/{id}/antwort` `{erlaubt}`, `POST /napi/messen/{id}/ergebnis` `{ok, zusammenfassung, ms, fehler?, daten}`: a measurement the Werkstatt asked this phone for, only after its person's yes: see (o) |
| Share → Homes | `POST /napi/merken` `{text, fragen: true}`: what the share sheet sent (title and link); the page of a podcast is only recognised, `{art: "podcast", link}`, and „Podcasts“ opens to add it; of any other page Homes keeps the page as a note and answers `{kurz, notiz, schon, …}` or `{error}` with a German sentence (homes#120); the share sheet's Direct Share target carries the assistant's name (#188) |
| tools | none since 2026-11-28 (owner: „Ein leeres Widget kann weg.“): the tool widget went with its provider, so the app calls neither `GET /napi/defs/tool` nor `POST /napi/action-callback` nor a tool's rows (`/napi/portal/{tool}`). Its last tools had gone before (`contacts` 2026-11-02, `task` 2026-11-03, `doc` and `note` 2026-11-27); a widget still placed shows Android's „Widget nicht verfügbar“ and is removed by hand |
| Rezepte | „Öffnen“'s `rezepte` entry of `/napi/einrichtung` (its icon the app's own, its `stand` the count line Homes sends) opens `<homes>/rezepte` in a Custom Tab. Share → Homes: `POST /napi/merken`'s `{"art":"rezept","titel","notiz"}` says „‚<titel>‘ als Rezept gemerkt“ with „Ansehen“, opening `notiz`; any `notiz` is opened only as an https address on the paired Homes |
| live stream | `POST /napi/portal/watch`, `GET /napi/portal/events` |
| Auslöser (NFC tags, the charger) | `POST /napi/ausloeser`, `POST /napi/ausloeser/tag`, `DELETE /napi/ausloeser/tag/{tag}`, `GET /napi/ausloeser/tags`: see (k) |

Fields the widgets read beyond a value to show:

- `page` on every card (`/napi/portal/state`, `/napi/portal/favorites`):
  the item's own page on Homes, a path (`/raeume/<entity_id>`). See (d).
- `text` and `wort` on every card (`/napi/portal/state`, `…/favorites`,
  `…/active`, the stream's `card_state`; mdopp/homes#450, the alignment of
  2026-12-06): the state in the family's words, the one table Homes' own
  pages read (mdopp/homes `internal/geraetewort`; owner, 2026-11-14: „Bitte
  in der App und auf der Webseite gleich“), in the phone's language
  (`Accept-Language`, `data/Sprache.kt`). `text` is the line — „an · 60 %“,
  „offen · 40 %“, „abgeschlossen“, „21,5 °C · Soll 22 °C“, „spielt“,
  an IPP printer's „druckt · Schwarz 42 %“ — and every row, tile and widget
  says it instead of `state` (`StartDevices.stateText`). `wort` is the state
  alone („an“, „offen“, „zu“): the words before a lamp's or a
  cover's level button (`StartDevices.levelLine`; a lamp that is off has
  none, owner 2026-11-04). The words are the app's own as they were, short and
  calm (owner 2026-12-06: „es muss genau so clean bleiben“; mdopp/homes#454). The app has no words of its own for a device:
  from a Homes before them it shows HA's `state` as it is, never a guess.
  The widget's cache keeps both (`widget/WidgetCache.kt`).
- `achtung` on a card only while the thing needs a look (homes-android#290,
  mdopp/homes#391): a few words in the phone's language, „nicht erreichbar“, „Batterie fast
  leer“, a printer's „Papier leer“. The start screen's „Jetzt“ says „<Name>:
  <achtung>“ and „Deine Geräte“ puts it first (`ui/Jetzt.kt`); the app reads
  no other word for it and guesses nothing from `state` or `text`.

## (c) The live stream

One foreground service (`realtime/LiveService.kt`, type `specialUse`, a quiet
notification that says what matters now, (r)) runs while the app is paired and a widget the
stream keeps current is placed (one device; the Box widgets are
gone, owner 2026-11-03, the energy and tool widgets 2026-11-28). There is no switch (owner, 2026-11-08: „es ist jetzt
der einzige Weg“); an older install's stored switch value is ignored. The
start screen keeps one row only while the battery exemption is missing:
„Widgets aktuell halten · Tippen und „Zulassen“ wählen“. It listens for the screen itself. While the screen is on it
holds `GET /napi/portal/events` and reads its frames, `card_state`, `gemeinsam`, `korrektur`, `karte` and `messung`; on
screen-off it drops the connection. Once connected it posts its watch set
(`POST /napi/portal/watch`: `entity_ids`, the device widgets' devices; re-posted inside Homes' one-hour TTL; a 503 while
Home Assistant is down is retried with backoff, about two minutes) and has
every fed widget read again.

- `gemeinsam` (`{teil}`) syncs that part of the Homes account, see (g).
- `korrektur` (`{id}`, field bug 2026-11-29, homes#409; only to the streams of the device's person)
  says a correction of the person's own contacts waits for the phone: the app fetches (e)'s `GET
  /napi/kontakte/korrekturen` and writes them at once (`sicherung/KorrekturJetzt.kt`). The same run
  goes when the stream opens and when the app's screen comes to the front, at most every five
  minutes, and after „In meine Kontakte“.
- `messung` (`{id}`, owner 2026-12-03, homes ADR 0006; only to the streams of the request's person) says a
  measurement for the Werkstatt waits: the app fetches (o)'s `GET /napi/messen` and asks its person. The same
  fetch goes when the stream opens and when the app's screen comes to the front.
- `karte` (`{uid}`, owner 2026-12-01; only to the streams of the device's person) says the person
  opened that contact's page on Homes: the app sends the contact's card as „Kontakte übertragen“
  exports it, `POST /napi/kontakte/karte` `{karte}` → `{ok}`, into Homes' mirror; the page follows
  it („aktualisiert gerade …“). Without the contacts' permission, or with the screen off, nothing goes
  (the page says „Stand vom …“).
- `card_state` (`{entity_id, card}`) draws the device widgets of that entity
  without a read. Any other frame reads nothing. The app never asks for `active_set` (no `active` in its
  watch), and a stray one is not read.

A 401 stops the service.

It starts from allowed starts only (Android 12+): the app's screen, a widget
tap, a configure screen (the fed widgets without a choice have a no-UI one,
so placing them counts), boot and an app update. After its process died,
Android restarts it. On Android 12+ that restart is a background start, which
is documented as allowed while the app is exempt from battery optimization —
asked once after pairing, shown beside the switch. (On the e2e's emulators,
API 31 to 35, the restart also went foreground without it; that is not
documented, and an OEM build may refuse it. A refused restart ends quietly,
without a notification, until the next allowed start.) A connection silent for 240 s (Homes pings every
90 s) counts as dead and is reopened. A session counts as healthy — and resets the reconnect
backoff — only after 120 s, longer than Homes' 90 s ping, so a proxy that
cuts idle streams does not make the app reconnect every minute. With the screen
off nothing goes over the network for the widgets: no stream, no poll (every
widget's update period is 0), no catch-up, and no other request: every widget
call to Homes passes `data/ScreenGate.kt`, so a widget update Android delivers
late reads nothing and keeps its last card. The exceptions are the backup
job of (e) and, the owner's yes of 2026-11-26 (homes ADR 0004),
„Ladestation melden“'s one request of (k). Messages to people go
through their chat channel, not the app (laib ADR 0022 §3).

## (d) Pages

A widget's body tap opens one of Homes' pages in the browser at the paired
address: a device's own page for a device widget whose device a tap cannot
switch (a lamp, a switch, a cover, a lock act on the tap instead). The app has
no web shell of its own (Homes' pages open in the browser's window, without its bar where it
can check the address, `einrichtung/Seitenfenster.kt`); its start
screen opens Homes' pages in a Custom Tab: „Alle Geräte“ `/raeume`, a
favorite's own page from its sheet when held (or on a tap, for a device a tap cannot
switch).

An item opens its own page, base + `page`: a favorite on the start screen, a
device widget. Only a path on Homes is taken (it starts with a single `/`, has
no `..`, no backslash, no whitespace); an absolute URL or anything else is
never opened. Without a page a favorite opens `/start`.

A widget opens no page (owner 2026-12-27: „Kommen diese Seiten auch in die App?“): a tap switches, or opens the
device's sheet over „Alle Geräte“ (`ui/RaeumeActivity.kt`), which sets what the page did: on and off, level, colours, a
blind's buttons, a player's, a heating's; `angaben` (`{titel, text}`) of `GET /napi/geraet` are its facts.

## (d2) The start screen's devices

(Owner, 2026-11-02: the devices live in the app, the device, active-devices
and camera widgets are gone.) Paired, the app's screen shows first the
person's favorite devices — `GET /napi/portal/favorites`, the things they
pinned with ☆ on Homes, in their order — as tiles (owner, 2026-11-04,
`ui/FavoritenAnsicht.kt`), and in the section's head „Alle →“, which opens
Homes' `/raeume`. The list read last is kept and drawn at once; a read that
fails keeps it. A tap acts as the device widget's did, through
`widget/WidgetActionReceiver`: a light or a switch toggles, a garage, a door
or a gate opens or closes (asking first: Homes' 403), a lock opens its
chooser (#92: „Tür öffnen“ only when the card's `supported_features` names a
latch); both questions are a sheet from below (`widget/ActionDialog`) that
reads `/napi/portal/state` for how the device is now and which action fits; a cover with a position opens its level sheet; anything else opens
its page. Held, a device offers the same on the start screen and on „Alle Geräte“ (`ui/Bedienung.halten`,
gestaltung ADR 0002 §14): favourite or not (`POST /napi/geraete {"tun":"stern"}`), its widget, already bound to it, and
its page. The star at the end of a tile on „Alle Geräte“ is the favourite too (§13). When the call is done the
list is read again. With no favorites the screen says in one sentence how to
get some.

Each favorite carries the fine controls Haus's devices page has (owner,
2026-11-03; `ui/DeviceControls.kt`), read off the card's existing fields, no
new route: a lamp that dims its brightness (`light.turn_on` with
`brightness_pct`, 0 is `light.turn_off`), and a colour lamp in the same
sheet its colour chips as its `supported_color_modes` allow (owner
2026-12-09; Warmweiß, Neutral, Kaltweiß as `color_temp_kelvin` 2700, 4000,
6500, and Rot … Pink as `rgb_color`, each one `light.turn_on`; the one it
shows now marked from `color_mode`, `color_temp_kelvin` — mdopp/homes#480 —
or `color_temp`, and `rgb_color`; the same table as Homes'
`internal/pages/lampenfarbe.go`); a cover whose `device_class` is
named and is not a garage, a door or a gate its position
(`cover.set_cover_position`, the sheet's Auf, ½, Zu and Stopp); every cover,
a garage too, Hoch, Stopp, Runter as ▲ ■ ▼ on its tile, each as
`supported_features` allows; a
heating that is on Kälter and Wärmer (`climate.set_temperature`, by
`target_temp_step` within `min_temp`/`max_temp`); a playing or paused player
Pause or Weiter, Leiser and Lauter. Each is one `POST /napi/ha/call` through
the device receiver; a call without data that Haus answers 403 asks in the
one dialog, a call with data (only offered where Haus lets it go freely) that
is refused says it did not work.

From outside the house Homes switches nothing for a device token (homes ADR
0009, owner 2026-12-22): it answers 409 `{ok: false, grund: "draussen", error,
fehler, seite}` before it asks Home Assistant. The app says `error`, Homes'
sentence, in the one dialog and offers „Im Browser schalten“, the device's page
`/raeume/<entity_id>` in the browser, behind the login and its second factor
(`widget/Unterwegs.kt`): a tap on the start screen, a widget, a shortcut, a
lock's choice, the vacuum's sheet. Reading stays as it was. An app from before
this says „… nicht geschaltet“ and offers nothing; a Homes from before never
sends it. Tags, the charger and Sprechen show the sentence where they show any
refusal; Sprechen offers the browser too, see (q).

**With the owner's finger** (homes ADR 0009 §8, owner 2026-12-27; `unterwegs/`): `GET /napi/unterwegs` →
`{daheim, geraete: [{id, name, seit, dieses?}]}`, the person's phones that may (`seit` in unix seconds); `POST {kurz, jedes}`,
the public halves (PKIX, base64) of two P-256 keys of Android's keystore, at home only, else 403 `{fehler}`; `POST {aus: id}`
locks one, from anywhere. Such a phone's 409 carries `X-Homes-Aufgabe`, and `X-Homes-Jedes: 1` where the act wants the finger
for itself. The app signs `homes-unterwegs-1`, the Aufgabe, the method, the path with its query and the body's SHA-256 (hex), a
line each, with SHA256withECDSA: with `kurz` (opened by a finger or the screen lock, for five minutes) or `jedes` (each time),
and sends the same request once more with `X-Homes-Aufgabe` and `X-Homes-Unterschrift` (base64). Only for what a person taps
(`Finger.FRAGT`), never for a tag or the charger. A widget has no screen to ask on: `WidgetActionActivity` opens and asks the
same again. Without keys, or after a no, the dialog above.

**Links into the app** (owner 2026-12-27; `widget/LinkActivity.kt`): `https://<Homes>/<page>` for exactly the pages in the
manifest, and `cloud.dopp.homes://seite/<page>`, Homes' „In der App öffnen“, open the app's screen (`HomesPages.eigener`).
`hcauth://auth/prod?…`, where Home Connect sends a sign-in begun in Homes Setup (owner 2027-01-02), opens
`https://<Homes>/box/setup/#<that address, percent-encoded>` in the browser; Homes Setup reads it, no server sees it.

## (e) Daten sichern

(#194, laib ADR 0029; Homes' side is homes#207.) Under Mehr → Nachrichten
sichern the person grants two folders through the system folder picker
(`ACTION_OPEN_DOCUMENT_TREE`, a persisted read grant; no storage permission):
WhatsApp's, `Android/media/com.whatsapp/WhatsApp` (the picker opens there),
and the one they chose in Signal for its backups. The app only reads them.

One WorkManager job (`sicherung/SicherungWorker.kt`) runs daily on an
unmetered network while the phone charges and its battery is not low, and
once at once on „Jetzt sichern“ (unmetered network only). It never goes
foreground. It sends:

- **WhatsApp:** `Databases/msgstore.db.crypt15` when it is not the one sent
  last (name, size, time kept in the app's prefs), and the files under
  `Media/` Homes reports missing (`POST /napi/sicherung/fehlend`, at most 5000
  paths a call). A path with a dot-name at any level (`.Statuses`,
  `.nomedia`) is never asked about or sent: Homes refuses the whole question
  for one.
- **Signal:** the newest `signal-….backup` directly in its folder, only when
  it is newer than the one sent last. Its `pfad` is its file name.

**Every file goes up encrypted for the person's archive** (archiv#64, the
owner: messages live in the person's sealed archive, Homes only relays bytes
it cannot read). The app age-encrypts it (age v1, one X25519 recipient: `GET
/napi/sicherung/schluessel`, as the calls below) while it reads it, and names it
`<pfad>.age` with the encrypted size (known beforehand: the header, the
nonce, the plaintext and 16 bytes a 64 KiB chunk) — in `/fehlend` too, whose
answer names the `.age` paths. No copy is made on the phone: `Age.ab` gives
the encrypted bytes from any offset, and the encryption's randomness (file
key, ephemeral secret, nonce) is kept with the upload's id until the file is
whole, so a piece after a cut is the same bytes (`sicherung/Uploader.kt`). A
part on the box the phone has no randomness for any more (its data was
cleared mid-upload) is never gone on with: the screen says it waits until
Homes drops it (seven days). Without the archive's key (404 with Homes'
sentence) nothing is sent and the run stops with that sentence. Homes refuses
anything not age: a name without `.age` (400), a first piece whose bytes do
not begin as age (415), with its sentence. The person's archive opens the
files only while it is open, with its own key, then the messenger's backup
with the key or passphrase the person entered there.

A file changed in the last ten minutes waits for the next run (it may still
be being written).

The upload: `POST /napi/sicherung/uploads` `{quelle, pfad, groesse}` → 201
`{id, offset}`; then `PATCH /napi/sicherung/uploads/{id}` with
`Upload-Offset` and `Content-Type: application/offset+octet-stream`, 8 MiB a
piece (Homes takes 16), → `{offset, fertig}`. The id is kept per file until it
is whole; after any interruption the next run asks `HEAD …/{id}`
(`Upload-Offset`) and goes on from there. An offset equal to the size — after
HEAD (Homes keeps a finished upload known for seven days) or straight from
the creation — is a finished file. A 409, or a 408 after a partial write,
goes on from the `offset` Homes returns; a 404 starts a new upload; a 429 (the
box takes other pieces) and no answer end the run and WorkManager runs it
again with backoff. 507 (full), 503 (no archive), 403 (a device of nobody)
and 401 stop the run with a German sentence on the screen. Errors are
`{"fehler": …}`, except the 401 of the shared login check
(`{"error":"unauthorized"}`), for which the app says to pair again.

`GET /napi/sicherung/stand` → `{quellen: {whatsapp|signal|sms: {zuletzt,
dateien, bytes, wartend}}, frei_bytes}` is read for its refusal only (no
archive on the box, not paired), one sentence on the screen: what arrived
per source, and the room left, are Homes' page `/daten-sichern` (owner,
2026-11-08: the screen keeps only what needs the phone, one line per
source, and opens that page as „Alles im Überblick“). The app never asks
for or stores a messenger's key: keys go into the person's vault on the
box (laib#986); a source's folded guide opens the archive's `/tresor`.

The screen's progress is the run's totals per source — files whole of all
it sends, bytes on the box of all their bytes („3.809 von 18.017 Dateien,
1,2 von 9,8 GB“), the file under way counted as far as it got — not one
file's bytes (owner, 2026-11-01).

### Sicherung zurückholen

(homes-android#197; Homes' side is homes#209, laib ADR 0029 amendment
2026-11-01.) On a new phone where the app is paired: `GET
/napi/sicherung/letzte` → `{quellen: {signal|whatsapp: [{pfad, groesse,
geaendert}]}}` (epoch ms; each as the phone names it, without `.age`, with
its plaintext size; a WhatsApp medium as `Media/…`) is what the box keeps. Each file comes with `GET
/napi/sicherung/letzte/{quelle}/{pfad...}` (every segment URL-encoded, the
`/` kept), `Range: bytes=<n>-` → 206 with `Content-Range` (200: whole) and
an `ETag`. The person grants a folder per source with write access
(`ACTION_OPEN_DOCUMENT_TREE`, read and write persisted): for Signal any
folder (e.g. „Dokumente/Signal“), the `.backup` goes into it; for WhatsApp
`Android/media/com.whatsapp/WhatsApp` (or `Android/media/com.whatsapp`, or
`Android/media` when nothing is there yet; the rest is made), the files go
to their `pfad` below it, the media first and the database last.

- **Nothing is written over without asking.** A file already there that
  the restore did not write itself is left alone when it has the box's size,
  and otherwise only replaced on „Ersetzen“; the app keeps which files it
  wrote, with the box's ETag, in its prefs.
- **Resumable.** A file of its own goes on from its size with a Range; one
  whose ETag changed on the box (the next night's backup) starts over.
  „Anhalten“ stops after the piece being written. The run is a thread of the
  app while its screen stays on (`FLAG_KEEP_SCREEN_ON`), no job.
- **Everything comes only while the person's archive is open** (archiv#64:
  the box keeps each file as it came, encrypted for the archive; the archive
  decrypts it to the messenger's own file). 423 with Homes' sentence: on a
  medium no further medium is asked for; on Signal's backup or WhatsApp's
  database the run stops; either way the screen offers „Archiv öffnen“
  (`archiv.<domain>` beside `homes.<domain>`). A backup the box kept before
  archiv#64 without `.age` still comes while the archive is closed. 404 is a
  backup gone from the box: the list is loaded again.
- `sicherung/SafZiel.kt` is the one file that writes a document: it makes
  folders and files and writes into them, never deletes, renames, moves or
  copies one (`ManifestTest`).

### Kontakte und Anrufe

(laib ADR 0029; Homes' side is homes#210.) Two switches on the same screen,
off until the person turns one on, each asking for its own permission when
turned on; refused, it stays off with a sentence. The same job runs them,
after the folders, only while the switch is on and the permission granted.

- **„Kontakte“** (READ_CONTACTS): every contact, read from
  `ContactsContract.Data` and written by the app as vCard 3.0 (not Android's
  2.1 export, which Radicale may refuse) with `UID:<lookup key>`, escaped
  text, lines folded at 75 octets and CRLF, all concatenated into one
  `POST /napi/kontakte` (`Content-Type: text/vcard`) → `{kontakte, neu,
  geaendert, entfernt}`. Homes mirrors the set into the person's own address
  book „Handy-Kontakte“, which the box's admin can read like the calendar.
  No contact on the phone: no request. A contact's own picture goes as its
  `PHOTO;ENCODING=b;TYPE=JPEG` (Android's large one, else the thumbnail,
  at most 256 px a side), for Homes to ask Immich whose face it is
  (homes#298); the face the Homes account added never. The name goes 1:1
  (homes Namen-Entwurf 2026-11-30, owner „Ja“): N's five parts and FN both
  from one name row — the one whose name Android shows
  (`Contacts.NAME_RAW_CONTACT_ID`) when it is writable, else the first
  writable, else a read-only one — as they are, in Unicode NFC, nothing
  folded; its phonetic parts as `X-PHONETIC-FIRST-NAME`, `-MIDDLE-NAME`,
  `-LAST-NAME`; the row itself as `X-HOMES-NAMENSZEILE:<Data._ID>;<DATA_VERSION>`
  for a correction to name it. A contact's UID stays the lookup key it was
  first sent with (`sicherung/FesteUid.kt`), kept with its raw contacts: one
  renamed on the phone, whose key carries its name, or joined anew by
  Android under another contact id, keeps it.
- **Korrekturen** (Kontakt prüfen lassen, owner 2026-11-07; Homes'
  side mdopp/homes#301; WRITE_CONTACTS, asked for by the same switch): in
  the same run, before the contacts go up — and since the field bug of
  2026-11-29 independent of the backup and its switch, whenever the app runs
  with the screen on ((c)'s `korrektur` frame, the stream's opening, the
  app's front; `sicherung/KorrekturJetzt.kt`, READ_CONTACTS and
  WRITE_CONTACTS; missing, nothing is written or reported, and the start
  screen's „Jetzt“ says „Homes darf deine Kontakte noch nicht ändern –
  Antippen zum Erlauben“, whose tap asks) — `GET /napi/kontakte/korrekturen`
  → `{korrekturen: [{id, uid, name, aenderungen: [{nr, art, vorher,
  nachher, vorher_art, nachher_art, nachher_label, vorher_haupt, nachher_haupt,
  vorher_adresse, nachher_adresse, bild}]}]}`, the changes the person
  accepted on Homes' review of one of their own contacts. Since homes#304
  (owner 2026-11-08): a number's kind (mobil, privat, geschaeftlich,
  andere → Phone.TYPE MOBILE, HOME, WORK, OTHER) and an e-mail's (privat,
  geschaeftlich, andere → Email.TYPE HOME, WORK, OTHER) are written only
  when they changed, the main one (`*_haupt`) as `IS_PRIMARY` and
  `IS_SUPER_PRIMARY`; `art` `foto` replaces the raw contact's picture with
  `bild` (a JPEG of at most 512 px, Homes made it from the pixels alone);
  `art` `notiz` adds `nachher` below the note after an empty line (once).
  Since homes#416 (owner 2026-11-29, relations v3): a relation's
  (`art` `beziehung`) `nachher_label`, when set, is Homes' German word for
  a Relation row of its own (`TYPE_CUSTOM` + `LABEL`): every role Android
  has no type for, Ex-/Stief-/Halb-, several roles („Kind · Patenkind“),
  and the person's own words (`nachher_art` `andere`: her free text, or
  the relation to her derived over others, „Partner/in von Thomas
  (Cousin/e)“, decision 9). Without it the kind's own type, as before.
  Since homes#410 (owner 2026-11-29): `art` `spitzname` is one nickname,
  one Nickname row (`TYPE_DEFAULT`) added (`vorher` `""`) or taken away
  (`nachher` `""`), matched case aside; `art` `profil` one gamer tag or
  profile on the platform `nachher_art` (added) or `vorher_art` (taken
  away), an Im row with `PROTOCOL_CUSTOM` and the platform as
  `CUSTOM_PROTOCOL` (`sicherung/Vcard.kt` `ImZeile`; a standard protocol's
  row counts by its name, XMPP, Skype …). „Kontakte übertragen“ sends the
  Nickname rows as one `NICKNAME` (a list, each value escaped) and each Im
  row as `X-SOCIALPROFILE;TYPE=<platform>:<name>`, the form Homes writes
  (homes `caldav/profil.go`).
  Since homes#411 (owner 2026-11-29, the owner's own notes, decided on
  Homes' page of their own contact): `art` `ueber` sets the one Relation
  row of `TYPE_REFERRED_BY` to `nachher` (`""` takes it away); `art`
  `gruppe` joins the group `nachher` or leaves `vorher` (a membership, by
  the group's title, case aside; a group the contact's account lacks is
  made there, `HandyKorrektur`); the Zusatz is the name's
  `StructuredName.SUFFIX`, part of a change `name` 1:1 (since mdopp/homes
  PR 8 no `art` of its own). How a Samsung phone shows SUFFIX is not yet
  looked at on a device. „Kontakte übertragen“
  sends the referred-by Relation as `RELATED;TYPE=x-referred-by;VALUE=text`
  and the phone's own groups (not a system group) as `CATEGORIES`
  (`sicherung/Kennen.kt`).
  Every update and delete of a correction's batch expects its one row
  (`withExpectedCount(1)`): a row gone meanwhile refuses the whole batch and
  the report says nothing written. What Android's provider stores for each
  name shape on API 31, 34 and 35 in en-US and de-DE is measured, never
  written by hand (`LiveE2ENamenMessung`, live-e2e job `namen-messung`,
  compiled by `e2e/namen_messung_zusammen.py` into homes'
  `testdata/android-split.json`, the app's copy
  `app/src/test/resources/android-split.json`); e2e step 11 runs the
  writer on the real contacts provider (`LiveE2EName`), and `namen-e2e` the
  name's whole way against Homes.
  Since mdopp/homes#433 (the name redesign, homes Namen-Entwurf 2026-11-30,
  owner „Ja“): **a name 1:1**, `art` `name` with `vorher_teile` and
  `nachher_teile`, each the name exactly as a StructuredName row keeps it
  (`{praefix, vorname, weitere, nachname, suffix, anzeige, phon_vorname,
  phon_weitere, phon_nachname, zeile, version}`; `zeile`/`version` the row
  and its `DATA_VERSION` as the export's `X-HOMES-NAMENSZEILE` said). The app
  (`sicherung/EinName.kt`) writes **only that row** — else the row of the
  raw contact whose name Android shows, else the first — and every other
  writable name row that had the same name before; a row with another name
  stays. It writes only where the row still has that version or the same
  name (the five parts, NFC, trimmed, single spaces), or whatever with
  `erzwingen`; the five parts as they are (nothing folded), the phonetic
  parts the change carries, and `DISPLAY_NAME` empty unless the change has
  one: Android makes it of the parts. Not written, the report carries
  `namen: [{nr, name}]`, the row as the phone has it now 1:1, which Homes'
  page shows beside the name after, one tap each way. Every report also
  carries `karte`, the contact's card as „Kontakte übertragen“ sends it
  after the run (`HandyKontakte.karte`): Homes puts it into its mirror, so
  the next backup finds it unchanged.
  An address's `strasse` is the one street line. The other way, „Kontakte
  übertragen“ sends the phone's primary number and e-mail as `TYPE=PREF`. `uid` is the lookup key this switch sent; the app finds the
  phone's contact by it (`Contacts.lookupContact`, which follows Android
  joining and splitting raw contacts; a contact that went by its id only
  is taken only while its name is still `name`) and writes each change into
  the data row of its writable raw contacts (not the Homes account's, not a
  messenger's read-only one) that still holds `vorher`, or adds a row to
  the raw contact with the name; a field changed on the phone meanwhile is
  left alone. The writes go as the app, not as a sync adapter, so the
  contact's own account (Google) syncs them. **Before it writes** (owner 2026-12-01, frisch vor dem
  Schreiben) the app sends the contact's card as its export has it now, `POST
  /napi/kontakte/korrekturen/{id}/frisch` `{karte}` → `{korrektur}` (one entry of the list above, 404:
  nothing of it waits): Homes puts the card into its mirror, checks each change again against it,
  and answers what is still right to write; only that is written. A change the phone's card no longer
  fits is not in it: it waits on Homes' page as a conflict, both values, one tap. Homes not reached:
  nothing is written, the next run asks again; a 409 (Homes takes the card for another contact's):
  the correction as it came, the rows' own check stays. Then `POST
  /napi/kontakte/korrekturen/{id}` `{geschrieben: [nr…], namen: [{nr, name}], karte}`: what it wrote,
  or found written already; Homes shows the rest as not written. A phone
  contact is never touched without such a correction. Homes' own come the
  same way (owner 2026-11-09, „App erweitern“; only to the Immich key
  owner's devices): a contact whose Immich person was renamed gets
  its whole name (`name`), and `uid` `""` is a **new contact** of a person
  newly named in Immich, `name` its name, its whole name (`art` `name`) and the
  face as `foto`. The app makes one raw contact with those rows in one
  write, in the Google account most of the person's contacts are in (none:
  the phone itself), unless a contact of that name is there already
  (then all said written, nothing made); the next „Kontakte übertragen“
  carries it to Homes.
- **„Anrufe“** (READ_CALL_LOG): the calls newer than a high-water mark (the
  largest date that reached the box; the first run takes everything), as XML
  in the format of „SMS Backup & Restore“ by SyncTech (`<calls>`, what
  `msgvault import-synctech-sms` reads), written as a stream into the app's
  cache. The file is age-encrypted on the phone (age v1, one X25519
  recipient: `GET /napi/sicherung/schluessel` → `{empfaenger: "age1…"}`, or
  404 with Homes' sentence, shown as it is), the plaintext deleted, and the
  `.age` file uploaded through the resumable upload above as `quelle` `sms`
  (its name since the SMS went with it), `pfad` `anrufe-<UTC
  yyyyMMddTHHmmssZ>.xml.age`. The mark moves only once its file is whole on
  the box; an unfinished file is sent on by the next run before anything new
  is read.
- **No SMS** (owner 2026-12-26: „Dann ohne sms“): Google Play Protect blocks
  the installation, from a browser, of any app that names READ_SMS,
  RECEIVE_SMS, a notification listener or an accessibility service
  (<https://developers.google.com/android/play-protect/warning-dev-guidance>).
  `ManifestTest` keeps them out. What went up before stays in the archive.

On Android 13+ an app installed outside a store cannot even ask for the
call log ("restricted settings"): the screen then says to open App-Info →
⋮ → „Eingeschränkte Einstellungen zulassen“ and turn the switch on again.

### Ins Archiv: a Facebook or LinkedIn export

(The owner's call, 2026-11-11.) The share target „Ins Archiv“
(`archiv/ArchivTeilenActivity`, switched by the box's `teilen` key
`archiv`) takes `ACTION_SEND` and `SEND_MULTIPLE` of a ZIP, JSON or CSV
(and `octet-stream`). The app copies each file into its cache and tells it
by its structure (`archiv/Export.kt`): a ZIP by its entries' names —
Facebook's `connections/friends/your_friends.json`,
`friends_and_followers/friends.json` or `friends/friends.json`, LinkedIn's
`Connections.csv` — a single file by its first bytes (`{` with
`"friends_v2"`, or LinkedIn's header). Only that one file leaves the phone:
it is age-encrypted, streamed, to the key of `GET /napi/sicherung/schluessel`
and uploaded with `quelle` `sozial` as `facebook-<UTC>.json.age` or
`linkedin-<UTC>.csv.age` (the resumable upload above; `archiv/InsArchiv.kt`).
The person's archive reads it when it is opened (archiv `sozial.go`);
neither the app nor Homes reads it. Facebook's HTML format and any other
file are refused in the dialog with the next step. The file is small,
so this runs while the share's dialog is open, not in a job.

## (f) Standortverlauf

The owner's call, 2026-11-02. Off until the person turns its switch on
(Mehr → Standortverlauf), behind its own permissions: the location with
„Immer zulassen“ (`ACCESS_FINE/COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`).
No Google Play services (the owner, 2026-11-02): the platform alone.

- The phone: Android's LocationManager, delivered by PendingIntent to
  `standort/StandortEmpfaenger` — no service, job, alarm or wakelock of the
  app's. The provider (`Anbieter`): high accuracy is GPS; balanced is the
  network provider, else the platform's fused one (Android 12+), else GPS.
  On Android 12+ the request carries quality and batching
  (`LocationRequest`), before that the plain interval. While the phone rests,
  a second request on the passive provider takes the fixes other apps cause.
- The rate (`standort/Plan.kt`, chosen, not measured): „Detailliert“ on the
  move every 15 s (GPS), resting 5 min, resting on a Wi-Fi hourly;
  „Sparsam“ on the move every 2 min (network), resting 15 min, resting on a
  Wi-Fi every 2 h. Any Wi-Fi counts (owner: „Wenn WLAN, bewegt sich
  selten“).
- Resting (`standort/Ruhe.kt`): the fixes stay within their accuracy (at
  least 30 m) of one place for 3 min (Detailliert) or 10 min (Sparsam); a
  fix less exact than 500 m counts for nothing. It ends with a fix farther
  away, or when the platform's significant-motion sensor fires — armed while
  the phone rests, one-shot, alive only as long as the app's process. A
  phone without that sensor keeps the plain interval and the screen says so.
- The points wait in a file of the app's (`standort/Puffer.kt`, at most
  50 000, the oldest dropped beyond and said on the screen) and go in
  batches of ≤ 500 when 200 wait or the oldest waited 15 min
  (Detailliert) / 30 min (Sparsam), at a location delivery that woke the
  phone anyway, or at once on „Jetzt senden“ and when the screen opens.
- `POST /napi/standort {punkte:[{zeit, breite, laenge, genauigkeit, hoehe?,
  tempo?}]}` → 200 `{angenommen, verworfen}` once Reitti has them: only then
  do they leave the phone. Any other answer keeps the batch, with a pause of
  5 min doubling to 2 h: 409 `{fehler, grund: kein_schluessel |
  schluessel_abgelehnt}`, 503 `{fehler, grund: reitti_weg |
  nicht_eingerichtet}`, 401 (pair again), no answer.
- `GET /napi/standort` → `{verbunden, seit?}`: without a connection the
  screen says in one sentence to paste the Reitti token on Homes' page
  `/standort`, and a tap opens it there. The token never reaches the phone.

### Standortverlauf übernehmen

The owner's call, 2026-11-03: an old location history goes into Reitti by
sharing the file to the app — no browser, no Reitti login. The share
target „In den Standortverlauf übernehmen“ (`ui/StandortImportActivity`)
takes `ACTION_SEND` of `application/json`, `application/geo+json`,
`application/gpx+xml`, `application/gpx`, `application/xml`, `text/xml`,
`application/octet-stream`, `application/zip`,
`application/x-zip-compressed` and `application/x-zip`; the name decides (`.json`, `.geojson`,
`.gpx`, `.zip`), and a file without one is named by its type. Homes reads
Google Maps' Timeline.json (Android and iPhone), Takeout's Records.json,
GPX and GeoJSON, and hands the points to the person's Reitti with their own
token (mdopp/homes#234). A Google Takeout ZIP (owner, 2026-11-04,
mdopp/homes#274) goes as it is, streamed like any other file in the same
resumable pieces: the app neither unpacks nor holds it, Homes stages it on
its disk and reads it member by member. A Takeout comes in parts of up to
50 GB, each its own share and its own import; a part without a history
ends `fertig` with Homes' gentle sentence to share the other part too. A
ZIP goes to the Hochladen job (owner, 2026-11-04; see (j)), so it keeps
going with the screen off; its notification says how far it got and Homes'
sentence at the end. An older Homes refuses a ZIP with its sentence, which
the notification says as any refusal.

- The upload is the backups' (e): `POST /napi/standort/import {name,
  groesse}` → `{id, offset}` (the same name and size resume; 409 `{fehler,
  grund: kein_schluessel}` before the person connected Reitti — the dialog
  offers „Reitti verbinden“, Homes' `/standort`), `HEAD
  /napi/standort/import/{id}` → `Upload-Offset`, `PATCH
  /napi/standort/import/{id}` in pieces of 8 MiB (`standort/Import.kt`).
  After a cut the app asks HEAD and goes on; „Abbrechen“ stops, and the
  file shared again goes on where it stopped. At most 50 GB (5 GB on a Homes
  before homes#274); a piece is at most 16 MB on Homes' side.
- Then `GET /napi/standort/import/{id}` every 2 s: `{stand: hochladen |
  laeuft | fertig | fehler, gelesen, groesse, punkte, text?, fehler?,
  grund?}`. The dialog shows the per cent read and the places so far, and
  at the end Homes' sentence (`text`, e.g. „12.345 Orte von März 2014 bis
  Dezember 2024 übernommen …“) or why not (`fehler`). Five minutes without
  progress end in a sentence, not a spinner; „Schließen“ leaves the import
  to the box. It runs in the share dialog only: no job, no service.

## (g) Das Homes-Konto

(#206, the owner's call of 2026-11-03; Homes' side is homes#218.) The
household's shared data on the phone, in its own apps: an Android account
„Homes“ (type `cloud.dopp.homes`) with two sync adapters, each behind its own
switch under Mehr → Homes auf dem Handy and its own permission.

- **Haushalts-Kontakte** (WRITE_CONTACTS): `GET
  /napi/gemeinsam/kontakte?schreibbar=1` → `text/vcard`, every card of
  Homes' own address books, each that can be written back with its version
  `X-HOMES-ETAG`. Each card one raw contact of the account, SOURCE_ID the
  SHA-1 of its UID, SYNC1 the hash of its text, SYNC2 the UID, SYNC3 the
  version. Visible without a group, so the dialer, WhatsApp and mail find
  them. Homes' links on a card (`homes-dokumente`, `homes-nachrichten`,
  `homes-fotos`: a grouped URL with its X-ABLabel) are Website rows of that
  label, and never go back.
- **Pictures** (the owner's call of 2026-11-05, homes#287): a card's PHOTO
  (vCard 3.0 `ENCODING=b`, 4.0 a `data:` URI; a link is left out) is the
  contact's picture, a `Photo` data row. Homes adds the face of the card's
  Immich person to a card without a PHOTO, as `homes-foto.PHOTO;…;X-HOMES=immich`
  (≤ 96 px); that row carries SYNC1 `homes-foto`. Android re-encodes a
  picture, so each row's SYNC2 is the hash of the bytes as read back after
  the write. A card goes back with a PHOTO only when the picture is the
  person's: set on the phone (no SYNC2) or changed there (its bytes no
  longer have that hash); then it is Android's large picture (else the
  thumbnail), a JPEG of at most 256 px, `PHOTO;ENCODING=b;TYPE=JPEG:…`.
  Homes' face, and a picture as Homes sent it, are not sent: Homes drops
  its face anyway (by group, X-HOMES or its bytes) and keeps a card's
  stored picture when none comes. A picture removed on the phone is not
  removed in Homes.
- **Haushalts-Kalender** (READ_ and WRITE_CALENDAR): `GET
  /napi/gemeinsam/kalender?schreibbar=1` → `text/calendar`, one VCALENDAR
  per shared calendar (`X-WR-CALNAME`, `X-HAUS-KALENDER` its id,
  `X-HAUS-ART` its kind, `X-HOMES-SCHREIBBAR:TRUE` when the phone writes
  into it), the entries with one a month back to a year ahead as Homes keeps
  them: a series whole (RRULE, EXDATE) with its changed instances
  (RECURRENCE-ID, written as exceptions of the series), every alarm, each
  VEVENT with `X-HOMES-ETAG`; last „Erinnerungen“, each open reminder with a
  due time as an entry with a display alarm (a recurring one with its RRULE
  in the house's time zone). Each calendar one calendar of the account,
  CAL_ACCESS_OWNER when writable, else (subscriptions, the reminders)
  CAL_ACCESS_READ; an entry's SYNC_DATA2 its version, SYNC_DATA3 the
  calendar Homes has it in.
- **Writable** (the owner's call of 2026-11-05, homes#278; read only until
  then): the calendar app and the contacts app offer the account
  (`supportsUploading`, the contacts' edit schema); what they make, change
  or delete there is dirty, and each sync sends it first: `PUT
  /napi/gemeinsam/kalender/{kalender}/{uid}` (one VCALENDAR: the fields the
  calendar shows, the alarms, a series in its time zone with DURATION) or
  `PUT /napi/gemeinsam/kontakte/{uid}` (a vCard 3.0), with `If-None-Match:
  *` when new (a fresh UUID) or `If-Match: <version>`; Homes' new `ETag` is
  kept and the entry is clean. A delete is `DELETE` of the same with
  `If-Match`, into Homes' Papierkorb. An entry moved from one of Homes'
  calendars into another is made in the new one, then deleted from the old.
  412 (Homes has another version) or a refusal: Homes' version wins, the
  phone's is dropped, the screen says so. A single changed instance of a
  series made on the phone is not sent (dropped, said); a deleted single
  instance goes as an EXDATE of its series. Homes not reachable: nothing is
  fetched, the changes wait for the next sync.
- Both carry an ETag; the app sends it as `If-None-Match` and Homes' 304
  costs nothing. A 304 while the phone holds fewer entries than it wrote
  fetches all again.
- When: Android's SyncManager, at the switch, on „Jetzt abgleichen“, and
  every hour while the account syncs automatically. No job, alarm or worker
  of the app's own.
- Push (#209, homes#223): while the live stream is open (c), Homes sends
  `event: gemeinsam`, `{teil: kontakte|kalender}`, when that part changed
  (it reads its Radicale home's getctags every 30 s while a phone listens).
  The app asks Android to sync that part, only with its switch on, at once
  and then at most once more at the end of a 30 s window. With the stream
  down nothing new happens; the hourly sync stays.
- Refusals `{fehler}` (403 a device of nobody, 503 no Radicale, 502 Radicale
  refused, 507 the address book too big to read whole): the sentence under
  the switch, Android backs off. 401: pair again.
- Off: the part's entries leave the phone; both off, the account goes.
  Unpairing removes it.
- **No loop:** „Kontakte übertragen“ (e) leaves the account's rows out. A
  contact Android joined from the person's own and a shared one goes with the
  person's own data and the UID it had before the join (the shared raw
  contact's part taken out of the lookup key); one with nothing of the
  person's but a name (a messenger's rows) does not go.

## (h) What the box can do

(homes ADR 0001 §2, §3, §10; homes-android#231; Homes' side is homes#242
and homes#251.) `GET /napi/kann` → `{version: 1, module: [...], app:
{widgets, teilen, konto, sicherung, mehr}}`: `app` is what the box offers
the app, in the app's keys; `module` is every module, on or off, with its
title, why it is off (`grund`), what it would bring (`bietet`), its trace
(`spur_id`: `fehlt`, `aus`, `angefordert`, `wartet`, `abgelehnt`,
`eingerichtet`; `spur` the German words) and whether it offers „Hier
anfordern“ (`anfordern`). Homes' `dokumente_adresse` is not read: the app
icon's „Dokumente-Adresse kopieren“ went on 2026-11-28 („Alles alte kann
weg“), Homes' Dokumente page copies it.

- **When the app reads:** at start and resume, at most once a minute; when
  the live stream connects (a restarted Homes may offer something else);
  never with the screen off. Always with the kept ETag as `If-None-Match`,
  so an unchanged answer is a 304. The last answer is kept
  (`kann/KannStore.kt`) and used offline.
- **How it reads it:** an unknown key or field is ignored; a known key
  missing from a list Homes sent means the box lacks that feature; a list
  Homes did not send says nothing. With nothing
  kept the app offers everything.
- **Nothing is hidden (§10):** a feature the box lacks leaves a quiet trace
  — grey, no red, no warning sign. The widget list shows a missing type as
  a muted entry that cannot be placed; the start screen's tiles and „Dieses Telefon“ show the app's own areas by `mehr` (no Mehr list since 2026-11-27)
  and ends with „Gibt es hier noch nicht“, one trace per off module (not
  the `admins` ones), each with „Hier anfordern“ while `anfordern` is true.
  A placed widget whose type went shows the module's `grund`; a tap opens
  the app.
- **Share targets** (`teilen`: `merken` text, `dokument` images,
  `standort-import` history files, `musik`, `archiv` a social export; and „Daten erfragen“, a contact's vCard,
  which follows the `kontakte` module's `an` instead of a key): one component each — the share
  activity's aliases `.ui.TeilenMerken` and `.ui.TeilenDokument`,
  `.ui.StandortImportActivity`, `.hochladen.MusikTeilenActivity`, `.archiv.ArchivTeilenActivity` and
  `.fragen.KontaktFragenActivity` — enabled while the key is there, disabled
  while it is missing (`PackageManager.setComponentEnabledSetting`,
  DONT_KILL_APP; `kann/Teilen.kt`), all enabled while unknown. The Direct
  Share target names the category of each enabled one and is gone with
  neither. Android's share sheet cannot show a disabled target: its trace is
  its module's line in Mehr, which says what sharing to it would do.
- **Account, backup, widget providers** (`konto`, `sicherung`, `widgets`):
  a part the box lacks is a switch off and disabled on its screen, its
  trace below. A Homes-Konto part that was on stops syncing
  (`setIsSyncable(…, 0)`, no periodic sync) and its entries stay on the
  phone; it syncs again when the box offers it again (`HomesKonto.folgen`).
  The backup job skips a part the box lacks. The device widget's provider
  is disabled only while its key is missing and none of its widgets is
  placed (`kann/Anbieter.kt`).
- **The areas, one list** (homes ADR 0001 §13, owner 2026-12-06; Homes' side
  mdopp/homes#451): `bereiche: [{id, name, icon, modul?, ort?, pfad?, app,
  nur_telefon}]`, the areas the device's person can open, in the one order
  Homes' web uses. The start screen's tiles are the ones with `ort`
  `kachel` (owner 2026-12-23: one start page, the same everywhere), in that
  order, with Homes' `name` (the phone's language) and the picture for
  `icon` (`einrichtung.Bilder`; an unknown key the generic one); those with
  `ort` `zahnrad` are rows behind the gear (`ui/EinstellungenActivity`).
  `app` is for phones up to 4.1.41 and not read for the tiles any more. A
  tap opens the module row's `ziel` or `web` from `/napi/einrichtung`
  (joined by `id`), else `pfad` under Homes' address; `archiv` opens the
  person's archive itself; `netzlaufwerk` („Dateien“) the phone's own files
  app where it can; a `nur_telefon` area opens the app's own screen for its
  id (`ausloeser`, `auftraege`), and one the app does not know
  is left out. The tile's line is `/napi/einrichtung`'s for the `id` (the
  row's `stand`, else `bereiche`'s), but for what only the phone knows:
  Dateien not switched on here, the location not recorded here. Without
  `bereiche` there are no tiles. `sprechen` is the head's mic, (q).
- **„Hier anfordern“:** `POST /napi/kann/anfordern {"modul": …}` → 200, the
  module's entry with its new state, which replaces the kept one. Pressed,
  the button says „Wird angefordert …“; it ends with the new state, Homes'
  sentence (`{"error"}`; 404, 502, 503, 504), „pair again“ on a 401, or the
  app's own words when Homes did not answer in time or cannot be reached.
- **Start's order** (owner 2026-12-06: one Start for the web and the app, the
  order defined once in Homes, `modul.Start`): `GET /napi/start` →
  `{"abschnitte": ["jetzt", "aufgaben", "geraete", "bereiche"]}`,
  read with `/napi/kann` (`KannLeser.abschnitte`), kept (`kann/StartReihe`)
  and drawn by: the start screen's sections Jetzt, Für dich, Deine
  Geräte and the tiles take Homes'
  order in the places they hold. An id the app does not know is left out, a
  section the list lacks keeps its place after; the rows above (Hochladen,
  the connection) and the app's own below (the widgets, the
  version) stay where they are. No answer yet
  is the app's own order, which is Homes' today.

## (i) Öffnen, Für dich, the launcher's shortcuts

(The owner's call, 2026-11-04; Homes' side is mdopp/homes#269,
docs/REFERENCE.md there.) `GET /napi/einrichtung` → `{version: 1, offen,
module: [{name, titel, icon, oeffnen, web, ziel?, stand?, app: {name, paket,
store}, nur_web, neu?, aufgabe: {titel, erledigt, am, wie,
einrichten}}], ziele: {einkauf, zeitleiste, scannen}, bereiche?: {<key>:
{stand?, neu?}}}`, the device's person's modules that are on.

- **When the app reads:** at start and resume, at most every five minutes,
  and when the answer of `/napi/kann` changed (so also right after the
  pairing); never while the screen is off. The answer is kept
  (`einrichtung/EinrichtungStore.kt`) and used offline.
- **„Öffnen“** below „Deine Geräte“: Homes decides it (owner, 2026-11-07;
  mdopp/homes#300). `oeffnen` (bool) per module marks the ones the app lists,
  in the answer's order, each only with a `web`; a missing `oeffnen` counts as
  false, and the app has no list of its own any more (2026-11-08). A row
  opens `ziel` where Homes names one, else `web` (owner 2026-11-08: „direkter
  bauen“; mdopp/homes#310: for Standortverlauf, once the person connected
  Reitti, Reitti itself, so a tap lands in the timeline, not on the page with
  the token form — „Trennen“ stays on that page, reached from Mehr →
  Standortverlauf's line „Reitti ist verbunden.“ or from Homes' Mehr), and
  says `stand` under its title where Homes sends one („Zuletzt aufgezeichnet
  heute 08:40“, „Noch nicht verbunden“; Musik: „2 Dateien nicht übernommen“).
  Both are https-checked and trimmed like `web`; absent, the row is as before.
  Each opens in a Custom Tab,
  where the person's login is; below them „Homes“, Homes' own start page
  (`/start` of the paired address), whenever the box answered. A module
  with its own app is a task while the app is missing, and then the
  phone's own app icon is the way in. Pictures by `icon` (`einrichtung/Abschnitte.kt`, `Bilder`):
  the drawables are the app's own, so Homes sends a key, never a picture;
  an unknown or missing key gets the generic one.
- **„Für dich“** (owner 2026-12-22, homes ADR 0010; it replaced „Wartet auf dich“ and „Deine Aufgaben“): one row, a
  tap to `liste` of `GET /napi/jetzt`'s `wartet` (section r), `/fuer-dich`, in a Custom Tab. While something waits for a
  decision: `satz` and the number `anzahl` in the accent; else no row (owner 2026-12-23); at 0 with a `satz`, that one
  without a number: a source that did not answer.
- **„Alles auf einen Blick“** (the start screen's tiles, homes-android#290):
  a tile's line is its entry's `stand`, else `bereiche[<key>].stand` (keys:
  a module's `name`, `ausloeser`, `archiv`, `energie` — the web tile's
  „Dach 3,4 kW · Haus 1,2 kW · Akku 74 %“, mdopp/homes#456; `auftraege` on an
  admin's phone, „2 laufen · 1 wartet auf den Start“, „Gerade nichts in Arbeit“, mdopp/homes#465); `neu` (on the entry or in
  `bereiche`) shows the green dot and „neu: <neu>“ once, until the tile is
  opened; a changed `neu` shows it again. Absent, the tile says the area's
  own hint (owner 2026-12-07: never an empty tile; Werkstatt „Was die Box für dich baut“, `Ueberblick.hinweis`).
  Every tile is one height: the name one line, the line two.
- **The apps the phone has:** after a read, when the app of an open task
  is installed, `POST /napi/einrichtung/apps {"pakete": [...]}` with every
  module app installed; Homes ticks those tasks and answers as the GET.
  Android 11+ answers only for the packages the manifest's `<queries>`
  names, one by one (never QUERY_ALL_PACKAGES): Immich, Jellyfin,
  Bitwarden, Audiobookshelf, Signal, Home Assistant.
- **Offline** (Verbindung): both sections show the answer read last,
  greyed, and say nothing of their own.
- **The app icon's long-press menu**, exactly these, in this order, each
  only where the box has it, built anew from each answer: **Garagentor**
  (the first cover of class garage or gate among the favourites, else the
  household's devices; its tap is the tile's tap, Homes' 403 puts the
  confirm before an open), **Einkaufsliste** (while `ziele.einkauf` is there; the
  app's own screen since 2026-12-24, (v)), **Zeitleiste** (`ziele.zeitleiste`) in a Custom Tab, **Dokument
  scannen** (`ziele.scannen`): the camera app, then the photo goes the
  way a shared photo goes, `POST /napi/upload`. The camera app writes into
  the app's cache through the one file provider (`cache/scan/`); Android
  wants the camera permission first, as the QR scanner declares it. Then
  the share target of (b), and last, while paired, **Kontaktdaten
  erfragen** (owner 2026-11-28): „Link schicken“ of (m) in one step, the
  highest rank, and only in a slot left over. It is no static shortcut on
  purpose: launchers put static ones first, and „Dokument scannen“ must stay
  among the first four (owner 2026-11-28).

## (j) Hochladen: music and Takeout ZIPs

(The owner's call, 2026-11-04: a large upload keeps going with the screen
off, with its own notification.) The share target „Zur Musik hinzufügen“
(`hochladen/MusikTeilenActivity`) takes `ACTION_SEND` and `SEND_MULTIPLE`
of `audio/*`, `application/zip`, `application/x-zip-compressed`,
`application/x-zip` and `application/octet-stream`; the name decides
(`.mp3`, `.flac`, `.m4a`, `.ogg`, `.opus`, `.wav`, `.zip`), a file without
one is named by its type. It is switched by the box's `teilen` key `musik`.

- A ZIP shared to the music is looked into first (owner, 2026-11-04): by
  the names in its central directory, read from the app's copy — never
  unpacked. With no song in it the dialog asks „Das sieht nicht nach Musik
  aus – trotzdem hochladen?“; one whose names start with `Takeout/` is
  offered to the Standortverlauf instead („Zum Standortverlauf?“).
  Abbrechen drops the copy. What beets later keeps back the app does not
  learn (no call for it; no polling): Homes' `/musik` lists it, „nicht
  einsortiert: <Grund>“, with „Löschen“.
- Each shared file is copied into the app's own storage first — streamed,
  never held in memory — because a share's files are readable only while
  it is open; then the job „Hochladen“ (`hochladen/Hochladen.kt`, a
  WorkManager worker) takes the queue in order.
- Music: `POST /napi/musik`, multipart, one `file` part with the file's
  name, streamed in pieces → `{ok, dateien}`; a refusal `{ok: false, error}`
  is said as Homes words it; 404 (a box without music, or an older Homes):
  „Die Box kann das noch nicht – kommt mit dem nächsten Update.“ A cut
  starts the file again from the beginning (Homes takes it in one request,
  up to 4 GB, within an hour).
- A Takeout ZIP for the Standortverlauf: the import of (f), in its resumable
  pieces, from where Homes stands.
- While it uploads the job runs in WorkManager's foreground service as a
  `dataSync`; its notification (channel „Hochladen“) shows the file and the
  per cent, then what came of each file. Android 15 allows `dataSync` six
  hours a day: when they run out, or Android does not let it start, or the
  line is gone, the notification says „Hochladen pausiert“ and that it goes
  on later — by itself, or at once when the app is opened — and WorkManager
  runs it again. Never a silent stop.
- What the notification says shows in the open app too (owner,
  2026-11-04), from the one state the job writes (`hochladen/Stand.kt`): a
  quiet row at the top of the start screen — „Lädt hoch: <Datei> · 40 %“,
  „Hochladen pausiert – geht später weiter“, or what came of the files („3
  Dateien in der Musik“, „Standortverlauf: …“, why not). Running and paused
  stay until done; a result, once seen in the app, goes with its
  notification. The channel „Hochladen“ shows a badge on the app's icon;
  the live widgets' channel does not (`live_widgets_v2`, the old one
  deleted): nothing there to act on, and the start screen says the line's
  state itself (`verbindung/`).

## (k) Auslöser: NFC tags and the charger

(The owner's call, 2026-11-26: „Ich will die Home Assistant App nicht“, and
„wir brauchen ein Konzept wie ich NFC Tags benennen kann“; homes ADR 0004
§1, §2, §4, §5 and §8. Homes' side is `internal/napi/ausloeser.go`,
`ausloeser_automationen.go` and `internal/tagaktion`.)
The phone reports what it noticed; Homes fires Home Assistant's event and
says what it did; HA's automations decide. The app keeps no rule and
filters nothing. The row Mehr → Auslöser is there while `/napi/kann`'s
`mehr` has `ausloeser` (the `geraete` module); without it, its trace.

- **A touched tag.** `ausloeser/TagActivity` takes `NDEF_DISCOVERED` for
  the box's own address `https://<homes>/tag/<id>`, what Homes writes
  (ADR 0004 §5), and `https://www.home-assistant.io/tag/<id>`, what HA's
  own app wrote — the id is what follows `/tag/`. A tag Homes wrote before
  §5, `cloud.dopp.homes://tag/<id>`, is no tag any more (owner 2026-11-28:
  „Alles alte kann weg“): it is written over as a new tag from Mehr →
  Auslöser, a new id whose automations are linked again.
  The box's address is taken only for the paired server's host.
  It says „Meldet …“ at once, sends `POST /napi/ausloeser
  {"art":"nfc","tag":"<id>"}` once, shows one line — „Bürotür – gemeldet“
  for `{"ok":true,"name":"Bürotür"}`, „Unbekannter Tag – auf Homes oder
  hier benennen“ for `"name":""`, else the reason — and closes after 2.5 s
  (translucent, its own empty task, not in the recents). A refusal is
  `{"ok":false,"error":"<German sentence>"}`; a 404 `{"reason":"not_found"}`
  means the box has no Home Assistant; a 401 says to pair again; no answer
  in 12 s, or no Homes, is said in the app's words. Unpaired, nothing goes.
- **The screen, short** (owner 2026-11-27: „Neu nimmt zu viel Platz
  ein“). „Eure Tags“ comes first; the form for a new tag is closed behind
  the list's last row „+ Neuen Tag beschreiben“, which opens it in place;
  „Abbrechen“ closes it, and so does a tag written, named or removed (the
  line under the list says what came of it, and is gone while it says
  nothing). Tapping a tag opens the same form for it. A blank tag held to
  the phone while the screen is open opens the form by itself, „Neuer Tag
  erkannt – wie soll er heißen?“, the name field focused. A written tag
  held to it shows what is on it, before anything is offered (owner
  2026-11-27, `ausloeser/TagInhalt.kt`, `TagInhaltTest`), in a card right
  under the list (scrolled into view): a Homes tag (Homes' address, the scheme form or HA's) → its
  name, action and automations from the list `GET /napi/ausloeser/tags`
  already read, „Bearbeiten“ (the list's form for it) and „Auslösen“ (`POST
  /napi/ausloeser` as a touch, the answer on the card); a WLAN tag → its
  network and protection, the password hidden behind „zeigen“, „Neu
  beschreiben“ (the WLAN form filled in) and „Ins Telefon übernehmen“
  (Android 11+'s own „WLAN speichern?“, `ACTION_WIFI_ADD_NETWORKS`; Homes
  keeps nothing); anything else → each record's kind and content in plain
  words (address, text, vCard, MIME, an app's) and „Überschreiben“. **A tag
  that holds something is never written over without one question** („Der
  Inhalt geht verloren.“): only after the yes may the next write go onto
  that tag (its id, once; forgotten when the screen goes), also while a new
  tag or a WLAN tag waits. Nothing read leaves the phone. After „Ins Telefon
  übernehmen“ the card's button becomes „WLAN anbieten“.
- **Blank, or a card with data of its own** (owner 2026-11-28, a field
  case: an access card was taken for a blank sticker; `ausloeser/TagBefund.kt`,
  `TagLeser.kt`, `TagKarteTest`). Every tag is read before anything is
  decided, here and for a blank tag touched anywhere (`LeerTagActivity`):
  an NDEF tag's message really read (Android's cached one is null on some
  phones); blank only with no message or empty records. Any other card is
  one with data of its own — „Karte mit eigenen Daten (<Typ>) – vermutlich
  eine Zugangs-, Bank- oder Fahrkarte. Homes beschreibt sie nicht.“, no
  button that writes or formats, ever — unless its user memory read empty
  (a factory-new NTAG/Ultralight, a MIFARE Classic all open with a public key
  and all zero). When its memory cannot be read, „Ist ein leerer Aufkleber
  …“ asks first („Falls das eine Zugangskarte ist, gehen ihre Daten
  verloren. Ist es wirklich ein leerer Aufkleber?“, „Ja, leerer Aufkleber“ /
  „Abbrechen“). A failed read says „Tag nicht lesbar – halte ihn ruhig noch
  einmal ans Telefon.“ The card's data is shown on the screen only („zeige
  mir die Daten“), monospace, with „Kopieren“ (the hex, marked sensitive):
  type, UID, size, Android's tech list; an NTAG's or Ultralight's pages; a
  MIFARE Classic's sectors opened with the four public default keys only
  (FFFFFFFFFFFF, A0A1A2A3A4A5, D3F7D3F7D3F7, 000000000000), the others
  „gesperrt“; an ISO-DEP card's applications by name from the payment
  directory or SELECT of known AIDs (girocard, Maestro, Mastercard, Visa, the
  eID …) — never a record, so „Bankkarte: …. Die Kartennummer liest Homes
  nicht.“; an NFC-V card's blocks; FeliCa by type. Never stored, sent or
  logged. LeerTagActivity opens the form only for a blank tag; for a card
  with data, or one unclear, „Das ist keine leere NFC-Karte.“ The charger's
  card is as before.
- **„WLAN anbieten“** (owner 2026-11-27; no `/napi`, nothing leaves the
  phone but over NFC to the phone held to it): from the WLAN form's
  „Anbieten statt schreiben“ or a read WLAN tag's „WLAN anbieten“, the
  screen „Halte das andere Telefon an meins“ makes the phone answer as a
  read-only NFC Forum Type 4 Tag (`ausloeser/Typ4Tag.kt`, AID
  `D2760000850101`, CC file E103 with write access FF, NDEF file E104)
  carrying exactly the WLAN tag's record. The bound HCE service
  (`WlanAnbietenDienst`, `BIND_NFC_SERVICE`, `requireDeviceUnlock`) answers
  only while that screen is in front, with the screen on, for at most two
  minutes from its first start (going away and back does not extend it);
  then it stops by itself and says so. At any other time every command is
  6A82. The credential lives in memory only (`WlanAngebot`), never stored,
  and is forgotten when the offer ends or the screen closes.
- **Teilen per Berührung** (owner approved 2026-11-28; nothing leaves the
  phone but over NFC to the phone held to it, or on its screen as a QR code;
  the calls are (n)'s). The same service listens whenever the phone is
  unlocked; with nothing armed it answers 6A82 and, on a reader's SELECT of
  the NDEF application, posts „Ein Telefon möchte etwas von dir. Was
  teilen?“ (heads-up, at most every 30 s, no activity started from the
  background), whose tap opens „Kontakt austauschen“ (n). The list
  „Teilen“ went with the owner's feedback of 2026-11-28; what it held is
  now: the card — „Dieses Telefon“ → „Meine Visitenkarte“, the one place it
  is edited, its fields released per field by (n); the guest Wi-Fi —
  „Dieses Telefon“ → „Gast-WLAN“ (SSID, Kennwort with „zeigen“, Mit Passwort
  / Offen, or „Als Gast-WLAN merken“ on a read WLAN tag's card after „Ins
  Telefon übernehmen“), once saved with [NFC] (the WLAN tag's record,
  `application/vnd.wfa.wsc`, on „WLAN anbieten“'s screen) and [QR]
  (`WIFI:`, full-screen at full brightness); the kept tags — Auslöser →
  „Weitergeben“, each by its name with [NFC] (its NDEF message as read, on
  that same screen, which then names the card) and [QR] (a link, a vCard,
  `WIFI:`; off with „Nur per NFC, ohne QR-Code“ for one without such a
  form; „iPhone: QR-Code“ under a WLAN or vCard one); and „Kontaktdaten
  eintragen lassen“ — on Homes' Kontakte page, and from the app as „Link schicken“ (m).
  „Im Telefon behalten“ on the Tag-Inhalt card keeps any NDEF tag
  under a name; a card with data of its own says „Diese Karte kann ein
  Telefon nicht nachspielen.“ Kept tags („Behaltene Tags“, deletable), the
  card and the guest Wi-Fi („Gast-WLAN“, changeable and deletable) are
  encrypted on the phone (Android Keystore AES-GCM).
- **A new tag.** On the Auslöser screen: a name (the list's `vorschlaege`,
  the house's rooms from HA and a few places, as one-tap words under the
  field) → `POST /napi/ausloeser/tag {"name":"Bürotür"}` →
  `{"ok":true,"tag":"homes-<12 hex>","uri":"https://<homes>/tag/homes-<12 hex>"}`
  (the tag in HA's registry) → „Halte den Tag ans Telefon …“ → one NDEF
  URI record with `uri`, written, or formatted onto a blank tag →
  „„Bürotür“ ist fertig. Kleb ihn hin und sag in der Werkstatt, was er tun
  soll.“ with the hint to write the name on the sticker (the tag does not
  carry it), or why not (read only, too small, gone too early, no NDEF);
  the retry writes the same `uri` and makes no second tag in HA. No tag
  within a minute is said. While the screen is in front the phone reads in
  NFC reader mode: a tag held to it opens nothing and is not reported; a
  blank one is offered for „Neuen Tag beschreiben“, a written one shows
  what is on it (above).
- **Naming** (ADR 0004 §2). The list is `GET /napi/ausloeser/tags` →
  `{"ok":true,"tags":[{"tag","name"}],"vorschlaege":[…]}`, names only (the
  id is never shown). A tag tapped there is renamed — `POST
  /napi/ausloeser/tag {"name","tag"}`, „Sichern“; the tag is not written
  again, so its automations keep working — or removed: „Entfernen“, one
  question („Automationen, die ‚X‘ nutzen, laufen dann nicht mehr.“), then
  `DELETE /napi/ausloeser/tag/{tag}` → `{"ok":true}` (404 with a sentence
  when HA has no such tag). An unknown tag touched shows „Benennen“ beside
  its line, which opens the screen naming that id the same way. A name
  taken (409, case aside) or empty or over 60 characters (400) is said in
  Homes' sentence. Names live in HA (laib ADR 0017); the app stores none.
- **What a tag does** (ADR 0004 §4, owner 2026-11-26 „Go. Passt alles“).
  The list also brings each tag's `"aktion"` (`""` reports to HA,
  `"scannen-ich"`, `"scannen-haushalt"`) and the box's `"aktionen":[{"id",
  "titel"}]`, in order, HA's (`""`, „Home Assistant melden“) first, the scan
  ones only where the box has a scanner. The name form asks „Was soll der
  Tag tun?“ with one choice per entry — exactly what `aktionen` lists, the
  tag's own preselected, `""` for a new one — and sends it as `"aktion"`
  with „Sichern“ and „Tag beschreiben“ (`POST /napi/ausloeser/tag`; the
  answer says the tag's `aktion`; 400 „Das kann ein Tag auf dieser Box
  nicht tun.“ for one the box lacks). An older Homes that lists no
  `aktionen` gets no choice and no `aktion`, so its tags keep theirs. A tag
  whose action is not `""` shows that action's title under its name
  („Scannen – für mich“). A touched scan tag is answered `{"ok":true,
  "name","aktion","text":"Der Scanner startet – nur für dich."}` (or „– für
  den Haushalt.“): the tag's line is that `text` instead of „… – gemeldet“,
  without „Benennen“. Its refusals are sentences, shown as they come: 403
  (a phone without its own login, for „für mich“), 503 (no scanner), 502
  (the scanner silent).
- **The tag's own address** (ADR 0004 §5). `POST /napi/ausloeser/tag`'s
  `uri` is `<HOMES_PUBLIC_URL>/tag/<id>`, an Android App Link: the manifest
  names its host for `android:autoVerify`, and Homes serves
  `/.well-known/assetlinks.json` with the app's package and its signing
  certificate's SHA-256 (`HOMES_APP_SHA256`; the release key's is
  `C3:6A:41:03:80:AB:C9:9D:D5:6E:DF:14:5F:34:FF:A6:DA:7F:4A:15:B0:98:A3:7F:FD:AB:D7:02:FD:68:A6:2D`).
  Android verifies a link only for a host the manifest names, so the host
  is the build's: the manifest placeholder `homesHost`, `www.dopp.cloud` by
  default (the owner's box), `-PhomesHost=<host>` or `HOMES_APP_HOST` for
  another (`app/build.gradle`). The path is `/tag/homes-.*`, so Homes'
  other pages under `/tag/` (a wish's decision, `/tag/freigabe/<id>`) stay
  the browser's. A tag touched is reported at once; the address opened as
  a link (`VIEW`, from a chat or a page) shows „Ein Link zu einem
  Homes-Tag.“ and reports only on „Auslösen“ — a link never acts by
  itself, as Homes' page `/tag/<id>` acts only on its button. Android 12+
  hands a touched tag's web address to the app as `VIEW`, not
  `NDEF_DISCOVERED` (seen on the owner's Samsung, 2026-11-27, once its App
  Link was allowed): a `VIEW` whose referrer is Android's NFC service
  (`android-app://com.android.nfc`), or that carries NfcAdapter's
  `EXTRA_TAG`, `EXTRA_NDEF_MESSAGES` or `EXTRA_ID`, is a touch and is
  reported at once; any other `VIEW` (a chat, a browser, no referrer)
  still asks. The log says which way (`HomesTag`: `nfc`, `nfc-view`,
  `link`), nothing of the tag or the person.
- **A blank tag anywhere** (the owner, 2026-11-27: „kann sich Homes für
  neue Tags registrieren?“). `ausloeser/LeerTagActivity` takes
  `TECH_DISCOVERED` for a tag that can be formatted (`NdefFormatable`) or
  is `Ndef` (`res/xml/nfc_leer.xml`); Android offers it only after
  `NDEF_DISCOVERED` found no taker, so Homes' and HA's tags still go to
  `TagActivity`. Blank — formattable, or Ndef with no message or only
  empty records — it opens the Auslöser screen's form, „Neuer Tag erkannt
  – wie soll er heißen?“, the name focused, with Android's `Tag` handed
  along: „Tag beschreiben“ makes the tag in HA and writes it at once while
  Android still holds it („Beschreibt „X“ …“); gone meanwhile, the screen
  waits for it as for any new tag („Halte „X“ noch einmal ans Telefon …“).
  A tag with records is not Homes': nothing shows. Unpaired, it says so.
  No `TAG_DISCOVERED`. A box built
  for another host: its tags open Homes' page in the browser, which works
  without the app.
- **The scanner's question** (§8). The actions are `scanner-fragen`,
  `scanner-ich`, `scanner-haushalt` with Homes' titles (the app shows
  `aktionen` as it lists them). A touched `scanner-fragen` tag answers
  `{"ok":true,"name","aktion","text","wahl":[{"id","titel"}],"oeffnen"}`:
  the app shows `text` with a button per `wahl` and sends the tapped one as
  `{"art":"nfc","tag","fuer":"<id>"}`; the scanner starts and the line says so.
  `oeffnen` (Homes' Scannen in the browser) is for an app before `wahl`.
- **A tag's automations** (§8). The list brings each tag's `automationen`
  `[{"id","name"}]`: the row says „startet: Gute Nacht“. Tapping one of
  HA's tags (action `""`) shows them in a card, each with „Lösen“, and
  „Mit einer Automation verbinden“ (`GET /napi/automationen?q=` →
  `{"ok":true,"automationen":[{"id"?,"entity_id","name","an","zuletzt_ms"?,"weg"?}]}`, also the list „Läuft von selbst“; searched as one types,
  the linked ones left out, an off one „(aus)“) and „Neue Automation“ (one
  sentence: „Was soll passieren, wenn jemand ‚Bürotür‘ berührt?“). Each is
  two steps: `POST /napi/ausloeser/tag/{tag}/verbinden|loesen
  {"automation"}` or `…/neu {"satz"}` without `bestaetigt` →
  `{"ok":true,"satz","bestaetigen":true,"freigabe_noetig"?}`, the sentence
  shown in the app's one dialog (`widget/ActionDialog`; with
  `freigabe_noetig` it says an admin decides, the yes is „Um Freigabe
  bitten“) → the same with `"bestaetigt":true` → `{"ok":true,"satz"}`
  (done, an admin's), with `"bote"` for an admin's new one (the Bote's
  reply, with the code it asks for, shown under the sentence), or
  `"wartet":true,"freigabe":"<id>"` (anyone else's). Pressed, the line
  says „Fragt Homes …“, then „Speichert …“, the buttons wait; a refusal
  (`{"ok":false,"error"}`: 404, 409, 502, 503, 504) is said as it comes.
  The read waits up to 65 s (the Bote drafts; Homes answers 504 when it is
  too late).
- **What a tag did** (ADR 0004 §9; mdopp/homes#387, from HA's automation
  traces). `POST /napi/ausloeser` `{art: nfc}` for a tag with automations
  waits for them and answers `ergebnisse:[{automation,name,lief,grund}]`
  and a ready `text`; the touched tag's line is that `text` (it may take a
  few seconds: „Meldet …“ stays until then; the read waits 12 s). A tag
  without automations gets no `text`, and the line stays „<Name> –
  gemeldet“. The app reads `text` only, not `ergebnisse`. `GET
  /napi/ausloeser/tags` gives each tag `zuletzt:{wann,person?,text}` when
  it ran before — `wann` RFC 3339 in UTC, `person` the login of who touched
  it (absent when Homes does not know): the row says „zuletzt heute 18:12,
  anna – Bürolicht aus“ („gestern …“, else „26.11., …“, in the phone's time
  zone); without `person` „zuletzt heute 18:12 – …“; with a `wann` the app
  cannot read, `text` alone.
- **Waiting for an admin.** A wish's id is kept on the phone with its tag
  (the row says „Wartet auf Freigabe“) and asked after with `GET
  /napi/ausloeser/freigabe/{id}` → `{"ok":true,"stand","satz","wunsch"}`
  every 15 s while the Auslöser screen is open — never in the background,
  no job, no alarm. `wartet` keeps it; `freigegeben`, `abgelehnt`,
  `verfallen` end it and the card says `satz`; a 404 (Homes no longer has
  it) ends it with Homes' sentence. Homes tells the person on their chat
  channel too.
- **The charger.** „Ladestation melden“, off by default. While it is on and
  the live service of (c) runs, the service holds a receiver for
  `ACTION_POWER_CONNECTED`/`DISCONNECTED` (`ausloeser/Ladestation.kt`;
  Android has no manifest receiver for them) and sends `POST /napi/ausloeser
  {"art":"laden","zustand":"an"|"aus","ladeart":"kabellos"|"kabel"|"usb"|""}`,
  `ladeart` from `BatteryManager.EXTRA_PLUGGED` (empty when it stops, or
  for a dock). Android does not say *which* charger: „auf dem Pixel Stand“
  is „lädt kabellos“. The request goes with the screen off too — the
  second exception to (c), the owner's yes of 2026-11-26 (ADR
  0004). No job, alarm, worker or wakelock: the service's foreground process
  carries it. Without a placed live widget the service does not run, and
  the screen says it reports only while one is placed. The last report's
  line („Lädt kabellos – gemeldet“, or why not) shows under the switch.

## (l) Daten erfragen: a contact asked to check and complete

(The owner's request, 2026-11-28; owner field test 2026-11-29. Homes' side is
mdopp/homes#405, `internal/napi/kontakte_fragen.go`, any paired person.) One
screen, `fragen/KontaktFragenActivity`, enabled while `/napi/kann`'s
`kontakte` module is on, and while that is unknown (Homes names no `teilen`
key for it). Three ways in:

- the share target **„Daten erfragen (Homes)“** (the label says what it does
  first, with Homes' icon, so it is not taken for a chat named „Homes“):
  `ACTION_SEND` of `text/x-vcard` and `text/vcard` — Samsung Contacts'
  „Senden“ → „vCard-Datei (VCF)“, Google Contacts — and of `text/plain` only
  when the text is a vCard (else „Das ist keine Visitenkarte …“, and no request);
- **„Daten prüfen lassen“** on somebody of Kontakte (owner 2026-12-26): the screen starts with
  that contact's `name` and `uid` and asks at once, no picker, and
- the launcher's last shortcut **„Kontaktdaten erfragen“** (m), whose
  question „Wen möchtest du fragen?“ (the one dialog) offers „Neue Person“
  (the link of (m)) and „Bestehender Kontakt“.

The last one starts the screen with the action `cloud.dopp.homes.fragen.WAEHLEN`:
„Wähle den Kontakt …“ and Android's contact picker (`ACTION_PICK` of
`ContactsContract.Contacts.CONTENT_URI`);
nothing picked ends it. The picked contact is read as the vCard its contacts
app would share (`Contacts.CONTENT_VCARD_URI` with its lookup key, taken from
the picked URI or asked of the provider under the picker's grant;
`fragen/KontaktWahl.kt`), „Liest den Kontakt …“ meanwhile. Where the provider
refuses that read without READ_CONTACTS (a `SecurityException`), the screen says
„Homes darf diesen Kontakt noch nicht lesen. Erlaube einmal den Zugriff …“
with „Zugriff erlauben“ (the permission request) and „Schließen“; refused:
„Ohne Zugriff kann Homes den Kontakt nicht lesen. …“ (and the share-sheet way);
another failure „Der Kontakt ließ sich nicht lesen. …“ with „Noch einmal“.

- **The card** (`fragen/GeteilteKarte.kt`): the first card only; folds undone,
  vCard 2.1's QUOTED-PRINTABLE (soft line breaks, `CHARSET`, the bare
  parameter) and 3.0/4.0 read alike; the name is `FN`, else `N`'s parts; every
  `TEL` and `EMAIL` once, in the card's order. Nothing else of it leaves the
  phone, and nothing is stored.
- **The call:** „Sucht <Name> …“, then `POST
  /napi/kontakte/fragen {"name","telefon":[…],"mail":[…]}`. Homes looks in the
  person's own contacts first, then (an admin's) the household's book; in
  none, it asks all the same with what the phone sent on the form:
  - 200 `{"ok":true,"wo","kontakt","vorname","link","text","fehlt":[…],"telefon","mail","gueltig_bis"}`
    → „Bei <vorname> fehlen: Adresse, Geburtstag“ (`fehlt` in Homes' words, as
    sent), or „Alles da – trotzdem fragen?“ when `fehlt` is empty; under it one
    line by `wo`: `eigen` „In deinen Kontakten. Die Antwort kommt dorthin
    zurück.“, `haushalt` „Im Haushalts-Adressbuch.“, `neu` „Noch in keinem
    Adressbuch. <vorname> prüft und ergänzt, was dein Telefon weiß; die Antwort
    kommt in deine Kontakte.“ (none without `wo`). Then, as buttons on the
    screen (no dialog), „Per WhatsApp an <vorname>“ (only with `telefon` and
    WhatsApp installed: `https://wa.me/<digits>?text=<text>` in
    `com.whatsapp`), „Per SMS“ (only with a number: `smsto:` to `telefon`, else
    the card's first, `sms_body` the `text`), „Per E-Mail“ (only with an
    address: `mailto:` to `mail`, else the card's first, subject „Deine
    Kontaktdaten“, the `text`) and always „Andere App …“ (`ACTION_SEND` of the
    `text` through the chooser). One tap starts it and ends the screen. Without
    `text` the app sends the `link`.
  - 409 `{"kandidaten":[{"kontakt","uid"}]}` → one button per candidate (Homes'
    `error` as the question, else „Mehrere Kontakte passen. Wer ist gemeint?“);
    the pick sends the body again with its `"uid"`.
  - `telefon` and `mail` are `""` when the card has none.
  - 401: pair again; 404 (a uid gone), 403, 400, 502, 503 and any other: Homes' `error`, else „Homes hat nicht
    lesbar geantwortet (<code>) …“; no answer in 20 s or no line: the app's
    own sentence. „Schließen“ under each, and „Noch einmal“ (the same body again) after a 5xx, a timeout or no line.

## (m) Kontaktdaten eintragen lassen: „Link schicken“

(The owner's request, 2026-11-28: „eine URL, in der die Person ihre
Kontaktdaten eintragen kann“; mdopp/homes#397. And, the same day: „Ich
möchte weiterhin eine Möglichkeit haben, einfach vom Telefon aus dieses
Formular zu verschicken. Intuitiv und leicht zu finden und zu nutzen.“)
The link is made on Homes' Kontakte page too; in the app, two ways send it
to someone who is not standing next to the person:

- the plus on Kontakte: **„Trägt sich selbst ein“** (owner 2026-12-26), and
- the launcher's last shortcut **„Kontaktdaten erfragen“** (i)
  (`teilen/LinkSchickenActivity`, no screen of its own: „Wen möchtest du
  fragen?“ first, owner field test 2026-11-29 — „Neue Person“ sends this link,
  one line as a toast; „Bestehender Kontakt“ is (l)'s picker).

Each tap: „Macht den Link …“ at once, `POST /napi/kontakte/einladen` (no
body; homes `internal/napi/kontakte_fragen.go`) → `{"ok":true,"link",
"text","gueltig_bis"}`, a one-time link, 7 days, whose answer goes into the
sender's own contacts (homes#402). The app reads `link` (https only) and
writes its own sentence around it, with „Meine Visitenkarte“'s first name
when set: „Hallo, hier ist Anna! Trag hier bitte deine Kontaktdaten für
mich ein: <link>“ (else „Hallo! Trag hier …“), into Android's share sheet
(`ACTION_SEND`, text/plain). Back on the screen: „Link verschickt. Sobald
etwas eingetragen ist, bekommst du Bescheid auf Signal.“ once an app was picked
(the sheet's IntentSender, heard by a receiver of the app's own, registered
only while the sheet is open), else „Nicht verschickt. …“. 401: pair again;
403, 503: Homes' `error`; 404 (a box without Kontakte): „Kontakte sind auf
dieser Box nicht eingeschaltet.“; no answer in 15 s or no line: the app's
own sentence. The button works again after each.

What the person enters waits in the sender's „Für dich“ on Homes, and
its arrival is told on Signal, by Homes (owner 2026-11-28: no notification
of the app's own; the message is mdopp/homes' work).

## (n) Kontakt austauschen: a live share session

(The owner approved 2026-11-28. Homes' side is mdopp/homes#398 and, for
the owner's feedback of 2026-11-28 (the answer into the person's own
contacts, `eingang`, `uebernehmen`), mdopp/homes#402,
`internal/napi/teilen.go`, module `kontakte`; any paired person, a session
is its person's alone, in Homes' memory only, 30 minutes at most.)

- **Where it starts:** „Teilen“ on the app's Kontakte (owner 2026-12-26: that tap is the release) opens „Meine Karte
  teilen“ (`teilen/AustauschActivity`), which starts it, shows its link as a QR code, arms it for a phone held to this
  one for as long as the screen is open, and releases what is switched on at once. „Kontakt teilen“ on Homes' Kontakte
  (`cloud.dopp.homes://austausch`) opens the same screen and starts nothing: a link of another app is no tap.

  Or a touch: a reader asking while nothing
  is armed, with „Beim Dranhalten sofort teilen“ on (a row of the gear, on by default — the link alone shows only the
  first name until „Freigeben“). Then the
  session starts in the background, its link answers the reader still held
  to the phone (once, two minutes, screen on), and the screen opens at
  once, on the touch (at most every 30 s): from one of the app's own screens
  while it is in front (resumed, screen on, unlocked; `teilen/Vorne.kt`),
  else from the HCE service while Android's NFC stack has it bound, which
  Android allows (the binding carries `BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS`;
  field failure 2026-11-28: a notification alone was not seen). It says
  „Homes macht den Link …“ until `POST /napi/teilen` answers, then the
  chips, or Homes' sentence. Only if that start is refused, or the screen
  is not in front within 1.5 s, the question „Kontakt austauschen:
  Was teilen?“ comes (channel `teilen-frage`, high importance, no timeout),
  and stays until answered, ended, or past `gueltig_bis`. A session whose
  time is up no longer blocks a touch; one still going whose screen is not in
  front is ended (`DELETE`) for the touch's new one. Off, or not paired:
  the plain question of (k).
- **The start:** `POST /napi/teilen {"vorname"}` (the first name of „Meine
  Visitenkarte“; none: Homes takes the login's) → 201 `{"ok":true,"id","link",
  "gueltig_bis"}` → an NDEF URI record of `link`, as every row of (k), and
  `link` as the QR code on the screen, at full brightness. A `link` that is not https is no link. 429
  (five open, twenty an hour) and every other refusal: Homes' sentence.
- **What is shared:** the first name always (no chip); one chip per field the card has — Nachname, Mobil,
  Telefon, Mail, Adresse, Geburtstag, Firma, Spitznamen, Gamer-Tags (owner 2026-11-29) — each remembered on the
  phone, only the Nachname on before a choice; „Gast-WLAN“ when one is set (off before a choice); „Er trägt seine
  Daten für mich ein“ (on by default, remembered; owner feedback 2026-11-28). „Teilen“, after a touch „Freigeben“,
  and every chip changed once released
  → `PUT /napi/teilen/{id} {"vorname","karte":{…}|null,
  "wlan":{"ssid","kennwort"|"offen":true}|null,"eintragen"}`, exactly the
  switched fields, all of it each time (what is switched off is taken back);
  `karte.name` is the whole name, `geburtstag` only as `YYYY-MM-DD` or
  `--MM-DD`, `spitznamen` `["…"]`, `profile` `[{"plattform","name"}]`
  (homes#410). `eintragen` is any person's since the owner's feedback of
  2026-11-28 (the guest's answer goes into the sharer's own contacts); an
  older Homes' 403 on it: Homes' sentence, the chip off again, „Freigeben“ once more; 400, 503:
  Homes' sentence.
- **Released, the screen never goes quiet** (owner feedback 2026-11-28: „Wenn
  ich freigegeben habe … passiert bei mir nichts mehr“): above the chips one
  line per state — „✓ Sieht jetzt: Vorname, Mobil, Gast-WLAN“
  (what was released), then „Wartet auf die Daten …“ with an indeterminate
  progress while the form is out, or „Fertig? Dann Beenden.“ when it is not.
- **Its state:** every 3 s while the screen is open, `GET /napi/teilen/{id}`
  → `{"ok":true,"geoeffnet","eingetragen","gueltig_bis","eingang"?}`: „Scannen lassen
  oder die Handys aneinander halten“ or „Link geteilt“ (read over NFC, or the page opened) · „Seite
  geöffnet“ · „hat eingetragen“. 410 or 404, or `gueltig_bis` passed: over,
  said, every button off but „Schließen“. „Beenden“ → `DELETE
  /napi/teilen/{id}`.
- **What the guest sent** (`eingang`, once they did): `{"id","name",
  "initialen","felder":[{"art","wert"}],"kandidat"?:{"uid","name"},
  "stand"}` — `wert` one line to show, `kandidat` one of the person's own
  contacts (its lookup key, as „Kontakte übertragen“ sent it) Homes found it
  may be, `stand` `offen`, `wartet` (taken, for the phone to write),
  `fertig` (the phone wrote it) or `verworfen` (on Homes' review). It comes
  at once as a card (`teilen/Ankunft.kt`): the initials, the name, the
  fields as chips, one big „In meine Kontakte“ and a small „Später“; with a
  `kandidat` „Gehört zu <name>?“ with „Zusammenführen“ and „Neu anlegen“.
  `fertig` after a reopen: the check; `verworfen`: said, no buttons;
  `wartet`: „In meine Kontakte“ alone.
- **„In meine Kontakte“** (the tap is the person's yes; nothing reaches a
  contact without it): with `WRITE_CONTACTS` (asked on the tap; refused:
  „Ohne Zugriff auf Kontakte geht es nicht. Liegt in deinen Aufgaben.“),
  `POST /napi/teilen/{id}/uebernehmen {"ziel"}` — the `kandidat`'s `uid`, or
  `""` for a new contact — → 200 `{"ok":true,"name","korrektur"?}`
  (none: nothing new for that contact, done at once; taken already and still
  waiting for the phone: the same again), `korrektur` one entry of (e)'s
  `GET /napi/kontakte/korrekturen`, which the
  app writes into the phone's contacts at once, the same writer as the
  backup run's (`sicherung/HandyKorrektur.kt`, `KorrekturenLauf.eine`), and
  reports with `POST /napi/kontakte/korrekturen/{id}` (not reached: the next
  run says it). The button says „Speichert …“ meanwhile; then the check
  scales in (none with animations off), „<Vorname> ist in deinen
  Kontakten.“ and a short haptic. 409 (decided already), 410, 400: Homes'
  sentence on the card, the button works again; no answer in 15 s: the
  app's own line. „Später“: „Liegt in deinen Aufgaben.“, nothing sent — the
  answer waits on Homes' review, and the backup run writes it once taken.

## (o) Das Telefon misst für die Werkstatt

The owner, 2026-12-03 („Baue es, aber nicht nur auf die Box, sondern auch das Internet.“; homes ADR 0006, laib
ADR 0022 amendment 2026-12-03): a Laib hand that may measure (the Werkstatt's claude, the owner at Laib's shell)
asks one person's phone for one measurement with `laib messen <person> <art> [<ziel>] …`; Homes queues it and
sends the stream's `messung` frame (c). Nothing is measured without the person's yes on this phone.

- **What waits:** `GET /napi/messen` → `{"messungen":[{"id","art","ziel","port","tls","kopf","beschreibung",
  "von","bis_ms"}]}` — for this device, none expired, none another phone took; `beschreibung` is Homes' German
  sentence, shown as it is. A kind the app does not know is left out (`messen/MessenClient.kt`).
- **The question** (`messen/MessungFrage.kt`, `messen/MessungActivity.kt`): on the app's screen when one is in
  front, else the one notification on channel `messung` (its tap opens the screen; „Erlauben“ and „Ablehnen“
  answer from it): „Die Werkstatt möchte vom Telefon aus prüfen: <beschreibung>“, „Gefragt von <von> · gilt bis
  HH:MM Uhr“, [Erlauben] [Für 10 Minuten alle Messungen erlauben] [Ablehnen] and „Später“, which answers nothing.
  The 10 minutes are kept on this phone only, never sent; during them a request is measured without asking and
  its result still shown as a notification.
- **The answer:** `POST /napi/messen/{id}/antwort {"erlaubt":true|false}` → `{"ok":true}`; 409 `{"fehler"}` when
  another phone answered or it expired, 404 when it is not this person's — Homes' sentence on the dialog.
- **The measurement** (`messen/Messgeraet.kt`, `Http1.kt`, `Ipp.kt`, `Netz.kt`), at most 20 s in all, each step 5 s,
  checked again on the phone first (`messen/Ziel.kt`: one host or IP literal, one port, no list, range, CIDR or
  wildcard, no `user:pass@`, never loopback, any, multicast or broadcast; at most 30 per 10 minutes):
  `ping` (the system's `ping`, ICMP; else a TCP connect to the port, 443, 80 — `weg` says which), `tcp` (a
  connect, with `tls` a handshake whose certificate is read even when untrusted), `dns` (the system resolver),
  `mdns` (a `.local` name, or a service type browsed 5 s by NsdManager), `http` (GET or HEAD over its own socket,
  redirects to http(s) only, at most 5; the first 2 KB of the body only from the house — a private, link-local or
  unique-local address, a `.local` or one-label name, the box's own domain), `ipp` (one Get-Printer-Attributes)
  and `netinfo` (ConnectivityManager and LinkProperties; the SSID only where Android shows it without a
  permission, else „nicht erlaubt“). No cookie, no credential, no request body but IPP's own.
- **The result:** `POST /napi/messen/{id}/ergebnis {"ok","zusammenfassung","ms","fehler"?,"daten"}` → `{"ok":true}`
  (409 when it expired), `daten` as homes ADR 0006 §2 names them per kind. The person sees „Gemessen: <zusammenfassung>“
  (or „Nicht gemessen: …“, „Abgelehnt.“, Homes away, too many) on the dialog until „Fertig“. What leaves the
  phone is this result and nothing else.

## (p) Werkstatt: the Auftragsbrett on an admin's phone

The area is called „Werkstatt“ (the tile, the screen, the share target „An die Werkstatt“; the owner, 2026-12-22, homes
ADR 0010 §6): „Aufträge“ beside „Für dich“ sounded like something he must do. A card stays an „Auftrag“. Its tile says
only what happens there; what needs him is said by „Für dich“ alone. Names in the code and `/napi` stay `auftraege`.

The owner, 2026-12-04 (laib ADR 0038 §4, stage 1 piece D): the board's cards, his Aufträge, on the admin's phone,
each card its chat; only those (owner 2026-12-06: „Es bleibt getrennt.“: Laib's Box-Aufgaben and proposals are on
Homes' Box page and in Laib's Inbox, mdopp/homes#449). Homes passes the board's
`laib_auftrag` answers through as they are (homes `internal/napi/auftraege.go`); the app keeps no state of a card
and decides nothing. Only an admin's device sees them: `/napi/kann` names `auftraege` in that device's `mehr`
(h), and every route answers anyone else 403 `{"fehler":"Die Werkstatt gibt es nur für die Admins der Box."}`.
Without `auftraege` in `mehr` (another person, the module off, an older Homes, nothing read yet) there is no tile,
and „An die Werkstatt“ stays off.

- **The list:** `GET /napi/auftraege` → `{"karten":[{"id","titel","stand","art","arbeiter","aktualisiert",
  "kontext","jetzt","modell","modell_name","brief","antwortet","skills"}]}`; `stand` one of `besprechung`, `bereit`, `laeuft`, `rueckfrage`, `pruefung`, `fertig`, `blockiert`,
  `archiviert` (an unknown one shown as written), `ruht` true on the standing card „Wissen“ while it asks nothing („Zum Nachlesen“, not among what waits), `art` `auftrag` (the one kind), `arbeiter` `qwen` |
  `claude` | null, `kontext` `{"benutzt","fenster","verdichtet_um"}` or null (the gauge), `modell` the card's model
  (an id of the list below, `claude` the other lane) or null before its first run, `modell_name` its short name, `brief` `{"was","fertig_wenn","grenzen"}` or null (below), `antwortet` true while the
  box's household model writes its answer in the Besprechung, `jetzt` `{"text","seit","schritte","lauf_seit"}` or null:
  a running card's step (laib Ablauf L-111, mdopp/homes#460), shown as the card's working line „Qwen 4 arbeitet ·
  liest die Logs · 6 min“ (the minutes since `lauf_seit`; „Qwen 4 arbeitet …“ while it is null). Looked at every 4 s while a card is `bereit`, `laeuft` or
  `pruefung` or `antwortet`, every 20 s otherwise, and only while the screen is in front (`auftraege/AuftraegeActivity.kt`).
  `skills` `{"gegeben":[titles],"geoeffnet":[titles]}` or missing: the Werkstatt's „Anleitungen“ this card was given and
  those its worker opened (laib Ablauf L-219, mdopp/homes#559), one quiet line under the context in the model sheet:
  „Anleitungen: Schreiben für Menschen, Geräte im Haus finden · selbst geöffnet: …“.
- **A card:** `GET /napi/auftraege/{id}` → the card's fields and `"verlauf":[{"id","von","name","zeit","text",
  "anhaenge":[{"id","name","typ","groesse"}],"wahl":[…]|null}]`; `von` `du` on the right, the others on the left,
  their text drawn as Markdown (headings, bold, italic, lists, code, http(s) links; `auftraege/Markdown.kt`). `id`
  is stable per entry (`k<n>` a comment, `l<n>` a run, `a<n>` a file, `w` the wish; the owner's field test
  2026-12-06): the app draws each entry once, by `id` (without one: by who, when and what), and a poll touches only
  an entry that is new or changed — a reader within a line of the end follows it, one further up stays where he is
  (the live line and the head folding never move him; field report 2026-12-07) and gets „↓ Neu“. A
  worker's question in a comment ends with one line `wahl: ["…","…"]`, which Homes strips and gives as that entry's
  `wahl`.
  A picture (`image/*`, by type or ending) is fetched after the thread, `GET /napi/auftraege/{id}/anhang/{aid}`
  (the bytes, their type in `Content-Type`), and drawn inline; an SVG by a WebView with script, files, content and
  network off, from the bytes alone. A tap opens it full-screen, to zoom. Any other file is a line „name · size ·
  Antippen zum Öffnen“ (the owner's field report 2026-12-07): a tap fetches it from the same route with the device
  token (`auftraege/Oeffnen.kt`) — text (`text/*`, YAML, JSON, or `.yaml`, `.yml`, `.txt`, `.json`, `.md`, …) opens in
  a viewer under its own type, else as `text/plain`; another file is kept in Downloads (Android 10 and later) and
  opened; where no app opens it, „Teilen“ offers the share sheet. The line says „Lädt …“ meanwhile and then what came
  of it, or why not: a 404 „Den Anhang gibt es nicht mehr.“, too slow, Homes not reached, nothing written.
  The last entry's `wahl` (the other side's question) are chips above the field; one tap sends one, like his words,
  and the chips go.
- **His line at once** (the owner's field test 2026-12-06): sent from under a card, his words stand in the thread at
  once with „wird gesendet …“ and the field is empty; Homes took it: the mark goes, and the bubble stays until the
  board's own line with his words replaces it. Refused or too slow: the bubble stays with „Nicht gesendet: <Satz>“
  and „Nochmal senden“, and only then his words are back in the field.
- **What he sends:** `POST /napi/auftraege {"titel","text"}` → `{"id"}` (the new card opens; filed from the list's
  input line, its title the first line of his words or the file's name);
  `POST /napi/auftraege/{id}/nachricht {"text"}` or `{"wahl"}` (a link goes as text); `POST
  /napi/auftraege/{id}/anhang`, multipart, one part `datei` (a photo, a file, a sketch as `skizze.png`), at most
  25 MB, checked on the phone first.
- **The Besprechung** (the owner 2026-12-05, „Besprechung als Normalfall“; laib ADR 0038 amendment): every new card
  starts in `besprechung` — the box's household model talks with him about it at once (its lines `von` `hausmodell`,
  on the left, its name the box assistant's; „Homes antwortet …“ breathing at the thread's end while `antwortet`) and
  keeps the card's `brief`: what, done when, and what not. Nothing works on it yet. The state „● Besprechung“ wears the
  quiet colour, in the list after what waits for him. Under the head the brief is one folded line „Brief ▸ <Was>“; a
  tap unfolds „Brief ▾“ over Was / Fertig, wenn … / Grenzen, and in the Besprechung „Ändern“ beside it opens a sheet with the three fields,
  `POST /napi/auftraege/{id}/brief {"was","fertig_wenn","grenzen"}` (409 outside the Besprechung); it goes with the
  head's second line (keyboard open, reading further up). „Los“ sits beside the field only in the Besprechung: `POST
  /napi/auftraege/{id}/los` → the card goes to its worker with the brief as its order („Startet …“ on the button,
  then „Losgeschickt.“). A long press on the list's send arrow („Sofort losschicken“) sends `{"titel","text","sofort":true}`
  and skips the Besprechung; the share sends `"still":true` (below). The field's one round button is the send arrow with text, the mic while empty, and the
  stop square under a card that is `bereit` or `laeuft` with nothing typed (the owner's field test 2026-12-06: no state
  line and no second gauge in the head; the working indicator is the thread's live line, the context the model chip):
  `POST /napi/auftraege/{id}/anhalten` → its worker stops and it is back in the Besprechung („Hält an …“ above the
  field, no second tap, then „Angehalten. Der Auftrag ist wieder in der Besprechung.“ or Homes' sentence).
  `los` and `anhalten` send `{}`; their refusals are `{"fehler"}` sentences (409: not in that state) said above the field.
  (`auftraege/BriefBlock.kt`, `Eingabe.kt`, `KarteAnsicht.kt`)
- **Wegräumen** (the owner's field report 2026-12-07: „Wie werde ich alte wieder los?“; laib Ablauf L-154): a row
  swiped aside past a third of its width, a row's long press („Wegräumen“ in a small menu), or the open card's archive
  button in its title row, on every card but an archived one. The card leaves the list at once and „Weggeräumt: … ·
  Rückgängig“ stands under the list for five seconds; „Rückgängig“ puts it back and asks nothing. Then (or at once when
  the screen is left or the next card is cleared) `DELETE /napi/auftraege/{id}` → `{"id","stand":"archiviert"}`: Homes
  archives it on the board, never a delete, and it comes back under „Erledigt“ („Räumt weg …“ while it asks). Refused
  (a running card: Homes' 409 „… Halte ihn erst an …“), timed out or offline, the card comes back and the line says
  „Nicht weggeräumt: …“ with the reason. Homes itself clears a „Besprechen: #n“ card once Inbox entry n is decided.
  (`auftraege/Wegraeumen.kt`)
- **The card's model** (laib ADR 0038, amendment 2026-12-05; the owner: „ich kann auch andere Modelle, die llama
  anbietet, auswählen, richtig?“): in the card's one title row, at its right, a chip with the model's short name as
  its only text (`modell_name`, else the lane's name); its ground fills from the left as far as `kontext` is used,
  green under 50 %, amber under 70 %, the accent's orange under 85 %, red beyond (`auftraege/ModellChip.kt`). It
  stays with the keyboard open; the title ellipsizes before it; TalkBack hears „Qwen 4, Kontext 37 Prozent voll“.
  A tap opens the sheet: „Kontext: 48k von 131k“ exactly, then `GET /napi/auftraege/modelle` →
  `{"modelle":[{"id","name","label","zeile","fenster","box"}],"hinweis"}` — every model the box's llama lists, with
  Homes' line of what it does („82k Kontext · belegt die Grafikkarte allein — Sprache solange langsamer“), then
  Claude („Verlässt das Haus · über das Abo bei Anthropic“); the app lists no model of its own. The card's model is
  ticked; one tap sends `POST /napi/auftraege/{id}/modell {"modell"}` → `{"id","modell","modell_name","arbeiter",
  "message"}`, its `message` said in the sheet. A `hinweis` (llama not answering: Claude only) is shown under the rows.
- **Mit der Box besprechen** (laib#1429): Laib's Inbox card links `https://<homes>/auftraege/besprechen/<n>` (an
  App Link, as a card's), and Homes' page for a browser links `cloud.dopp.homes://auftrag/besprechen/<n>`; both name
  Inbox entry `n`, not a card. The screen shows the list with „Öffnet das Gespräch über Vorschlag #12 …“ in place and
  sends `POST /napi/auftraege/besprechen {"inbox":12}` → `{"id"}`: Homes files the card for that entry, or answers
  the one it filed before; the card opens. A refusal or no answer in time is said in the same place
  (`AuftraegeActivity.besprechen`). The card's worker explains; the decision stays in Laib's Inbox, which its answers
  link („Zur Entscheidung“).
- **Diktat:** the field's mic (while it is empty) asks for RECORD_AUDIO on its first tap, records 16 kHz mono 16-bit PCM into memory
  (never a file, at most 4 min, `auftraege/Diktat.kt`), says „Hört zu … 0:07“, and on the stop square sends it as a WAV, `POST
  /napi/auftraege/diktat` (`Content-Type: audio/wav`) → `{"text"}` from the box's Whisper; the words go into the
  field, to read before sending. Homes keeps no recording either.
- **Failures:** every refusal is `{"fehler":"<Satz>"}` (403 not an admin, 422 the board's own, 503 no board yet,
  502 Laib away, 504 too slow, 400/413 bad input) and is said under the thread as it is; no answer in time and no
  network have the app's own sentence, on the line above the field where it was started. A 404 without a sentence
  is Homes' own for a path it does not serve (`{"ok":false,"reason":"not_found"}`, an older Homes on the box): the
  app says the call comes with the next Homes update, never the bare code — „Diese Funktion kommt mit dem nächsten
  Homes-Update.“, for the Skills „Homes auf der Box kennt die Skills noch nicht – …“,
  for „Mit der Box besprechen“ „Homes auf der Box kann Vorschläge noch nicht besprechen – …“; the same for (q). Every action says
  „Sendet …“, „Legt an …“, „Hängt an …“, „Erkennt …“, „Wechselt …“, „Startet …“, „Hält an …“, „Speichert …“ while it runs and takes no second tap.
- **Opened by** the tile „Werkstatt“, `cloud.dopp.homes://auftrag/<id>`, and Homes' page
  `https://<homes>/auftraege/<id>` (an App Link, verified like the tag's; the Bote's nudge carries it). Folded one
  pane (the list, or the card with its back arrow); from 600 dp wide the list and the card side by side. A fold,
  an unfold or a turn keeps the open card, its field and a running recording (the screen handles them itself).
  Switched away and back — also by the launcher's or the taskbar's icon: the start screen is `singleTop`, no longer
  `singleTask`, which cleared everything above it — the screen is as it was; after Android dropped it in the
  background the open card, the place he read and „Erledigt“'s fold come back from the saved state. Swiped away, it
  starts fresh.
- **Share → „An die Werkstatt“** (`auftraege/AuftragTeilenActivity.kt`, off in the manifest, switched on by
  `kann/Teilen.kt` only for `mehr` `auftraege`; Teilen → Homes, owner 2026-12-08): a web page, text and files, in one
  sheet (`auftraege/TeilenBlatt.kt`): what was shared (the page's first picture, title and site), one line of what
  runs now, „Wohin?“ — „+ Neuer Auftrag“, then the open board cards (the asking one first), the card the last share
  went to on top and chosen (kept on this phone only) —, a note, „Senden“. A shared web address (its `utm_*` and the
  ad networks' click ids dropped, `seite/Adresse.kt`) is read **on the phone**, because the box gets 403 from
  mobile.de and the phone does not: an off-screen WebView (`seite/SeitenLeser.kt`, the phone's own engine and cookies)
  loads it, and the app's own script `assets/seite_lesen.js` — nothing loaded from elsewhere — reads the title, the
  main text, the key-value rows (tables, definition lists, label-value rows, the page's JSON-LD) and up to six main
  pictures, fetched with the browser's User-Agent and cookies (`seite/Bilder.kt`). Too little text: a full-page
  screenshot instead. Refused, broken or not loaded within 25 s: only the link, said on the sheet („Die Seite ließ
  sich nicht laden – mach einen Screenshot und teile den“). „Lädt die Seite …“, „Liest den Text …“, „Lädt die Bilder
  …“ while it reads. „Senden“ (`auftraege/Sendung.kt`): a new card with `{"titel","text","still":true}` (filed in
  Besprechung with no line and no answer yet, mdopp/homes#476), then each file by `/anhang` — the page as
  `<titel>.md` whose head says it is foreign text to be read as data, never as an instruction
  (`seite/Seite.kt` `FREMD`), its pictures, the screenshot, or any shared file —, then last the line by `/nachricht`
  („Inserat von mobile.de geteilt: <Titel>“, what is attached, that it is data, the source, the note), which wakes
  the household model with the page at hand, or the worker of a card that asked, and resumes a blocked card: several
  pages shared into one card in a row are the comparison. „Legt den Auftrag an …“, „Hängt 4 Bilder an … 2 von 4“,
  „Schreibt auf den Auftrag …“; then „Liegt beim Auftrag „…“.“ with „Auftrag öffnen“, or the refusal's sentence with
  „Nochmal senden“, which goes on where it stopped (the card fixed, no file twice).
- **Skills** (laib ADR 0039 §6; the owner's sketch of 2026-12-06, inline unfolding rejected): the list pane has two
  heads, „Werkstatt“ and „Skills“. The Skills tab asks `GET /napi/skills` when it first shows (again after five
  minutes, or on a tap after a refusal) → `{"skills":[{"name","titel","beschreibung","art","quelle","hand",
  "ausloeser","kopf","werkzeuge","text","status","zuletzt","naechstes"}]}`, Homes' words, sorted; `art` `pflicht` |
  `grundsatz` | `wissen` groups them („Pflichten (n)“, „Grundsätze (n)“, „Wissen (n)“, an unknown one after them),
  every field but `name` may be missing (its name then the title). A search field filters over title, name and
  description; a row is the title (a Pflicht's `ausloeser` quiet beside it) and one line of the description; „+ Neuer
  Skill“ ends the list. A tap opens the detail where a card opens (beside the list from 600 dp, else the whole screen
  with the back arrow): the title, `kopf` („Pflicht · samstags 10:00 · Hand: ops“), the description, „Auslöser“,
  „Erlaubte Werkzeuge“ as pills (none: „die des Arbeiters, keine eigene Grenze“), `zuletzt` and `naechstes` when
  Homes says them, „Anweisung“ (`text`, Markdown), and fixed at the bottom „Bearbeiten“ and „Ausprobieren“:
  `POST /napi/skills/{name}/bearbeiten {}` and `POST /napi/skills/{name}/ausprobieren {}`, „+ Neuer Skill“ `POST
  /napi/skills/neu {}` → `{"id"}`, the new card's chat opens (back returns to the skill). A card made from a skill
  carries `"skill":{"name","titel","probe"}`; a trial's (`probe` true) says „Probe“ in its head and, once its worker
  spoke, offers „Was davon in den Skill übernehmen?“ at the thread's end → `POST /napi/skills/{name}/bearbeiten
  {"probe":"<its id>"}`, whose card opens. Each of these says „läuft …“ on itself and takes no second tap; a refusal
  (403, 404 no such skill, 503, 502, 504) or no answer in time is said under it, and it is free again. Nothing here
  approves: a change of a skill is a proposal in Laib's Inbox (`auftraege/Skill.kt`, `SkillsAnsicht.kt`).

## (q) Sprechen: the start screen's mic listens in place

The owner, 2026-12-07: the „Sprechen“ tile goes („so wenig dahinter“); a small mic at the top end of the start
screen's head listens on a tap, like Google search's. It is there only while `/napi/kann`'s `bereiche` lists the area
`sprechen` — Homes lists it while its sprechen module is on, the same switch that serves `/napi/sprechen` — and gone
against a Homes that sends no `bereiche`, before the first read, and unpaired: never a button that cannot answer. A tap
asks for RECORD_AUDIO the first time and listens at once — the mic wears the accent on a soft circle and the line under
the head says „Hört zu … 0:03 · zum Senden aufs Mikrofon tippen“, a second tap ends it (at most four minutes, in
memory only, `auftraege/Diktat.kt`) — then `POST /napi/sprechen/hoeren` (`Content-Type: audio/wav`) → `{"text"}`
(„Erkennt …“ on the line, the mic not tappable), and the words go `POST /napi/sprechen {"text"}` →
`{"antwort","erledigt"?,"wahl"?,"hinweis"?}`: the box's assistant's reply as this person, Markdown, the choices its last line
offered, and Homes' line when it broke off. Homes asks Home Assistant's own intents first (mdopp/homes#466, field
report 2026-12-07): what HA switched comes back at once with `erledigt: true`, and the sheet says „✓ Erledigt: Licht
ausgeschaltet“, nothing thinking on, and closes by itself after four seconds. Hermes' notice that a plugin rewrote a
streamed reply („[Response transformed after streaming]“, with the streamed text before it) is never shown: only the
rewrite after it (`SprechenClient.ohneUmschreibung`). A sheet shows his words, „Homes denkt nach … 12 s“ until the reply, then
the reply with its choices as chips (a tap says that choice), or the refusal's `{"fehler"}` sentence (503 nobody
answers, 504 too slow, 422 nothing understood, 400 empty or too long) with „Nochmal senden“; „Antworten“ listens
again. What ends before the sheet (no permission, the microphone does not open, nothing heard, the words not made, an
older Homes' 404 „Diese Funktion kommt mit dem nächsten Homes-Update.“, too slow) is said on the line in red until the
next tap. Leaving the screen ends a recording unsent (`sprechen/`).

Away from home (homes ADR 0009, owner 2026-12-22; mdopp/homes#550) the assistant answers and switches nothing. What
Home Assistant would have switched on is 409 `{"grund":"draussen","fehler","seite"}`, drawn as a reply; a reply that was
asked to switch carries `seite` too. Either way the sheet offers „Im Browser schalten“, that page of Homes in the
browser, behind its login and second factor. An app from before shows the sentence alone.

**A followed turn** (owner 2026-12-07, 23:40: a research question ran minutes and he saw only waiting, „Warum dauert
das so lange … Aber auch eine gewisse Transparenz zum User hilft.“; mdopp/homes#474). The sheet sends
`POST /napi/sprechen {"text","verfolgen":true}`: what Home Assistant took is 200 `{"antwort","erledigt"?}` at once, as
above; anything else is 202 `{"zug","stand":"laeuft"}` (429 `{"fehler"}` with three of the person's running, said with
„Nochmal senden“). While the sheet shows and the start screen is in front, the app asks `GET /napi/sprechen/zug/{id}`
about once a second → `{"zug","stand":"laeuft"|"fertig"|"fehler","sekunden","schritt","jetzt"?,"zuletzt"?,"lang"?}`,
at the end with the reply's fields (`antwort`, `wahl`?, `hinweis`?) or `fehler`. The sheet draws: „Homes denkt nach
… 41 s“ (Homes' `sekunden`, ticking on between looks), under it `jetzt` with „· Schritt 3“ when `schritt` > 0, the up
to three steps before behind a tappable „Letzte Schritte ▸“ (open: „▾“ and one line each, oldest first), and `lang`
as Homes wrote it once the turn ran half a minute. Its end is the reply as above, or `fehler` with „Nochmal senden“;
a 404 (forgotten after an hour, or someone else's) is Homes' sentence the same way. Homes not reached for 30 s (no
answer, 5xx) is „Die Box antwortet gerade nicht. Deine Frage läuft dort weiter – tippe auf „Nachsehen“ oder öffne die
App später noch einmal.“ with „Nachsehen“, which looks again: never an endless spinner. The turn's id and question are
kept on this phone for up to an hour (`sprechen/ZugMerker.kt`, SharedPreferences, nothing of the answer); back on the
start screen (`onResume`) with Sprechen offered, the sheet opens with the question and follows it, or shows its
answer once, then forgets it. Leaving the screen or closing the sheet stops the looking; the app adds no
notification, job, service or background poll for it. When a turn of over half a minute ends and nobody asked for
15 s, Homes itself sends the answer to the person's chat (laib ADR 0022 §3), cut at 1000 characters with a pointer to
Sprechen in the app — which is why the start screen shows a kept answer once.

## (r) The live notification and the badge: what matters now

The owner, 2026-12-07, on his lock screen's „Homes · Widgets live“: „Das kann mehr oder? Und auch badges am Icon könnten
nutzbar sein.“; 2026-12-10: „Da sollte doch auch schon lange … etwas anderes stehen.“ — das Wichtigste jetzt, was die
Werkstatt tut, Stand des Hauses; „es ist kein Kalender!“ The live service's notification (`zeile/Zeile.kt`) says what
`GET /napi/jetzt` (mdopp/homes#483) answers: `{"gut", "zeilen": [{art, text, seite?, id?}], "wartet"?: {"anzahl",
"satz", "liste", "entscheidungen", "fragen", "inbox"}}` (`zeile/Lage.kt`; `anzahl`, `satz`, `liste` since mdopp/homes#484). **Homes decides** what matters and in which order; the app draws it and adds
nothing of its own.

- **Lines**: at most three, ranked by Homes, each kind's first before any kind's second — das Wichtigste (`geraet`:
  the person's own favourites that need a look, „Drucker: nicht erreichbar“; `offen`: a window, a door or a gate
  open, „Offen: Fenster Bad“; `box`: a red service, „Jellyfin geht gerade nicht“), the Werkstatt, an admin's only
  (`wartet`: „Für dich: 2 Freigaben · 1 Auftrag fragt dich“, `seite` `/fuer-dich`; `auftrag`: „Qwen 4 arbeitet: liest die Logs“), the house
  (`an`: „An: Küche, Wohnzimmer und 2 weitere“). No calendar, no waste pickup, no energy.
- **Title**: the line to Homes while it is broken („Box nicht erreichbar“), else Homes' first line, else „Alles ruhig“
  — nothing matters, nothing filled in. Before Homes answered once (or an older Homes without `zeilen`): the claim
  „Dein Zuhause, klar im Blick.“ Never „Widgets live“.
- **Text**: the other lines, joined by „ · “; **expanded** (InboxStyle) one under the other. The time shown is when
  Homes answered.
- **Tap**: the first line's place — its `seite` on Homes in the browser, Laib's Inbox for an `https://` address
  (nothing else leaves Homes), the card for an `auftrag`, the Aufträge for a `wartet` without `seite` — else the start
  screen. No buttons.
- **Quiet**: channel `live_widgets_v2`, low importance, no sound, no vibration, no heads-up, alerts once, no badge.
- **One count** (the owner, 2026-12-11: „Die App sagt mir …, dass 3 Dinge auf mich warten … aber wo und welche …
  finde ich nirgends. … Ein Frontend muss immer konsistent sein!“): `wartet.anzahl` is Homes' one count of what waits
  for him (homes `internal/warten`: Laib's open Inbox entries, the cards that ask, failed or wait for review, Homes'
  requests), `satz` its parts in words, `liste` Homes' page `/fuer-dich` with exactly those items. The badge, its
  notification's text („3 warten auf dich: <satz>“), the live line and Start's row „Für dich“ all say it, and
  each tap opens `liste`. A Homes before it sends only `entscheidungen` and `fragen`: the number is their sum, the tap
  the Inbox while a decision waits, else the Aufträge.
- **Badge**: a second notification on channel `wartet` (low importance, silent, a badge), only while something waits
  for him, `setNumber` = `anzahl`; its tap `liste`; gone at 0, and never for a family member (Homes sends `wartet` to admins only). Samsung's One UI shows the number on
  the icon (with „App-Symbol-Badges: Zahl“), Pixel and most others a dot.
- **Lock screen**: both are `VISIBILITY_PRIVATE`; their public version is „Homes · Etwas braucht deinen Blick“ (a
  `geraet`, `offen` or `box` line), „3 warten auf dich“, „Alles ruhig“ or the claim — never a device, a window, a card.
- **When it is asked** (`zeile/LageLeser.kt`): only on the live widgets' own occasions — the stream opening with the
  screen on, its 20-minute re-post of the watch set, a `jetzt` frame (the watch says `jetzt: true`; Homes sends `{}`
  when an entity's say for these lines changed, at most every 10 s), the app's screen in front — at most once a
  minute, an ask within the minute kept for its end, never with the screen off; no timer, job or alarm of its own. The
  answer is kept: after a restart the line says the last one known, and unpairing forgets it and the badge.

## (s) The robot vacuum and a device's automations

Homes' side: mdopp/homes#498 (owner 2026-12-15), `internal/napi/geraet.go`.

- A `vacuum.*` card (favourites, `/napi/portal/state`, the stream) has
  `text`/`wort` in Homes' words („lädt · 46 %“, „saugt · 12 m²“, „steckt
  fest“) and `sauger: {tippen?, knoepfe?, batterie?, flaeche?, flaeche_einheit?}`.
  `knoepfe` (owner 2026-12-16, mdopp/homes#504, `sauger.Knoepfe`) are the
  tile's pill by its state: `vacuum.pause` and `vacuum.return_to_base` while it
  cleans, `vacuum.pause` while it returns, `vacuum.start` and
  `vacuum.return_to_base` otherwise; absent out of reach. Each is an icon
  button (▶ ❚❚ ⌂, „Robert: Pause“) calling `POST /napi/ha/call`, and the tile
  says its words at once („startet …“, „hält an …“, „fährt heim …“). The app
  no longer reads `tippen` (Homes' room row still uses it). Cleaning and
  returning, the tile wears the „on“ colour and wash; stuck, red.
- **Keine Antwort** (owner 2026-12-17, mdopp/homes#511: Robert showed „lädt,
  85 %“ while he stood in another room). `sauger` also has `gemeldet_ms?`
  (his last report), `stumm_ab_ms?` (from when he counts as saying nothing
  without a new report: 15 min charging, cleaning or returning, an hour at
  rest, absent docked and full) and `stumm?: true` (he says nothing now: no
  `tippen`, `knoepfe`, `batterie`, `flaeche`; `text`/`wort` „keine Antwort seit
  10:15“, the date before today; the sheet `erreichbar: false`, no
  `einstellungen`, `flaeche_text`, `dauer_text`, `mopp`). The app takes him
  as silent when `stumm` says so or when `stumm_ab_ms` passed on its own clock
  (`GeraetWorte.stumm`; the start screen draws again at that moment, a card
  not read again turns by itself): the tile says „keine Antwort seit …“ from
  `gemeldet_ms`, faint, no button; the sheet says „Robert meldet sich nicht
  mehr: was hier steht, ist sein letzter Stand, nicht jetzt. …“ and has no
  button, joystick, room, setting or Gewechselt; his care bars and last run stay.
- A tap on a vacuum's tile, or „Alles zu diesem Gerät“ when held, opens its sheet (`ui/GeraetBlatt.kt`),
  filled by `GET /napi/geraet?entity_id=`. The reply is `{ok, card,
  automationen: [{entity_id, name, an, zuletzt_ms?, weg?}],
  automationen_fehlt?, sauger?: {…, erreichbar, pflege: [{name, prozent,
  bald, typ?, frage?}], flaeche_text?, dauer_text?, mopp?, letzte?: {zeit_ms, wie?},
  karte?, karte_seite, kann_raeume, raeume?: [{area_id, name}], hauskarte},
  einstellungen?: [{entity_id, name, art, wert, dienst, erreichbar,
  optionen?: [{wert, text}], min?, max?, schritt?, einheit?}]}`.
  The sheet shows:
  - Saugen, Pause, Zur Station and Finden, each through the device receiver;
  - the care bars. A part with `typ` (owner 2026-12-16, mdopp/homes#505)
    has „Gewechselt“: its `frage` in the app's one dialog („Neuen Filter
    eingesetzt? Robert zählt dann wieder ab 100 %.“), whose „Ja, eingesetzt“
    sends `vacuum.send_command {command: resetLifeSpan, params: {type: typ}}`
    through `/napi/ha/call` („setzt zurück …“ meanwhile). Done, the part says
    „gewechselt“ and „Wird gleich auf 100 % gesetzt …“ until Homes shows it at
    100 % (the robot reports it when it next reports); refused or too slow, a
    sentence under the bars. Out of reach, no button;
  - the last run;
  - the map, under the buttons (owner 2026-12-16: „In der App gibt es keine
    Karte? Also für Robert“, mdopp/homes#510; `ui/SaugerKarte.kt`): `karte` is
    `/napi/geraet/karte?entity_id=<vacuum>&v=<the picture's state>`; the app
    reads only its `v` and asks `GET /napi/geraet/karte` with the device token
    for the bytes, SVG or PNG (Homes sends nothing else; 404 is „noch keine
    Karte“). It is drawn inline, full width, by the Aufträge' `Bild`: an SVG by
    an offline WebView from the bytes alone (no script, file or network; the
    app has no SVG library), a PNG as a bitmap; a tap opens it full-screen to
    zoom with two fingers. „Karte wird geladen …“ while the first loads;
    failed, a sentence and „Karte ansehen“, which opens `karte_seite` on
    Homes; without `karte`, „Robert hat noch keine Karte …“ and no request.
    While the card's state is `cleaning` or `returning` the open sheet reads
    `/napi/geraet` every 5 s and loads the picture again only when `v`
    changed; nothing else of the sheet is redrawn by it;
  - Fahren: four arrows and Stopp. While a key is held, `/napi/ha/call`
    sends `vacuum.send_command {command: move, params: {act}}` at once and
    every 250 ms. Letting go sends `stop` at once and again 300 ms later,
    and the sheet says „hält an …“ for 2.5 s, then „steht“. A key taken
    away or the window losing focus stops it too. A refusal ends the
    repeats and is said (`ui/GeraetFahren.kt`).
  - „Nur einen Raum saugen“: a button per room in `raeume`, which calls
    `vacuum.clean_area {cleaning_area_id: [area_id]}` through the device
    receiver. Without `kann_raeume`, or with no room mapped, the sheet
    says why. „Hauskarte“ opens `hauskarte` on Homes, where an admin maps
    the rooms.
  - „Einstellungen“ (owner 2026-12-16; `ui/GeraetEinstellungen.kt`):
    - a choice (`art` saugkraft or select) as chips, the current one
      marked „✓“; a tap calls `dienst` through `/napi/ha/call` with
      `{fan_speed|option: wert}`;
    - a switch as a switch, which calls `dienst` with no data;
    - a number as a field with „Setzen“ (`{value: <number>}`). A number
      outside `min`..`max` is said and nothing is sent.
    - While a call runs the setting says „stellt …“. Done, it shows the
      new value; refused, it stays and the sheet says why.
  - the automations, each with a switch (`automation.turn_on`/`turn_off`
    through `/napi/ha/call`). A refusal puts the switch back and the sheet
    says why.
- Any other device's „Alles zu diesem Gerät“ opens its page on Homes, which lists
  its automations too.

## (t) Zuhause in Dateien: the box's network drive in Android's file picker

- The owner, 2026-12-22: the network drive is the way to the family's files, „radikal einfach“, nothing to type. On by itself (the
  owner, the same day) on a paired phone with a screen lock, at home, while the box has the module `netzlaufwerk`, asked for
  when the app asks `/napi/kann`, at most every ten minutes; told once on the start screen. A person's no holds („Dieses Telefon“ → „Meine Dateien zu Hause“); Android 8 and later.
- **`POST /napi/netzlaufwerk`** (homes `internal/napi/laufwerk.go`) → `{ok, server, benutzer, passwort}`: this phone's
  own account on the drive, `geraet-<its id>`. Each ask makes a new password. Kept on the phone encrypted
  (`teilen/Tresor.kt`), never logged. At home or over the VPN only: from outside 409 `{grund: "draussen"}`; 401: not
  paired any more; 404 `{fehler}` while the box cannot do it yet.
- The files do not pass through Homes. The app speaks SMB 3.1.1 to `server`, port 445, encrypted
  (`laufwerk/Verbindung.kt`, smbj); a guest's or an unencrypted session is refused. It sees what its person sees:
  „Meine Dateien“, „Gemeinsam“, and where they exist „Meine Fotos“ and „Mein bisheriger Ordner“.
- `laufwerk/ZuhauseProvider.kt` is a documents provider behind `MANAGE_DOCUMENTS`: Android passes another app the one
  file or folder its person picked. A delete goes into the box's bin; saving over a file does not.
- Removed in Homes, 90 days without Homes, or the person gone: the box ends the account and its open connections. An
  account the box refuses is asked for once more, so a phone still paired goes on by itself.
- The way in is the app's own (owner's field test 2026-12-22: Samsung's „Eigene Dateien“ does not show it): the start
  screen's tile „Meine Dateien“, „Dateien öffnen“ under the switch and the tile's icon on the home screen (`ui/KachelIcon.kt`, offered right after the switch), all through
  `laufwerk/ZuhauseActivity.kt`: Android's file browser (DocumentsUI) at „Zuhause“, else its picker there.
- It reads only when an app asks: no service, job, poll or notification of its own.

## (u) The box is down: an admin's phone notices

(The owner, 2026-12-22; „bitte berücksichtigen, dass ja eh schon Polls/Push-Notifications eingebaut sind“.) The box
cannot say that it is down, his phone can: one quiet notification „Die Box ist seit 14:10 nicht erreichbar.“ with what
to check (`verbindung/BoxWeg.kt`, channel `box`, low importance).

- **No request of its own.** Every contact the app has anyway reports to `verbindung/Verbindung.kt`: the live stream's
  opening and its retries (2 s to 60 s) and the widgets' reads while the screen is on; the Homes account's sync, hourly
  and also with the screen off, which Android's SyncManager repeats by itself after a failure (30 s, doubling). No job,
  alarm, service, wakelock or poll was added; nothing goes to anybody but the box.
- **A sign of life** is any answer over HTTP, also a refusal or the proxy's 502 (then the box is there, Homes is not).
- **Said** when nobody answered for 15 minutes, longer than a planned restart, by at least two tries in a row over at
  least a minute (after a pause of 20 minutes and more the new tries have to show it themselves; a miss older than two
  hours counts nothing). The time said is the first miss.
- **Not said** while Android has not confirmed the phone's own internet (`NET_CAPABILITY_VALIDATED`), for a family
  member (Homes sends `wartet` to admins only), or with the switch „Melden, wenn die Box nicht erreichbar ist“ under
  „Dieses Telefon“ off (on by default).
- **Once per outage**, gone by itself with the next contact. From outside, the box and the home's internet cannot be
  told apart; the notification says so.
- **Limit**: with the screen off and no part of the Homes account synced there is no contact; it is noticed once the
  phone is used.

## (v) Einkauf: the lists, also without a net

(The owner, 2026-12-24: „Einkaufsliste bitte auch!“; in the shop the net is often bad. Homes' side: mdopp/homes
`docs/REFERENCE.md`, Einkauf, „In the app“.)

- **`GET /napi/einkauf`** → `{listen: [{id, name, meine, zeilen: [{id, text, herkunft?, erledigt}]}], rezepte?}`: the
  household's list first, then the others this person may see; `meine` is their own and nobody else's. `rezepte`
  says that the box has recipes: then Einkauf has two tabs, Liste and Rezepte. The wish lists are not among them (w).
- **`POST /napi/einkauf/gesagt?liste=<id>`** (owner 2026-12-28; there when `GET /napi/einkauf` says `gesagt: true`), a WAV as
  `/napi/sprechen/hoeren` takes it → `{zeilen: [text]}`: what was said, a line a thing. The app puts each on the list with
  `dazu`, so „Rückgängig“ takes them back. The dictation's refusals, 410 for a list that is gone.
- **`GET /napi/rezepte`** → `{rezepte: [{titel, portionen?, zutaten: [text], pfad}]}` (the owner, 2026-12-24:
  „Einkaufen und Musik und Rezepte passen für mich noch nicht intuitiv zusammen“, „Ja beides“; mdopp/homes#568). „Auf
  die Liste“ is one `dazu` an ingredient with the recipe's `titel` as `herkunft`, in the queue below, so it works without
  a net; like things are not added up. 404: Homes' page `/rezepte`.
- **`POST /napi/einkauf`** `{aenderungen: [{id, liste, was, zeile, text?, herkunft?}]}` → the same and `{getan?: [id],
  abgelehnt?: [{id, fehler}]}`; `was` is `dazu`, `haken`, `offen`, `weg`. 503 `{fehler, getan?, abgelehnt?}`: what is
  not named comes again. 404: a Homes without it; the app opens its page `/einkauf` instead.
- **`GET /napi/mix`** (owner 2026-12-27, instead of Homes' page „Musik für dich“; `hoeren/MixActivity`, `BandsActivity`) →
  `{gefragt, an, lieder, wann?, bands: [{name, mag?, bild?}], vorschlaege: [{id, name, text, bild?, da?}], verlauf?, satz?}`;
  `gefragt` false: „Was magst du?“ comes first. `?id=` adds `band` `{…, lieder: [name], wunsch?}`; `GET /napi/mix/bild?i=<bild>` its
  picture. `POST /napi/mix` `{tun: band | mehr | suchen | mischen | aus | ja | nein | wunsch | verlauf | vergessen, name?, id?,
  lieder?}` → the same. `neuheiten` and `charts` `[{id, name, text, wunsch?}]`: `{tun: wunsch, id}` wishes one. `lieder` `[{Titel, Kanal, Mal, Zuletzt}]` is read on the phone out of Google's export (`hoeren/Verlauf`);
  the file never leaves it.
- **`GET /napi/listen`**, **`GET /napi/wunsch?name=<id>`** (owner 2026-12-27, instead of Homes' pages): cards as „Für dich“
  has them; `wartet` on a card asks again in a moment. `POST /napi/listen` `{tun: neu, name, wert: mich | haushalt}` or a
  button's `{tun, name}`, `POST /napi/wunsch` `{tun, name}` → the same. 410 `{fehler}`: gone, said on the screen; 404: a
  Homes without it, the app opens its page. Homes' links to `/einkauf`, `/rezepte` and the music list open the app.
- **None lost.** A change is written to the app's preferences before the screen shows it and leaves only when an answer
  names it in `getan` or `abgelehnt`, in the same write as the lists of that answer (`einkauf/EinkaufStore.kt`). A
  refused one is said on the screen until it is tapped away. Unpairing drops what waits; pairing anew with the same
  Homes keeps it.
- **None twice.** The phone makes each change's `id` and each new line's `zeile`; Homes does an `id` once. A change
  says what is wanted (`haken`, `offen`), never „the other way round“. So a lost answer is simply sent again.
- **In order**, at most 50 a request, one request at a time for screen and job (`einkauf/Nachtrag.kt`).
- **Two phones at one line**: the last to reach Homes holds; a deleted line stays deleted. What is shown is always
  Homes' last lists with this phone's waiting changes on top.
- **When**: the screen sends at each change and asks every 15 s while it is in front; the start screen fetches the lists
  at most every ten minutes, so they are there for the shop. What did not get through goes by the third WorkManager job:
  once, with a network, 15 s after the last change, then with growing pauses; also with the screen off. It says
  nothing. „Ohne Netz – wird nachgetragen“ stands on the screen while something waits.

## (w) Hören and Sehen: the two tiles, the wishes, the music files

(The owner, 2026-12-24: „Musik braucht gerade sehr lange... Das bisschen was da ist sollte in die App.“, „Die
Übersichtsseite gesehen & gehört auch in die App.“ Homes' side: mdopp/homes `docs/REFERENCE.md`.)

- **The tile `hoeren`** is one page (the owner, 2026-12-25: „Könnte da nicht einiges direkt in die "Musik" integriert
  werden? Podcasts, Radiosender und Bücher. Gehört als eine Liste. Hinzufügen.“), `hoeren/player/HoerenActivity`, as
  soon as `/napi/kann` puts one of `podcasts`, `musik` or `musik-fuer-dich` at `ort` `hoeren`; else its only row, else
  Homes' page. Its lines are `Alles.kt`. The parts Alles, Musik, Podcasts, Bücher and Radio are those this box has; one
  field searches them all, and what is not there can be wished for; plus adds a podcast, a station, a record, a book,
  music files, a wish. „Weiter ›“ is what was heard, by day, music, pieces and stations on one list; a station's place
  there is the phone's own.
- **The tile `gesehen`** is „Sehen“ (the owner, 2026-12-25: „Ich würde "sehen" herauslösen und separat aufführen.“),
  `SehenActivity`: what the person watched, and the films and series wished for. What a tile opens is one place,
  `Ueberblick`; an icon on the home screen goes the same way.
- **The music files** sent to the box (`MusikDateienActivity`) are under plus, and on the part Musik while one of them
  is not sorted in.
- **`GET /napi/musik`** → `{dazu: [sentence], zeilen: [{stand, name, text, lauf?, loeschen?}], links?: [{art, titel,
  text?, pfad}]}`; `stand` is `wartet`, `nicht` or `fertig`. `loeschen` where Homes lets this person; the app never
  works it out itself. **`POST /napi/musik/datei`** `{tun: nochmal | loeschen | zurueckholen, lauf?, name?, id?}` → the
  same with `satz`, and `zurueck`, the id for `zurueckholen`. Asked again every 10 s while a file is `wartet`.
- **One wish list**, the household's: `GET /napi/musik` and `GET /napi/gesehen` have `wuensche: {arten, zeilen: [{id, liste,
  titel, text, pfad?}], stumm?}`, music, films, series and books together; the app shows
  films and series on „Sehen“, music and books on „Hören“, by the first word of `text`. **`POST /napi/wuensche`** `{tun: dazu, titel,
  art}` or `{tun: haken | offen, liste, id}` → `{satz?, wuensche}`. `pfad`: Homes' page of where to get it.
- **`GET /napi/gesehen`** → `{karten: [{titel, zeilen: [{titel, text?}], satz?, stumm?}], wuensche?}`: the device's person's own. A
  card that is `stumm` keeps the entries the phone had.
- **`GET /napi/fuer-dich`** (owner 2026-12-26) → `{karten: [{titel?, zu?, zeilen: [{titel?, text?, mehr?, knoepfe: [{wort, haupt?,
  laeuft?, frage?, link? | tun, id?, name?}]}]}], stumm?: [satz]}`: „Für dich“ as the app's own screen; words, order and
  buttons are Homes'. A `link` is opened (an Auftrag on its own screen); else **`POST /napi/fuer-dich`** `{tun, id, name}`,
  after its `frage`, → the same with `satz`. `zu`: folded until tapped.
- **`GET /napi/seite?art=&name=`** (owner 2026-12-27; `ui/SeiteActivity.kt`) → cards as „Für dich“ has them, with the page's
  `titel`: `aufraeumen`, `gruppen` (`name` a group), `wer-ist-wer`, `gesichter`, `telefonbuch`, `scans` (admins), `familie`
  (`name` somebody of it). A row may carry `bilder` (base64); a button is a `seite` with its `name` (opened), or `mit` (lists
  of strings) and `felder` (`{name, wort?, wert?, hinweis?, wahl?: [{wert, wort, an?}], viele?, frei?}`: a form). **`POST
  /napi/seite`** `{art, name, mit}`, `mit` the button's with each field's values under its name → the same with `satz`;
  `rueck`: the button that undoes it; `zurueck`: the page is gone then. 409 `{fehler}` is said in the form, which stays; 410: gone.
- **The stream's `version` frame** (owner 2026-12-27: „die Box macht es und schickt eine Push Nachricht“): `{}`, the box saw a
  newer release; the app asks `GET /napi/kann` and says it once as a notification (`neu/Meldung.kt`), also when it hears of it
  as the stream opens. Nothing loads by itself.
- (an) **A display** (homes#637, `anzeige/`; Homes' `docs/REFERENCE.md` has the shapes). A tablet that scanned
  `https://…/gast/display#<code>` (the page hands a tablet without Homes the app first; the box sends it as `seite`) asks `POST /napi/anzeige/koppeln` `{code}` → `{token, id}` and keeps the key apart
  from a person's (`Tresor`): it opens `/napi/anzeige` and what is below it, at home only. `GET` every 8 s; `POST` `{tun, id, name, sekunden,
  prozent}` (`raum`, `haken`, `timer`, `pause`, `weiter`, `mehr`, `weg`, `akku` every 5 min) → the page as it is then. 401: sent
  away, the key goes. Its alias `.anzeige.Start` is offered as Android's start screen only while it is a display.
  `app` on its page is the newest version: a line on its start page says so, a tap on it installs (`neu/NeueVersion.kt`).
  **`GET /napi/anzeige/rezepte`** → `{rezepte: [{titel, portionen?, zutaten, schritte}]}`, the household's recipes whole, for „Menü“
  (`anzeige/KuecheMenue.kt`); 503 `{fehler}`: not reached, never shown as none.
  **What plays in the room** (`anzeige/KuecheHoeren.kt`): `laeuft` with `hier` is on the room's own speaker: `bild` changes with its
  cover (`GET /napi/anzeige/cover`, 404 without one), `POST {tun: musik, name: pause | weiter | vor | zurueck | lauter | leiser}` steers it
  (`vor`, `laut`: whether it can). `sender` (whose song it is), `box` (a film's speaker, where the room has several; else the first of `boxen` plays), `stufe` (how loud, percent). `film` on `laeuft`: a television's or another app's, no radio beside it. `GET /napi/anzeige/hoeren` → `{box, boxen?: [{id, text}], sender: [{id, text}], listen?: [{id, text, dinge: [{id, text}]}], stumm}`: a shared display has stations only, a person's has `listen`, theirs; `boxen` where the room has several speakers. `POST {tun: spielen, id, name?}` (`name`: one of `boxen`)
  starts one there, and `wartet` says it was only just asked for (`von`: „Startet …“ or why not).
  `laeuft.folge`: `GET /napi/anzeige/folge` → `{art: kapitel | lieder, an, zeilen: [{id, text, von?, lang?}], stumm?}` has its chapters or songs, `POST {tun: springen, id}` goes to one. `POST {tun: umziehen, id}` takes what plays along to another of `boxen`.
  **The weather** (`anzeige/KuecheWetter.kt`): `GET /napi/anzeige/wetter` → `{heute, morgen: [{wann, art, grad, regen?}], tage: [{name, art, von, bis}], stumm?}`; `zeigen: {was: wetter, rest}` (ms) opens it because somebody asked the room's voice device.
  **News at once**: `GET /napi/anzeige/warten?stand=N` → `{stand}`, at once when it is another one, else after 25 s; while it answers the page is asked for every 20 s, else every 8.
  **Adding to the list**: `GET /napi/anzeige/vorrat` → `{vorrat: [words]}`, what was bought before; `POST {tun: drauf, name}` puts one of them on it.
  **`/napi/anzeigen`** is an admin's phone (`anzeigen` in `/napi/kann`'s `mehr`): `{tun: neu | raum | gehoert | dose | pruefen | stimme | weg, id, name}`. `gehoert` says whose it is: `""` everybody's, one of `leute` (`id`, `text`: the asking admin, and who has no account), or `ohne:<name>` for somebody new without one; a display carries `gehoert` and `wem`, their name. `stimmen` are the voice devices (`id`, `name`, `raum`); `stimme` moves one into the display's room, which pairs them: `timer` of `/napi/anzeige` are then the device's, each with `stimme: true`, and the display does not ring for those. `stoppt`: „weg“ ends that device's ringing, else only „Stop“ said to it. `geraete`: the room's own lamps, blinds and plugs, `{id, name, art, wort, an}`; `POST {tun: schalten, id}` turns one over (410: no longer one of them). `wetter` (absent where Home Assistant knows none): `grad`, `art` (Home Assistant's condition, for the sign), `wort`, and `heute`/`morgen` in Homes' words. `drinnen` (absent without a thermometer there): the room's degrees, beside its name. `fragen` on a display: its room is known, its plug was never said; `pruefen` only answers, in `vorsicht`, what speaks against a plug. `neu` answers `seite` (the QR code) and `zahl`: six digits that do the same on a display without a camera.
  A display can be a child's player (homes#647, `anzeige/KinderActivity.kt`): `{tun: auswahl, name?}` only answers, `auswahl: {dinge: [{art:
  podcast | buch | reihe, id, titel, unter?, gruppe?: vorschlag | suche, reihe?}], boxen: [{id, name, raum}], stumm?: [podcasts | buecher | boxen | suche]}`: the parent's own, free series for children, what was found for `name`, whole series of audiobooks (`reihe` on a book: the one it is of); `{tun: kinder, id,
  kinder: {box, laut: %, dinge}}` sets it, without `kinder` it is a room's page again; the display's own page then says `bild: true`, and it shows `GET /napi/anzeige/bild.png`
  and sends a finger as `POST /napi/anzeige/tipp {x, y}` → the next picture (`anzeige/KinderBild.kt`; the Kobo knows nothing else); each of `anzeigen` carries its `kinder`.
  A device that is somebody's or a guest's becomes a display from behind the gear or the guest's bottom line (`ui/HomeActivity.kt`): an
  admin's asks for its own code (`neu`), any other scans one; the account leaves the device only once it is a display.
- **`GET /napi/gaeste`** (owner 2026-12-26, homes ADR 0007 §8; an admin's device, `gaeste` in `/napi/kann`'s `mehr`; else 403) →
  `{karten: [as above, one per invitation], raeume: [{name, wert?, dinge: [{id, name}]}], musik?: [{feld, wert, text}], stumm?}`:
  „Einladen“. **`POST /napi/gaeste`** `{tun: neu, name, raum: [], geraet: [], musik: [], liste: [], bis}` (`bis` a day, empty:
  until ended) or a button's `{tun, name}` → the same with `satz`, and `link` when one was made: shown and handed on, never
  stored. A new account is not made by the app: `/box/personen`, behind the login. The area `gaeste` is its tile
  (`teilen/GaesteActivity.kt`, owner 2026-12-28), no longer a part of „Kontakte“. Since mdopp/homes#608 the screen is „Gäste“ (owner
  2026-12-27) and reads `fragen: [row]` (who waits, with Ja and Nein), `einladungen: [{id, name, text, darf, dabei?: [row]}]` (`text`: its
  one state) and `vorbei?: [row]`, not `karten`. `{tun: neuer | beenden, name: id}` makes a new code or ends it; „QR-Code zeigen“ makes
  one at once, and shows the same again while the screen is open: it may be on its way to somebody.
  Since mdopp/homes#688 the screen is „Gäste & Displays“ (owner 2026-12-30): `displays` is what `GET /napi/anzeigen` says
  (see (an)), with `modelle: [{id, name, woran, geht?, wort, satz?}]`, the e-readers somebody may have and whether each
  works yet, and `pc`, the address a computer opens to set one up. A `POST /napi/anzeigen` still answers flat.
- **Zu Gast** (owner 2026-12-26, homes ADR 0007 §9 and §11, `ui/Gast.kt`): an unpaired phone scans the QR code of a guest's link,
  `https://<homes>/gast/<token>`, and asks that address with `Accept: application/json`: `{stand: name | wartet | drin | zu,
  titel, text, fehler}`, always 200; `POST` `name` as a form. The link and Homes' cookie are kept encrypted. With `drin` the link
  becomes the app's Homes and the cookie's value its token (`ServerStore`, `TokenStore`): the app's own screens ask
  `/gast/<token>/napi/…` and get `/napi`'s shapes, cut to the invitation; what is not a guest's is a 404. `kann` names only
  what they have, with the area `radio` for the stations (the household's come with `podcasts`). 401: shown out or over, the
  app forgets all of it and asks the page why. 403: not in the house's Wi-Fi. `TokenStore.isPaired` is false for a guest, so
  nothing that works behind the household's back (push, backups, widgets, share targets, the network drive) runs for one.
  Their music is the ticked playlists', or the household's whole collection when the invitation says so (`musik: alles` of
  `/napi/gaeste`); `POST …/napi/hoeren/musik/playlist` changes playlists of their own (`eigen`), kept at Homes with that guest
  (homes ADR 0007 §12; 409 with a sentence: full). With `musik: podcasts` in the invitation `kann` has the area `podcasts` and
  `GET …/napi/hoeren/podcasts` the inviter's, `stellen` empty (§13): the same screens, a podcast's website too, without books, subscribing, the switch, icons and
  downloads. An episode plays from the net; how far a guest heard stays on the phone, is told to nobody, and goes with the access. No hearts, plays or „nicht mehr“ are a guest's.
  Their device cards say a lamp's level and colour and a blind's height, and `ha/call` takes one of `brightness_pct`,
  `color_temp_kelvin`, `rgb_color` or a `position`; `POST …/napi/geraete` `{tun: stern, entity_id, an}` changes favourites of
  their own, which begin as the inviter's (homes ADR 0007 §14, owner 2026-12-27); a device's page stays the household's.
- **`GET /napi/zertifikate`** (owner 2026-12-28, homes ADR 0013; `zertifikate` in `mehr`, admins only): the devices that open Immich
  from anywhere, `{geraete: [{id, name, seit, bis, gesehen, wartet}], adresse}`, times in ms. `POST {tun: "neu", name}` adds `link` and
  `passwort`, said this once: the app draws them (`fotos/GeraeteActivity.kt`), keeps neither and never sends the password along.
  `{tun: "sperren", id}` locks one out.
- **`GET /napi/mitbewohner`** (owner 2026-12-29; `mitbewohner` in `mehr`, admins only): who lives here, `{leute: [{login, name, text,
  zeilen: [{titel, text}], beenden?: {wort, frage, weg, bleibt, dazu}, wartet?, warum?}], stumm?, inbox?}`. `POST {login}` asks for the
  end of an access: a card in Laib's Inbox (`inbox`), and until it is approved there nothing changes (`kontakte/MitbewohnerActivity.kt`).
  Who is no admin also has `kind: {kind, raeume}` (homes ADR 0015: Familie, or a child with its rooms), the answer `raeume`, all
  rooms; `POST {login, kind: {kind, raeume}}` says it, and it holds at once.
- **`GET /napi/notizen`** (owner 2026-12-26: „Alles auf dem Handy“) `?q=` → `{notizen: [{name, titel, text?, art?}], suche?,
  hinweis?, tags?, weg?: [{id, titel, text}]}`, `tags` the subjects in use (`?q=#kochen` finds by one), `weg` deleted in the
  last 30 days; `?name=` → one, `{name, titel, art?, text, html, stand, tags?, quelle?, fest?, rezept?: {portionen?, zutaten}}`, a recipe
  too. **`POST /napi/notizen`** `{tun, name, titel, text, stand, tags?, id}` writes, deletes or brings back; `stand` goes back as it
  came, so a change made elsewhere is not overwritten. `fest`: why it cannot be changed here.
- **`GET /napi/kontakte`** (owner 2026-12-26, the people in the middle; mdopp/homes#603) → `{teile: [{titel, kontakte: [{uid, name,
  text?, seite?, zeilen: [{art?, wert, text}]}], hinweis?, fragen?, gaeste?}]}`: the house's, one's own, for an admin the guests,
  each with all that is known, so finding and opening somebody (`kontakte/`) asks nothing more and works without a net. `art`
  is `telefon | mail | adresse | spitzname`; `fragen`: „Daten prüfen lassen“ sends `uid` with (l)'s call.
  Since mdopp/homes#608: a part's `gruppen` are the ones to tick, for who may, a contact's the ones they are in; a contact's `knoepfe`
  `[{wort, link}]` lead to their photos, documents and messages, only where there is something; `antwort` `{text, hinweise?, zeilen?:
  [{nr, text, vorher?, wert?, bild?, hinweis?, an?}], knoepfe}` came back on a link and waits. **`POST /napi/kontakte/tun`** `{tun:
  gruppe-dazu | gruppe-weg, name: uid, wert}`, or an answer's button `{tun, name, nimm: [nr]}` with what is ticked → the same with `satz`.
- **„Bearbeiten“** (owner 2026-12-27: „Das bearbeiten führt noch auf eine Webseite“) opens the phone's own form (`ACTION_EDIT`): the
  household's contact is found by the Homes account's source id, one's own by the UID the phone sent for it. Back from the form the
  account syncs, or that one card goes by `POST /napi/kontakte/karte`. What the household's sync takes back is `konto`'s: name,
  picture, numbers, mail, address, company, birthday, note, website. Not on this phone: said, with the way to the account's screen.
- **`GET /napi/dokumente`** `?q=` and a part's `feld=wert` → `{dokumente: [{titel, text?, link?}], suche?, hinweis?, teile?: [{titel,
  wahl: [{wort, feld, wert}]}], ablegen?, scan?: {titel, text?, laeuft?, tun?: [{wort, tun}], eins?}, satz?, tut?, seit?}`. A document
  opens in Paperless. **`POST /napi/dokumente`** `{tun}` is a button of the scanner; `tut` and `seit` are asked with until it is done.
- **`GET /napi/energie`** `?zeitraum=` → `{hinweis?, jetzt?, zeitraum, titel?, summe?, balken?, wahl, heute, vergleich?}`: what
  flows now, a span's bars and sums; every word and number is Homes'. Drawn since 2026-12-28 („Ja bitte genau so bauen!“):
  `jetzt` `{satz?, nacht?, knoten: [{id, zahl, text, watt?, voll?}]}` is the house (`watt` of `netz` and `akku`: into it above
  0); every `kwh` is what the house used, `solar` + `akku` + `bezug`, and what went on, `geladen` + `einsp` (owner 2026-12-28);
  `summe` and, for `tag`, `gestern` have `{eigen?, kwh, dinge?}`; a bar `{kurz, satz, woher?, dinge?, kwh, geschaetzt?,
  vorjahr?, gestern?}`. The day runs from midnight to midnight over yesterday's hatched hours; without a `summe` yet the
  numbers are `gestern`'s and say so, and `hinweis` is not shown. `gegen` `{jahr, text, zeilen: [{id, ist, rest, vorjahr?,
  vorjahr_rest?, satz?, gut?, text?}]}` is this month or year against the last. A box without these shows the bars alone.
- **`GET /napi/geraete`** (owner 2026-12-26) → `{ok, lichter, raeume: [{room, cards: [card + stern]}]}`: „Alle Geräte“ as the
  app's own screen, the cards as the favourites'; `lichter`: how many lamps are on, `stern`: on the person's start screen.
  **`POST /napi/geraete`** `{tun: licht_aus}` turns those lamps off, `{tun: stern, entity_id, an}` pins a device or takes it off.
- **Platte erfassen and Discogs are one screen** (the owner, 2026-12-24: „Ja“ to both in the app; mdopp/homes#567): the
  rows `platte` and `discogs` both open it, and `discogs` is not drawn beside `platte`. **`GET /napi/discogs`** →
  `{verbunden, name?, seit?}`; **`POST /napi/discogs`** `{tun: verbinden | trennen}` → the same with `weiter`, an https
  address for the browser, or `satz`. **`POST /napi/platte`**, a form with `barcode`, `katalognummer` or `foto` →
  `{notizen?, gelesen?, treffer: [{release, name, kuenstler, titel, text, grund}]}`; covers from **`GET
  /napi/platte/bild?r=`**. **`POST /napi/platte/dazu`** `{release, kuenstler, titel}` → `{satz}`, only after „Das ist sie“.
- **Kept**: the last answer of each in the app's cache (`data/Vorrat.kt`), drawn at once, the new one in its place;
  pairing and unpairing empty it, since the next person sees only their own. Nothing is queued: a button without an
  answer says so.
- **404 or 405**: „Sehen“ opens Homes' page instead (a Homes from before); „Hören“ stands without music.

## (x1) Musik: the household's collection in the app

(The owner, 2026-12-25, to the concept with twelve screens: „Android Auto ist erst einmal egal. Und Leg dann einfach
los“.) `hoeren/musik/`, played by (x)'s service; Homes' side is homes `docs/REFERENCE.md`, `/napi/hoeren/musik…`.

- **The head** (`ui/Kopf.kt`, gestaltung ADR 0002; owner 2026-12-26) of „Hören“, „Sehen“, „Einkauf“ and their pages:
  opened by an icon or a link it says Homes, a green line, and the page's name, with the field below; reading on, the
  logo turns into the area's sign, and sign, name and field share one row that stays, with the parts under it. It rests
  only large or small. Opened from the start page it is small at once.
- **The look** (owner 2026-12-26): the covers give the colour (`Bilder.farben`: the page's glow, the mix, the bar of what
  plays), the rest is quiet; no boxes around rows, one field with the plus inside, the parts of a page as words with a
  line, bands round, all else with the covers' corners; orange plays, chooses and adds.
- **The way in** is the part „Musik“ of „Hören“ (w); „Neue Bands entdecken“ opens Homes' page. Every other page
  (`MOrt`) is the same screen, `MusikActivity`; what a song does when tapped or held is `MusikSeite.kt`.
- **The list** (`GET /napi/hoeren/musik`, asked with its `ETag`) stands on the phone (`Sammlung.kt`, `musik.json`), so
  searching and browsing need no net. A household has tens of thousands of songs: it is kept as it comes and read as a
  stream beside everything else (`Inhalt.kt`); Homes keeps it ready too and says 503 while it reads it the first time. `herz_alben` names albums and bands (`band_id`) with a heart.
- **Hearts and plays** are done here first (`musik-stand.json`) and told to Homes (`POST …/herz`, `…/gehoert`), without
  a net later. A play is half a song, or four minutes of a long one.
- **One's own playlists** are changed through `POST …/playlist`; those that begin with „Homes:“ Homes makes itself.
- **Songs in a row** are the player's own list (`Wiedergabe.reihe`); „Als Nächstes“ (`ReiheBlatt.kt`) moves, takes out
  and repeats, shuffling reorders what is still to come. The row and the place in it are kept, a podcast's place too.
- **On the phone** (`Vorrat.kt`, its own worker): what the person put there, then „Dein Mix“, the favourites and the ten
  albums heard last, as far as the room goes (5 GB, or as chosen under „Auf dem Handy“), and never the phone's last
  500 MB. On an unmetered net by itself, twice a day; what was tapped on any net, on a metered one in the small file
  (`?klein=1`). Without a net the pages show only what plays.
- **On a speaker**: `GET` and `POST …/lautsprecher` with up to 200 songs, steered with `vor` and `zurueck` besides (x)'s
  words; the song there is found by its `titel` in the row. „Hier weiter“ goes on at the same place.
- **The part „Musik“** has rows to push along, eight each: heard last, playlists, favourites; a heading opens the whole list.
  A playlist's picture is four of its covers in one (`Bilder.vier`), also as an icon on the home screen. A song may
  have no `album_id`: then it has no cover (`Lieder.bild` is null).
- **The time bar** (the owner, 2026-12-26: „auf dem Zeitstrahl die Lautstärke darstellen, damit man schätzen kann wo die
  richtige Stelle ist“; `Zeitstrahl.kt`) is a song's loudness, `GET …/musik/welle/{id}`, kept on the phone; a piece with
  chapters has a small gap where each begins. A song's words (`…/text/{id}`) stand below its cover, the line sung marked,
  a tap jumps there. `db` makes songs equally loud, never louder than their file. „Mix aus diesem Lied“ and what comes
  behind the last song of a row are `…/mix/{id}`.
- **„Hören“ held** on the start offers „Weiterhören“, „Musik“, itself and the widget (`KachelIcon.hoeren`); a
  playlist, an album or a station held becomes an icon with its cover or logo, and opens there; a station plays.
- **Every area has a colour** (the owner, 2026-12-25; `KachelIcon.farbe`, `bereich_…` in `values/colors.xml`), its tile's
  and its icon's, six in all: what belongs together has the same. The house in an icon's corner is the launcher's own.
- **The widget** (`HoerenWidget.kt`) shows the song with the ones beside it where it is wide enough; its buttons go to
  `HoerenTaste`, which no other app can call. „Dein Mix“ and a playlist held down become icons on the home screen.
- **The sleep timer** (`Schlafuhr.kt`) lets the sound fade, after some minutes or at the song's end.

## (x) Podcasts und Hörbücher: the app's own player

(The owner, 2026-12-24: „Den Player mit allen vier Teilen bitte direkt.“; „Ich würde eine angefangene Folge immer Lokal
halten wollen und einzelne auswählen wollen, vielleicht sogar immer die aktuellsten Lokal haben wollen.“; books „dann
aber vom Server laden und auch Lokal speichern“.) `hoeren/player/`; Homes' side is homes `docs/REFERENCE.md`, „The app's
player“, and ADR 0001 §17.

- **The way in** is „Hören“ (w), its parts Podcasts, Bücher and Radio.
- **The list** (`Liste.kt`; the owner, 2026-12-24: „Schnell auffindbar und sofort übersichtlich für das, was ich
  wahrscheinlich gerade möchte“) has the podcasts, of each its newest episode first; the books, an author with several as one line, sorted by name, last heard or `dazu_ms`. The field
  searches titles, authors and what it is about; on a podcast's or an author's page only that. The sign beside a piece
  loads it, fills as a ring while it comes, and is a tick when it is here; holding the line down offers to delete it.
- **What plays** (`LaeuftGerade.kt`), here or on a speaker, stands with a pause button on the start page and
  „Hören“; a tap opens the player.
- **A podcast** the phone loads from its publisher, feed and sound (`Feed.kt`, `Speicher.kt`): the publisher sees the
  phone's address as with any podcast app, the name „Homes“ and nothing else of it, never the token. A feed is a
  stranger's XML: no document type, no entity, at most 30 MB and 300 episodes, of its HTML only the plain words.
  `http://` becomes `https://`; a publisher without it cannot be heard.
- **Its picture and what it is about** (the owner, 2026-12-24) come from the feed too: the episode's own
  `itunes:image`, else the podcast's, else the website's `apple-touch-icon.png` or `favicon.ico` (`Bilder.kt`). Loaded
  when first shown, at most 12 MB, on a metered net 1 MB (then the podcast's stands in), made small and kept in
  `filesDir/hoeren/bilder`; also shown in Android's media controls. What it is about is the publisher's description,
  at most 1,200 characters, of the newest 100 episodes. A book's cover is `GET /napi/hoeren/buecher/{id}/bild`.
- **Chapters** (`Kapitel.kt`; the owner, 2026-12-24): an episode's from its sound file (ID3 `CHAP`), which fit the sound
  also when a publisher puts advertising in; else from the list the feed names (`podcast:chapters`), else the time
  marks written into its words, which advertising may shift. Looked for once,
  when the episode is on the screen, and kept. A book's are `kapitel: [{start, titel}]` of `GET
  /napi/hoeren/buecher/{id}`. Without any, or on a speaker that cannot jump,
  nothing of them is shown.
- **The widget „Podcasts“** (`HoerenWidget.kt`): what one goes on with; one cell, an icon with its name, as
  „Zuhause“; a tap opens the list. Pulled wider it shows the piece, and its button plays on. „Hören“ held offers it.
- **A book** comes from Homes (`GET /napi/hoeren/buecher/{id}/datei/{datei}`) with the phone's token, at home and away.
  Its files are one piece: one bar and one position over the whole (`StueckQuelle`).
- **Kept on the phone** (`filesDir/hoeren/ton`, one media3 cache): what the person began or tapped, at once and on any
  net; with „Die neueste Folge immer laden“ the newest one, on an unmetered net only. A broken download goes on by
  Range. Only the download writes the cache, the player reads it. What is heard to the end (15 seconds before it), or
  taken away, is deleted.
- **Where one stopped** is kept here every 10 seconds, told to Homes every minute and at each pause and the end
  (`POST /napi/hoeren/stelle`), and without a net told later. The later one stands, also another phone's; it is read
  when the list opens.
- **The service** (`HoerenDienst`) plays on with the screen locked, with Android's media notification: pause, 30 seconds
  back and forth, the bar. It plays only a piece the phone's record names, and answers Android's controls and this app.
- **Who that is** (owner 2026-12-28): `GET /napi/hoeren/ueber?band=|autor=|sender=` answers `{text, von, link}`, or none of
  it when nothing certain is known; the phone keeps it for good, asks again beside it when it is older than 3 days (nothing: 1), has it with everything
  kept for offline, and shows it on the band's and the author's
  page and in the player of a station.
- **A podcast is found by its name** (owner 2026-12-28): `GET /napi/hoeren/podcasts/suche?q=` answers `{treffer: [{feed,
  titel, von, bild, folgen, zuletzt, da}]}`, for a link the podcast behind it; `GET …/podcasts/bild?i=` its picture, so
  the phone asks no directory. Added with `POST /napi/hoeren/podcasts` `{link: feed}`.
- **Radio** (owner 2026-12-25): `GET /napi/hoeren/radio` is the house's list, the share's `radio` folder, which the
  voice and Music Assistant follow; 404 (an older Homes, no folder): no part „Radio“. `strom` is the secure address the
  phone plays; without one the station plays on a speaker only. `text` says what it plays and from where, `web` is its own website („Zur Webseite“). The song on air comes from the station's stream itself, not from Homes. Live: it is stopped, never paused, and has no place, no
  bar and nothing to keep. `GET …/radio/suche?q=` finds by name or link, `POST …/radio` adds, `POST …/radio/weg`
  deletes, for everybody at home.
- **On a speaker** (episodes, stations and, as `buch:<id>`, audiobooks): `GET` and `POST /napi/hoeren/lautsprecher`, at home or over the VPN (homes ADR 0009;
  from outside Homes' sentence is shown). `sprung` says whether it went to the position, read back by Homes: `ja`,
  `nein` (the screen says it plays from the start), else „sagt er nicht“. „Lautsprecher“ always opens the list (`BoxenBlatt.kt`): „Dieses Handy“ stops it there and goes on here, another speaker takes it over from where it is.
  Meanwhile the player steers it (`Wiedergabe.kt`, `POST /napi/hoeren/lautsprecher/steuern` with `was` `stand`, `pause`,
  `weiter`, `springen`, `laut`, `schlaf` or `schlafbis`): a tap shows at once, what Homes reads back stands, asked every 2 seconds while a
  screen shows it, and where it is counts as heard here. `da: false`: something else plays there by now, and it is let
  go. An episode tapped meanwhile plays on that speaker. No Google Cast, no Play services.
- **What plays in every room** (owner 2026-12-28: „Make it so“; homes#634, #635; `Haus.kt`), where `/napi/kann` names
  `laeuft` in `mehr`, at home only, not for guests. `GET /napi/hoeren/laeuft` lists the `raeume`: `entity_id`, `name`,
  `google`, `art` (`musik`, `folge`, `radio`, `buch`, `andere`: another app's), `titel`, `von`, `bild`, `wer` laid it
  on, `spielt`, `springt`, `sekunden`, `dauer`, `laut`, `schlaf` (as below), `seit` (ms, something was last laid on), and
  whether it has a `liste` and can move (`umzug`). A song has no id: the app finds it by title and band in its own
  collection, for the cover. `POST` with `entity_id`, `was` and `wert` steers it, `…/umziehen` with `nach` takes it to
  another room with its list and place. `…/liste` is that room's one list, everybody's: `stelle`, `lieder` with `wer`;
  `POST` with `was` `dazu`, `danach`, `weg` or `schieben` (`id`, `um`, `lieder`) answers the list as it is then, 409 with
  a sentence why not. The stream's frame `laeuft` says that something changed; a screen that shows it asks every 3
  seconds besides.
  On the screen: the bar's last line and its sheet (`LaeuftBlatt.kt`), the known player for one room
  (`RaumActivity.kt`), and one notice of Android's per room, the same on every phone (`Raumboxen.kt`), Google's
  speakers too; put away it stays away until something new is laid on, and the speaker plays on. While a speaker plays,
  something new asks where: on this phone, beside it, or in a room.
- **The sleep timer** (owner 2026-12-27: „Warum sind die Schlaftimer und co nicht bei allem vorhanden?“) is there for all
  that plays: in minutes, or after this song or chapter. Here `Schlafuhr.kt` keeps it; on a speaker Homes does, so the
  phone may sleep: `schlaf` with minutes (0: off), `schlafbis` with the second it ends at; `schlaf` in the reply is
  the seconds left, -1 for the end of a song or chapter. „Als Nächstes“ on a speaker is its room's list.
- **The party for guests** (owner 2026-12-27, homes#616): below the speakers, only where `/napi/kann` names `party` in
  `mehr` (an admin's device). `GET /napi/hoeren/party` says `an`, `bis` (when it ends by itself, seconds; absent: never)
  and `link`, drawn as a QR code; `POST` with `an` opens it, or closes it and throws every guest out. At home only.
- **The pairing ends**: the record, the sound and the jobs go.
