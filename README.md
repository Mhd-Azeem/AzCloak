# AZ Browser
Fresh Android browser foundation using GeckoView. Nexus-inspired vector icon (temporary recreation, not the approved original PNG).
## Current scope
Native navigation dock, address/search input, tabs, back/forward, refresh, home, external HTTP(S) intents, ABI-specific Android APKs.
## Not implemented
Private browsing, downloads, bookmarks, history, persistent sessions, content blocking, permissions UI, advanced memory eviction, Mozilla Android Components, extensions, offline mode, developer tools and other production hardening. Address bar currently tracks explicitly entered URLs only; redirects and link navigation need integration. No benchmark or security claims.
## Build
JDK 17, Android SDK 37.2, Gradle 9.4.1. Run gradle :app:assembleRelease :app:lintRelease (unsigned locally). GitHub Actions assembles and verifies signed release candidates on main and jarvis/azbrowser-* branches. GeckoView is MPL 2.0; review bundled third-party notices before public distribution.

## Release pipeline
Android release APKs preserve package ID `com.az.browser` and use the increasing workflow run number as versionCode. Signed artifacts are non-debuggable, standalone ABI APKs. Native libraries load directly from the APK (AGP-aligned and uncompressed), avoiding an additional extracted copy at installation time. Verification checks ZIP integrity, ABI, 64-bit ELF/ZIP 16KB alignment, version, manifest flags and signature. Android 15 x86-64 emulator tests install, launch and reinstall the exact signed artifact. ARM64 installation is tested on that emulator only if ARM64 translation is advertised. Physical ARM devices remain unverified.

### Persistent release signing
The repository owner must configure the existing persistent AZ Browser release keystore and credentials via private GitHub Actions repository secrets:
- `AZ_BROWSER_SIGNING_KEY_B64`: base64 of the keystore file
- `AZ_BROWSER_STORE_PASSWORD`: keystore password
- `AZ_BROWSER_KEY_ALIAS`: signing key alias
- `AZ_BROWSER_KEY_PASSWORD`: private key password

Never commit credentials or the keystore. Back up the key securely. Do not replace an established signer: the release workflow compares the SHA-256 signer fingerprint with the latest stable-signed release and refuses a mismatch or older version code. Earlier ephemeral debug releases were signed with different keys; they cannot be updated in place with a new stable signing identity.

If no secrets are configured or the build is on a test branch, CI makes a disposable key for a non-debuggable **CI-only** install candidate (download under Actions, artifact `android-ci-only-install-apks`). It must not be distributed as a public update. Public GitHub Release publication is gated on persistent signing and both Android and Windows build checks. No credentials are stored in the artifact. Windows EXE is unsigned and requires WebView2.

### Android installation diagnosis
Use `AZ-Browser-arm64-v8a.apk` for an ARM64 phone such as the Nubia V70 Max with compatible OS ABI. Confirm the file checksum against `APK-SHA256SUMS.txt` and APK version. Do not uninstall a working app simply to try a candidate. An existing debug-signed installation may reject an update with a different key. If a fresh install still fails, use Android platform tools on your own trusted computer to collect the precise PackageManager error:
```sh
adb shell getprop ro.product.cpu.abilist
adb install -r AZ-Browser-arm64-v8a.apk
```
The exact `INSTALL_FAILED_...` error distinguishes incompatible signatures, low storage, unsupported ABI, malformed packages and policy issues. No phone-specific success claim is made without testing the actual device. Disable USB debugging again when finished.
