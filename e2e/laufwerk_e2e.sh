#!/usr/bin/env bash
# „Meine Dateien zu Hause“ on an emulator against the real Samba (e2e/laufwerk.py runs beside it): work, the phone
# removed, away from home. Numbers under the tag LAUFWERK.
set -euo pipefail
# an old emulator says it is up and is offline a moment later
for _ in $(seq 30); do [ "$(adb get-state 2>/dev/null)" = device ] && adb shell true && break; adb reconnect offline || true; sleep 2; done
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
bilder() { mkdir -p bilder; adb pull /sdcard/Android/data/cloud.dopp.homes/files/ bilder/ || true; }
step oeffnen || { bilder; exit 1; }
step icon || { bilder; exit 1; }
bilder
adb shell input keyevent KEYCODE_HOME
# the app drawer with both icons, as this Android's launcher draws them (looked at, not judged)
sleep 2; adb shell input swipe 160 600 160 60 300; sleep 3; adb exec-out screencap -p > bilder/launcher.png || true
zuhause() { adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tr -d '\r' | grep -q 'cloud.dopp.homes/.laufwerk.Zuhause$'; }
zuhause || { echo "FAIL no icon"; exit 1; }
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
zuhause || { echo "FAIL the icon went with an update"; exit 1; }
adb reboot; adb wait-for-device
for _ in $(seq 90); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
sleep 10
zuhause || { echo "FAIL the icon went with a restart"; exit 1; }
echo "ok the icon stays over an update and a restart"
adb shell input keyevent KEYCODE_HOME
touch weg
for _ in $(seq 40); do [ -e weg ] || break; sleep 0.5; done
[ ! -e weg ]
step entfernt
# the file browser left open keeps its list of before: started afresh, it asks
for p in com.android.documentsui com.google.android.documentsui; do adb shell am force-stop $p; done
step oeffnenEntfernt || { bilder; exit 1; }
bilder
touch aus
for _ in $(seq 40); do [ -e aus.fertig ] && break; sleep 0.5; done
step unterwegs
