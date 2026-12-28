#!/usr/bin/env bash
# The Aufträge screen (laib ADR 0038 §4) in pictures, against the fake Homes' sample board (e2e/fake_homes.py):
# for the owner to look at before it is live, and to improve it from (owner 2026-12-04). Run by e2e/live_e2e.sh
# (step 13) on its paired emulator; also alone, with the same needs. A phone's size for the pictures (the AVD's
# own screen is 320x640 mdpi), then an unfolded fold's (two panes); the screen's size is set back at the end.
#
#   auftraege-liste.png        the list: what waits for him first, then the Besprechung and what runs, the rest,
#                              „Erledigt (1)“, the one input line „Was soll die Box tun?“ at the bottom
#   auftraege-besprechung.png  a card in the Besprechung (owner 2026-12-05): „● Besprechung“, the brief folded to one
#                              line under the head, the household model's lines, „Los“ beside the field
#   auftraege-brief.png        the same with the brief unfolded: „Brief ▾“ and „Bearbeiten“, then Was, Fertig, wenn …, Grenzen
#   auftraege-besprechung-tastatur.png  the same with the keyboard open: the head one line, no brief, „Los“ still there
#   auftraege-karte.png        the game's card as it opens, its pictures loaded, „Qwen 4 arbeitet“ at its end, the
#                              model chip „Qwen 4“ in the title row, its ground filled to the context used
#   auftraege-diktat.png       the mic tapped: „Hört zu … 0:03“ with the stop square
#   auftraege-tippen.png       the field tapped with the dictated words in it, the keyboard open: the head is one line,
#                              the model chip still in it
#   auftraege-arbeiter.png     the model sheet: „Kontext: 48k von 131k“, every model of the box's llama with its line,
#                              Qwen 4 ticked, Claude Code last (then a tap on Claude Code, and Homes' answer said in it)
#   auftraege-rueckfrage.png   the shopping list's question, its three choices as chips above the field
#   auftraege-fold.png         1812x2176: the list and the game's card side by side
set -uo pipefail
OUT=${E2E_OUT:-e2e-out}
PKG=cloud.dopp.homes
ADB=$(type -P adb)
mkdir -p "$OUT"
failed=()

say() { echo "[$(date +%T)] $*"; }
pass() { say "PASS 13 $1"; }
fail() { say "FAIL 13 $1"; failed+=("$1"); }
adb() { timeout 180 "$ADB" "$@"; }
on() { adb shell "$@" | tr -d '\r'; }

# the screen's nodes now, as $OUT/auftraege-<tag>.xml
dumpe() {
  on uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  on cat /sdcard/ui.xml > "$OUT/auftraege-$1.xml"
}
# the centre "x y" of the first node whose text or content-desc starts with $2 (contains it when $1 is hat; whose
# resource-id ends in /$2 when $1 is id), in the dump $3
mitte() {
  python3 -I - "$1" "$2" "$3" <<'PY'
import re, sys, xml.etree.ElementTree as ET
art, was, datei = sys.argv[1:]
for n in ET.parse(datei).iter("node"):
    a = n.attrib
    t, d = a.get("text", ""), a.get("content-desc", "")
    hit = a.get("resource-id", "").endswith("/" + was) if art == "id" else \
        (was in t or was in d) if art == "hat" else t.startswith(was) or d.startswith(was)
    if hit:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", a["bounds"]))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
}
# true when the screen shows a text (or content-desc) starting with one of $1 (an ERE, „a|b“) within $2 seconds;
# the dump as $3
sieht() {
  local i
  for i in $(seq 1 "$2"); do
    dumpe "$3"
    grep -qE "(text|content-desc)=\"($1)" "$OUT/auftraege-$3.xml" && return 0
    sleep 1
  done
  return 1
}
# tap the node ($1 text|id, $2) within $3 seconds
tippe() {
  local i xy
  for i in $(seq 1 "$3"); do
    dumpe suche
    xy=$(mitte "$1" "$2" "$OUT/auftraege-suche.xml")
    if [ -n "$xy" ]; then on input tap $xy; return 0; fi
    sleep 1
  done
  return 1
}
# tap the input field and wait until it has the focus: keys typed before that land on whatever has it
feld() {
  local i
  tippe id eingabe_feld 10 || return 1
  for i in $(seq 1 10); do
    dumpe feld
    grep -qE 'resource-id="[^"]*/eingabe_feld"[^>]* focused="true"' "$OUT/auftraege-feld.xml" && return 0
    sleep 1
  done
  return 1
}
bild() {
  on screencap -p /sdcard/auftraege.png && adb pull /sdcard/auftraege.png "$OUT/auftraege-$1.png" >/dev/null 2>&1
  say "13 picture auftraege-$1.png: $(python3 -I -c 'import struct,sys; d=open(sys.argv[1],"rb").read(24); print("%dx%d" % struct.unpack(">II", d[16:24]))' "$OUT/auftraege-$1.png" 2>/dev/null)"
}
# no „Bild lädt …“ left (the pictures fetched), then a moment for the WebView to draw the SVG
bilder_da() {
  local i
  for i in $(seq 1 20); do
    dumpe bilder
    grep -q 'Bild lädt' "$OUT/auftraege-bilder.xml" || break
    sleep 1
  done
  sleep 3
}
karte() { on am start -W -a android.intent.action.VIEW -d "$PKG://auftrag/$1" -n $PKG/.auftraege.AuftraegeActivity >/dev/null; }

