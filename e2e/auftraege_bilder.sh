#!/usr/bin/env bash
# The Aufträge screen (laib ADR 0038 §4) in pictures, against the fake Homes' sample board (e2e/fake_homes.py):
# for the owner to look at before it is live, and to improve it from (owner 2026-12-04). Run by e2e/live_e2e.sh
# (step 13) on its paired emulator; also alone, with the same needs. A phone's size for the pictures (the AVD's
# own screen is 320x640 mdpi), then an unfolded fold's (two panes); the screen's size is set back at the end.
#
#   auftraege-liste.png        the list: running, asking, a freigabe, a blocked Box-Aufgabe, done
#   auftraege-karte.png        the game's card as it opens, its pictures loaded; -oben its start, -ende its end
#   auftraege-tastatur.png     a message typed, the keyboard open
#   auftraege-eingabe.png      the same with the keyboard closed: the field with „+“, „Diktieren“, „Senden“
#   auftraege-arbeiter.png     „Wer soll daran arbeiten?“
#   auftraege-rueckfrage.png   the shopping list's question with its three choices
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
# the centre "x y" of the first node whose text or content-desc starts with $2 (or whose resource-id ends in
# /$2 when $1 is id), in the dump $3
mitte() {
  python3 -I - "$1" "$2" "$3" <<'PY'
import re, sys, xml.etree.ElementTree as ET
art, was, datei = sys.argv[1:]
for n in ET.parse(datei).iter("node"):
    a = n.attrib
    hit = a.get("resource-id", "").endswith("/" + was) if art == "id" else \
        a.get("text", "").startswith(was) or a.get("content-desc", "").startswith(was)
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
    dumpe tippen
    xy=$(mitte "$1" "$2" "$OUT/auftraege-tippen.xml")
    if [ -n "$xy" ]; then on input tap $xy; return 0; fi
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
if tippe text "Aufträge" 8 || { on input swipe 300 1000 300 300 300; tippe text "Aufträge" 8; }; then
  pass "the start screen has the tile „Aufträge“"
else
  fail "no tile „Aufträge“ on the start screen"
  on am start -W -n $PKG/.auftraege.AuftraegeActivity >/dev/null
fi
sieht "Space-Invader-Spiel" 20 liste && pass "the list shows the board's cards" || fail "the list does not show the cards"
sleep 1
bild liste

tippe text "Space-Invader-Spiel" 10 || fail "no row of the game"
sieht "Mach ich. Plan|Das Wischen ist eingebaut" 20 karte && pass "the game's card shows its thread" || fail "the game's card shows no thread"
bilder_da
grep -q 'Bild lädt' "$OUT/auftraege-bilder.xml" && fail "the pictures did not load"
bild karte
for i in 1 2 3; do on input swipe 540 900 540 1500 300; done
sleep 2
bild karte-oben
for i in 1 2 3 4 5; do on input swipe 540 1500 540 800 300; done
sleep 2
bild karte-ende

tippe id auftraege_feld 10 || fail "no field"
sleep 1
on input text "Mach%sdie%sInvader%sam%sAnfang%setwas%slangsamer."
sleep 3
on dumpsys input_method | grep -qiE "mInputShown=true|mIsInputViewShown=true|isInputViewShown=true" \
  && say "13 the keyboard is open" || say "13 the keyboard may not be open (see the picture)"
bild tastatur
on input keyevent KEYCODE_BACK
sleep 2
bild eingabe

tippe text "Arbeiter: " 10 || fail "no worker button"
sieht "Wer soll daran arbeiten?" 10 arbeiter && pass "the worker's question" || fail "no worker question"
bild arbeiter
tippe text "Abbrechen" 5 || on input keyevent KEYCODE_BACK
sleep 1

tippe text "← Aufträge" 10 || on input keyevent KEYCODE_BACK
tippe text "Einkaufsliste nach Läden" 15 || fail "no row of the shopping list"
sieht "Nach Gang" 20 rueckfrage && pass "the question shows its choices" || fail "no choices on the question"
sleep 1
bild rueckfrage

# an unfolded fold: 1812x2176, 690 dp wide (a Galaxy Fold's inner screen), the game's card open beside the list
karte a-17
groesse 1812x2176 690
sleep 1
dumpe fold
if grep -q 'text="Einkaufsliste nach Läden' "$OUT/auftraege-fold.xml" && grep -q 'text="Arbeiter: ' "$OUT/auftraege-fold.xml"; then
  pass "unfolded: the list and the card side by side"
else
  fail "unfolded: not two panes"
fi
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
