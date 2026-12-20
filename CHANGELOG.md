# Changelog

All notable changes to Thunderclap are documented here.

## [Unreleased]

### Added
- Shot detection, start-beep detection and timer logic (`core/`), with unit tests.
- Live timer: start beep found in the microphone stream (timestamp fallback with Bluetooth delay compensation), big result and running screens, par beeps, auto-repeat.
- Dry fire mode with click detection or par-only beeps, rep list.
- Drill setup with presets, start delay, par times, expected shots, auto-repeat and rest.
- Beep & detection settings: volume, pitch, duration, test beep, detection presets, sensitivity with a live input meter, echo rejection, calibration.
- History and session review with an editable shot timeline, CSV export and an Analyze video entry.
- Video analysis: pick a clip with the photo picker, Thunderclap finds the start beep and every shot in its audio (Outdoor/Indoor detection, par from the drill or typed in), with a waveform to drag, remove or add shot markers and a live HUD over the player. "Set beep at playhead" covers clips with no audio or no beep.
- Overlay export: Timer, Timer + splits or Full HUD in any corner, size 60-150%, par result, keep or drop the audio; burned in with Media3 Transformer and saved as a new file in Movies/Thunderclap (progress, cancel, original untouched).
- Video scoring without a timer session: a "Score a video" button on the timer screen opens the video screen directly.
- Hit factor scoring on video: Major/Minor, A/C/D/M/NS/P counters, an optional official time from the RO's timer (snaps the last shot to it), and points, time and hit factor (USPSA/IPSC) on the analysis screen.
- Hit factor result on the overlay: after the last shot the preview and the export show HF, points, time, power factor and the hit counts next to the timer (can be switched off).
- Shot detection tuned for phone video audio (automatic gain and noise gate): high-frequency jumps instead of loudness, and the string ends at long pauses unless the next shot is as loud as the string.
- Release readiness: reproducible release build (checked byte-identical from two clean clones), `docs/RELEASING.md`, a draft F-Droid recipe in `fdroid/`, store description and first changelog in fastlane.

### Improved
- The release APK requests only the microphone permission (Media3's network-state and wake-lock permissions are removed).
- `scripts/build-release.sh` refuses a tag that doesn't match `versionName` and prints the unsigned APK's SHA-256.