on input keyevent KEYCODE_WAKEUP
on wm dismiss-keyguard >/dev/null 2>&1 || true
curl -sk https://127.0.0.1:8443/ctl/kann?auftraege=1 | grep -q '"ok": true' || fail "the fake Homes does not name the Aufträge"
# a size for the pictures: Android may cap what `wm size` asks (API 35 took 1080x1920 of 1080x2400, API 31
# 640x1280), so the density follows the width it took: $2 dp wide
groesse() {
  local w
  on wm size "$1"
  sleep 2
  # the width the display took (cur=), not the one asked; wm's own word if dumpsys does not say it
  w=$(on dumpsys window displays | grep -o 'cur=[0-9]*x' | head -1 | tr -dc 0-9)
  [ -n "$w" ] || w=$(on wm size | sed -n 's/^Override size: \([0-9]*\)x.*/\1/p')
  w=${w:-320}
  on wm density $(( w * 160 / $2 ))
  say "13 screen $w px wide ($(on wm size | tail -1)) at $(( w * 160 / $2 )) dpi, $2 dp wide"
  sleep 3
}
# a phone: a Pixel's 1080x2400, 411 dp wide; the soft keyboard also beside the emulator's hardware one
groesse 1080x2400 411
on settings put secure show_ime_with_hard_keyboard 1

# Mehr's tile, shown because /napi/kann names it; the screen itself if the start screen does not show it
on am force-stop $PKG
on am start -W -n $PKG/.ui.HomeActivity >/dev/null
sleep 4
if tippe text "Werkstatt" 8 || { on input swipe 300 1000 300 300 300; tippe text "Werkstatt" 8; }; then
  pass "the start screen has the tile „Werkstatt“"
else
  fail "no tile „Werkstatt“ on the start screen"
  on am start -W -n $PKG/.auftraege.AuftraegeActivity >/dev/null
fi
sieht "Space-Invader-Spiel" 20 liste && pass "the list shows the board's cards" || fail "the list does not show the cards"
grep -q 'text="Erledigt (1)' "$OUT/auftraege-liste.xml" && pass "the done card folded under „Erledigt (1)“" || fail "no „Erledigt (1)“"
grep -q 'Was soll die Box tun?' "$OUT/auftraege-liste.xml" && pass "the list's input line" || fail "no input line under the list"
grep -q 'text="NEUER AUFTRAG\|text="+ Neuer Auftrag' "$OUT/auftraege-liste.xml" && fail "the old „+ Neuer Auftrag“ button is back"
grep -q 'text="● Besprechung' "$OUT/auftraege-liste.xml" && pass "the list shows a card in the Besprechung" || fail "no „● Besprechung“ row in the list"
sleep 1
bild liste

