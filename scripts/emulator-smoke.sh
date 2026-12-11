#!/usr/bin/env bash
# Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
# Smoke test run inside a booted emulator by CI (see .github/workflows/emulator-test.yml).
# Installs the debug APK, launches the tuner, takes screenshots (light + dark), stress-taps it with monkey
# and fails on any crash/ANR, on a failed install, or when the app is not really in the foreground.
# Written to work on API 21+ (old adb shell does not propagate exit codes, so nothing here relies on them).
set -u
API="${1:?api level}"
APK="${2:?apk path}"
OUT="${3:?output dir}"
PKG=com.evilenor.tuner
mkdir -p "$OUT"
fail=0

# A wedged emulator must not hang the job for half an hour (API 35 once did): every adb call gives up after two minutes
# (ADB_T=seconds overrides that for one call, e.g. the long monkey run).
ADB="$(command -v adb)"
adb() { timeout "${ADB_T:-120}" "$ADB" "$@"; }
alive() { [ "$(ADB_T=15 adb get-state 2>/dev/null | tr -d '\r')" = "device" ]; }
lost() { # the emulator itself vanished (the app is not to blame): say so loudly and stop, keeping what we have
  echo "::warning::emulator API $API lost its adb connection ($1); the rest of this run was skipped"
  echo "emulator lost: $1" > "$OUT/api${API}-DEVICE-LOST.txt"
  ADB_T=20 adb logcat -d > "$OUT/api${API}-logcat.txt" 2>/dev/null || true
  exit 0
}
revive() { alive || { adb reconnect >/dev/null 2>&1; sleep 5; alive || lost "$1"; }; }

shot() { adb exec-out screencap -p > "$OUT/api${API}-$1.png" || true; }
installed() { adb shell pm list packages 2>/dev/null | tr -d '\r' | grep -q "^package:$PKG$"; }
foreground() { adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -iE "mResumedActivity|ResumedActivity|mFocusedActivity" | grep -q "$PKG"; }
launch() { adb shell am start -W -n "$PKG/$1" 2>&1 | tr -d '\r'; }
need_fg() { # $1 = label
  for _ in 1 2 3 4 5 6; do foreground && return 0; sleep 1; done
  revive "foreground check ($1)"
  echo "FAIL: $PKG is not in the foreground ($1)"; fail=1; return 1
}

adb wait-for-device || lost "wait-for-device at start"
adb shell input keyevent 82 || true   # dismiss keyguard
adb logcat -c

echo "== install =="
if [ "$API" -ge 23 ]; then adb install -r -g "$APK"; else adb install -r "$APK"; fi
if ! installed; then echo "FAIL: package is not installed after adb install"; exit 1; fi
[ "$API" -ge 23 ] && adb shell pm grant $PKG android.permission.RECORD_AUDIO

echo "== cold start =="
launch .MainActivity | tee "$OUT/api${API}-start.txt"
sleep 4
need_fg "after cold start"
shot 1-tuner

echo "== settings screen =="
adb root >/dev/null 2>&1 || true
sleep 2
adb wait-for-device || revive "after adb root"
out="$(launch .SettingsActivity)"; echo "$out"
if echo "$out" | grep -qiE "error|exception|denial"; then
  echo "WARN: could not open SettingsActivity directly"
else
  sleep 2; need_fg "settings"; shot 2-settings
fi

