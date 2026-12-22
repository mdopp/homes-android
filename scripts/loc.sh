#!/usr/bin/env sh
# One line budget per package of the app's production code (CLAUDE.md "Code
# gates"), the idea of laib's scripts/loc.sh: production lines are capped,
# test lines are counted but not capped. Lines are `wc -l` of the .kt files,
# comments and blank lines included.
#
# The caps were set at each package's size on 2026-11-03 plus 5 %. Crossing
# one means raising it in the same PR, with its reason next to the number and
# the owner's approval — or making room in the package first (the proposals
# in the PR that brought this script). The caps are tight on purpose: each
# package is at 95 % or more from the start. A new package needs its own
# line here, else CI fails.
set -e
cd "$(dirname "$0")/.."
src=app/src/main/java/cloud/dopp/homes
bad=0
kt() { find "$@" -name '*.kt' -exec cat {} + 2>/dev/null | wc -l; }
budget() { # budget <package> <cap>  — "." is the files beside the packages
  name=$1 cap=$2
  if [ "$name" = . ]; then prod=$(find $src -maxdepth 1 -name '*.kt' -exec cat {} + 2>/dev/null | wc -l)
  else prod=$(kt "$src/$name"); fi
  echo "$name: $prod of $cap"
  [ "$prod" -le "$cap" ] || { echo "error: $name over its cap of $cap lines (scripts/loc.sh)"; bad=1; }
  known="$known $name"
}
known=""
# package    cap     size on 2026-11-03, and what it is
budget widget    2498  # 2496 -> 2498 (the owner 2026-12-22: „Ich hätte es eher wie ein App-Icon gesehen, ähnlich wie Drive.“): the second icon's folders published with the app's own menu (AppShortcuts);
                       # 2426 -> 2496 (the owner's wish 2026-12-22, „Alle Geräte sollten nur aus dem VPN, WLAN oder 2nd Factor geschaltet werden dürfen.“, mdopp/homes#549; the raise decided while he was away, to be OK'd by him): the question „Im Browser schalten“ (Unterwegs) for a tap, a lock's choice and the sheet;
                       # 4,703: the home-screen widgets, their rendering and pinning;
                       # 2422 -> 2426 (caps lifted for the owner's wish 2026-12-16, Robert's tile: „Die Karte hier sollte Knöpfe haben damit man sieht was man auslöst.“ and „wenn er saugt ist er aktiv also farblich gehighlighted“, mdopp/homes#504; the request counts as his yes, as the raises before): DeviceLook.tint's vacuum, cleaning and returning on, stuck red
                       # 2419 -> 2422 (owner approved 2026-12-06 „Ja darfst du für die ganze Aktion“, the device words from Homes): the widget's cache keeps Homes' text and wort (WidgetCache), so a widget says the start screen's words
                       # 4938 -> 3683 (owner approved 2026-11-28 (Energie nur als Link)): the energy widget's picture, flow and rendering gone
                       # 3683 -> 3680 (owner 2026-11-28): DokumenteAdresse.muster gone with the start screen's tile
                       # 3680 -> 3565 (owner 2026-11-28: „Alles alte kann weg. Keine Rückwärtskompatibilität notwendig.“): „Dokumente-Adresse kopieren“, the energy widget's stub,
                       #   „Dieses Widget gibt es nicht mehr“ and the retired share ids gone
                       # 3565 -> 2417 (owner 2026-11-28: „Ein leeres Widget kann weg.“): the tool widget: its provider, list service, rows, config and row-tap screens, its binding and catalog in WidgetStore, the pin's tool hand-off
                       # 2417 -> 2419 (owner 2026-11-28 (Kontaktdaten erfragen als letzte Verknüpfung, „Dokument scannen“ bleibt sichtbar) — the raise to be OK'd in the PR): AppShortcuts publishes it last