tippe text "Space-Invader-Spiel" 10 || fail "no row of the game"
sieht "Mach ich. Plan|Das Wischen ist eingebaut" 20 karte && pass "the game's card shows its thread" || fail "the game's card shows no thread"
bilder_da
grep -q 'Bild lädt' "$OUT/auftraege-bilder.xml" && fail "the pictures did not load"
grep -q 'text="Qwen 4 arbeitet' "$OUT/auftraege-bilder.xml" && pass "the running card's live line" || fail "no „Qwen 4 arbeitet“ line"
grep -q 'content-desc="Qwen 4, Kontext 37 Prozent voll"' "$OUT/auftraege-bilder.xml" && pass "the model chip in the title row" || fail "no model chip „Qwen 4“"
bild karte

# one round button (the owner's field test 2026-12-06): under a running card with nothing typed it is the stop square
grep -q 'content-desc="Anhalten"' "$OUT/auftraege-bilder.xml" && pass "under a running card the round button halts it" || fail "no „Anhalten“ button under the running card"
grep -q 'text="● Läuft' "$OUT/auftraege-bilder.xml" && fail "the head still shows a state line"

feld || fail "no field, or it does not take the focus"
# the field is empty here: no arrow keys (on an empty field they move the focus on, to 📎) and no space first (on a
# button a space is a press: the photo picker opened instead, API 34, 2026-12-22)
on input text "Und%sdas%sRaumschiff%sbitte%sgruen."
sleep 3
dumpe tastatur
grep -q 'content-desc="Senden"' "$OUT/auftraege-tastatur.xml" && pass "with text the mic is the send arrow" || fail "no send arrow with text in the field"
grep -q 'text="● Läuft' "$OUT/auftraege-tastatur.xml" && fail "the keyboard is open, the head still shows its second line"
grep -q 'content-desc="Qwen 4, Kontext' "$OUT/auftraege-tastatur.xml" && pass "the model chip stays with the keyboard" || fail "the model chip went with the keyboard"
bild tippen
on input keyevent KEYCODE_BACK
sleep 2

tippe text "Qwen 4, Kontext" 10 || fail "no model chip in the head"
sieht "Qwen 3.8 27B" 10 arbeiter && pass "the model sheet lists the box's models" || fail "no model sheet"
grep -q 'text="Kontext: 48k von 131k"' "$OUT/auftraege-arbeiter.xml" && pass "the sheet's exact context" || fail "no „Kontext: 48k von 131k“"
n=$(grep -o 'resource-id="cloud.dopp.homes:id/modell_name"' "$OUT/auftraege-arbeiter.xml" | wc -l)
[ "$n" -ge 4 ] && pass "$n models in the sheet" || fail "only $n models in the sheet"
bild arbeiter
tippe text "Claude Code" 5 || fail "no row Claude Code"
sieht "Claude arbeitet jetzt daran" 10 gewechselt && pass "the switch said in the sheet" || fail "the switch was not said"
grep -q "AUFTRAG POST /napi/auftraege/a-17/modell" "${HOMES_LOG:-homes.log}" 2>/dev/null && pass "the switch reached Homes" || say "13 the switch's request not seen in the log"
sleep 2

tippe text "Zurück zur Werkstatt" 10 || on input keyevent KEYCODE_BACK
tippe text "Einkaufsliste nach Läden" 15 || fail "no row of the shopping list"
sieht "Nach Gang" 20 rueckfrage && pass "the question shows its choices" || fail "no choices on the question"
sleep 1
bild rueckfrage

# the dictation: the mic with the permission granted, three seconds heard, then its words land in the field
on pm grant $PKG android.permission.RECORD_AUDIO
tippe text "Diktieren" 10 || fail "no mic on the empty field"
sleep 3
if sieht "Hört zu" 5 diktat; then pass "the field says it listens"; else fail "no „Hört zu …“ (see auftraege-diktat.png)"; fi
bild diktat
tippe text "Aufnahme beenden" 5 || fail "no stop square while recording"
sieht "Mach die Invader am Anfang" 20 erkannt && pass "the dictated words in the field" || say "13 the dictated words did not arrive (see the log)"

