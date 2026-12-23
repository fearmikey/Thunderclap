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
The output track is a stream that stays open for the whole run, and Android keeps such a track silent after `play()`
until its start threshold is buffered (default: the whole buffer, more than two beeps here). `BeepPlayer` sets the
threshold to 1 frame (API 31+) or shrinks the buffer to one beep (older), so each beep starts when it is written.
Check with `dumpsys media.audio_flinger`: the track's Server count must grow by one beep length per beep.
The detector ignores the beep window itself (`ignoreUntil`) and anything earlier than 80 ms
after the beep (human reaction floor).

## Detection
- Sensitivity 1-10 maps to a threshold of -6 to -50 dBFS (`DetectionConfig.thresholdDbfs`).
- Presets: Outdoor (2, echo 60 ms), Indoor (2, echo 90 ms), Dry fire (9, echo 40 ms, 1 kHz high-pass), Custom.
- Live voice filter (`DetectionConfig.voiceFilter`, off for dry fire): a voice is a train of pulses that each look like
  an onset. 25 ms after an onset it counts only if it stands 6 dB above the 30 ms before it and has energy above 8 kHz,
  or if it nearly overloads the mic (-3 dBFS), as a shot next to the phone does. Shot times are not affected.
- Calibration: user fires 3 shots (or 3 clicks); sensitivity is set so the quietest is 6 dB over threshold.
- Video (`VideoShotDetector`): phone audio runs through automatic gain control and a noise gate, so level says
  little. A shot is a jump of the energy above 2 kHz (2.5 ms hops, 512-point FFT) of at least 8 dB (Indoor 9 dB)
  within 20 ms; the onset is refined to the sample; closer than 100 ms (Indoor 110 ms) is an echo; bursts more
  than 12 dB below the loudest are dropped (other bays, talking). Nothing counts in the first 150 ms after the
  beep (its echo). String end: a gap over 4 s always ends it; a gap over 1 s (movement, reload) only continues
  when the next shot is within 4 dB of the string's median peak. Every marker stays editable.
- Speech in video audio: the RO reading the time out loud right after the string is as loud and as sudden as the
  shots after the phone's processing, but a gunshot fills the whole spectrum and a voice doesn't. A burst is skipped
  when its energy at 8-15 kHz is 28 dB under the rest (vowels) or its energy at 0.3-2 kHz is 16 dB under the rest
  ("s", "f"). On real clips the shots stay at -19 / -11 dB or above and the spoken bursts at -39 / -21 dB or below. The
  vowel limit also has to be 16 dB under the clip's third brightest loud burst, so a muffled recording keeps its
  shots, and the check is off when the sample rate has no room for 15 kHz.
- Quiet second shot: after a silence the phone's gain is wide open, the first shot slams it down and the next one, about
  0.2 s later, comes through 14-17 dB lower, under the 12 dB loudness limit. Between the first shot of an array and
  the next one found (600 ms at most), a burst within 300 ms that jumps by 25 dB or more, is at most 20 dB under the
  loudest shot and isn't a voice counts as a shot. It only fills in between two shots, so the first shot and the total
  never change. An echo as sharp as that would be added too (none in the clips so far); it gets the "much quieter"
  hint.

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
  (`DetectionConfig.sensitivityForPeak`, same as the calibration dialog), Outdoor/Indoor sets the live preset.
  Until 3 shots are heard the bottom bar is plain status text ("WAITING FOR 3 SHOTS", not a button) next to
  "Do this later", which keeps the preset's sensitivity, marks nothing calibrated and shows HEAR with a dash (not a
  check) in the stepper; GO then offers Calibrate on the Detection row.
  The microphone permission is asked here with the rationale; without it the card explains that live fire would
  only beep and Do this later continues.
- **Microphone permission** (`rememberMicPermission`, `MicAccess`): the same flow from START, the setup's Allow
  microphone and Beep & detection (Allow microphone, Calibrate): rationale, then Android's prompt. A denial shows
  why the mic is needed with Try again; after the second denial Android stops asking, so the dialog offers "Open
  app settings" instead (a first denial is remembered, since shouldShowRequestPermissionRationale is also false
  before the first ask). Every message points to dry fire with Par beeps only, which needs no microphone.
