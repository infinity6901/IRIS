#!/bin/sh
# Prints why device tests failed. Run while the emulator is still up.
echo "== Failed tests"
grep -rh -A25 -E '<(failure|error)>' app/build/outputs/androidTest-results/connected | head -80
echo "== Crashes and native errors"
adb logcat -d | grep -E 'AndroidRuntime|FATAL|UnsatisfiedLinkError|IrisCamera|mediapipe|SecurityException|DEBUG   :' | tail -120
