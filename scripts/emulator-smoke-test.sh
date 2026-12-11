#!/usr/bin/env bash
# FluidFlow emulator smoke test.
# Installs the debug APK, launches MainActivity, sends one drag, and checks for crashes.
# Usage: scripts/emulator-smoke-test.sh [path/to/app-debug.apk]
set -uo pipefail

APK_PATH="${1:-app/build/outputs/apk/debug/app-debug.apk}"
PACKAGE_NAME="com.fluidflow.app"
ACTIVITY_NAME="${PACKAGE_NAME}/.MainActivity"
LOG_DIR="${SMOKE_LOG_DIR:-smoke-logs}"

mkdir -p "$LOG_DIR"
RESULT_FILE="$LOG_DIR/result.txt"
STATUS=0

log() { echo "$*" | tee -a "$RESULT_FILE"; }
ok() { log "OK: $*"; }
fail() { echo "::error::$*"; log "FAILED: $*"; STATUS=1; }

dump_state() {
  {
    echo "### adb devices"
    adb devices
    echo "### getprop (graphics / sdk)"
    adb shell getprop ro.build.version.sdk
    adb shell getprop ro.opengles.version
    adb shell getprop ro.hardware.egl
    echo "### logcat (last 800 lines)"
    adb logcat -d -t 800
    echo "### crash buffer"
    adb logcat -d -b crash
    echo "### activities"
    adb shell dumpsys activity activities
    echo "### window"
    adb shell dumpsys window
    echo "### SurfaceFlinger layers"
    adb shell dumpsys SurfaceFlinger --list
  } > "$LOG_DIR/device-state.txt" 2>&1
}

process_alive() {
  [ -n "$(adb shell pidof "$PACKAGE_NAME" 2>/dev/null | tr -d '\r')" ]
}

resumed_activity() {
  adb shell dumpsys activity activities 2>/dev/null |
    grep -E "topResumedActivity|mResumedActivity|ResumedActivity" | head -n 1
}

log "== FluidFlow emulator smoke test =="
log "APK: $APK_PATH"

# 1. APK present and non-trivial.
if [ ! -f "$APK_PATH" ]; then
  fail "APK not found at $APK_PATH"
  dump_state
  exit 1
fi
APK_SIZE=$(stat -c%s "$APK_PATH")
if [ "$APK_SIZE" -lt 10000 ]; then
  fail "APK is too small: $APK_SIZE bytes"
else
  ok "APK present ($APK_SIZE bytes)"
fi

# 2. Wait for the device and for boot to complete.
adb wait-for-device || fail "adb wait-for-device failed"
BOOTED=0
for _ in $(seq 1 90); do
  if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
    BOOTED=1
    break
  fi
  sleep 2
done
if [ "$BOOTED" -eq 1 ]; then
  ok "emulator booted"
  adb shell input keyevent 82 >/dev/null 2>&1 || true
else
  fail "emulator did not finish booting"
  dump_state
  exit 1
fi

log "GLES version: $(adb shell getprop ro.opengles.version | tr -d '\r')"
log "SDK level: $(adb shell getprop ro.build.version.sdk | tr -d '\r')"

# 3. Install the APK.
adb uninstall "$PACKAGE_NAME" >/dev/null 2>&1 || true
INSTALL_OUT=$(adb install -r "$APK_PATH" 2>&1)
log "$INSTALL_OUT"
if echo "$INSTALL_OUT" | grep -q "Success"; then
  ok "APK installed"
else
  fail "adb install did not report Success"
fi

if adb shell pm path "$PACKAGE_NAME" | grep -q "package:"; then
  ok "package $PACKAGE_NAME is installed"
else
  fail "package $PACKAGE_NAME is not installed"
fi

# 4. Launch MainActivity and check the reported status.
adb logcat -c || true
START_OUT=$(adb shell am start -W -n "$ACTIVITY_NAME" 2>&1)
log "$START_OUT"
if echo "$START_OUT" | grep -q "Status: ok"; then
  ok "MainActivity launch reported Status: ok"
else
  fail "MainActivity launch did not report Status: ok"
fi
if echo "$START_OUT" | grep -qi "Error:"; then
  fail "am start reported an error"
fi

sleep 8

# 5. Process must stay alive after the first frames.
if process_alive; then
  ok "process is running after launch"
else
  fail "process is not running after launch"
fi

RESUMED=$(resumed_activity)
log "resumed: ${RESUMED:-<none>}"
if echo "$RESUMED" | grep -q "$PACKAGE_NAME"; then
  ok "FluidFlow is the resumed activity"
else
  fail "FluidFlow is not the resumed activity"
fi

# 6. One drag, then check that the app survives touch input.
adb shell input swipe 540 1200 900 700 600 >/dev/null 2>&1
sleep 3
if process_alive; then
  ok "process is running after a drag gesture"
else
  fail "process died after a drag gesture"
fi

# 7. No crash in the crash buffer for our package.
CRASH_LOG=$(adb logcat -d -b crash 2>/dev/null | tr -d '\r')
if echo "$CRASH_LOG" | grep -q "$PACKAGE_NAME"; then
  fail "crash log contains $PACKAGE_NAME"
  log "$CRASH_LOG"
else
  ok "crash buffer is clean"
fi

# 8. The surface is registered with the compositor.
if adb shell dumpsys SurfaceFlinger --list 2>/dev/null | grep -q "$PACKAGE_NAME"; then
  ok "SurfaceFlinger lists a FluidFlow layer"
else
  log "note: SurfaceFlinger layer name not matched (not treated as a failure)"
fi

# 9. Screenshot for the artifact.
adb exec-out screencap -p > "$LOG_DIR/launch.png" 2>/dev/null || true
if [ -f "$LOG_DIR/launch.png" ] && [ "$(stat -c%s "$LOG_DIR/launch.png")" -gt 10000 ]; then
  ok "screenshot captured ($(stat -c%s "$LOG_DIR/launch.png") bytes)"
else
  log "note: screenshot was not captured"
fi

dump_state

if [ "$STATUS" -eq 0 ]; then
  log "SMOKE TEST PASSED"
else
  log "SMOKE TEST FAILED"
fi
exit "$STATUS"
