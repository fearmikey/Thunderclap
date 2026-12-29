# Thunderclap - Guidelines for AI Agents & Developers

## AGENT WORKFLOW & CODE MAP (.agent_manifest.json)

### MANDATORY CODE MAP CONSULTATION
Before attempting any code modification, agents **MUST** consult `.agent_manifest.json` to identify the architectural pattern, data flow and the specific files responsible for the feature. Do not guess file paths.

### MANIFEST MUST BE UPDATED WITH EVERY CHANGE
Any change to the app **MUST** include a matching update to `.agent_manifest.json` in the same change (same edit session and same commit). This applies whenever you:
* Add, rename, move, or delete a source file or asset.
* Add, remove, or change a feature, preference, or UI screen.
* Change data flow, interfaces between layers, or object-graph construction.
* Change build configuration (Gradle, version catalog, SDK levels, dependencies) or the app version.
* Fix or introduce an item listed under `known_gaps_and_stubs`.

When updating, also bump `manifest_meta.last_updated` (and `manifest_meta.app_version` on releases). Keep paths repo-relative and accurate.

### GIT COMMIT ATTRIBUTION
Do **NOT** add AI attribution to commits or PRs: no `Co-Authored-By: Claude ...` (or any AI co-author) trailers and no "Generated with Claude Code" lines. Commits are authored by the repository owner only.

## PROJECT CONVENTIONS

* **Distribution:** F-Droid. No Google Play Services, Firebase, ML Kit, proprietary or telemetry libraries, and no prebuilt binaries checked into the repo. Dependencies must be GPLv3-compatible and come from Maven Central / Google Maven. Ask the owner before adding any binary data file (fonts, models, sounds).
* **No network:** the app has no INTERNET permission and must never get one. Everything (timing, history, video analysis and export) happens on the device.
* **Microphone:** used only while a string is being timed, on the sensitivity test and during calibration. Never record or store raw audio from the timer; only shot times are saved.
* **Video:** picked with the system photo picker (no storage permission), analyzed and exported on the device; exports are new files in `Movies/Thunderclap`, the original is never modified.
* **App name:** the display name is "Thunderclap" (launcher label `app_name`, UI text, fastlane `title.txt`, README, release titles). Identifiers: GitHub repo `Thunderclap`, `rootProject.name`, APK file names (`Thunderclap-X.Y.Z.apk`), `APP_NAME` in `scripts/build-release.sh`, package `com.fearmikey.thunderclap`.
* **Architecture:** single-activity Compose app. Pure timing/detection logic lives in `core/` (no Android imports, JVM unit tested): `TimerMachine` (state reducer), `ShotDetector`, `BeepDetector`, `StringAnalyzer`, `Hud`, `ShotString`, `Drill`. Android code (audio engine, video decode/export, storage, UI) calls into `core/`; keep new logic there whenever it can be tested without a device.
* **Timing accuracy:** shot times come from audio sample positions, never from UI callbacks or `System.currentTimeMillis()`. The live timer aligns its start beep by detecting it in the microphone stream (fallback: AudioTrack/AudioRecord timestamps).
* **Design:** the reference mockups are in `docs/design/` (always-dark theme, blaze orange `#FF6A1A` for live fire, cyan `#35C8E0` for dry fire, condensed tabular digits). Colors and type tokens are in `ui/theme/Theme.kt`; don't hard-code other colors.
* **Strings:** all UI text goes in string resources, never inline: `strings_common.xml` (shared actions), `strings_app.xml` (screens); `strings.xml` keeps the app name. Positional format args (`%1$s`), plurals for counts. US English.
* **Reproducible builds:** keep the `ArtProfile` task disabling and `dependenciesInfo` block in `app/build.gradle.kts`, keep the release build type without a `signingConfig`, and never add path-, time- or machine-dependent build inputs.

## RELEASE WORKFLOW

When the owner asks for a release ("do a release", "cut 0.2.0"), the agent runs all of these steps. That request is the approval to commit, tag, push `master` + the tag, build, and publish the GitHub release. It is **not** approval to push to the fdroiddata fork.

1. **Version:** bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`. Never add to an already released `CHANGELOG.md` section.
2. **Changelogs:** `## [X.Y.Z] - YYYY-MM-DD` in `CHANGELOG.md` (Added / Improved / Fixed) and `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (short bullets, under 500 characters).
3. **README.md:** update features if user-visible behavior changed.
4. **Manifest:** update `.agent_manifest.json` (`app_version`, `last_updated`, affected entries).
5. **Commit and tag:** `Release X.Y.Z: <summary>`, annotated tag `vX.Y.Z` ("Thunderclap X.Y.Z"). A pushed tag is never moved: fix forward.
6. **Signed APK:** `scripts/build-release.sh vX.Y.Z` on the owner's machine (keystore config in `~/.config/thunderclap-release/release.env`; never read, print or grep that file, never ask for the password). Output `dist/vX.Y.Z/Thunderclap-X.Y.Z.apk`.
7. **GitHub release:** `gh release create vX.Y.Z dist/vX.Y.Z/*.apk --title "Thunderclap X.Y.Z" --notes "<CHANGELOG section>"`.
   The signing certificate SHA-256 the build prints must be `39d060f87203bba9fbedb5e22716efd3e02eac799ddcde8a98a4c07663c1cf5f`; if it differs, stop and tell the owner.
8. **F-Droid:** the inclusion MR is <https://gitlab.com/fdroid/fdroiddata/-/merge_requests/64906> (opened 2026-12-29; check its state first). While it is open, its recipe must be moved to each new release, after the GitHub release has its APK (ask before pushing to the fork). After it is merged, new tags are picked up automatically.