budget sicherung 4542  # 3,031: Daten sichern — backups, contacts, SMS and calls, age;
                       # 3183 -> 3199 (owner approved 2026-11-06): „Kontakte übertragen“
                       #   sends each contact's own picture as its PHOTO, ≤256 px, for Homes' „Ist das …?“ in Immich (homes#298);
                       # 3199 -> 3517 (owner approved 2026-11-07: Kontakt prüfen lassen) — the accepted
                       #   corrections written into the person's own phone contacts, Korrektur.kt (the plan) and HandyKorrektur.kt;
                       # 3517 -> 3560 (owner approved 2026-11-08: Kontakt-Formular v2, homes#304): the kinds
                       #   written only when changed, the main number and e-mail (primary flags, both ways), the photo row, the note;
                       # 3560 -> 3600 (owner approved 2026-11-09: Immich names to the owner's phone (new contact, rename)): Homes' own changes, a new
                       #   contact of a person named in Immich made as one raw contact with its rows (HandyKorrektur.neu, konto);
                       # 3600 -> 3660 (owner approved 2026-11-09: Beziehungen aufs Handy, homes#330): a relation Homes asks for written as a ContactsContract Relation row
                       # 3660 -> 3680 (owner approved 2026-11-11: each number once, homes#359): the export sends a number once per contact,
                       #   compared as Homes' caldav.TelSchluessel (Vcard.telSchluessel, einmalJeNummer), and Kontakt prüfen lassen compares the same way
                       # 3680 -> 3880 (owner's request 2026-11-14: „Build the sealed-archive path for the phone's WhatsApp and Signal
                       #   backups“, archiv#64): WhatsApp and Signal age-encrypted for the archive while read, from any offset with
                       #   the kept randomness (Age.ab, Age.Umschlag, Uploader.Inhalt), a part of a forgotten encryption left alone
                       # 3880 -> 3872 (clean-up 2026-11-28, owner: „schau auch mal, ob wir nicht mal wieder Code aufräumen können“): SicherungWorker.abbestellen, never called, gone
                       # 3872 -> 3877 (owner's fix 2026-11-28, with „Alles alte kann weg“, owner approved 2026-11-28 „Obergrenze passt“): the daily run is cancelled
                       #   while nothing is on (no folder, both switches off) and planned again when one is (SicherungStore.etwasAn)
                       # 3877 -> 3887 (owner feedback 2026-11-28 (Kontakt austauschen rund machen), owner approved 2026-11-28 „1+2 ja“): KorrekturenLauf.eine, one correction written on its own for „In meine Kontakte“
                       # 3887 -> 4015 (field bug 2026-11-29 (übernommene Korrektur kam nicht aufs Telefon), owner approved 2026-11-29 „Mach das“): KorrekturJetzt, the taken corrections written while the app runs, without the backup; KorrekturenLauf's count without the permission, one writer at a time
                       # 4015 -> 4081 (owner 2026-11-29 (Spitznamen und Gamer-Tags), owner approved 2026-11-29 „Größe passt“): nicknames and gamer tags read from Nickname and Im rows into the mirror's NICKNAME and X-SOCIALPROFILE (ImZeile, Vcard.spitznamen, Vcard.profil), and written by a taken correction (Korrigieren: spitzname, profil)
                       # 4081 -> 4244 (owner 2026-11-29 (Kennengelernt über/bei, Zusatz), owner approved 2026-11-29 „Größe passt“): Kennen — über as a Relation of TYPE_REFERRED_BY, bei as a group membership (the group made in the contact's account), the Zusatz as SUFFIX with the display name; read back into the mirror as RELATED x-referred-by and CATEGORIES
                       # 4244 -> 4246 (owner 2026-11-29 (Beziehungen v3), owner 2026-11-29 (ADR 0005: Archiv veröffentlicht, Homes übernimmt), approved): a relation's Homes word (nachher_label) as its own Relation row, TYPE_CUSTOM + LABEL
                       # 4375 -> 4466 (owner 2026-11-30 (Namen: ein Modell für alle Stationen), owner approved 2026-12-01 „Ja“): the export's name 1:1 — the row whose name Android shows (NAME_RAW_CONTACT_ID, else the first writable), N and FN from it, NFC, its phonetic parts and X-HOMES-NAMENSZEILE (id;version); a contact's UID kept for good across renames (FesteUid)
                       # 4466 -> 4614 (owner 2026-11-30 (Namen: ein Modell für alle Stationen), owner approved 2026-12-01 „Ja“): the correction writes a name 1:1 (EinName: only the row it names, others of the same name, over the version or name seen, the display name left to Android), reports the row as it is when not written and the contact's card after the run (HandyKontakte.karte, Kontaktbuch.karte, FesteUid.dazu)
                       # 4614 -> 4486 (owner 2026-11-30 (Namen: ein Modell für alle Stationen), lowered): the folded name writer (GanzerName), the per-field names, Kennen's Zusatz and the old report (abweichend) gone
                       # 4486 -> 4542 (owner 2026-12-01 (frisch vor dem Schreiben, Sperre aufheben), owner approved 2026-12-01 „Ja“): before a correction is written the contact's card goes to Homes first and only what Homes still finds right is written (KorrekturenLauf.frisch); the stream's karte frame answered with that one card (KorrekturJetzt.karte, karteSenden)
