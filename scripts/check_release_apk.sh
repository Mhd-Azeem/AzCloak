#!/usr/bin/env bash
set -euo pipefail
apk="$1"
abi="$2"
version="$3"
report="$4"
tools="${ANDROID_HOME:?}/build-tools/36.0.0"
mkdir -p "$report"

"$tools/apksigner" verify --verbose --print-certs "$apk" > "$report/signature.txt"
grep -Eq '^Verified using v2 scheme.*: true$' "$report/signature.txt"
"$tools/aapt" dump badging "$apk" > "$report/badging.txt"
"$tools/aapt" dump xmltree "$apk" AndroidManifest.xml > "$report/manifest.txt"
grep -Fq "package: name='com.az.browser' versionCode='$version'" "$report/badging.txt"
grep -Fxq "sdkVersion:'26'" "$report/badging.txt"
grep -Fxq "targetSdkVersion:'35'" "$report/badging.txt"
grep -Eq "^native-code: '$abi'[[:space:]]*$" "$report/badging.txt"
if grep -E "^(application-debuggable|package: .*split=)" "$report/badging.txt"; then
  echo "Reject debuggable or incomplete split APK" >&2; exit 1
fi
if grep -E 'android:(debuggable|testOnly).*=(\(type [^)]*\))?0x(ffffffff|1)([[:space:]]|$)' "$report/manifest.txt"; then
  echo "Reject debug or test-only manifest" >&2; exit 1
fi

# Native libs are stored directly in the APK; enforce 16 KB ZIP alignment
# on the 64-bit ABIs and check ELF PT_LOAD alignment for each library.
page=16
[[ "$abi" == armeabi-v7a ]] && page=4
"$tools/zipalign" -c -P "$page" 4 "$apk"
python3 scripts/verify_release_apk.py "$apk" "$abi"
cat "$report/badging.txt" "$report/signature.txt"
