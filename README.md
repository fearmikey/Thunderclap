<h1 align="center"><img src="docs/readme/header.svg" width="100%" alt="Thunderclap"></h1>

<p align="center">
  <a href="https://github.com/fearmikey/Thunderclap/releases/latest"><img src="https://img.shields.io/github/v/release/fearmikey/Thunderclap?style=for-the-badge&color=FF6A1A&labelColor=0C0D0F&label=release" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-FF6A1A?style=for-the-badge&labelColor=0C0D0F" alt="Android 10+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-35C8E0?style=for-the-badge&labelColor=0C0D0F" alt="license GPL-3.0"></a>
  <img src="https://img.shields.io/badge/network-none-35C8E0?style=for-the-badge&labelColor=0C0D0F" alt="network none">
</p>

<p align="center">
  <a href="#course-of-fire">Course of fire</a> ·
  <a href="#features">Features</a> ·
  <a href="#build">Build</a> ·
  <a href="#license">License</a>
</p>

A free and open-source shot timer for Android, for live fire and dry fire.

<table align="center">
  <tr>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="160" alt="Live or dry"><br><sub>Live or dry</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="160" alt="On the clock"><br><sub>On the clock</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="160" alt="Pick a drill"><br><sub>Pick a drill</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" width="160" alt="Ready on the line"><br><sub>Ready on the line</sub></td>
    <td align="center"><img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="160" alt="Video scoring"><br><sub>Video scoring</sub></td>
  </tr>
</table>

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## Course of fire

These drills are built in, and every par can be changed:

| Drill | Rounds | Par |
|---|:---:|---:|
| **Bill Drill** | 6 | `2.00` |
| **F.A.S.T.** | 6 | `5.00` |
| **El Presidente** | 12 | `10.00` |
| **Mozambique** | 3 | `2.00` |
| **Draw to first shot** (dry fire) | 1 | `1.20` |

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## Features

- **Guided start**: pick Live fire or Dry fire on the home screen and Thunderclap walks you through setup the first time (calibrate on 3 shots, pick a drill, start); after that, Quick start takes you straight to the line
- **Start beep** with adjustable volume, pitch (800-4,000 Hz) and length; instant, fixed or random start delay
- **Par times**: one or more par beeps per drill; change the par with one tap on the GO screen, a drill card or the timer screen
- **Shot detection** with presets for outdoor, indoor and dry fire, a sensitivity slider, echo rejection and a 3-shot calibration; if it hears nothing it says so after a few seconds and ends the string by itself
- **Splits**: first shot, every split, best and average split, total, par result; edit false or missed shots; a tighter par suggested when you beat your best of the day
- **Dry fire**: a safety checklist before every session, trigger-click detection or par-only mode, auto-repeat with rest between reps, and a "dry fire is over" confirmation at the end, said out loud or tapped (both optional)
- **Drills**: Bill Drill, F.A.S.T., El Presidente, Mozambique, draw to first shot, or your own; edited built-in drills can be reset to their defaults
- **History**: every string of a session, CSV export; a short summary (best, average, first shot, best split, par) when you end a session
- **Video analysis**: pick a match video from your library, Thunderclap finds the timer's start beep and your shots in the audio and exports a copy (720p or 1080p, trimmed to the run or the whole clip) with your running time and splits burned in. Markers that look wrong (echoes, quiet sounds after the string) are flagged so you know where to look, and you can play the video at half or quarter speed to check them. Your work on each clip is saved and listed under Scored videos (from History or the video screen), and the export runs in the background with a progress notification
- **Video scoring**: enter your hits (A/C/D, misses, no-shoots, procedurals, Major or Minor) and an optional official time, and the export shows your hit factor after the last shot. Turn on the hit factor gauge for a speedometer of your running hit factor through the stage. No timer session needed: open it straight from the home screen
- **Full-screen playback**: watch the clip full screen with the live HUD and scrub to any shot; landscape clips turn the screen sideways

No ads, no tracking, no network permission. Everything stays on your phone.

Status: 0.3.1. APKs are on the [Releases](https://github.com/fearmikey/Thunderclap/releases) page; an F-Droid listing is planned.

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## Build

```
./gradlew assembleDebug testDebugUnitTest
```

Release builds are reproducible: `./gradlew assembleRelease` from a clean clone gives a byte-identical
`app-release-unsigned.apk` (checked with two clean clones), which is how F-Droid verifies the signed APK on GitHub.
Signed release APKs come from `scripts/build-release.sh <tag>`; see [docs/RELEASING.md](docs/RELEASING.md).

<p align="center"><img src="docs/readme/divider.svg" width="100%" alt=""></p>

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).