echo "== demo states (debug build fakes the microphone, so every tuner state can be photographed) =="
demo() { # $1 = shot name, rest = intent extras; DEMO_WAIT = seconds to wait before the photo (default 4)
  local name="$1"; shift
  revive "before demo $name"
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -W -n "$PKG/.MainActivity" "$@" >/dev/null 2>&1
  sleep "${DEMO_WAIT:-4}"
  need_fg "demo $name"; shot "$name"
}
BASE="--es demo_inst guitar --ei demo_split 1 --ei demo_theme 1 --ei demo_auto 1"
demo 6-flat        $BASE --ei demo_midi 40 --ef demo_cents -18
demo 7-intune      $BASE --ei demo_midi 40 --ef demo_cents 0.4
demo 8-sharp       $BASE --ei demo_midi 59 --ef demo_cents 22
demo 9-bass        --es demo_inst bass --ei demo_split 1 --ei demo_theme 1 --ei demo_auto 1 --ei demo_midi 28 --ef demo_cents -9
demo 10-ukulele    --es demo_inst ukulele --ei demo_split 1 --ei demo_theme 1 --ei demo_auto 1 --ei demo_midi 69 --ef demo_cents 6
demo 11-inline     --es demo_inst guitar --ei demo_split 0 --ei demo_theme 1 --ei demo_auto 1 --ei demo_midi 52 --ef demo_cents -30
demo 12-chromatic  --es demo_inst chromatic --ei demo_theme 1 --ei demo_auto 1 --ei demo_midi 69 --ef demo_cents 14
demo 13-light      $BASE --ei demo_theme 2 --ei demo_midi 45 --ef demo_cents -6
demo 14-idle-dark  $BASE
LIGHT="--es demo_inst guitar --ei demo_split 1 --ei demo_theme 2 --ei demo_auto 1"
demo 20-light-idle $LIGHT
# tap the low E peg (Note is on by default) and photograph the sounding string
read -r W H <<<"$(adb shell wm size | tr -d '\r' | awk '{print $NF}' | tail -1 | tr 'x' ' ')"
adb shell input tap $((W * 29 / 100)) $((H * 60 / 100)); sleep 0.5; shot 21-light-note
sleep 3
demo 22-light-flat      $LIGHT --ei demo_midi 40 --ef demo_cents -18
demo 23-light-intune    $LIGHT --ei demo_midi 40 --ef demo_cents 0.4
demo 24-light-bass      --es demo_inst bass --ei demo_split 1 --ei demo_theme 2 --ei demo_auto 1 --ei demo_midi 28 --ef demo_cents -9
demo 25-light-ukulele   --es demo_inst ukulele --ei demo_split 1 --ei demo_theme 2 --ei demo_auto 1 --ei demo_midi 69 --ef demo_cents 6
demo 26-light-chromatic --es demo_inst chromatic --ei demo_theme 2 --ei demo_auto 1 --ei demo_midi 69 --ef demo_cents 14
# single-row headstocks (guitar with the 6-in-line layout, violin) carry the maker's mark and the donate pick too
demo 28-light-inline    --es demo_inst guitar --ei demo_split 0 --ei demo_theme 2 --ei demo_auto 1 --ei demo_midi 52 --ef demo_cents -12
demo 29-light-violin    --es demo_inst violin --ei demo_theme 2 --ei demo_auto 1 --ei demo_midi 76 --ef demo_cents 8
# the pencil at work: a faked low E is tuned from 34 cents flat to pure over 8 seconds, so the sheet shows a long line
SWEEP="--ei demo_midi 40 --ef demo_cents -34 --ef demo_sweep 8"
# (the paper moves with the frames, and an emulator draws slowly: wait long enough for a long line)
SLOW="--ei demo_midi 40 --ef demo_cents -34 --ef demo_sweep 24"
DEMO_WAIT=12  demo 30-light-tuning $LIGHT $SLOW
DEMO_WAIT=12  demo 31-dark-tuning  $BASE $SLOW
DEMO_WAIT=15  demo 32-light-tuned  $LIGHT $SWEEP
DEMO_WAIT=15  demo 33-dark-tuned   $BASE $SWEEP
# when nothing is playing the pencil signs the sheet: halfway through, and finished
DEMO_WAIT=2.5 demo 34-light-writing $LIGHT
DEMO_WAIT=20  demo 35-light-signed  $LIGHT
DEMO_WAIT=20  demo 36-dark-signed   $BASE
# a new version: the badge in the top bar, and the sheet it opens (the badge sits left of the heart)
DEMO_WAIT=8 demo 37-light-update $LIGHT --ei demo_update 1
adb shell input tap $((W * 79 / 100)) $((H * 90 / 1000)); sleep 3; shot 38-light-update-sheet
# a strum: the finger slides across the neck and every string it crosses rings (Note is on by default)
DEMO_WAIT=9 demo 39-light-strum $LIGHT --ei demo_midi 64 --ef demo_cents -14 --ef demo_sweep 20
adb shell input swipe $((W * 28 / 100)) $((H * 90 / 100)) $((W * 72 / 100)) $((H * 90 / 100)) 300; sleep 0.3; shot 40-light-strum-sounding
# the app must really make sound: samples have to leave the tracks of the strummed strings (the releases up to 1.6.0
# were silent and still passed every other check)
sleep 5
played() { adb logcat -d -s PencilTuneTone | tr -d '\r' | grep -qE "played string head=[1-9]"; }
if ! played && [ "$API" -lt 26 ]; then
  # The old x86 emulator is so slow that `input swipe` collapses to DOWN, one MOVE on the start point and UP at the
  # end (seen in its logcat: the finger never crossed a string, and 1.6.0 behaved the same). A finger landing on a
  # string of the neck plays it through the very same layered path, so that is what is checked here instead.
  echo "note: API $API: the swipe gave no move across the strings; landing a finger on a string instead"
  adb shell input tap $((W * 50 / 100)) $((H * 90 / 100)); sleep 5
