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
- Full-screen video player on the analysis screen: live HUD in the export style, play/pause, a scrub bar with beep and shot ticks, and exit; a landscape clip turns the screen sideways, and rotating the phone keeps the position and play state.

### Improved
- Video audio is read without waiting on the decoder after every frame (3-minute clip on the emulator: about 66 s -> 44 s) and long clips use half the memory (3 minutes at 48 kHz: 35 MB instead of about 70 MB at the peak). A clip too long for the phone's memory shows a message (trim it, or set the beep by hand) instead of crashing.
- Checked with phone formats: beep and shots found within 2 ms on 60 fps, HEVC, portrait (rotation 90/270), 4K, 3-minute, AAC 44.1/48 kHz, mono, Opus (MP4 and WebM) clips; clips with no audio fall back to setting the beep by hand. Exports keep the frame rate, rotation and audio sync.

### Fixed
- Video shot detection could stop a stage after the first array: after a move, the first shot out of the phone's noise gate can come through a few dB quieter, which ended the string (a 15-shot indoor stage showed 4 shots on a phone). A resumed array is now judged by its loudest shot, and a quiet sound just before a shot no longer hides that shot.
- Opus audio in MP4 clips: the beep and every shot came out 6.5 ms early (the Opus pre-skip was trimmed twice).
- Exports of WebM clips (Opus audio): the audio played 0.3 s ahead of the picture and the HUD. WebM audio is now re-encoded to AAC; MP4 audio still passes through untouched.
