#!/usr/bin/env bash
# Runs inside android-emulator-runner (Android 11 / API 30, x86_64). Collects screenshots + health data.
# Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
set -u
PKG=com.evilenor.tuner
APK=app/build/outputs/apk/debug/app-debug.apk
OUT=ui-check
mkdir -p "$OUT"
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
launch() { adb shell am start -W -n "$PKG/.MainActivity" | tee -a "$OUT/startup.txt"; }

# Match the owner's phone (Galaxy A20: 720x1560 @ ~280 dpi)
adb shell wm size 720x1560
adb shell wm density 280
adb shell getprop ro.build.version.release | tee "$OUT/android-version.txt"

adb install -r "$APK"
adb logcat -c

# 1) Fresh install, microphone permission NOT granted
launch
sleep 4
shot 01-first-launch-no-permission
adb shell input keyevent KEYCODE_BACK
sleep 1

# 2) Permission granted, tuner listening (dark system theme)
adb shell cmd uimode night yes
adb shell pm grant "$PKG" android.permission.RECORD_AUDIO
adb shell am force-stop "$PKG"
echo "--- cold start (permission granted) ---" >> "$OUT/startup.txt"
launch
sleep 5
shot 02-tuner-listening-dark
adb shell dumpsys meminfo "$PKG" | head -n 40 > "$OUT/meminfo.txt"
adb shell dumpsys gfxinfo "$PKG" | head -n 25 > "$OUT/gfxinfo.txt"

# 3) Light system theme
adb shell cmd uimode night no
sleep 2
shot 03-tuner-listening-light
adb shell cmd uimode night yes
sleep 1

# 4) Settings screen (not exported, so we need a rootable emulator image; non-fatal if it fails)
if adb root >/dev/null 2>&1; then
  sleep 2
  adb shell am start -W -n "$PKG/.SettingsActivity" | tee -a "$OUT/startup.txt"
  sleep 3
  shot 04-settings
fi

# 5) Health: any crash or ANR during the run fails the job
adb logcat -d -b all -v time > "$OUT/logcat-full.txt" 2>&1
grep -E "FATAL EXCEPTION|ANR in" "$OUT/logcat-full.txt" > "$OUT/crashes.txt" || true
if [ -s "$OUT/crashes.txt" ]; then
  echo "App crashed or hung during the emulator run:" >&2
  cat "$OUT/crashes.txt" >&2
  grep -A 25 "FATAL EXCEPTION" "$OUT/logcat-full.txt" | head -n 60 >&2 || true
  exit 1
fi
echo "No crashes or ANRs detected."