fi
if ! played; then
  revive "sound check"
  echo "FAIL: the strum made no sound"; adb logcat -d -s PencilTuneTone; fail=1
fi
# fresh start so the headstock setting is 3 + 3 again (the two single-row shots above left it in-line)
adb shell am force-stop $PKG; sleep 1
adb shell am start -W -n "$PKG/.MainActivity" $LIGHT >/dev/null 2>&1; sleep 2
launch .SettingsActivity >/dev/null; sleep 2; shot 27-light-settings
adb shell am start -W -n "$PKG/.MainActivity" $BASE >/dev/null 2>&1
# leave the app in its normal state for the steps below
adb shell am force-stop $PKG; sleep 1
adb shell am start -W -n "$PKG/.MainActivity" $BASE >/dev/null 2>&1; sleep 2
launch .SettingsActivity >/dev/null; sleep 2; shot 15-settings-dark

echo "== back to tuner, tap around the headstock =="
adb shell am force-stop $PKG; sleep 1
launch .MainActivity >/dev/null; sleep 3
SIZE="$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -1)"
W="${SIZE%x*}"; H="${SIZE#*x}"
# pegs, string names, A4 pill, Auto/Manual pill. (The heart and the tuning pill open other screens, so they are skipped here.)
for p in "0.19 0.64" "0.81 0.64" "0.19 0.75" "0.81 0.75" "0.19 0.85" "0.81 0.85" "0.17 0.51" "0.87 0.51"; do
  set -- $p
  X="$(awk -v w="$W" -v f="$1" 'BEGIN{printf "%d", w*f}')"
  Y="$(awk -v h="$H" -v f="$2" 'BEGIN{printf "%d", h*f}')"
  adb shell input tap "$X" "$Y" 2>/dev/null || true
  sleep 1
done
need_fg "after taps"; shot 3-after-taps

echo "== monkey stress =="
ADB_T=300 adb shell monkey -p $PKG --throttle 120 --ignore-security-exceptions --pct-syskeys 0 --pct-appswitch 0 -s 42 600 > "$OUT/api${API}-monkey.txt" 2>&1 || true
launch .MainActivity >/dev/null; sleep 2
need_fg "after monkey"; shot 4-after-monkey

echo "== background / foreground (releases mic) =="
adb shell input keyevent KEYCODE_HOME; sleep 2
launch .MainActivity >/dev/null; sleep 2
need_fg "after resume"; shot 5-resumed

adb logcat -d > "$OUT/api${API}-logcat.txt" || true
if grep -qE "FATAL EXCEPTION|ANR in $PKG|Process: $PKG, PID" "$OUT/api${API}-logcat.txt"; then
  echo "CRASH OR ANR DETECTED:"
  grep -E -B2 -A12 "FATAL EXCEPTION|ANR in $PKG" "$OUT/api${API}-logcat.txt" | head -60
  fail=1
fi
exit $fail
