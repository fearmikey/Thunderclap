# Thunderclap design

Status: approved by the owner (name, theme and mockups, Dec 19, 2026). Mockups: `docs/design/`.

## Goals
A shot timer that is as good as a dedicated hardware timer for practice: accurate to the hundredth,
loud and adjustable beep, reliable detection outdoors, indoors and for dry-fire clicks, readable at arm's
length, plus post-match video analysis. FOSS, F-Droid, no network permission.

## Stack
Kotlin, Jetpack Compose (Material 3, custom always-dark theme), single activity. Media3 (ExoPlayer for
preview, Transformer + Effect for overlay export). Persistence: SharedPreferences for settings, JSON files
(org.json) in app storage for drills and sessions. No other dependencies.

## Layers
| Layer | Package | Notes |
|---|---|---|
| Pure logic | `core/` | `TimerMachine` reducer, `ShotDetector` (streaming 1 ms-block onset detector with high-pass, rise test, echo hold-off), `BeepDetector` (FFT tonality runs, any timer's beep), `StringAnalyzer` (recording -> beep + shots), `Hud` (overlay state at time t), `ShotString`, `Drill`, `ToneSynth`. JVM tests with synthetic audio. |
| Audio | `audio/` | `AudioRecord` (source `UNPROCESSED` when supported, else `VOICE_RECOGNITION`: no AGC/noise suppression), 48 kHz mono float; `AudioTrack` low-latency for beeps. `MicSource` interface so debug builds can feed a PCM file (emulators have no mic). |
| Timer | `timer/` | ViewModel driving `TimerMachine` with one monotonic clock; owns the engine lifecycle. |
| Data | `data/` | settings, drills, sessions (JSON), CSV export via `CreateDocument`. |
| Video | `video/` | decode audio track (MediaExtractor + MediaCodec -> mono float), analyze with `StringAnalyzer`, preview with ExoPlayer + Compose overlay, export with Transformer + `OverlayEffect` (`CanvasOverlay`) drawing the same HUD. |
| UI | `ui/` | timer, drill setup, beep & detection, history/review, video analysis, overlay/export. |

## Timing accuracy
Shot time = (sample index of the shot onset - sample index of the start beep onset) / sample rate.
The start beep is found in the microphone stream itself (`BeepDetector` with our pitch as the
frequency hint, searched in the window around the scheduled beep), so output latency, Bluetooth
delay and scheduling jitter cancel out. If the mic can't hear the beep (Bluetooth earpiece, muted
phone), fall back to `AudioTrack.getTimestamp` vs `AudioRecord.getTimestamp`, minus the
user's Bluetooth delay compensation. Par beeps are scheduled from the same reference.
The detector ignores the beep window itself (`ignoreUntil`) and anything earlier than 80 ms
after the beep (human reaction floor).

## Detection
- Sensitivity 1-10 maps to a threshold of -6 to -50 dBFS (`DetectionConfig.thresholdDbfs`).
- Presets: Outdoor (5, echo 60 ms), Indoor (4, echo 90 ms), Dry fire (9, echo 40 ms, 1 kHz high-pass), Custom.
- Calibration: user fires 3 shots (or 3 clicks); sensitivity is set so the quietest is 6 dB over threshold.
- Video: impulses more than 18 dB below the loudest are dropped (other bays); every marker is editable.

## Video analysis flow
1. History or Review -> "Analyze video" -> photo picker (`PickVisualMedia(VideoOnly)`, no permission).
2. Decode audio, find beep candidates; first one preselected, "Change" cycles candidates or lets the user
   drag the BEEP marker. Shots detected from the beep to the next beep / end of clip.
3. Waveform scrubber with draggable markers (tap to remove, + to add at playhead); live HUD preview over the player.
4. Overlay style: Timer / Timer + splits / Full HUD, corner, size, par result, keep audio.
5. Export: Transformer at the source resolution and frame rate, HUD drawn per frame from `Hud.at(t - beep)`,
   saved to `Movies/Thunderclap` via MediaStore (`IS_PENDING`), progress + cancel; original untouched.

## Phases
1. **0.1** (this round): core, live timer + dry fire, drills, beep & detection settings, history/review, video analysis + export.
2. 0.2: hit factor entry, session stats over time, Bluetooth delay auto-measure, home-screen widget?, translations.
3. Later: listen-only "spy" mode (time a string started by someone else's timer), USPSA stage scoring.

## Open questions for the owner
- Fonts: the mockups use Barlow / Barlow Condensed (OFL). 0.1 uses the system condensed font to avoid
  shipping font files; bundling Barlow needs the owner's OK (binary assets rule).
