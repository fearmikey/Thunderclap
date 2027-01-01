# Changelog

All notable changes to Thunderclap are documented here.

## [Unreleased]

### Added
- Slow motion while you check the shots on a video: the speed button next to the full screen button goes from 1× to 0.5× to 0.25×, in the small player and in full screen. Times, splits and markers stay exact, the sound slows down with the picture, and the exported video always plays at normal speed.

## [0.3.1] - 2026-12-31

### Fixed
- Very large text (200 %) on narrow phones: "Pick video", "Continue" and "Scored videos" could be pushed off the bottom of the Score a video screen with no way to scroll to them. The screen scrolls now.
- Very large text on narrow phones: the settings button on the home screen shrank to nothing because the title took its place. The title now shrinks to fit instead.

## [0.3.0] - 2026-12-29

First public release.

### Added
- Hit factor gauge on the video overlay: a speedometer of your running hit factor through the stage (points so far / time since the beep), so you can see where long transitions, reloads and movement cost you points per second. Switch it on under Overlay > Hit factor gauge once your hits are entered; it shows in the preview, full screen and the export, colors green above your final hit factor, amber just under it and red well below, marks the final value on the dial, and is saved with the clip.
- Scored videos: a list of every video you scored, with a thumbnail, time, shots, hit factor and date. Open it from History, or from the video screen's intro and menu. Tap one to pick up where you left off, or delete it (with Undo; the video itself is never touched). If a video was deleted or can't be opened any more, its numbers stay in the list, and picking the same file again brings your work back.
- Session summary: ending a session shows how it went (strings or reps, best, average, first-shot average, best split, par and how many were under it) with Done and Open in History. In dry fire the "dry fire is over" confirmation still comes first. Nothing recorded, no summary.
- A notice on the timer when a call, another app or Android's microphone switch has taken the microphone, instead of advice to raise the sensitivity.

### Improved
- The last 200 scored videos are kept (it was 20), and just looking at one no longer changes its date.
- Video shot detection no longer counts someone talking right after the string (like the RO reading the time out loud) as shots, and finds the quiet second shot that phones turn down right after the first one.
- All overlay text is about 22 % bigger (time, shot count, splits, par result, hit factor card); panels still never overlap or run off the frame at any size, layout or corner. On a big HUD in a landscape clip the hit factor card moves next to the timer, or takes the splits' place on the end card, instead of being dropped.
- The start beep is 2,332 Hz by default (was 2,800 Hz). If you never changed the pitch, it switches by itself; the pitch slider has a stop at 2,332.

### Fixed
- Live fire counted a throat clear, a cough or talking near the phone as several shots. The timer now tells a voice from a shot, and the default sensitivity is lower (2 for Outdoor and Indoor; they were 5 and 4). Defaults you never changed switch by themselves; your own and calibrated settings stay.
- The start beep and Test beep were silent: Android held the sound back until three beeps had piled up, then played them together. Every beep now plays on its own, on time.
- Back, then Stop, sometimes stayed on the timer: when the string ended by itself just before the tap, the question closed and the tap was lost. The question now stays, says the string is finished and still takes you home.
- If the microphone dies during a string, the string ends and keeps its shots, with a note. The timer used to freeze on the running screen, STOP did nothing and the string was lost.
- A session you ended stays ended after the app is closed; the next string used to be added to it. A break of more than 6 hours also starts a new session, so today's strings no longer land in last week's.
- Landscape videos: the player's controls no longer sit on the overlay. On the analysis screen they are under the video, and in full screen they take one row, so the hit factor gauge and the panels stay readable. With the phone held sideways the preview fits the screen instead of being cut off at the bottom.
- "Trim to the run" stays off once you switch it off (it came back on when you left the video screen).
- A video with hits but no start beep gets its hits back when you open it again.

## [0.2.0] - 2026-12-20

