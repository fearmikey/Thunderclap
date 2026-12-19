# Changelog

All notable changes to Thunderclap are documented here.

## [Unreleased]

### Added
- Shot detection, start-beep detection and timer logic (`core/`), with unit tests.
- Video analysis: pick a clip with the photo picker, Thunderclap finds the start beep and every shot in its audio (Outdoor/Indoor detection, par from the drill or typed in), with a waveform to drag, remove or add shot markers and a live HUD over the player. "Set beep at playhead" covers clips with no audio or no beep.
- Overlay export: Timer, Timer + splits or Full HUD in any corner, size 60-150%, par result, keep or drop the audio; burned in with Media3 Transformer and saved as a new file in Movies/Thunderclap (progress, cancel, original untouched).
