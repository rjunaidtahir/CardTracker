#!/bin/bash
# One check on the running emulator: smoke, screens, database or update.
new=app/build/outputs/apk/debug/app-debug.apk
case "$1" in
  smoke) adb install -r "$new" && python3 .github/scripts/smoke.py first ;;
  screens) adb install -r "$new" && python3 .github/scripts/smoke.py screens ;;
  database) ./gradlew connectedDebugAndroidTest --no-daemon ;;
  update) python3 .github/scripts/upgrade.py old.apk "$new" ;;
esac
