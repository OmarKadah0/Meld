#!/usr/bin/env bash
# Omar Music UI check on an emulator: plays a song, opens the player and its queue, closes the queue, and records
# screenshots, UI dumps, frame stats, Java thread dumps and logcat after each step into $2.
set -uo pipefail
APK="$1"
OUT="$2"
PKG=com.gotm.meld
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$OUT"
log() { echo "[$(date +%T)] $*" | tee -a "$OUT/steps.txt"; }

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
dump() {
  local start=$SECONDS
  if timeout 40 adb shell uiautomator dump "/sdcard/$1.xml" > /dev/null 2>&1; then
    adb pull "/sdcard/$1.xml" "$OUT/$1.xml" > /dev/null
    log "ui dump $1 took $((SECONDS - start))s"
  else
    log "ui dump $1 FAILED after $((SECONDS - start))s (app not idle: busy or frozen main thread)"
    return 1
  fi
}
tap() { # tap <dump name> <regex> [bottom|row-start|any] [matches to skip]
  local xy
  if xy=$(python3 "$HERE/ui.py" "$OUT/$1.xml" "$2" "${3:-any}" "${4:-0}"); then
    log "tap '$2' at $xy"
    adb shell input tap $xy
  else
    log "no node matches '$2' in $1"
    return 1
  fi
}
threads() {
  local pid
  pid=$(adb shell pidof "$PKG" | tr -d '\r')
  [[ -n "$pid" ]] || { log "app process gone"; return 1; }
  adb shell "rm -f /data/anr/*" > /dev/null 2>&1
  adb shell kill -3 "$pid"
  sleep 4
  local trace
  trace=$(adb shell ls -t /data/anr/ | tr -d '\r' | head -1)
  if [[ -n "$trace" ]]; then
    adb pull "/data/anr/$trace" "$OUT/$1-threads.txt" > /dev/null
    log "thread dump $1 saved"
  else
    log "no thread dump for $1"
  fi
  adb shell dumpsys gfxinfo "$PKG" > "$OUT/$1-gfxinfo.txt"
  grep -E "Total frames|Janky frames|percentile" "$OUT/$1-gfxinfo.txt" | head -6 | tee -a "$OUT/steps.txt"
}
labels() { [[ -f "$OUT/$1.xml" ]] && grep -o 'content-desc="[^"]\+"' "$OUT/$1.xml" | sort -u | tr '\n' ' ' | sed "s/^/[$1 labels] /" | tee -a "$OUT/steps.txt"; echo; }
step() { shot "$1"; dump "$1"; labels "$1"; threads "$1"; }

adb root > /dev/null; sleep 3; adb wait-for-device
adb shell settings put system screen_off_timeout 1800000
# The HONOR 400 Pro's screen: 1280x2800 at 3.5x, with three-button navigation. Its sizes in dp are what exposed
# the queue's collapse bug, so the emulator takes them on.
adb shell wm size 1280x2800
adb shell wm density 560
adb shell cmd overlay enable com.android.internal.systemui.navbar.threebutton > /dev/null 2>&1 || true
sleep 3
adb shell svc power stayon true
log "installing"
adb install -r -g "$APK" | tail -1
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
sleep 20
shot 00-first-launch; dump 00-first-launch
adb shell am force-stop "$PKG"

# Skip onboarding the way finishing it would.
data=/data/data/$PKG
owner=$(adb shell stat -c %u "$data" | tr -d '\r')
adb shell "mkdir -p $data/shared_prefs && echo \"<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name='completed_v1' value='true' /></map>\" > $data/shared_prefs/metrolist_onboarding.xml && chown -R $owner:$owner $data/shared_prefs && restorecon -R $data/shared_prefs"
log "onboarding marked complete"

adb logcat -c
adb shell am start -a android.intent.action.VIEW -d "https://music.youtube.com/watch?v=dQw4w9WgXcQ" "$PKG" > /dev/null
sleep 30
step 01-after-deeplink

# An older release asks to update first.
if tap 01-after-deeplink '^Not now$'; then sleep 3; dump 01-after-deeplink || true; fi
# Wait for the mini player (its Previous button near the bottom), then open the player from its title.
for attempt in 1 2 3 4 5 6 7 8; do
  python3 "$HERE/ui.py" "$OUT/01-after-deeplink.xml" '^Previous$' bottom > /dev/null && break
  log "mini player not shown yet (attempt $attempt)"
  sleep 8
  dump 01-after-deeplink || true
done
tap 01-after-deeplink '^Previous$' row-start && sleep 6
step 02-player

tap 02-player '^Queue$' && sleep 5
step 03-queue-open
log "probing: back key"
adb shell input keyevent KEYCODE_BACK
sleep 5
step 04-after-back

queue_open() { [[ -f "$OUT/$1.xml" ]] && grep -q 'content-desc="Drag handle"' "$OUT/$1.xml"; }
verdict() { if queue_open "$1"; then log "RESULT $1: queue STILL OPEN"; else log "RESULT $1: queue closed"; fi; }

# Open the queue and close it with its own collapse button, several times, the way the bug was reported.
for round in 1 2; do
  dump "1${round}a-player" || true
  tap "1${round}a-player" '^Queue$' || break
  sleep 4
  step "1${round}b-queue-open"
  tap "1${round}b-queue-open" '^Collapse$' bottom || break
  sleep 4
  step "1${round}c-after-collapse"; verdict "1${round}c-after-collapse"
done

# As in the screen recording: open the queue, scroll it, play another song from it, then press collapse.
read -r w h < <(adb shell wm size | tr -d '\r' | sed -E 's/.*: ([0-9]+)x([0-9]+)/\1 \2/')
for round in 1 2 3; do
  dump "2${round}a-player" || true
  tap "2${round}a-player" '^Queue$' || break
  sleep 4
  log "scrolling the queue"
  adb shell input swipe $((w / 2)) $((h * 70 / 100)) $((w / 2)) $((h * 35 / 100)) 400
  sleep 3
  dump "2${round}b-scrolled" || true
  tap "2${round}b-scrolled" '^Play ' any $((round + 1))
  sleep 6
  step "2${round}c-after-song-tap"
  tap "2${round}c-after-song-tap" '^Collapse$' bottom || break
  sleep 5
  step "2${round}d-after-collapse"; verdict "2${round}d-after-collapse"
  if queue_open "2${round}d-after-collapse"; then
    log "trying the back key"
    adb shell input keyevent KEYCODE_BACK
    sleep 5
    step "2${round}e-after-back"; verdict "2${round}e-after-back"
    break
  fi
done

adb logcat -d > "$OUT/logcat.txt"
adb logcat -b crash -d > "$OUT/crash.txt"
grep -E "ANR in|Application Not Responding|FATAL|Input dispatching timed out" "$OUT/logcat.txt" | head -20 | tee -a "$OUT/steps.txt"
log "done"
