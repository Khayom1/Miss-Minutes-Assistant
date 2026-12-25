#!/usr/bin/env bash
set -euo pipefail
args=()
case "${DIAGNOSTIC_SCOPE:?}" in
  focused) args+=(-Pandroid.testInstrumentationRunnerArguments.class=com.khayom1.missminutes.device.CalendarOutcomeAndroidTest) ;;
  compose-overlay) ;;
  *) exit 2 ;;
esac
status=0
./gradlew --no-daemon connectedDebugAndroidTest "${args[@]}" || status=$?
if (( status != 0 )); then
  # Synthetic isolated emulator only; bounded crash-tag evidence before teardown.
  adb logcat -d -s AndroidRuntime:E 2>/dev/null | tail -n 100 || true
fi
exit "$status"
