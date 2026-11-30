#!/usr/bin/env bash
# What Android stores for a name (homes Namen-Entwurf, PR 0): LiveE2ENamenMessung puts every
# name shape into the emulator's real contacts provider and records the provider's answer;
# this runs it in the emulator's own locale and again in de-DE (the family's phones), and
# pulls each JSON to $E2E_OUT/namen-messung-api<N>-<locale>.json. A measurement: it fails
# only when nothing could be measured.
set -uo pipefail
OUT=${E2E_OUT:-e2e-out}
APK=app/build/outputs/apk/debug/app-debug.apk
TEST_APK=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
PKG=cloud.dopp.homes
ADB=$(type -P adb)
mkdir -p "$OUT"
adb() { timeout 180 "$ADB" "$@"; }
on() { adb shell "$@" | tr -d '\r'; }
say() { echo "[$(date +%T)] $*"; }
booted() {
  local i
  for i in $(seq 1 180); do [ "$(on getprop sys.boot_completed)" = 1 ] && return 0; sleep 1; done
  return 1
}

API=$(on getprop ro.build.version.sdk)
adb root >/dev/null 2>&1; sleep 3; timeout 120 "$ADB" wait-for-device
adb install -r -g "$APK" >/dev/null || { say "install failed"; exit 1; }
adb install -r "$TEST_APK" >/dev/null || { say "install tests failed"; exit 1; }

messen() { # messen <label>
  on am instrument -w -r -e class cloud.dopp.homes.e2e.LiveE2ENamenMessung $PKG.test/androidx.test.runner.AndroidJUnitRunner > "$OUT/namen-messung-$1.txt"
  if grep -q "OK (1 test)" "$OUT/namen-messung-$1.txt"; then
    adb exec-out run-as $PKG cat files/namen-messung.json > "$OUT/namen-messung-api$API-$1.json"
    say "measured on API $API, $1: $(python3 -c "import json,sys; d=json.load(open(sys.argv[1])); print(len(d['formen']), 'shapes,', sum(1 for f in d['formen'] if 'fehler' in f), 'not measurable')" "$OUT/namen-messung-api$API-$1.json")"
    return 0
  fi
  say "the measurement did not run on API $API, $1:"; grep -m5 -E 'Error|Exception' "$OUT/namen-messung-$1.txt"
  return 1
}

ok=0
messen "$(on getprop persist.sys.locale | grep . || echo default)" && ok=1
# the family's phones speak German: the same in de-DE (a locale is read at boot)
on setprop persist.sys.locale de-DE
adb reboot
if timeout 200 "$ADB" wait-for-device && booted; then
  sleep 5
  adb root >/dev/null 2>&1; sleep 3; timeout 120 "$ADB" wait-for-device
  messen de-DE && ok=1
else
  say "the emulator did not come back from the reboot: de-DE not measured"
fi
[ $ok = 1 ] || exit 1
