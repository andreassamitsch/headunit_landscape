# Dudu7 KMP migration and release gate (#215)

Original MetroList v14.1.0, upstream commit 411fe605776ef01889297f6ee71e9d78ec2620c0.
Shared code stays upstream-owned; vehicle-specific code resides in Android source sets.
Production 13.7.83 (1370092) remains unchanged.

## Build variants
- Standard: `./gradlew :androidApp:assembleDebug`.
- Isolated preview: `./gradlew :androidApp:assembleDebug -Pdudu7Preview=true`.
- Isolated FM device test: add `-Pdudu7HardwareTest=true` to the preview. Only explicitly activate FM on an actual FYT device; never on TV or phone. No production signing.
- In-place candidate: `./gradlew :androidApp:assembleDebug -Pdudu7Candidate=true -Pdudu7VersionCode=<monotonically increasing code>` with KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD set through the existing secure signing process. Candidate is not a release. Hardware test flag is deliberately incompatible with candidate.

## Mandatory gates before publication
1. All KMP builds and tests pass (including V38 conversion, both ARM ABIs and standard regression).
2. On real Dudu7: FM start/stop and source changes, steering next/previous, RDS/AF, WebRadio MP3/HLS, no overlapping audio, notifications and volume, rotation, playlist/data/download/backup migration and process death; TCL D-pad and back/focus tests.
3. Candidate certificate exactly matches SHA-256 `138bf5c8338174eb09a847b7a1e60462b6ca1a108b04d512cc79fcfc150a06ee`. Package exactly `com.metrolist.music.dudu7.debug`, versionCode strictly greater than 1370092 and any subsequently published version. Validate with aapt and apksigner, preserve actual APK SHA-256, arm64-v8a and armeabi-v7a. Do not copy production keys into the new branch.
4. Only after explicit device-test approval, enable verified physical FM in production variant and publish the APK and dudu7-update.json using the original updater contract. Never publish preview artifacts or use original MetroList's updater.
5. Replace the old Android-v13 build/release/sync jobs with KMP-aware workflows before merging. Never replace main by force. Pull upstream via common Git history and review variant seams; keep shared untouched unless a specifically documented necessity arises.

Known gaps: the new adaptive panel is not yet a pixel-identical recreation of 13.7.83; FM is an explicit device-test feature; HTTPS-only WebRadio; legacy downloads must be tested with actual cached data. Neither migration nor publication is approved by a green compile alone.
