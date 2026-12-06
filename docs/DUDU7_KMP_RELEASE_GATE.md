# Dudu7 KMP migration and release gate (#215)

Original MetroList v14.1.0, upstream commit 411fe605776ef01889297f6ee71e9d78ec2620c0.
Shared code stays upstream-owned; vehicle-specific code resides in Android source sets. Exception #222: opt-in embedded vehicle queue parameters in shared QueueScreen.kt; all upstream callers retain their existing defaults. This small, documented seam avoids maintaining a copy of the KMP queue logic.
Production 13.7.83 (1370092) remains unchanged.

## Build variants
- Standard: `./gradlew :androidApp:assembleDebug`.
- Isolated preview: `./gradlew :androidApp:assembleDebug -Pdudu7Preview=true`.
- In-place candidate: `./gradlew :androidApp:assembleDebug -Pdudu7Candidate=true -Pdudu7VersionCode=<monotonically increasing code>` with KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD set through the existing secure signing process. Candidate is not a release. FM is included in both Dudu7 builds and selected only on detected FYT hardware. CI uses the previously released persistent debug identity for one unpublished in-place device-test APK, verifies its certificate, then removes temporary signing material. Back up the current installation before installing this candidate.

## Mandatory gates before publication
1. All KMP builds and tests pass (including V38 conversion, both ARM ABIs and standard regression).
2. On real Dudu7: FM start/stop and source changes, steering next/previous, RDS/AF, WebRadio MP3/HLS, no overlapping audio, notifications and volume, rotation, playlist/data/download/backup migration and process death; TCL D-pad and back/focus tests.
3. Candidate certificate exactly matches SHA-256 `138bf5c8338174eb09a847b7a1e60462b6ca1a108b04d512cc79fcfc150a06ee`. Package exactly `com.metrolist.music.dudu7.debug`, versionCode strictly greater than 1370092 and any subsequently published version. Validate with aapt and apksigner, preserve actual APK SHA-256, arm64-v8a and armeabi-v7a. Do not copy production keys into the new branch.
4. Only after successful device testing and approval, publish the APK and dudu7-update.json using the original updater contract. Never publish preview artifacts or use original MetroList's updater.
5. Replace the old Android-v13 build/release/sync jobs with KMP-aware workflows before merging. Never replace main by force. Pull upstream via common Git history and review variant seams; keep shared untouched unless a specifically documented necessity arises.

Known gaps: physical verification of the corrected 50:50 vehicle UI, cover gestures/video, menu contrast, queue, HTTP WebRadio and legacy cached downloads. HTTP support restored in #218; first FM device test successful. Neither migration nor publication is approved by a green compile alone.

## Controlled KMP updater publication (#224)
The branch-specific `.github/workflows/dudu7-kmp-publish.yml` publishes only an exact successful KMP CI candidate after device testing and approval. It does not publish on ordinary source pushes. To activate it, commit `docs/dudu7-kmp-release-request.json` on the KMP branch with numeric `run_id`, exact 40-character `candidate_sha`, boolean `device_test_approved: true`, and nonempty `device_test_evidence` describing the real device checks and approval. Do not create the request before those checks. The job compares the candidate source tree to HEAD, verifies the completed four-job CI, downloads its immutable named dudu7 artifact, checks signing, ABI, versionCode and SHA-256, compares the generated update manifest, creates a draft release and publishes only after asset upload verification. No main-branch change, no legacy rebuild, no automatic publication of an untested candidate.