Test build for phones, never published (neither was 0.1.0, so everything is listed here).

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
- Guided start: the home screen asks "What are you shooting today?" (Live fire, Dry fire, Score a video, Quick start). The first time per mode Thunderclap walks you through setup: live fire HEAR (3-shot calibration, Outdoor/Indoor), DRILL (drill cards with a description, par and tags) and GO (summary, big Start); dry fire SAFETY (three checks), MODE (trigger-click detection with a test click, or par beeps only; auto-repeat and rest), DRILL and GO. After that the mode card and Quick start go straight to GO, with "Change setup" to walk the steps again. The timer's LIVE/DRY switch and its "Score a video" button moved to the home screen (the timer shows the mode as a pill), and each mode remembers its own last drill.
- After a string: "What next?" (run it again, see splits, change drill, end session) and, when a string is the best of the session and under par, a "Best of today" card that offers a tighter par (rounded down to 0.05 s).
- Dry-fire safety: the checklist at the start of every dry session and a "dry fire is over" confirmation when a dry session ends: a reminder to say it out loud (default), or a button you tap to confirm instead; the checklist and the confirmation can be turned off under Beep & detection > Dry fire, next to "Show setup steps again".
- Sliders only react to sideways drags, so a vertical swipe that starts on one scrolls the screen.
- Shot detection tuned for phone video audio (automatic gain and noise gate): high-frequency jumps instead of loudness, and the string ends at long pauses unless the next shot is as loud as the string.
- Release readiness: reproducible release build (checked byte-identical from two clean clones), `docs/RELEASING.md`, a draft F-Droid recipe in `fdroid/`, store description and first changelog in fastlane.
- Full-screen video player on the analysis screen: live HUD in the export style, play/pause, a scrub bar with beep and shot ticks, and exit; a landscape clip turns the screen sideways, and rotating the phone keeps the position and play state.
- Par is one tap away: tap the Par row on the GO screen, the par on any drill card, or the Par chip on the timer screen between strings, type a time (or No par) and save.
- "Not hearing your shots?" (or "the click?" in dry fire): after 5 s with nothing heard, a card with Adjust sensitivity replaces the empty shot counters; the string ends by itself at 15 s (later for long pars) and shows "No shots heard" with the same help.
- Timer screen navigation between strings: back arrow, the drill pill opens Change drill, and History is in the top bar.
- Built-in drills keep their description and RELOAD tag when you change their par or start delay, can't be deleted by accident, and offer Reset to default in the drill editor.
- A warning on GO and Beep & detection when the phone's media volume is low or off (the beep plays at media volume), and Test beep shows "Playing" while it sounds.
- Video: your work on a clip is kept. Markers, detection preset, par, hits and official time are saved as you go and come back when you open the same clip again ("Picked up where you left off"); the video screen offers "Continue" for the last clip, and the menu has "Start over".
- Video export size: 720p (default, quicker, plenty for Instagram) or 1080p for clips filmed above 720p.
- Video export notification: progress with Cancel while it renders (it keeps going when you switch apps), and "Video saved" with Share when it finishes in the background. The analysis screen shows the progress in place of the Export button.
- Share button next to Open after an export.
- "+ Add shot" next to the splits, and long-press on the waveform adds a shot there. Added and dragged shots snap to the shot heard within 40 ms.
- Undo button on the waveform for every marker change (including a re-detect).
- Long-press a hit zone to type the count.
- Overlay: "Thunderclap label" switch, and "Set par" right on the overlay screen.
- Microphone denied: a clear message instead of buttons that did nothing. After a first "Don't allow" Thunderclap explains why it needs the mic and offers Try again; once Android stops asking, the dialog opens the app's system settings (from START, the setup's Allow microphone, and Allow microphone / Calibrate in Beep & detection). Each message points to dry fire with Par beeps only, which needs no microphone.
- Session review: every shot edit (add, remove, move) shows an Undo bar for a few seconds.
- Video: "check this one" hints. Markers that look wrong get a red badge on the waveform and the split chips, with "N markers to check · Show" under the waveform and a one-line reason on the selected marker (quieter group after a pause, maybe after the string; very close to another shot, maybe an echo; much quieter than your other shots; after the official time; one shot more than rounds scored). Show and Next step through them. The hints never change the markers, and detection itself is unchanged.
- Video export: "Trim to the run" (on by default) exports from 2 s before the beep to 3 s after the last shot, so the result card stays up for 3 s; switch it off for the whole clip. The HUD, the audio and the result card stay in sync in the trimmed file.
- Video: picking one of your own exports says so ("This is a Thunderclap export", with Pick another or Use it anyway), so a second timer doesn't get burned in by mistake. Exports carry a small metadata tag for this (the photo picker hides file names).

