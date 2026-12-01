#!/usr/bin/env bash
# Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
# Smoke test run inside a booted emulator by CI (see .github/workflows/emulator-test.yml).
# Installs the debug APK, launches the tuner, takes screenshots, stress-taps it with monkey and fails on any crash/ANR.
set -u
API="${1:?api level}"
APK="${2:?apk path}"
OUT="${3:?output dir}"
PKG=com.evilenor.tuner
mkdir -p "$OUT"
fail=0

shot() { adb exec-out screencap -p > "$OUT/api${API}-$1.png" || true; }
crashes() { adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|ANR in $PKG|Process: $PKG, PID" || true; }

adb wait-for-device
adb shell input keyevent 82 || true   # dismiss keyguard
adb logcat -c
adb install -r -g "$APK" || { echo "INSTALL FAILED"; exit 1; }
adb shell pm grant $PKG android.permission.RECORD_AUDIO || true

echo "== cold start =="
adb shell am start -W -n $PKG/.MainActivity | tee "$OUT/api${API}-start.txt"
sleep 4
shot 1-tuner
if ! adb shell pidof $PKG >/dev/null; then echo "App process is not running after launch"; fail=1; fi

echo "== settings screen =="
adb root >/dev/null 2>&1 || true
sleep 2
adb wait-for-device
if adb shell am start -W -n $PKG/.SettingsActivity | grep -qiE "error|exception|denial"; then
  echo "WARN: could not open SettingsActivity directly"
else
  sleep 2
  shot 2-settings
fi

echo "== back to tuner, tap around the headstock =="
adb shell am start -W -n $PKG/.MainActivity >/dev/null
sleep 2
SIZE="$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)"
W="${SIZE%x*}"; H="${SIZE#*x}"
for p in "0.25 0.45" "0.75 0.45" "0.25 0.60" "0.75 0.60" "0.50 0.75" "0.92 0.06" "0.50 0.92"; do
  set -- $p
  X="$(awk -v w="$W" -v f="$1" 'BEGIN{printf "%d", w*f}')"
  Y="$(awk -v h="$H" -v f="$2" 'BEGIN{printf "%d", h*f}')"
  adb shell input tap "$X" "$Y" 2>/dev/null || true
  sleep 1
done
shot 3-after-taps

echo "== monkey stress =="
adb shell monkey -p $PKG --throttle 120 --ignore-security-exceptions -s 42 600 > "$OUT/api${API}-monkey.txt" 2>&1 || true
shot 4-after-monkey

echo "== background / foreground (releases mic) =="
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 2
shot 5-resumed

adb logcat -d > "$OUT/api${API}-logcat.txt" || true
c="$(crashes)"
if [ -n "$c" ]; then
  echo "CRASH OR ANR DETECTED:"; echo "$c"; fail=1
fi
if ! adb shell pidof $PKG >/dev/null; then echo "App died during the test"; fail=1; fi
exit $fail