# the Besprechung (owner 2026-12-05): the brief folded, „Los“ beside the field; unfolded; then with the keyboard open
karte a-20
sieht "Steht im Brief" 20 besprechung && pass "the Besprechung's thread with the household model's lines" || fail "the Besprechung card shows no thread"
grep -q 'text="Brief ▸ Eine Seite' "$OUT/auftraege-besprechung.xml" && pass "the brief folded to one line" || fail "no folded brief „Brief ▸ …“"
grep -q 'text="Los"' "$OUT/auftraege-besprechung.xml" && pass "„Los“ beside the field" || fail "no „Los“ in the Besprechung"
grep -q 'text="● Besprechung' "$OUT/auftraege-besprechung.xml" && fail "the head still shows a state line (field test 2026-12-06: the chip and the live line only)"
grep -q 'text="· Anhalten\| · Anhalten' "$OUT/auftraege-besprechung.xml" && fail "„Anhalten“ on a card that does not run"
sleep 1
bild besprechung
tippe text "Brief ▸ " 10 || fail "the brief cannot be tapped"
sleep 2
dumpe brief
# the three parts are one text, „Was“ first: look for each inside it
grep -q 'Fertig, wenn' "$OUT/auftraege-brief.xml" && grep -q 'Grenzen' "$OUT/auftraege-brief.xml" && grep -q 'text="Brief ▾' "$OUT/auftraege-brief.xml" \
  && pass "the brief unfolds: Was, Fertig, wenn …, Grenzen" || fail "the brief does not unfold"
grep -q 'text="Bearbeiten"' "$OUT/auftraege-brief.xml" && pass "„Bearbeiten“ in the Besprechung" || fail "no „Bearbeiten“ on the unfolded brief"
bild brief
feld || fail "no field under the Besprechung, or it does not take the focus"
on input text "Und%sbitte%sauch%sdie%sVideos."
sleep 3
dumpe besprechung-tastatur
grep -q 'text="Brief ' "$OUT/auftraege-besprechung-tastatur.xml" && fail "the keyboard is open, the brief still takes room"
grep -q 'text="● Besprechung' "$OUT/auftraege-besprechung-tastatur.xml" && fail "the keyboard is open, the head still shows its second line"
# „Los“ only with the field empty (#347, field report 2026-12-07): with his words typed the send arrow is the one action
grep -q 'text="Los"' "$OUT/auftraege-besprechung-tastatur.xml" && fail "„Los“ shows while words are typed" || pass "no „Los“ while words are typed"
bild besprechung-tastatur
on input keyevent KEYCODE_MOVE_END $(for i in $(seq 30); do printf 'KEYCODE_DEL '; done)
sleep 1
dumpe besprechung-leer
grep -q 'text="Los"' "$OUT/auftraege-besprechung-leer.xml" && pass "„Los“ back with the field empty, the keyboard open" || fail "no „Los“ with the field empty"
on input keyevent KEYCODE_BACK
sleep 1
tippe text "Los" 5 || fail "„Los“ cannot be tapped"
sieht "Losgeschickt" 10 los && pass "„Los“ said „Losgeschickt.“" || fail "„Los“ said nothing"
grep -q "AUFTRAG POST /napi/auftraege/a-20/los" "${HOMES_LOG:-homes.log}" 2>/dev/null && pass "„Los“ reached Homes" || say "13 the Los request not seen in the log"

# an unfolded fold: 1812x2176, 690 dp wide (a Galaxy Fold's inner screen), the game's card open beside the list
karte a-17
groesse 1812x2176 690
sleep 1
dumpe fold
if grep -q 'text="Einkaufsliste nach Läden' "$OUT/auftraege-fold.xml" && grep -q 'content-desc="Qwen 4, Kontext' "$OUT/auftraege-fold.xml"; then
  pass "unfolded: the list and the card side by side"
else
  fail "unfolded: not two panes"
fi
grep -q 'Was soll die Box tun?' "$OUT/auftraege-fold.xml" && fail "unfolded: a second field for a new card beside the open card"
bilder_da
bild fold

on wm size reset
on wm density reset
on settings put secure show_ime_with_hard_keyboard 0
on input keyevent KEYCODE_HOME

if [ ${#failed[@]} -gt 0 ]; then
  say "13 ${#failed[@]} failed:"; printf '  %s\n' "${failed[@]}"
  exit 1
fi
say "13 the Aufträge pictured"
