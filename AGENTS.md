# homes-android — notes for coding agents

This project follows the household's Blaupause, https://github.com/mdopp/blaupause (`regeln/`):
security, look, documentation, size, working with the owner, review. A rule is changed there, not here.

Everything a coding agent (Claude Code, pi, anyone else) needs to change the
Homes app: what it is and is not, the rules, the code gates, build, test and
release, and the traps. Humans start at the [README](README.md). The seam
with the server is [`docs/CONTRACT.md`](docs/CONTRACT.md), the look is
[`docs/DESIGN.md`](docs/DESIGN.md).

## What the app is

This repo is the **Homes app**: native Kotlin home-screen widgets, the
pairing with **Homes** (`https://www.<domain>`, repo `mdopp/homes`), the
family's surface of the box Laib runs, and on the app's start screen the
person's favorite devices (the owner's calls, 2026-11-02 and 2026-11-03: the
widgets are one device per widget; the energy widget went on 2026-11-28
(„nur als Link zur Anzeige“: the start screen's „Energie“ tile opens Homes'
Energie page, `ui/EnergieKachel.kt`), the tools Dokumente and Notizen on
2026-11-27 („Kann ganz weg“) and with them the tool widget on 2026-11-28
(„Ein leeres Widget kann weg.“); nothing old is kept for
a phone that had them (owner 2026-11-28: „Alles alte kann weg. Keine
Rückwärtskompatibilität notwendig.“); no Box widgets; every confirmation is the one dialog,
`widget/ActionDialog.kt`). It is a widget client (laib ADR 0022):
no web shell, no messages, no approvals, no diagnostics of its own — its one
diagnostic is what the Werkstatt asks it to measure, with its person's yes
each time (below) —, and for the widgets no network while the screen is off. The widgets stay live through one
`specialUse` foreground service (`realtime/LiveService.kt`) that holds the
stream only while the screen is on. The one thing beyond the widgets is
Daten sichern (#194, laib ADR 0029; renamed 2026-11-03): it picks up the phone's WhatsApp
and Signal backups and uploads them through Homes, age-encrypted on the phone for the
person's archive (archiv#64: Homes relays only bytes it cannot read), and, each behind its own switch
and permission, mirrors the contacts and sends the call log age-encrypted
(no SMS: Play Protect blocks an app from outside the Play Store that reads them). And Hochladen (the owner's call, 2026-11-04): songs and
albums shared „Zur Musik hinzufügen“ and Google Takeout ZIPs for the
Standortverlauf go up in a job of their own, also with the screen off.
And Einkauf (the owner's order, 2026-12-24): the shopping list, there without a net.
Since then („Alles auf dem Handy. Alles Android.“, 2026-12-26) the family's
pages move into the app one after the other: Hören, Sehen, Kontakte, Notizen,
Dokumente, Energie, Für dich, the guest's start page.
The seam with Homes is `docs/CONTRACT.md`.

These rules apply to every session, human or agent.

## The look and the first day

**Before you draw a page.** Two records of mdopp/gestaltung hold for every
page, ask for them before you draw one: ADR 0002, the page patterns, and
ADR 0003, every page works for somebody who sees it for the first time
(owner, 2026-12-27: „Core der Entwicklung“, and a visual change „nicht
kompliziert sondern wirklich gleichzeitig ansprechender und
selbsterklärender“). In short: one way in, one step at a time in „Für
dich“; a permission where it is first needed; an empty part says the first
step and has its button; no gesture is the only way; nobody sees a door
that is locked for them; an explanation that helps stays. A new or
changed page brings a test and a picture of its first day (new account,
nothing in it, no permission), a visual change before and after, and no
more elements than before.

## Homes is the contract

- The app calls only what Homes serves. Every call is data in `data/Napi.kt`
  (method, path, query, body fields, reply keys), `data/NapiRequest.kt` alone
  builds requests from it, and `NapiContractTest` holds it to a copy of Homes'
  handlers, file and line. A call the app needs that Homes lacks is a Homes
  issue first, never a guess here.
- One set of names: package `cloud.dopp.homes`, scheme `cloud.dopp.homes://`,
  token prefix `homes_device_`. `NamesTest` fails on any older name.
- Haus was renamed Homes (the owner's call, 2026-11-03, laib#1021): a new
  package, so a new app; phones install Homes, pair again and place the
  widgets again. What the server keeps as stored data keeps its old name:
  the iCalendar properties `X-HAUS-KALENDER` and `X-HAUS-ART` of the shared
  calendars. „Haus“ stays where it is the ordinary word: the energy flow's
  „Haus“ (the building), „Haus-Energie“, Haushalt. The household's shared contacts and calendars
  are „Haushalts-Kontakte“ and „Haushalts-Kalender“ (the owner's call,
  2026-11-05), and asking for a module is an „Anfrage“, not a „Wunsch“.
- Messages to people go through their chat channel (laib ADR 0022 §3), not the
  app. Six notifications, and only these beside the player's
  media notification, Android's own (owner 2026-12-24, docs/CONTRACT.md (x)): that the box is down, for an admin, once per outage (owner 2026-12-22,
  `verbindung/BoxWeg.kt`, channel `box`; it adds no job, alarm, service or request of its own: the contacts the app
  has anyway are the signs of life, docs/CONTRACT.md (u)), and five more: the Werkstatt's measurement — its
  question and what came of it (owner 2026-12-03, homes ADR 0006; channel
  `messung`, `messen/MessungFrage.kt`) —, the live service's quiet one, which says
  what matters now (owner 2026-12-07, 2026-12-10, `zeile/`, docs/CONTRACT.md (r)), the badge's
  beside it, only while something waits for an admin (channel `wartet`),
  the Hochladen job's while it uploads and for what came of it, and „Teilen
  per Berührung“'s question „Ein Telefon möchte etwas von dir. Was teilen?“
  when another phone reads this one (owner approved 2026-11-28; at most every
  30 s, `teilen/Teilen.kt`; for a touch's „Kontakt austauschen“ only when
  „Was teilen?“ could not be opened, then on channel `teilen-frage`, no
  timeout, until answered or the session is over). Three
  foreground services, and only these: the live widgets' (`specialUse`),
  always there while wanted, WorkManager's for the Hochladen job
  (`dataSync`), only while it uploads, and the player's (`mediaPlayback`,
  `hoeren/player/HoerenDienst.kt`), only while something plays (owner
  2026-12-24: „Den Player mit allen vier Teilen bitte direkt.“). Why the second: the owner decided on
  2026-11-04 that a large upload keeps going with the screen off, with its
  own notification; Android 15 allows `dataSync` six hours a day, and when
  they run out the job says in German that it goes on later — never a
  silent stop. Do not add a fourth, a poll (widget update periods stay 0), an
  alarm, a wakelock or a rescue worker. Beside them, and not one of them, one
  bound service that is no foreground service (owner approved 2026-11-27):
  „WLAN anbieten“'s host-card-emulation service
  (`ausloeser/WlanAnbietenDienst.kt`), which only Android's NFC stack binds
  (`BIND_NFC_SERVICE`), for the NDEF application's AID alone, with the
  phone unlocked (`@xml/apduservice`). It listens whenever the phone is
  unlocked (owner approved 2026-11-28) but answers only after an explicit
  choice: the WLAN offer while its screen is in front, or „Teilen per
  Berührung“'s [NFC] once, for at most two minutes, while „Was teilen?“ is in front —
  or, with „Bei Berührung Kontakt austauschen“ on (owner 2026-11-28, on by default), the link of the
  session a touch just started, once, within two minutes, with the screen on; else 6A82, and a reader asking
  then only makes it post that question. Recovery after a killed process rests
  on the battery-optimization exemption the person grants. `ManifestTest`
  holds this; `e2e/` proves it on emulators (`.github/workflows/live-e2e.yml`).
- Four jobs, and only these. The player's download (owner 2026-12-24,
  `hoeren/player/Laden.kt`, docs/CONTRACT.md (x)): what the person tapped or
  began, on any net; the newest episode of a podcast whose switch is on, looked
  for four times a day, on an unmetered net only. It never goes foreground and
  posts nothing. The backup pick-up (the owner's call in #194):
  `sicherung/SicherungWorker.kt`, a WorkManager worker — daily on an unmetered
  network while charging, and once on „Jetzt sichern“. It never goes
  foreground, posts nothing, reads the granted folders only (storage access
  framework, no storage permission; the one writer is a restore on a new
  phone, `sicherung/SafZiel.kt`, run from its screen, not from this job) and, with their switches on, the
  contacts, SMS and call log (read permissions; the one write is Kontakt prüfen lassen's, owner
  2026-11-07: before the contacts go up, the corrections the person accepted on Homes' review of
  their own contacts are written into those phone contacts, `sicherung/HandyKorrektur.kt`, data rows
  only, never without such a correction — and, outside the job, on „Was teilen?“'s „In meine
  Kontakte“ tap the one answer just taken, `teilen/Ankunft.kt`, owner feedback 2026-11-28 — and, also outside the
  job and independent of its switch, every correction taken on Homes as soon as the app runs with the screen on,
  `sicherung/KorrekturJetzt.kt`, field bug 2026-11-29: the same run and writer on the app's front, the stream's
  opening and its `korrektur` frame, no job of its own; before it writes, the contact's card goes to Homes first and only what
  Homes still finds right is written (owner 2026-12-01), and the stream's `karte` frame sends one contact's card on its own; without the contacts' permission the one „Jetzt“ line
  „Homes darf deine Kontakte noch nicht ändern – Antippen zum Erlauben“), and is the one caller
  that does not pass `ScreenGate`. Without a granted folder or a switch on it
  makes no request. And Hochladen (the owner's call, 2026-11-04,
  `hochladen/Hochladen.kt`): the files shared to it, copied into the app's
  own storage first, uploaded one after the other — a song or a ZIP to
  `POST /napi/musik` in one streamed request, a Takeout ZIP to the
  Standortverlauf's import in resumable pieces — in the foreground while it
  runs, its notification saying how far it got and what came of each. A
  stop (no network, the six hours used up) is said and retried; the app's
  screen starts it again. `ManifestTest` holds each job to its one file. And Einkauf
  (the owner's order of 2026-12-24: the list in the shop, where the net is often bad;
  `einkauf/Nachtrag.kt`): the changes made to the shopping list that Homes does not have yet, sent
  in order once there is a network, also after a kill or a reboot — enqueued only while one waits,
  never on a clock, silent, never foreground. Do not add a fifth job, and do not reuse one for something else.
- Auslöser (the owner's request, 2026-11-26; homes ADR 0004 §1;
  docs/CONTRACT.md (k)): the phone as a trigger for Home Assistant's
  automations, without HA's companion app. A touched NFC tag opens
  `ausloeser/TagActivity` (`NDEF_DISCOVERED`: the box's own address and HA's
  app's — the app's own scheme is no tag since 2026-11-28; the box's address opened as a link, an App Link
  for the build's `homesHost` placeholder, acts only on „Auslösen“ — unless Android's NFC service sent
  that VIEW, as Android 12+ does for a touched tag's web address: then it is a touch; a blank tag touched
  anywhere opens the new-tag form through `ausloeser/LeerTagActivity`, TECH_DISCOVERED), which reports it once, says one line and closes („Benennen“ for
  an unknown one); Mehr → Auslöser lists HA's tags, writes a new one, and
  names, renames or removes one (§2: the name lives in HA only, the id is
  never shown, a rename never rewrites the tag). **„Ladestation melden“ is a second
  exception to „no network while the screen is off“, the owner's
  yes of 2026-11-26 (ADR 0004):** behind its switch, off by default, the
  live service (`realtime/LiveService.kt`) holds a receiver for the charger
  while it runs (`ausloeser/Ladestation.kt`) and sends the one request also
  with the screen off. It adds no foreground service, job, worker, alarm or
  wakelock, and no manifest receiver; `ManifestTest` and `ScreenGateTest`
  hold it to that. If the owner says no, the switch and that receiver go,
  and the tags stay.
- WLAN-Tag (the owner, 2026-11-27: „Ja WLAN schreiben“): Mehr → Auslöser →
  „+ WLAN-Tag beschreiben“ writes one NDEF record `application/vnd.wfa.wsc`
  (a Wi-Fi Simple Configuration credential, `ausloeser/WlanTag.kt`, built
  byte by byte) onto a tag, which Android's own NFC service then offers to
  join. **The password never leaves the phone:** no call to Homes, not
  stored, not logged, not in the screen's saved state, cleared when the form
  closes (`WlanTagTest`). No `/napi` and no manifest filter for it. A
  written tag held to the Auslöser screen shows what is on it first
  (`TagInhalt`, a WLAN's password behind „zeigen“, held only while the card
  is open), and nothing that holds something is written over without „Der
  Inhalt geht verloren.“ (`TagSchreiber.darf`, `TagInhaltTest`). A card with
  data of its own (an access, bank or transit card) is never written or
  formatted (owner 2026-11-28; `TagBefund`, `TagLeser`, `TagKarteTest`):
  blank is decided only after an actual read; what reads without keys is
  shown on the screen only (MIFARE Classic with the four public default keys
  alone, ISO-DEP by application name, never a record or the card number),
  never stored, sent or logged — no UID in a log. „WLAN
  anbieten“ (from the form's „Anbieten statt schreiben“, or a read WLAN tag's
  card after „Ins Telefon übernehmen“): the phone answers another phone as a
  read-only Type 4 Tag with that one record (`Typ4Tag`, `WlanAnbietenTest`)
  — only while `WlanAnbietenActivity` is in front, at most two minutes from
  its start, then it stops by itself and says so; the credential is held in
  memory only (`WlanAngebot`) and forgotten when the offer ends. „Ins Telefon
  übernehmen“ hands it to Android's own WLAN settings; Homes keeps a WLAN
  only when the person keeps the tag („Im Telefon behalten“, encrypted).
- Teilen per Berührung (owner approved 2026-11-28: „Ja, aber auch Karten die
  ich ausgelesen habe“): a phone held to this one, with nothing armed, gets
  nothing, and this one posts the question whose tap opens „Kontakt
  austauschen“. Since the owner's feedback of 2026-11-28 there is no list
  „Teilen“ any more: „Kontakt austauschen“ is the one entry (the start
  screen's tile, opening „Was teilen?“ at once); the card is edited only
  under „Dieses Telefon“ → „Meine Visitenkarte“ („Was teilen?“ links there
  when a field is empty); the guest Wi-Fi is set up and handed out under
  „Dieses Telefon“ → „Gast-WLAN“ ([NFC] on „WLAN anbieten“'s screen, [QR]
  full-screen at full brightness, `WIFI:`); the tags kept on this phone
  („Im Telefon behalten“ on the Tag-Inhalt card, NDEF tags only — a card
  with data of its own „kann ein Telefon nicht nachspielen“) are handed out
  under Auslöser → „Weitergeben“ (`teilen/Weitergabe.kt`, the same [NFC]
  and [QR]; QR off, with the reason, for a tag without one); and
  „Kontaktdaten eintragen lassen“ is on Homes' Kontakte page, beside „Daten
  prüfen lassen“, and goes out from the phone (owner 2026-11-28: „einfach vom
  Telefon aus dieses Formular zu verschicken“; docs/CONTRACT.md (m)) by
  „Link schicken“ on „Was teilen?“ and the launcher's last shortcut
  „Kontaktdaten erfragen“ (`teilen/LinkSchicken.kt`, its trampoline
  `teilen/LinkSchickenActivity.kt`, which asks „Neue Person“ or „Bestehender
  Kontakt“ first, owner field test 2026-11-29): Homes' one-time link in Android's share
  sheet, a picked app heard by a receiver registered only while the sheet is
  open. A contact one has is asked by „Kontakt fragen“ on „Was teilen?“ and
  the shortcut's „Bestehender Kontakt“: Android's contact picker, then Daten
  erfragen (`fragen/`, docs/CONTRACT.md (l)). „Kontakt austauschen“ (owner approved
  2026-11-28; docs/CONTRACT.md (n)): a session on Homes whose link the other
  phone opens — by [NFC], [QR] or a touch while nothing is armed and „Bei
  Berührung Kontakt austauschen“ is on (the link alone shows only the first
  name) — and „Was teilen?“ (`teilen/AustauschActivity.kt`; after a touch
  opened at once, on the touch, from the screen of the app in front
  (`teilen/Vorne.kt`) or else from the HCE service while Android's NFC stack
  has it bound — an allowed background start, as that binding carries
  `BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS` (AOSP `HostEmulationManager`; field
  failure 2026-11-28: the notification alone was not seen); it says „Homes
  macht den Link …“ until the session is there; refused, or not in front
  within 1.5 s: its notification) releases
  exactly the switched fields of the card, the guest Wi-Fi, the form; the
  page follows. Released, it shows one line per state and, once the guest
  sent, a card with one tap „In meine Kontakte“ (owner feedback 2026-11-28). The card, the guest Wi-Fi and the kept tags are
  encrypted with a Keystore AES-GCM key (`teilen/Tresor.kt`, not
  EncryptedSharedPreferences), on this phone only: never sent, backed up or
  logged (`TeilenTest`).
- Standortverlauf (the owner's call, 2026-11-02; docs/CONTRACT.md (f)):
  behind its own switch and the background-location permission,
  Android's own LocationManager delivers by PendingIntent to
  `standort/StandortEmpfaenger`, which stores the points and sends a
  batch to Homes while that delivery has the phone awake. It is no job,
  service, alarm or wakelock; keep it that way (`ManifestTest`). The
  decisions — rate per mode and situation, resting told from the fixes,
  when a batch goes — live in `standort/Plan.kt` and `standort/Ruhe.kt`,
  plain and unit-tested.

- Das Telefon misst für die Werkstatt (the owner, 2026-12-03: „Baue es, aber
  nicht nur auf die Box, sondern auch das Internet.“; homes ADR 0006, laib ADR
  0022 amendment 2026-12-03; docs/CONTRACT.md (o)): a `messung` frame, the
  stream's opening or the app's front fetch what the Werkstatt asked this phone
  for; its person is asked on the app's screen (or by the `messung`
  notification) „Die Werkstatt möchte vom Telefon aus prüfen: …“ — Erlauben,
  „Für 10 Minuten alle Messungen erlauben“ (kept on this phone only), Ablehnen,
  Später. Only her yes measures, one kind of a fixed list (ping, tcp, dns,
  mdns, http, ipp, netinfo) at one target, checked again on the phone
  (`messen/Ziel.kt`), at most 30 in 10 minutes, at most 20 s; what leaves the
  phone is the result and nothing else, a page's body only from the house. No
  service, job, alarm, poll or permission of its own: threads while the app's
  process runs, with the screen on.

## Das Homes-Konto

- The owner's call, 2026-11-03 (#206): the household's shared contacts,
  calendars and reminders live in a real Android account „Homes“
  (AccountManager, two sync adapters for ContactsContract and
  CalendarContract), so the dialer, WhatsApp, mail and the calendar app use
  them. „Erinnerungen gehören in den normalen Kalender, nicht in ein
  Widget.“ Source: Homes' `/napi/gemeinsam/…` (vCard, iCalendar), with the
  device token. `konto/` holds it.
- Writable since the owner's call of 2026-11-05 (read only before): the
  calendar and contacts apps offer its calendars and address book; what is
  made, changed or deleted there is sent back first in each sync
  (`PUT|DELETE /napi/gemeinsam/…`, a delete into Homes' Papierkorb), Homes'
  version wins a conflict and the screen says so. Subscriptions and
  „Erinnerungen“ stay read only; a single changed instance of a series is
  not sent yet. The sync adapter's own writes go into the account's own
  entries only. Android's SyncManager runs the adapters (the switch,
  „Jetzt abgleichen“, hourly, and a `gemeinsam` frame of the open live
  stream, #209); the app adds no job, alarm or worker for them. `ManifestTest` holds this.
  Beside the account's own entries, one other writer of contacts exists:
  Kontakt prüfen lassen's (owner 2026-11-07, `sicherung/HandyKorrektur.kt`),
  which writes the person's own contact only by a correction they accepted
  on Homes, as the app and not as a sync adapter; `ManifestTest` holds it to
  data rows and to the backup run — and to „Was teilen?“'s „In meine
  Kontakte“ (owner feedback 2026-11-28: the guest's answer, on that one tap) and to `sicherung/KorrekturJetzt.kt`
  (field bug 2026-11-29: a taken correction is written without Daten sichern, while the app runs). Since 2026-11-09 („App erweitern“) Homes
  sends its own changes the same way: a name its Immich person got, and a
  new contact (`uid` `""`), the one case it makes a raw contact (never
  changes or deletes one).
- The other direction stays: a person's own contacts go phone → archive
  („Kontakte übertragen“), and the Homes account's never do
  (`HomesKontoAusschlussTest`, `e2e` step 8).

## No Google Play services

- The owner's decision, 2026-11-02 („ohne Google“): no
  `com.google.android.gms` or Firebase library, class or permission — not
  for location, not for anything. Use the platform (LocationManager,
  SensorManager). `ManifestTest.noGooglePlayServices` fails if one
  comes back.

## The icon

- `art/icon.svg` is the one master (owner, 2026-11-02: the terminal prompt
  inside a house drawn as a green line, `#3ddc84` on `#0c120e`). Every PNG — launcher,
  adaptive foreground and monochrome, notification, store — is rendered from
  it by `scripts/icons` (`npm ci && node icons.mjs`), never drawn or resized
  by hand. mdopp/homes carries the same master for the web app's icons.

## Code gates

The owner's call, 2026-11-03: the code stays as clean as it can be, and a
PR proves it. CI runs these on every PR (`.github/workflows/android-build.yml`);
each one fails on a new finding, and each has a baseline of what was there
before the gate, so the old findings pass while nothing new joins them.

- **Android Lint** (`./gradlew :app:lintDebug`): the default checks, every
  warning an error, plus `UnusedResources` and `UnusedIds`. Checks that turn
  red with the calendar instead of the code (a newer library or SDK) are off,
  in `app/build.gradle`. Baseline: `app/lint-baseline.xml`.
- **detekt** (`sh scripts/detekt-ratchet.sh`): detekt's defaults with
  `config/detekt.yml` — unused imports, private members, classes, properties
  and parameters; `LongMethod` 60, `CyclomaticComplexMethod` 15, `LargeClass`
  600, `LongParameterList`, `NestedBlockDepth`, `ComplexCondition`; a string
  literal three times; swallowed and too generic exceptions. Complexity and
  exceptions are judged in production code only. Baseline:
  `app/detekt-baseline.xml`.
- **Dead public code** (`python3 scripts/deadcode.py`): a non-private
  top-level declaration, or member of a top-level `object`, that no other
  file — Kotlin, XML, manifest, e2e, workflows — names. Nothing names it:
  delete it; only its own file does: make it private. Baseline:
  `scripts/deadcode-baseline.txt`.
- **Everything once** (`python3 scripts/einmal.py`; owner 2026-12-27: „Wir
  sollten alles auf Duplikate prüfen und immer die selben Controls nutzen. Es
  gilt immer: single source of truth“). Before you build a control, a list or a
  word, look for the one that is there and use it: a question is a sheet from
  below (`widget/Frage.kt`), a search field `res/layout/such_feld.xml`, a word
  several places share stands in `res/values/worte_strings.xml`. The check
  fails on an AlertDialog, a second search field, a text under two names and
  60 equal tokens of Kotlin in two places. Two screens that show the same
  thing (the speakers, a list) use the same code; the check cannot see that a
  copy was written differently, you can. It also fails on what strays from the
  page patterns (owner 2026-12-28: „Baue solche Design Tests“): a tab that opens
  a page (`ui/Reiter.kt`), a sheet not made by `ui/UntenBlatt.kt` or scrolling in
  a plain ScrollView, a page without the shared head, a text size or corner of
  its own. `ReiterTest` tries tabs and a sheet by hand.
  Baseline: `scripts/einmal-baseline.txt`.
- **Line caps** (`sh scripts/loc.sh`): each package's production lines
  under its cap, set at its size on 2026-11-03 plus 5 %; tests are counted,
  not capped. Raising a cap is the owner's call, in the same PR, with its
  reason next to the number; a new package needs its own line.
- **Colours** (`python3 scripts/farben.py`): the app's colours are
  mdopp/gestaltung's tokens (its ADR 0001) at the tag in
  `scripts/gestaltung-ref`, the one Homes pins. `--write` generates
  `res/values/gestaltung.xml` (dark) and `res/values-notnight-v29/` (light);
  the check fails when they differ from that tag's `tokens.css`, when Homes
  pins another tag, or on a colour literal in `app/src/main` outside them and
  `scripts/farben-erlaubt.txt` (content, with its reason). A colour the app
  lacks becomes a gestaltung token first. `docs/DESIGN.md` has the mapping.

**The ratchet.** A baseline only shrinks. A fixed finding fails the gate
too, until its entry leaves the baseline in the same PR: lint reports it as
`LintBaselineFixed` (delete the entry, or `./gradlew :app:updateLintBaseline`),
the detekt script has already written the shrunk file (commit it), the
dead-code script names the line to delete. Never regenerate a baseline to
let a new finding in; fix it, or, where the rule is wrong for this code, say
why in a `@Suppress` beside it.


## Commits

- **Conventional Commits**: `type(scope): subject` — `feat`/`fix`/`refactor`/
  `chore`/`docs`/`test`. Scope mirrors the area: `feat(widget):`,
  `feat(pairing):`, `chore(ci):`, `docs:`.
- **No parentheses in the subject** beyond the conventional `(scope)`.
- In KDoc, never write `/*` (for example in a path glob): Kotlin nests block
  comments and the file stops compiling.

## Never commit secrets

- **NEVER** commit signing keystores or Play credentials (`*.jks`, `*.keystore`,
  `*.keystore.base64`, `local.properties`, any Play service-account JSON). They
  stay local and reach CI as **secrets** (`ANDROID_KEYSTORE_BASE64`,
  `ANDROID_KEYSTORE_PASSWORD`; key alias `haus`).
- A new package id is a new app: its signing key is the owner's decision
  (laib#30). Debug and CI builds need no key.

## Releases

- Play release = a **signed AAB** uploaded via **Play Console**, human-gated.
- The debug build in CI only proves the project compiles and its tests pass.

## Verify

- There is no local Android SDK here: **CI is the proof** for build, unit
  tests (Robolectric) and the code gates.
- A feature is verified on a **device or emulator** (install the APK, pair,
  place the widgets, watch them update while the screen is on). If you cannot
  run one, say so — a green build is not a verified feature.

## Layout

```
app/src/main/java/cloud/dopp/homes/
  data/        every call to Homes: Napi.kt (the calls as data), NapiRequest.kt,
               pairing, token and server store, ScreenGate
  widget/      the device widget, the one ActionDialog,
               publishing the shortcuts, and the widget picker
  ui/          the app's screens: start (favourites, LevelSheet), share,
               Daten sichern, Zurückholen, Standortverlauf, Homes-Konto
  realtime/    LiveService, the live widgets' foreground service, and the stream protocol
  verbindung/  the one answer about the line to Homes (live, paused, box not
               reachable, no network, not paired) for notification, start, widgets; BoxWeg: an admin's phone says once
               that the box is down (docs/CONTRACT.md (u))
  sicherung/   the backup job (SicherungWorker), restore, age (Age.ab: encrypted from any offset), SMS/vCard
  standort/    location recording (Plan, Ruhe, Puffer) and the history import
  konto/       the Homes account: two sync adapters, vCard and iCal readers
  kann/        what the box can do (/napi/kann, homes ADR 0001): kept, read, „Hier anfordern“
  teilen/      „Kontakt austauschen“ („Was teilen?“, the arrival card), Meine Visitenkarte, Gast-WLAN,
               the kept tags (Auslöser's „Weitergeben“), the Keystore Tresor that keeps them, and
               „Link schicken“ / the last shortcut „Kontaktdaten erfragen“ (Homes' form by the share sheet)
  laufwerk/    „Meine Dateien zu Hause“ (owner 2026-12-22; docs/CONTRACT.md (t)): the box's network drive in Android's file
               picker — the documents provider, off in the manifest until the switch on „Dieses Telefon“; SMB 3.1.1,
               encrypted, straight to the box, at home or over the VPN; Android 8 and later
  einkauf/     „Einkauf“ (owner 2026-12-24; docs/CONTRACT.md (v)): the household's list and the person's own, kept on the
               phone, each change shown at once and queued until Homes has it (EinkaufStore, Nachtrag with the third job)
  hoeren/      „Hören & Sehen“ (owner 2026-12-24; docs/CONTRACT.md (w)): its rows, and Musik and Gesehen & Gehört as the
               app's own screens on one base (Blatt: the last answer at once, the new one behind it)
  hoeren/player/ „Podcasts und Hörbücher“ (owner 2026-12-24; docs/CONTRACT.md (x)): the list, the player (media3) and its
               service, the feeds read by the phone, the sound kept here
  hochladen/   the Hochladen job (WorkManager, dataSync while it uploads): music, Takeout ZIPs
  archiv/      Share → „Ins Archiv“: a Facebook or LinkedIn export told by its structure, its one
               file age-encrypted to the person's archive and uploaded while the share's dialog is open
  ausloeser/   the phone as a trigger for HA (homes ADR 0004): the touched tag's activity, Mehr → Auslöser
               (HA's tags, writing a new one), „Ladestation melden“'s receiver, the client
  fragen/      Daten erfragen: a contact's vCard (Share → „Daten erfragen (Homes)“, or the contact picker of
               „Kontakt fragen“) read, looked for on Homes, the link that asks to check and complete sent by
               WhatsApp, SMS, e-mail or any app (docs/CONTRACT.md (l)); a share that is no contact
               (a link, an article) offered to „Merken“ or „An die Werkstatt“ instead (KeinKontakt, owner 2026-12-08)
  messen/      Das Telefon misst für die Werkstatt (homes ADR 0006): the question, the kinds and their
               check, a plain-socket HTTP/1.1 and IPP, the network as Android says it, the client
  auftraege/   Werkstatt (laib ADR 0038 §4; a card is an Auftrag): the Auftragsbrett on an admin's phone — the list and the card's chat
               (side by side from 600 dp), dictation into memory for the box's Whisper, pictures and SVG inline, any other file opened or shared on a tap,
               the S Pen sketch, Share → „An die Werkstatt“ (its sheet, a web page's package, the sending), the client; the Skills tab beside it (laib ADR
               0039 §6): Homes' list, the detail where a card opens, Bearbeiten and Ausprobieren as cards
               (docs/CONTRACT.md (p))
  seite/       Teilen → Homes (owner 2026-12-08): a shared web page read on the phone — an off-screen WebView with the
               phone's cookies, the app's own reader script (assets/seite_lesen.js), its pictures, a screenshot when the
               text will not come — because the box gets 403 where the phone gets through; no web shell, nothing shown
  einrichtung/ the person's modules and tasks (/napi/einrichtung): „Öffnen“, „Für dich“,
               the installed-apps report, the launcher's four shortcuts and their trampoline
  zeile/       the live notification says what matters now (/napi/jetzt: Homes' three ranked lines, „Alles ruhig“), the
               lock screen's line, and the badge's notification (docs/CONTRACT.md (r))
app/src/test/  JVM tests with Robolectric, including the preview renders
e2e/           emulator runs (.github/workflows/live-e2e.yml)
art/icon.svg   the one icon master; scripts/icons renders every PNG
config/        detekt.yml
scripts/       loc.sh, deadcode.py, einmal.py, detekt-ratchet.sh, farben.py, readme_langs.py, icons/
docs/          CONTRACT (the seam with Homes), DESIGN (the look), img/ (README pictures)
```

## Build, test, ship

- Plain Gradle: `./gradlew :app:assembleDebug`, `./gradlew
  :app:testDebugUnitTest`, `./gradlew :app:lintDebug`, `sh
  scripts/detekt-ratchet.sh`, `sh scripts/loc.sh`, `python3
  scripts/deadcode.py`, `python3 scripts/einmal.py`, `python3
  scripts/farben.py`.
- CI (`.github/workflows/android-build.yml`) builds and tests every pull
  request and runs the code gates. There is no local Android SDK in the
  Werkstatt: CI is the proof for build, tests and gates.
- Each merge to `main` publishes a signed APK as a pre-release
  `v<next patch>-dev.<run>`; the newest five are kept, none is marked
  latest. A `v*` tag builds a signed APK and AAB as that release, when the
  signing secrets are set. Every signed build takes `versionCode` from the
  workflow's run number, so each installs over the one before.
- The app says itself when there is a newer fixed release and installs it on
  a tap (`neu/`; the box asks GitHub, `/napi/kann`'s `app_version`);
  Obtainium follows the dev builds (README). Dev builds and
  releases carry the same key; a debug build has a different key and must
  be uninstalled first, then the app is paired again.
- README screenshots come from the Robolectric preview tests
  (`*PreviewTest.kt`, demo data only): they write PNGs to
  `app/build/widget-preview/` (and `$WIDGET_PREVIEW_DIR` when set). The
  README's copies are under `docs/img/`, WebP, a few hundred KB at most.