- **MODE** (g6): click detection (test meter; the sensitivity comes from the quietest test click within 12 dB of the
  loudest, `ClickTest`, so echoes can't push it to 10) or par beeps only (`Drill.clickDetection = false`), auto-repeat
  and rest. The choice is written to the drill and carried to a drill picked on the next step.
- **DRILL** (g3): every drill as a card (name, a par button that opens the quick par editor, description for
  built-in drills whose name and shot count are unchanged or the generated summary, tags), the selected one scrolled
  into view; "Edit <drill>" opens the editor on the selected drill, "Build your own drill" on a new one.
- **Drill editor**: chips (New first) only show a drill; nothing changes until Save, which stores it and makes it
  the active drill. Back with unsaved changes asks "Discard changes?". Built-in drills are edited in place, can't be
  deleted and offer Reset to default (`DrillInfo.isModified/resetToDefault`); new drills are "My drill N" counting
  only the user's own drills. Par dialogs ignore taps outside (they used to drop a typed value).
- **GO** (g4): drill, par (the row opens the quick par editor: the drill's last par, or No par; every par is listed,
  "1.00 / 2.00"), start beep (Test
  shows "Playing" while it sounds), detection (preset + calibrated or plain sensitivity; Calibrate jumps to HEAR
  while live fire isn't calibrated; Back or Next from a step opened by Edit/Calibrate returns to GO), dry reps; a
  warning when the phone's media volume is low or off (the beep uses
  the media stream; polled once a second); a big round START (160 dp on short screens). START replaces the back
  stack with Home + Timer, and the timer shows STAND BY at once (no READY flash).
  Par beeps only needs a par (`Drill.needsPar`): without one GO shows a warning and START opens the par editor, and
  the quick par editor doesn't offer No par for such a drill (`TimerMachine` would still end a par-less rep at 15 s).
- **After a string** (g7): "What next?" 2x2 (Run it again, See splits = review, Change drill = DRILL then GO, End
  session) and, when the latest string beats every earlier string of the session and the drill's par, "Best of today"
  with a par suggestion rounded down to 0.05 s (`ParSuggest`; Set changes the drill's last par).
- **Leaving**: back (system or the top bar arrow) from the timer returns Home (asking first while a string runs:
  live "Stop this string?" stops and keeps the string; dry fire "End dry fire?" ends the session). When the live string
  ends by itself behind the dialog, the dialog stays and turns into "String finished" with Leave / Stay (`BackDialog`):
  closing it lost a tap on Stop that was already on its way.
  Live fire keeps the session, so Quick start continues it, unless the last string is more than 6 hours old
  (`SessionRules`); End session starts a new one, also after the app was closed. Ending or leaving a dry
  session shows the "dry fire is over" confirmation per the setting: Say it ("Say it out loud before you reload.",
  OK), Tap it (a "Dry fire is over" button; Back and tapping outside don't dismiss it), or Off.
- **Session summary** (`SessionSummary`, `SummaryScreen`): after End session (live) or after the dry-fire-over
  confirmation (dry): strings/reps, best with its number, average, first-shot average and best split (only when a string
  had more than one shot), par (when all strings ran with the same one) and how many were under it. Done goes home, Open
  in History opens the session's review. Skipped when nothing was recorded. `EndFlow` waits until the interrupted rep has
  been saved. Leaving live fire with Back doesn't end the session, so it shows no summary.
- **Timer screen**: portrait only (big digits and splits need the height, and a phone on
  a belt shouldn't relayout mid-string). Between strings the top bar has back, the drill pill (tap = change drill)
  and History, and a Par chip opens the quick par editor.
- **Nothing heard** (`TimerConfig.noShotHintMs/noShotEndMs`): after 5 s without a shot or click a "Not hearing your
  shots?" card with Adjust sensitivity (opens Beep & detection) replaces the stop text; the string ends by itself at
  15 s (or 3 s after the last par beep if later), never auto-repeats, and is saved as a no-shot string with the same
  card on the result. Dry auto reps pause instead of cycling.
- **Microphone trouble**: a read error ends the string like STOP (shots kept, `micLost` notice). When Android feeds the
  app silence (`isClientSilenced`: a call, another app, the privacy switch), a notice says so in place of the
  sensitivity hint.
- **Saved strings**: every string that reached the start beep is saved, including live STOP with no shots and a
  live string stopped by leaving the app, so History matches what happened. Only a dry rep interrupted before any
  click by Pause, End or Next rep is dropped, and it gives its rep number back.
- **Dry fire Pause**: one paused state in both modes: PAUSED in the header and the ring, What next? (Resume, See
  splits, Change drill, End session) when there are reps, and RESUME + END at the bottom. Auto reps show WAIT FOR THE
  BEEP in the delay and REST · NEXT REP IN n between reps.
- **App leaves the screen** (Home, another app, screen off; not rotation): a running live string stops (and is
  saved like STOP)
  and dry auto reps pause, with a note on return. Chosen over a foreground service: a shot timer that keeps beeping
  and listening unseen is the less safe default, Android gives background apps a silent microphone without a
  microphone foreground service (two more permissions and a permanent notification), and the screen is kept on
  while a string runs, so it only stops when you leave on purpose.
- **Settings**: Beep & detection > Dry fire (safety checklist on/off, default on, turning it off asks first; dry fire
  is over: Say it / Tap it / Off,
  default Say it; installs with the old reminder switch off migrate to Off) and
  Setup > Show setup steps again (clears both modes' done flags).

## Video analysis flow
1. Home screen "Score a video" (no session, drill or par needed), or Review -> "Analyze video" (passes the
   drill's par) -> photo picker (`PickVisualMedia(VideoOnly)`, no permission). The first visit shows the intro
   screen instead of jumping into the picker; later visits open the picker unless there is a clip to continue.
   Picking one of Thunderclap's own exports (an `mdta` key in its `moov`, `VideoExportMarker`; the picker hides
   file names) shows "This is a Thunderclap export" with Pick another / Use it anyway.
2. Decode audio, find beep candidates; first one preselected, "Change" cycles candidates or lets the user
   drag the BEEP marker. Shots detected from the beep to the next beep / end of clip.
3. Waveform scrubber: a tap never edits. Tap a marker to select it (bar below: "Shot 4 · time · split" with
   Delete), tap elsewhere to seek, drag a marker to move it (snaps to the shot's onset within 40 ms on release),
   drag the playhead to scrub, drag elsewhere to pan a zoomed view (overview bar under the waveform), long-press
   to add a shot (the video moves to it). In the marker row a tap selects the nearest marker within 24 dp, so fast
   strings need no zoom; split chips select too. Zoom buttons zoom around the selected marker, else the playhead
   when it is in view, else the middle of the view. "+ Add shot" (at the playhead, snapped) sits next to the SPLITS
   label. Undo button in the waveform header (it also restores the Outdoor/Indoor choice of a re-detect); the undo
   bar for an add/delete appears over the top of the video, without a close button, and only undoes the edit that
   showed it. Crowded marker numbers collapse to knobs; a paused jump (split chip, selection) brings the playhead
   into view. Live HUD preview over the player.
   "Check this one" hints (`MarkerHints`, pure core): a red badge on suspicious markers and split chips, "N markers
   to check · Show" under the waveform, and the reason on the selected marker, with Next. A trailing group after a
   pause (> 0.6 s and 3x the pace) whose median level is 5 dB under the rest ("maybe after the string"), a split
   under 0.55x the pace or under 120 ms with one shot 3 dB quieter ("maybe an echo", the quieter shot is marked),
   a shot 8 dB under the string's loud shots, shots after the official time, and with more shots than rounds scored
   the quieter shot of the closest pairs. Levels are the 40 ms high-band peak the detector uses. What the detection
   flagged stays flagged while that marker exists. Hints never edit markers and the detection thresholds are
   unchanged; a missed quiet shot (seen on an outdoor clip: first shot 0.43 s after the beep) is still a known limit, fixed by hold-to-add.
4. Scoring card (below the splits): Major/Minor, counters for A, C, D, M, NS, P (tap +1, minus -1, long press to
   type the count), optional official time (TIME and HF follow it while typing; the snap below applies on Done, on
   closing the keyboard, on leaving the field or on a tap on an empty part of the screen; kept above the keyboard). An official time within 150 ms of a shot makes that shot the last one (later markers
   removed, one undo); otherwise the markers stay and the card notes "Using the official time ... (video ...)".
   Points (A5, C4/3, D2/1, M/NS/P -10, never below 0), time (official, or video rounded to the 0.01 s shown) and
   hit factor with 4 decimals; a hint when detected shots and scored rounds differ. The power factor and the
   Outdoor/Indoor preset are remembered; switching the preset after editing markers asks first (Undo restores).
5. Overlay style: Timer only / + Splits / + Timeline, corner, size, par result (or "Set par"), hit factor result,
   Thunderclap label, keep audio, Trim to the run (default on), export size. After the last shot the HUD shows the HF panel in the timer's column
   (below the timer for top corners, above it for bottom corners), shrunk if needed so it never covers the splits
   panel or timeline; an official time replaces the timer's final value. When that column is too short (150 % on a
   landscape clip) it goes next to the timer, or on the end card in place of the splits panel. The preview stays fixed above the settings.
   Text size: every panel's text and padding use the panel unit, `OverlayLayout.TEXT_SCALE` (1.22) times the mockup's
   unit, so all overlay text reads about 22 % bigger than the mockups at the same Size; margins and the timeline keep
   the mockup unit. The score panel's minimum scale is 0.5 / 1.22, so its smallest text is what it was before. The debug
   `DebugHudMatrixActivity` renders every layout x corner x size on 720p/1080p portrait and landscape frames with the
   longest content (16 shots, 108.42 s, par, penalties; HF 12.3456) and logs overlaps (`HUDCHECK`): none.
   Hit factor gauge ("Hit factor gauge", off by default, per clip; disabled with "Enter your hits to show it" until hits
   are entered): `HitFactorTimeline` (pure core) gives the running hit factor = points so far / time since the beep. Only
   totals are known, so each shot earns stage points / shots (penalties spread the same way, from the net points), so
   the curve ends exactly on the stage HF at the last shot; it is 0 before the first shot, decays between shots and holds
   the final HF after. When the stage time (official, or the video time rounded to 0.01 s) differs from the last shot's
   video time, the clock under the whole curve is scaled by stage time / last shot time: exact at the last shot,
   monotonic everywhere, safe for any official time (settling only the last segment would bend that split and break
   when the official time is shorter than it). Jumps at shots are eased over 180 ms (smoothstep) as a pure function of
   time, so preview, seeks and export frames agree and the needle never jitters. Dial: 240 degree arc, 0 to a nice
   number >= 1.25 x max(peak, final HF), fixed for the video; zone track red below 85 % of the final HF, amber up to it,
   green above (`Tc.Warn` amber token); white tick at the final HF; needle, filled arc and the 2-decimal value in the
   current zone's color; "HF" in the panel corner. Placement: a corner the time and splits don't use (Timer only: the
   other corner on the timer's edge; with splits: diagonal to the timer, above/below the timeline), 1.3x in portrait;
   its size is fixed for the video and the splits list keeps at least three rows next to it. Export cost: the overlay
   bitmap is redrawn only when `HudFrameKey` or the gauge key (needle in 0.005 HF steps) changes, which during the
   string is every frame anyway and after the ease settles never.
6. Export: Transformer, H.264, at 720p (default) or up to 1080p (sources above 720p; `Presentation` scales before
   the overlay, so every GPU texture is output-sized), source frame rate, HUD drawn from `Hud.at(t - beep)` and
   redrawn only when it changes (`HudFrameKey`). The preview player is stopped while it renders. MP4 timestamps and
   `DATE_TAKEN` are set to now (the export sorts as new in the gallery), and an `mdta` key marks it as an export.
   Trim to the run (`ExportTrim`): a `ClippingConfiguration` from 2 s before the beep to 3 s after the last shot
   (clamped to the clip), so the result card stays up for 3 s; the overlay times frames from clip start + frame
   time. Media3 1.11.1 drops the source's AAC encoder-delay edit when it passes the audio of a clip trimmed after 0
   (iPhone-style AAC, 2112 samples: 41 ms late); `Mp4AudioEdit` copies the source's audio `elst` media time into
   the export before it is saved (measured: -7 ms; a Pixel clip without that edit: -3 ms; re-encoding the audio
   was 58 ms late). The time left comes from `EtaEstimator`: the run (beep to last shot, HUD redrawn every frame)
   and the static tail after it are timed separately, and the tail is guessed at 0.3x the run's cost until reached. Saved to `Movies/Thunderclap` via
   MediaStore (`IS_PENDING`); original untouched. Progress shows on the overlay screen, in place of the Export
   button on the analysis screen, and in a foreground-service notification (`ExportService`, Cancel action;
   "Video saved" with Share when it finishes in the background). After a save the overlay screen's bottom bar is
   Open (own task) + Share and the card offers Export again; changing markers, hits, style, size or trim brings
   the Export button back. Cancel says so.
7. Full screen (player button, mockup s9): the same player view (moved with `movableContentOf`, so no decoder
   surface swap) fills the screen with the HUD in the export style; tap shows/hides the controls (auto-hide after
   3 s while playing), double tap plays/pauses, scrub bar with beep/shot ticks. Landscape clips request
   `SENSOR_LANDSCAPE` and the system bars hide; both are restored on exit, and a rotation keeps the player state
   (ViewModel) and the full-screen flag (saveable). A new player surface (rotation, moving the pane) gets a frame
   again: in place, or the last frame when the clip has ended (it stayed black there).
8. Saved work: every change on a clip (markers, preset, par, hits, official time, hit factor gauge) is saved per clip
   (`VideoSessionStore`, 200 most recent, times and counts only) and restored when the same clip is opened again
   (matched by uri or by duration + size + file size), with a "Picked up where you left off" note; the intro
   screen offers "Continue" for the last one, the overflow menu "Start over". Back never loses work.
   **Scored videos** (`ScoredVideosScreen`, inside `VideoAnalysisRoute`; opened from the History link, the intro and the
   analysis menu): every saved clip, newest work first, with thumbnail, time (official first), hit factor when hits exist,
   shots and the date of the last change (opening a clip without changing it keeps the date). Tap reopens it, Back
   returns to the list. Delete asks, then offers Undo for 8 s; it only forgets the saved numbers. Thumbnails come from
   the system on the fly and are never stored. Access: the picker's uri is made persistable when a clip is opened;
   Android keeps 512 such grants per app and silently drops the oldest, so the app keeps 200 clips and gives back grants
   it no longer uses after a delete. Every row checks that its clip can still be read (again on each return to the app);
   a missing one keeps its numbers and says "Video can't be opened", and tapping it explains and offers to pick the file
   again, which reconnects the work by fingerprint. A missing clip is never opened: that would overwrite its saved work.
9. Landscape: video on the left, the cards scroll on the right; compact bottom bar. The preview frame shrinks to the
   height that is left. A landscape clip fills the 16:9 pane, so its controls sit under the video instead of over the
   HUD (`VideoFullscreen.controlsBelow`); full screen in landscape has play, time, scrub bar and exit in one row, which
   covers the timeline, or the lower edge of panels in a bottom corner, until a tap hides it. Checked with a true 1280x720 clip made from a real one, also stored with a
   180 degree rotation tag: preview, full screen, gauge and 720p export.

### Phone formats
- Audio is decoded to mono float at the track's own rate (44.1/48 kHz, mono/stereo/multichannel averaged; AAC, Opus
  in MP4 or WebM). Memory: 4 bytes per sample (3 min at 48 kHz = 35 MB). The buffer is sized from the container's
  duration + 1 s and kept with its zero tail (no second full-size copy); `VideoDecodeBudget` refuses clips that
  would need more than half the free heap ("too long" card: trim, or set the beep by hand) instead of an OOM crash.
- Sample 0 is the first compressed frame's time clamped to 0 (`AudioStart`): decoders drop AAC priming and Opus
  pre-skip themselves. Opus in MP4 also lists the pre-skip as `encoder-delay`, which Codec2 trimmed a second time
  (markers 6.5 ms early), so that key is removed before configuring the Opus decoder.
- Rotation: `VideoProbe` reports the displayed size; Transformer applies the rotation before the overlay, so the
  HUD is upright in portrait exports. Video codecs are whatever the phone decodes (H.264, HEVC, VP9); exports are
  H.264; MP4 audio passes through, WebM audio (`VideoInfo.matroska`, EBML magic) is re-encoded to AAC. Media3 1.11.1
  Opus quirks measured with the synthetic clips: WebM passthrough wrote a 14337-sample pre-skip (audio 0.29 s early),
  re-encoding Opus from MP4 dropped 0.29 s, MP4 passthrough and WebM re-encode stay within 10 ms.

## Phases
1. **0.1** (this round): core, live timer + dry fire, drills, beep & detection settings, history/review, video analysis + export.
2. 0.2: hit factor entry on timer sessions, session stats over time, Bluetooth delay auto-measure, home-screen widget?, translations.
3. Later: listen-only "spy" mode (time a string started by someone else's timer), USPSA stage scoring.

## Open questions for the owner
- Fonts: the mockups use Barlow / Barlow Condensed (OFL). 0.1 uses the system condensed font to avoid
  shipping font files; bundling Barlow needs the owner's OK (binary assets rule).
