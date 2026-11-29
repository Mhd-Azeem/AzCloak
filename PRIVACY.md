# AZ Cloak privacy policy

AZ Cloak processes user-selected photos on the device. The applications contain no accounts, telemetry, advertisements, network inference, or cloud photo uploads. The Android application requests no network permission.

Selected images and unsaved candidates are held in memory during use. Explicit exports are written to the Android gallery or the Windows folder you select. The applications store a local history of export names, which can be cleared in the History view. Clearing history leaves exported files in place. Android sharing passes the selected export to the receiving app you choose.

The pretrained image classifier is part of the installed native engine. Its inputs, gradients and scores stay on the device. The verification view reads only the images you select.

v0.3.0 packages two classification checkpoints in the native engine. Research-only MobileNetV2 and CLIP evaluation uses generated fixtures and is separate from both apps.

Consent Shield uses a random record identifier and a locally generated signing key. Signed exports contain the public key, a stable key fingerprint, the creation timestamp and selected restrictions. Repeated use of the same key is linkable by that fingerprint. Private keys remain in Android Keystore or Windows CNG. Consent Shield verification runs on the device; external compliance testing is deferred.

AZ AI Consent has no external service integration. Its Python detector reads local files and reports observations without network access. Optional future external interoperability testing requires separate authorization. Universal records use the same local signing key facilities as Consent Shield.

Pixel Inspector performs OCR locally. Android installs only bundled English language data into app-private storage. Windows sends pixels through standard input to a locally installed Tesseract process. No photos or OCR transcripts are transmitted by AZ Cloak.
