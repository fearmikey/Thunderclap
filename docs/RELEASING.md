# Releasing Thunderclap

Thunderclap ships as a signed APK on GitHub releases, and later on F-Droid. F-Droid builds every tag
from source and, with reproducible builds, publishes the APK signed with my key only if its own
unsigned build is byte-identical to mine. So a release APK must always come from a clean clone of a
pushed tag, never from an incremental Android Studio build.

## One-time setup (Tower)

1. Release keystore somewhere outside the repo (never commit `*.jks`; `.gitignore` blocks it).
2. Signing config in `~/.config/thunderclap-release/release.env`, `chmod 600`:
   ```bash
   KEYSTORE='/path/to/Thunderclap-release.jks'
   KS_PASS='keystore password'
   KEY_PASS='key password'   # optional, defaults to KS_PASS
   KEY_ALIAS='alias'         # optional
   ```
   Agents never read, print or grep this file and never ask for the password. Without the file,
   pass the keystore as the second argument and type the passwords when asked.
3. Android SDK in `~/Android/Sdk` (or `ANDROID_HOME`) with build-tools for `apksigner`. The Gradle
   daemon wants JDK 25 (`gradle/gradle-daemon-jvm.properties`); Gradle provisions it if missing.

## Every release

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. `CHANGELOG.md`: turn `## [Unreleased]` into `## [X.Y.Z] - YYYY-MM-DD` (Added / Improved / Fixed).
3. `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`: short bullets, under 500 characters.
4. README features and `.agent_manifest.json` (`app_version`, `last_updated`) if anything changed.
5. Commit `Release X.Y.Z: <summary>`, annotated tag `vX.Y.Z` ("Thunderclap X.Y.Z"), push `master` and
   the tag. A pushed tag is never moved; fix forward with a new version.
6. Build and sign:
   ```bash
   scripts/build-release.sh vX.Y.Z
   ```
   It clones the repo into a temp dir, checks out the tag, runs `git clean -dffx` and
   `./gradlew assembleRelease` (exactly what F-Droid does), refuses a tag that isn't `v<versionName>`,
   prints the unsigned APK's SHA-256, and signs with v2+v3 only and `--alignment-preserved` (no v1 JAR
   signature, no re-alignment), so F-Droid can copy the signature onto its own build.
   Output: `dist/vX.Y.Z/Thunderclap-X.Y.Z.apk`, plus the signing certificate's SHA-256.
7. GitHub release:
   ```bash
   gh release create vX.Y.Z dist/vX.Y.Z/Thunderclap-X.Y.Z.apk \
       --title "Thunderclap X.Y.Z" --notes "<the CHANGELOG section>"
   ```

The first time, put the certificate SHA-256 printed in step 6 into `AllowedAPKSigningKeys` in
`fdroid/com.fearmikey.thunderclap.yml` (or check it with
`apksigner verify --print-certs dist/vX.Y.Z/Thunderclap-X.Y.Z.apk`).

## Checking reproducibility yourself

Build the same commit twice from two fresh clones in different directories and compare:

```bash
for d in /tmp/rb1 /tmp/rb2; do
  git clone -q https://github.com/fearmikey/Thunderclap "$d" && git -C "$d" checkout -q vX.Y.Z
  (cd "$d" && ./gradlew -q --no-daemon assembleRelease)
done
cmp /tmp/rb1/app/build/outputs/apk/release/app-release-unsigned.apk \
    /tmp/rb2/app/build/outputs/apk/release/app-release-unsigned.apk && echo identical
```

What keeps it reproducible (don't remove): the release build type has no `signingConfig`, the
`ArtProfile` tasks are disabled (the compiled baseline profile isn't byte-stable), the
`dependenciesInfo` block keeps Google's signed dependency blob out of the APK, the configuration cache
is off, and there are no path-, time- or machine-dependent build inputs (no build timestamps, no
`git describe` in the version).

The release APK requests only `RECORD_AUDIO`: `app/src/release/AndroidManifest.xml` removes the
`ACCESS_NETWORK_STATE` and `WAKE_LOCK` permissions Media3 merges in. Check any release with
`aapt2 dump badging <apk> | grep uses-permission` (debug builds still carry both).

## F-Droid

Not yet. Two prerequisites before the fdroiddata inclusion MR:

- **Make the GitHub repo public.** It is private today; F-Droid can only build public source.
- **Wait until 2027-03-19.** fdroiddata closes new-app MRs for repos maintained less than about three
  months, and the repo was created on 2026-12-19.

The draft recipe is `fdroid/com.fearmikey.thunderclap.yml` (one universal APK, `Binaries` pointing at
the GitHub release APK, `AutoUpdateMode: Version`, `UpdateCheckMode: Tags`). Before the MR, fill in the
tag's full commit SHA and `AllowedAPKSigningKeys`, then lint and build it with fdroidserver on Tower
(`fdroid rewritemeta`, `fdroid lint`, `fdroid checkupdates`, `fdroid build`), as for my other apps.

F-Droid reads the store text, icon, changelogs and screenshots from `fastlane/metadata/android/en-US/`
at the tagged commit, so metadata changes show up with the next release. Phone screenshots
(`images/phoneScreenshots/`) are still to do.

People who install the GitHub APK can update to the F-Droid build (and back) only because both carry
my signature; that's what reproducible builds buy.