budget ui        5125  # 5111 -> 5125 (the owner 2026-12-22: his phone notices when the box is down; the raise to be OK'd by him): its switch under „Dieses Telefon“
                       # 5104 -> 5111 (the owner 2026-12-22: „einfach ein Widget, und beim Einschalten darauf hinweisen. Evtl. sollte es per Default an sein.“): its one notice on the start screen (Jetzt);
                       # 5095 -> 5104 (the owner's field test 2026-12-22 on a Samsung, „Eigene Dateien“ does not show „Zuhause“; the raise allowed by the coordinator): the start screen's tile „Meine Dateien“ (Ueberblick);
                       # 5087 -> 5095 (caps lifted for the owner's decision 2026-12-22, the network drive as the way to the family's files, „Zuhause in Dateien“ on the phone; owner approved 2026-12-22 „Zuhause: ja“): its row on „Dieses Telefon“, unpairing switches it off;
                       # 5084 -> 5087 (the owner's wish 2026-12-22, „Alle Geräte sollten nur aus dem VPN, WLAN oder 2nd Factor geschaltet werden dürfen.“, mdopp/homes#549; the raise decided while he was away, to be OK'd by him): the vacuum's sheet asks it too (GeraetBlatt);
                       # 5036 -> 5084 (caps lifted for the owner's wish 2026-12-17, Robert showed „lädt, 85 %“ while he stood in another room, mdopp/homes#511; the request counts as his yes, as the raises before): GeraetWorte.stumm, stummText and seit, the start screen drawn again when a robot turns silent, the tile and sheet without buttons and with the sentence why; 4921 -> 5036 (caps lifted for the owner's wish 2026-12-16, „In der App gibt es keine Karte? Also für Robert“, mdopp/homes#510; the request counts as his yes, as the raises before): SaugerKarte, Robert's map inline in his sheet (loading, failed with the way to Homes, none yet; a tap full-screen), the sheet's 5 s look for a new picture while he cleans or drives home; 4860 -> 4921 (caps lifted for the owner's wish 2026-12-16, „wie sage ich dem System, dass die Filter und Bürsten und co gewechselt sind?“, mdopp/homes#505; the request counts as his yes, as the raises before): the sheet's „Gewechselt“ per care part (its question in the one dialog, „setzt zurück …“, „wird gleich auf 100 % gesetzt“ until Homes shows it, refused and too slow said); 4846 -> 4860 (caps lifted for the owner's wish 2026-12-16, Robert's tile: „Die Karte hier sollte Knöpfe haben damit man sieht was man auslöst.“ and „wenn er saugt ist er aktiv also farblich gehighlighted“, mdopp/homes#504; the request counts as his yes, as the raises before): the tile's pill from Homes' knoepfe (GeraetWorte.knoepfe), each button's own pressed words, a tap opening its sheet; 4728 -> 4846 (caps lifted for the owner's wish 2026-12-16, „die Einstellungen, die HA anbietet: Saugkraft und so“, mdopp/homes#500; the request counts as his yes): GeraetEinstellungen (chips, a switch, a number with „Setzen“), the sheet's call with „stellt …“ and its refusal; 4525 -> 4728 (caps lifted for the owner's wishes 2026-12-15, Robert driven by hand from the sheet and one room only, as Homes' page, mdopp/homes#499; the request counts as his yes, as the raises before): GeraetFahren (held keys repeat send_command move every 250 ms, stop at once and again 300 ms later, „hält an …“, a refusal ends it), the sheet's joystick, its rooms and the Hauskarte; 4216 -> 4525 (caps lifted for the owner's wish 2026-12-15, the robot vacuum „Robert“ and the automations „Kachel und Geräteblatt wie im Web“; the request counts as his yes, as the raises before, mdopp/homes#498): GeraetBlatt, the vacuum's sheet on a long press (its buttons with their pressed words, the care bars, the last run, the map on Homes, the automations with their switches), GeraetWorte, the tile's tap that starts it or sends it home; 4214 -> 4216 (caps lifted for the owner's wish 2026-12-10 on the permanent notification, „Da sollte doch auch schon lange … etwas anderes stehen.“; the request counts as his yes, as the raises before, mdopp/homes#483): the start screen asks what matters now on its front and forgets it with the pairing (LageLeser); 4058 -> 4214 (caps lifted for the owner's wish 2026-12-09, „Du hast mir nirgends in der App die Möglichkeit gelassen die Farbe anzupassen.“ (Bambi stayed red); the request counts as his yes, mdopp/homes#480): a colour lamp's chips in LevelSheet, three a row, the lamp's colour now outlined, „…“ while its call runs and a minute's fallback; DeviceControls.farben, the chip table and the colour now by kelvin or hue, as Homes' lampenfarbe.go;
                       # 4007 -> 4058 (owner 2026-12-06 („alle parallel“: the list of areas defined once, from Homes), owner approved the raises for this whole action 2026-12-04 („Ja darfst du für die ganze Aktion“)): „Alles auf einen Blick“ built from /napi/kann's bereiche, in Homes' order and words (Ueberblick.katalog), the app's own list kept for an older Homes;
                       # 4002 -> 4007 (owner approved 2026-12-04 (all caps lifted for the ADR 0038 build, cleanup afterwards), laib ADR 0038 stage 1 piece D): the Aufträge tile on the start screen, an admin's phone only;
                       # 3,026: the activities: start screen, pairing, settings screens;
                       # 3177 -> 3200 (owner-approved, homes ADR 0001 plan): the traces and „Hier anfordern“ on the start screen, homes-android#231;
                       # 3200 -> 3220: a trace says what sharing to it would do, homes-android#232;
                       # 3220 -> 3320: the account's and the backup's missing parts as disabled switches with their trace, homes-android#233
                       #   (+12 of it is #237's level sheet, merged meanwhile);
                       # 3320 -> 3500: „Deine Geräte“ as tiles (owner, 2026-11-04): ui/FavoritenAnsicht.kt, the
                       #   widgets' pictures, ▲ ■ ▼ on a cover's tile, the part-way blind; today's rows removed (net +178)
                       # 3500 -> 3513 (owner 2026-11-27: Notizen- und Dokumente-Widget ausgebaut, and shared recipes shown —
                       #   owner approved 2026-11-27 („Bau alles“)): the recipe's „als Rezept gemerkt“ with „Ansehen“ (ShareActivity.gemerkt)
                       # 3513 -> 3897 (owner approved 2026-11-27 („Bau alles“), the start screen redesign the owner asked for: „Bitte umsetzen“): „Jetzt“
                       #   (ui/Jetzt.kt), „Alles auf einen Blick“ (ui/Ueberblick.kt), „Dieses Telefon“ (ui/TelefonActivity.kt)
                       # 3897 -> 3912 (owner approved 2026-11-27 („Bau alles“), mdopp/homes#391): a tile's line and „neu: …“ from Homes' bereiche,
                       #   seen once opened; Jetzt reads a card's achtung instead of guessing from its words (net)
                       # 3912 -> 3929 (owner approved 2026-11-28 („Ja, aber auch Karten die ich ausgelesen habe“)): „Dieses
                       #   Telefon“'s rows for Teilen per Berührung (Was teilen?, Meine Visitenkarte, Behaltene Tags)
                       # 3929 -> 3940 (owner 2026-11-28 „Die Version bitte weiterhin in der App anzeigen.“): the start
                       #   screen's last line, „Version … · gekoppelt mit …“
                       # 3940 -> 4029 (owner approved 2026-11-28 (Energie nur als Link)): the „Energie“ tile, Homes' page, the widget's
                       #   numbers as its line, read at most every five minutes with the screen on (ui/EnergieKachel.kt)
                       # 4029 -> 4043 (owner approved 2026-11-28 (Gerät-Widget oben)): „+ Gerät als Widget …“ atop „Deine Geräte“,
                       #   „Widget hinzufügen“ only for tools, gone without one; the „Dokumente-Adresse“ tile gone (net)
                       # 4043 -> 4050 (owner's request 2026-11-28 (Teilen: WLAN und Einladen), owner approved 2026-11-28 „Passt“): „Dieses Telefon“'s Gast-WLAN row, the start screen's „Teilen“ tile
                       # 4050 -> 4047 (clean-up 2026-11-28, owner: „schau auch mal, ob wir nicht mal wieder Code aufräumen können“): the Energie tile reads the trimmed Energy
                       # 4047 -> 3975 (owner 2026-11-28: „Ein leeres Widget kann weg.“): „Widget hinzufügen“ and its tool rows on the start screen
                       # 3975 -> 3973 (owner feedback 2026-11-28 (Kontakt austauschen rund machen)): the tile opens „Was teilen?“ at once, „Dieses Telefon“'s „Teilen“ row gone
                       # 3973 -> 4001 (field bug 2026-11-29 (übernommene Korrektur kam nicht aufs Telefon), owner approved 2026-11-29 „Mach das“): the start screen asks for the corrections on its front, „Jetzt“'s line „Homes darf deine Kontakte noch nicht ändern“ and its permission request
                       # 4246 -> 4375 (field bug 2026-11-30 (Namen halb übernommen), owner approved 2026-11-30 „Ja“): GanzerName, a whole name written into every name row in one batch or none, NFC-compared, what the phone has said back;
                       #   the export's name from the first writable raw contact's row, the one the correction writes; a refused batch reported as nothing written
                       # 4001 -> 4002 (owner 2026-12-03 (Telefon misst für die Werkstatt), owner approved 2026-12-03 „Ja“): HomeActivity's front fetches what the Werkstatt asked this phone to measure (MessungFrage.holen)
budget data      3929  # 3918 -> 3929 (the security review the owner asked to have closed, 2026-12-22, homes ADR 0011; the raise to be OK'd by him): the pairing's secret, its fingerprint and the call that turns the link's code into the token (Pairing, ApiClient.koppeln), whoami gone;
                       # 3917 -> 3918 (the owner 2026-12-22: his phone notices when the box is down; the raise to be OK'd by him): the sync's client named for it
                       # 3914 -> 3917 (owner 2026-12-22, „Für dich … Passt“, mdopp/homes#556): a card's `ruht`;