### Improved
- Dry fire Pause is the same in both modes: PAUSED on screen, What next? with Resume, and RESUME + END at the bottom (END no longer disappears). Auto reps say WAIT FOR THE BEEP during the delay and REST · NEXT REP IN n between reps.
- Leaving the app mid-string (Home, another app, screen off) now stops the live string, keeping the shots heard so far, and pauses dry auto reps, with a note when you come back, instead of timing and beeping unseen.
- Live strings stopped with no shots, and strings that end with nothing heard, are saved, so History matches what you did. A rep interrupted by Pause or End before any click is still dropped.
- First-run calibration: until 3 shots are heard the bottom bar is a status line ("WAITING FOR 3 SHOTS") next to "Do this later", which explains the sensitivity that will be used; skipping no longer shows HEAR as done, and GO offers Calibrate.
- The drill list has "Edit <drill>" for the selected drill; "Build your own drill" starts a new one, the New chip comes first in the editor, and the first one is "My drill 1".
- The drill editor only changes the active drill when you save; browsing the chips no longer switches it, and Back with unsaved changes asks first.
- History shows live or dry fire on every session, dry sessions count reps, the PAR column shows the par for reps without a click, and CSV files are named after the drill and date (`thunderclap-draw-to-first-shot-2026-12-20-0931.csv`).
- Turning off the dry-fire safety checklist asks for confirmation.
- The timer stays in portrait; the home and setup screens still rotate.
- The "Stops after 6 shots" line now says what really happens ("or 3 s after your last shot").
- Home screen card titles wrap instead of being cut off.
- The release APK requests only what it uses: the microphone, plus notifications and a foreground service for the video export progress (Media3's network-state and wake-lock permissions are removed).
- `scripts/build-release.sh` refuses a tag that doesn't match `versionName` and prints the unsigned APK's SHA-256.
- Video audio is read without waiting on the decoder after every frame (3-minute clip on the emulator: about 66 s -> 44 s) and long clips use half the memory (3 minutes at 48 kHz: 35 MB instead of about 70 MB at the peak). A clip too long for the phone's memory shows a message (trim it, or set the beep by hand) instead of crashing.
- Checked with phone formats: beep and shots found within 2 ms on 60 fps, HEVC, portrait (rotation 90/270), 4K, 3-minute, AAC 44.1/48 kHz, mono, Opus (MP4 and WebM) clips; clips with no audio fall back to setting the beep by hand. Exports keep the frame rate, rotation and audio sync.
- Video waveform: tapping a marker selects it (with its time and split, and a Delete button) instead of deleting it; dragging pans a zoomed waveform (with an overview bar), jumping to a split brings it into view, crowded marker numbers no longer print on top of each other, and the BEEP label stays on screen.
- Exports use far less memory: the frame is scaled before the overlay is drawn, the overlay is redrawn only when it changes, and the preview player is stopped while it renders.
- Exports are dated now, so they show up at the top of the gallery instead of next to the original.
- The SHOT x/y line, the score lines and the split list on the overlay are bigger, so they read at Instagram feed size.
- The par has its own "Par time" row instead of a "No par" chip next to Outdoor/Indoor, and the Outdoor/Indoor choice is remembered.
- Overlay layouts are named "Timer only", "+ Splits" and "+ Timeline"; the overlay screen keeps the preview in view and opens at the top.
- Landscape video screens put the video on the left and the settings on the right.
- The first visit to "Score a video" shows the intro instead of opening the photo picker over it.
- Odd video sizes show as "484×640" instead of "484p".
- Drills with more than one par show all of them ("1.00 / 2.00") on the drill card, the timer's Par chip and the dry-fire dial, and the timeline marks every par beep; the quick par editor says it changes the last par and leaves the earlier ones.
- Back during a dry-fire rep asks "End dry fire?" (leaving ends the session, as it always did), instead of the live "Stop this string?" wording.
- Calibrate (and Edit) on GO come back to GO with Back or Next instead of going home or on to the next step.
- Par-only dry reps show the par they ran with instead of a column of dashes.
- Drill names are saved without the keyboard's trailing space.
- Shared session text says "String 2: no shots" (dry fire: "Rep 2: no time recorded") instead of "String 2: - s ()", and labels the splits.
- Video export time left: estimated from how fast the run and the rest of the clip actually render (it was 2-3x too high).
- Video zoom buttons zoom around the selected marker, or the playhead when it's in view, or the middle of the view. They no longer jump to 0:00.
- Video markers are easier to hit in fast strings: a tap in the marker row picks the nearest marker within a finger's width, and the hint says split chips select too.
- Official time: TIME and hit factor follow the field while you type, and tapping anywhere else applies it (not only the keyboard's ✓).
- The undo bar after adding or removing a shot sits over the top of the video and has no close button, so it no longer covers "Add shot" and a tap after it fades can't add a shot by accident.
- After an export is saved, Open and Share take the place of the Export button (they were hidden under it); "Export again" is on the result card. Changing the markers, hits or style afterwards brings the Export button back.
- Holding on the waveform to add a shot also moves the video to it.

### Fixed
- A live string or dry click rep with nothing heard ran forever (75 s and counting) while the screen promised it would stop.
- Saving par changes from the drill editor overwrote a built-in drill's description and tags.
- Tapping a drill chip in the editor just to look changed the drill the GO screen and Quick start used.
- The par dialog lost a typed value when a tap landed outside it (the keyboard had moved the dialog); it now stays open until Save or Cancel, opens with the value selected and saves on the keyboard's Done.
- The timer screen flashed READY with a second START button for a moment after START on GO.
- The landscape timer screen cut the digits in half and hid the shots and splits.
- The session detail said "Dry fire dry fire" and offered to edit shot markers on a par-only dry session.
- Exporting a 1080p video could run the phone (here: the emulator) out of memory.
- Back on the video screen threw away all scoring.
- The official time was ignored when the keyboard was closed with Back, and the keyboard covered the field.
- Tapping the waveform to scrub could delete a shot.
- The Undo snackbar never went away, covered the splits, and after a re-detect its Undo removed a shot instead.
- Switching Outdoor/Indoor silently replaced hand-edited markers; it now asks first.
- The hit factor used the unrounded video time (71 / 7.535 instead of 71 / 7.54).
- Cancelling an export now says so ("Export cancelled. Nothing was saved."), and Open starts the gallery in its own task.
- Video shot detection could stop a stage after the first array: after a move, the first shot out of the phone's noise gate can come through a few dB quieter, which ended the string (a 15-shot indoor stage showed 4 shots on a phone). A resumed array is now judged by its loudest shot, and a quiet sound just before a shot no longer hides that shot.
- Opus audio in MP4 clips: the beep and every shot came out 6.5 ms early (the Opus pre-skip was trimmed twice).
- Exports of WebM clips (Opus audio): the audio played 0.3 s ahead of the picture and the HUD. WebM audio is now re-encoded to AAC; MP4 audio still passes through untouched.
- Dry fire Par beeps only with No par ran a rep forever and auto reps never moved on (and reps cut short with NEXT REP vanished from History). GO now asks for a par first (START opens the par editor, with a note why), the quick par editor no longer offers "No par" for that drill, and a rep without a par would end at 15 s like an unheard one.
- A live session interrupted by Home or the power button wasn't in History although the note said its shots were kept: the interrupted string is now saved like STOP (and Back > Stop) saves it.
- The "Stop this string?" dialog stayed open after the string had ended by itself behind it.
- One tap on an empty session timeline added a shot to your record. Adding now needs a long-press (a tap says how), and every edit can be undone.
- "No click heard / Auto reps are paused" showed after you paused yourself; it now shows only for a rep that heard nothing (and without "auto reps are paused" when they weren't).
- Rep numbers skipped: a rep stopped before its beep, or dropped by NEXT REP/Pause before any click, no longer uses up a number (REP 3 follows 2 kept reps).
- Opening a setup again could bring back the state of an earlier visit after the app had been in the background (Live fire setup reopened mid-way, still in dry-fire mode); every visit now starts fresh.
- Rotating the full-screen player at the very end of a clip showed a black picture with only the overlay.
- Undo after "Detect again" brought the markers back but left Outdoor/Indoor on the new choice.
