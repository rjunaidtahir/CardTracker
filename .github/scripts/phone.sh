#!/bin/bash
# One check on the running emulator: smoke, database or update.
new=app/build/outputs/apk/debug/app-debug.apk
case "$1" in
  smoke) adb install -r "$new" && python3 .github/scripts/smoke.py ;;
  database) ./gradlew connectedDebugAndroidTest --no-daemon ;;
  update) python3 .github/scripts/upgrade.py old.apk "$new" ;;
esac
