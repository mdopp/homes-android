#!/usr/bin/env bash
# A name's whole way (homes Namen-Entwurf part 3, owner 2026-11-30 „Mach das“), on the emulator
# (.github/workflows/namen-e2e.yml): Radicale, cmd/homesdemo -radicale and e2e/tls_vor.py run on
# the host already; this installs the app and its LiveE2ENamenWeg, then mdopp/homes' Playwright
# cases (e2e/namen, checked out in $HOMES_DIR) drive phone, guest and owner case by case, and
# write the table (zusammenfassung.js). The cases today's code fails are marked in homes'
# e2e/namen/erwartet-rot.json; the exit code is Playwright's.
set -uo pipefail
OUT=${E2E_OUT:-e2e-out}
HOMES_DIR=${HOMES_DIR:-homes}
APK=app/build/outputs/apk/debug/app-debug.apk
TEST_APK=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
ADB=$(type -P adb)
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
adb() { timeout 180 "$ADB" "$@"; }
say() { echo "[$(date +%T)] $*"; }

say "API $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
adb root >/dev/null 2>&1; sleep 3; timeout 120 "$ADB" wait-for-device
adb install -r -g "$APK" >/dev/null || { say "install failed"; exit 1; }
adb install -r "$TEST_APK" >/dev/null || { say "install tests failed"; exit 1; }
adb shell settings put system screen_off_timeout 1800000

cd "$HOMES_DIR/e2e" || exit 1
NAMEN_AUS="$OUT/namen" CI=1 npx playwright test -c namen/playwright.config.js --output "$OUT/playwright"
rc=$?
node namen/zusammenfassung.js "$OUT/namen" || true
exit $rc
