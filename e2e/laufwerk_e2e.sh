#!/usr/bin/env bash
# „Zuhause in Dateien“ on an emulator against the real Samba (e2e/laufwerk.py runs beside it): work, the phone
# removed, away from home. Numbers under the tag LAUFWERK.
set -euo pipefail
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
step() {
  echo "== $1"
  adb shell am instrument -w -e class "cloud.dopp.homes.e2e.LiveE2ELaufwerk#$1" -e port 4450 -e benutzer geraet-0a1b2c3d4e5f \
    -e passwort pw-geraet-0a1b2c3d4e5f-1 cloud.dopp.homes.test/androidx.test.runner.AndroidJUnitRunner | tee step.txt
  adb logcat -d -s LAUFWERK:I Zuhause:W | tail -20
  grep -q "OK (1 test)" step.txt
}
adb logcat -c
step arbeiten
touch weg
for _ in $(seq 40); do [ -e weg ] || break; sleep 0.5; done
[ ! -e weg ]
step entfernt
touch aus
for _ in $(seq 40); do [ -e aus.fertig ] && break; sleep 0.5; done
step unterwegs
