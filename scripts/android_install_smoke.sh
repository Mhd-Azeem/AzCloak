#!/usr/bin/env bash
set -euo pipefail
adb install release/AZ-Browser-x86_64.apk
adb shell am start -W -n com.az.browser/.MainActivity | tee /tmp/az-browser-launch.txt
grep -q 'Status: ok' /tmp/az-browser-launch.txt
sleep 8
adb shell pidof com.az.browser
adb install -r release/AZ-Browser-x86_64.apk
# Google APIs images may advertise ARM translation. Check the actual ARM APK
# against PackageManager where that ABI is available, on the CI emulator only.
if adb shell getprop ro.product.cpu.abilist | tr -d '\r' | tr ',' '\n' | grep -qx arm64-v8a; then
  adb uninstall com.az.browser
  adb install release/AZ-Browser-arm64-v8a.apk
  adb shell pm path com.az.browser
  echo "ARM64 translated emulator installation passed; physical ARM hardware still untested."
else
  echo "ARM64 translation unavailable; ARM64 verified statically only."
fi
