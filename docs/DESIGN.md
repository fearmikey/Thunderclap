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
| UI | `ui/` | home (mode picker), guided setup, timer, drill setup, beep & detection, history/review, video analysis, overlay/export. |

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
- Video (`VideoShotDetector`): phone audio runs through automatic gain control and a noise gate, so level says
  little. A shot is a jump of the energy above 2 kHz (2.5 ms hops, 512-point FFT) of at least 8 dB (Indoor 9 dB)
  within 20 ms; the onset is refined to the sample; closer than 100 ms (Indoor 110 ms) is an echo; bursts more
  than 12 dB below the loudest are dropped (other bays, talking). Nothing counts in the first 150 ms after the
  beep (its echo). String end: a gap over 4 s always ends it; a gap over 1 s (movement, reload) only continues
  when the next shot is within 4 dB of the string's median peak. Every marker stays editable.

## Guided live/dry flow
Approved by the owner (Dec 19, 2026), mockups `docs/design/guided/` (Guided.html, g1-g7).
- **Home** (g1): "What are you shooting today?" with LIVE FIRE (orange) and DRY FIRE (cyan) cards, a "Score a video"
  row and a Quick start card (last mode + its last drill; shown once that mode's setup was completed). The mode is
  chosen here; the timer screen no longer has a LIVE/DRY switch and shows the mode as a pill. Each mode keeps its own
  last drill (`lastLiveDrillId` / `lastDryDrillId`).
- **Steps** (`core/Guided.kt` `SetupFlow`): live HEAR · DRILL · GO, dry SAFETY · MODE · DRILL · GO. The first visit
  per mode walks every step; START on GO marks the mode's setup done, after which the mode card and Quick start go
  straight to GO ("Change setup" walks the steps again, "Edit" jumps to DRILL). Dry fire still opens on SAFETY first
  while the checklist setting is on. System back walks back a step; leaving the first step returns Home.
- **HEAR** (g2): live meter, 3 pips filled by the first 3 hits at full sensitivity, sensitivity from the quietest
  (`DetectionConfig.sensitivityForPeak`, same as the calibration dialog), Outdoor/Indoor sets the live preset, Skip.
  The microphone permission is asked here with the rationale; without it the card explains that live fire would
  only beep and Skip continues.
- **MODE** (g6): click detection (test meter; the sensitivity comes from the quietest test click within 12 dB of the
  loudest, `ClickTest`, so echoes can't push it to 10) or par beeps only (`Drill.clickDetection = false`), auto-repeat
  and rest. The choice is written to the drill and carried to a drill picked on the next step.
- **DRILL** (g3): every drill as a card (name, last par, description for unchanged presets or the generated summary,
  tags), the selected one scrolled into view; "Build your own drill" opens the drill editor.
- **GO** (g4): drill, par, start beep (with Test), detection (preset + calibrated or plain sensitivity), dry reps; a
  big round START (160 dp on short screens). START replaces the back stack with Home + Timer.
- **After a string** (g7): "What next?" 2x2 (Run it again, See splits = review, Change drill = DRILL then GO, End
  session) and, when the latest string beats every earlier string of the session and the drill's par, "Best of today"
  with a par suggestion rounded down to 0.05 s (`ParSuggest`; Set changes the drill's last par).
- **Leaving**: back from the timer returns Home (asking first while a string runs). Live fire keeps the session, so
  Quick start continues it; End session starts a new one. Ending or leaving a dry session shows the "dry fire is over"
  confirmation per the setting: Say it ("Say it out loud before you reload.", OK), Tap it (a "Dry fire is over" button;
  Back and tapping outside don't dismiss it), or Off.
- **Settings**: Beep & detection > Dry fire (safety checklist on/off, default on; dry fire is over: Say it / Tap it / Off,
  default Say it; installs with the old reminder switch off migrate to Off) and
  Setup > Show setup steps again (clears both modes' done flags).

## Video analysis flow
1. Home screen "Score a video" (no session, drill or par needed), or Review -> "Analyze video" (passes the
   drill's par) -> photo picker (`PickVisualMedia(VideoOnly)`, no permission).
2. Decode audio, find beep candidates; first one preselected, "Change" cycles candidates or lets the user
   drag the BEEP marker. Shots detected from the beep to the next beep / end of clip.
3. Waveform scrubber with draggable markers (tap to remove, + to add at playhead); live HUD preview over the player.
4. Scoring card (below the splits): Major/Minor, counters for A, C, D, M, NS, P (tap +1, minus or long press -1),
   optional official time. An official time within 150 ms of a shot makes that shot the last one (later markers
   removed, one undo); otherwise the markers stay and the card notes "Using the official time ... (video ...)".
   Points (A5, C4/3, D2/1, M/NS/P -10, never below 0), time (official or video) and hit factor with 4 decimals;
   a hint when detected shots and scored rounds differ. The power factor is remembered; hits are per clip.
5. Overlay style: Timer / Timer + splits / Full HUD, corner, size, par result, hit factor result, keep audio. After
   the last shot the HUD shows the HF panel in the timer's column (below the timer for top corners, above it for
   bottom corners), shrunk if needed so it never covers the splits panel or timeline; an official time replaces
   the timer's final value.
6. Export: Transformer at the source resolution and frame rate, HUD drawn per frame from `Hud.at(t - beep)`,
   saved to `Movies/Thunderclap` via MediaStore (`IS_PENDING`), progress + cancel; original untouched.

## Phases
1. **0.1** (this round): core, live timer + dry fire, drills, beep & detection settings, history/review, video analysis + export.
2. 0.2: hit factor entry on timer sessions, session stats over time, Bluetooth delay auto-measure, home-screen widget?, translations.
3. Later: listen-only "spy" mode (time a string started by someone else's timer), USPSA stage scoring.

## Open questions for the owner
- Fonts: the mockups use Barlow / Barlow Condensed (OFL). 0.1 uses the system condensed font to avoid
  shipping font files; bundling Barlow needs the owner's OK (binary assets rule).
