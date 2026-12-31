#!/usr/bin/env bash
set -euo pipefail

# Nothing from the keystore, including the passwords, is printed or uploaded.
umask 077
temp=$(mktemp -d "${RUNNER_TEMP:-/tmp}/azbrowser-sign.XXXXXX")
trap 'rm -rf "$temp"' EXIT
keystore="$temp/az-browser.keystore"
tools="${ANDROID_HOME:?}/build-tools/36.0.0"
mkdir -p release

if [[ -n "${AZ_BROWSER_SIGNING_KEY_B64:-}" || -n "${AZ_BROWSER_STORE_PASSWORD:-}" || -n "${AZ_BROWSER_KEY_ALIAS:-}" || -n "${AZ_BROWSER_KEY_PASSWORD:-}" ]]; then
  : "${AZ_BROWSER_SIGNING_KEY_B64:?Required persistent signing secret}"
  : "${AZ_BROWSER_STORE_PASSWORD:?Required persistent signing secret}"
  : "${AZ_BROWSER_KEY_ALIAS:?Required persistent signing secret}"
  : "${AZ_BROWSER_KEY_PASSWORD:?Required persistent signing secret}"
  printf '%s' "$AZ_BROWSER_SIGNING_KEY_B64" | base64 --decode > "$keystore"
  signing_kind=stable
else
  # A disposable key is allowed solely for CI verification / candidate downloads.
  # Public release is gated on signing_kind=stable.
  export AZ_BROWSER_STORE_PASSWORD
  AZ_BROWSER_STORE_PASSWORD=$(openssl rand -hex 24)
  export AZ_BROWSER_KEY_PASSWORD="$AZ_BROWSER_STORE_PASSWORD"
  export AZ_BROWSER_KEY_ALIAS=ci-preview
  echo "::add-mask::$AZ_BROWSER_STORE_PASSWORD"
  keytool -genkeypair -noprompt -keystore "$keystore" -storetype PKCS12 \
    -storepass:env AZ_BROWSER_STORE_PASSWORD -keypass:env AZ_BROWSER_KEY_PASSWORD \
    -alias "$AZ_BROWSER_KEY_ALIAS" -keyalg RSA -keysize 3072 -validity 365 \
    -dname "CN=AZ Browser CI Candidate,O=AZ Browser"
  signing_kind=ci-only
fi

for abi in arm64-v8a armeabi-v7a x86_64; do
  unsigned="app/build/outputs/apk/release/app-$abi-release-unsigned.apk"
  apk="release/AZ-Browser-$abi.apk"
  test -s "$unsigned"
  "$tools/apksigner" sign --ks "$keystore" \
    --ks-key-alias "$AZ_BROWSER_KEY_ALIAS" \
    --ks-pass env:AZ_BROWSER_STORE_PASSWORD \
    --key-pass env:AZ_BROWSER_KEY_PASSWORD \
    --v1-signing-enabled false --v2-signing-enabled true \
    --v3-signing-enabled true --v4-signing-enabled false \
    --out "$apk" "$unsigned"
  bash scripts/check_release_apk.sh "$apk" "$abi" "$GITHUB_RUN_NUMBER" "$temp"
  fingerprint=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$temp/signature.txt")
  [[ "$fingerprint" =~ ^[0-9A-Fa-f]{64}$ ]]
  if [[ -f release/ANDROID-SIGNER-SHA256.txt ]]; then
    [[ "$fingerprint" == "$(cat release/ANDROID-SIGNER-SHA256.txt)" ]]
  else
    printf '%s\n' "$fingerprint" > release/ANDROID-SIGNER-SHA256.txt
  fi
done

(cd release && sha256sum *.apk > APK-SHA256SUMS.txt)
if [[ "$signing_kind" == ci-only ]]; then
  cat >release/CI-INSTALL-CANDIDATE.txt <<'EOF'
CI-only install candidate (non-debuggable release configuration).
This APK uses a disposable CI key and must not be distributed as a public update.
Do not uninstall a working installation just to try this candidate.
Choose arm64-v8a on ARM64 Android 15; use x86_64 only on an x86_64 emulator.
If Android rejects installation, retain the exact PackageInstaller/ADB error.
EOF
  echo "::notice::Persistent Android signing is not configured. Publication will be skipped; CI-only candidate available after smoke tests."
fi
chmod a+r release/*.apk release/*.txt
echo "signing_kind=$signing_kind" >> "$GITHUB_OUTPUT"
