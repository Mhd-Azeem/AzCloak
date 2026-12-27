# AZ Browser
Fresh Android browser foundation using GeckoView. Nexus-inspired vector icon (temporary recreation, not the approved original PNG).
## Current scope
Native navigation dock, address/search input, tabs, back/forward, refresh, home, external HTTP(S) intents, ABI-specific debug APKs.
## Not implemented
Private browsing, downloads, bookmarks, history, persistent sessions, content blocking, permissions UI, advanced memory eviction, Mozilla Android Components, extensions, offline mode, developer tools and production signing. Address bar currently tracks explicitly entered URLs only; redirects and link navigation need integration. No benchmark or security claims.
## Build
JDK 17, Android SDK 36, Gradle 8.11.1. Run gradle :app:assembleDebug :app:lintDebug. GitHub Actions builds debug artifacts on main. GeckoView is MPL 2.0; review bundled third-party notices before public distribution.

## Release pipeline
AGP 9.2.1, Gradle 9.4.1, JDK 17, Android API 37. Combined CI publishes a preview only after both builds and Android lint/signature checks pass. APKs are debug-signed; Windows EXE unsigned and requires WebView2. Device tests pending.
