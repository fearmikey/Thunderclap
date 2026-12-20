#!/usr/bin/env python3
"""Build a synthetic test clip for video analysis (no binary goes in the repo).

Audio: quiet noise floor, a 2850 Hz timer beep and six gunshot-like bursts with a short echo
(same shapes as `Synth` in app/src/test/.../CoreTest.kt), plus one distant shot from a
neighboring bay that the analyzer should drop. Picture: ffmpeg's testsrc2.

    scripts/make-test-video.py out.mp4 [--seconds 10] [--size 1280x720] [--fps 30]

Phone-format options (combine freely):
    --vcodec h264|hevc|vp9     video codec (hevc needs libx265, vp9 libvpx-vp9; use .webm for vp9)
    --rotate 0|90|180|270      rotation as Android reports it (a phone held upright records landscape
                               pixels tagged 90); --size is the stored size, not the displayed one
    --rate 48000|44100|...     audio sample rate
    --acodec aac|opus|none     audio codec (none = a clip without an audio track)
    --channels 1|2             audio channels
    --beep-at 4.21             media time of the start beep in seconds (e.g. late in a long clip)
    --preset ultrafast         x264/x265 speed preset (big or long clips)

The phone-format matrix used for testing:
    make-test-video.py p60.mp4 --size 1920x1080 --fps 60
    make-test-video.py hevc.mp4 --vcodec hevc --size 1920x1080
    make-test-video.py rot90.mp4 --size 1920x1080 --rotate 90
    make-test-video.py uhd.mp4 --size 3840x2160 --seconds 8 --beep-at 1.5 --preset ultrafast
    make-test-video.py long.mp4 --seconds 180 --beep-at 170 --preset ultrafast
    make-test-video.py a441.mp4 --rate 44100
    make-test-video.py opus.webm --vcodec vp9 --acodec opus
    make-test-video.py mute.mp4 --acodec none

Prints the ground truth as JSON (beep time, shot times after the beep, splits).
Push it to an emulator with:
    adb push out.mp4 /sdcard/Movies/
    adb shell content call --method scan_volume --uri content://media --arg external_primary
"""
import argparse
import json
import math
import os
import random
import shutil
import struct
import subprocess
import sys
import tempfile
import wave

BEEP_MS = 4210
BEEP_HZ = 2850.0
BEEP_DUR_MS = 300
SHOTS_MS = [980, 1200, 1390, 1600, 1780, 1980]  # after the beep: splits 0.98 .22 .19 .21 .18 .20
NEIGHBOR_MS = 1470                                # distant shooter, about -24 dB


def db(x):
    return 10 ** (x / 20)


def make_audio(seconds, sr, beep_ms):
    rnd = random.Random(1)
    floor = db(-45)
    buf = [(rnd.random() * 2 - 1) * floor for _ in range(int(sr * seconds))]

    def add_beep(at_ms, freq, dur_ms, vol=0.4, fade_ms=4):
        n = sr * dur_ms // 1000
        fade = min(n // 2, sr * fade_ms // 1000)
        start = at_ms * sr // 1000
        w = 2 * math.pi * freq / sr
        for i in range(n):
            if i < fade:
                env = 0.5 - 0.5 * math.cos(math.pi * i / fade)
            elif i >= n - fade:
                env = 0.5 - 0.5 * math.cos(math.pi * (n - 1 - i) / fade)
            else:
                env = 1.0
            if start + i < len(buf):
                buf[start + i] += vol * env * math.sin(w * i)

    def add_shot(at_ms, peak=0.8, echo_ms=35, echo=0.35, seed=7):
        r = random.Random(seed + at_ms)
        start = at_ms * sr // 1000
        length = sr // 8

        def burst(offset, amp):
            for i in range(length):
                idx = start + offset + i
                if idx >= len(buf):
                    break
                buf[idx] += (r.random() * 2 - 1) * amp * math.exp(-i / (sr * 0.012))

        burst(0, peak)
        burst(echo_ms * sr // 1000, peak * echo)

    add_beep(beep_ms, BEEP_HZ, BEEP_DUR_MS)
    for s in SHOTS_MS:
        add_shot(beep_ms + s)
    add_shot(beep_ms + NEIGHBOR_MS, peak=0.05)
    return buf


def write_wav(path, samples, sr, channels):
    with wave.open(path, "wb") as w:
        w.setnchannels(channels)  # stereo like most phone recordings; the app downmixes to mono
        w.setsampwidth(2)
        w.setframerate(sr)
        frames = bytearray()
        for s in samples:
            v = int(max(-1.0, min(1.0, s)) * 32767)
            frames += struct.pack("<h", v) * channels
        w.writeframes(bytes(frames))


def video_args(a):
    if a.vcodec == "hevc":
        return ["-c:v", "libx265", "-preset", a.preset, "-pix_fmt", "yuv420p", "-tag:v", "hvc1",
                "-x265-params", "log-level=error"]
    if a.vcodec == "vp9":
        return ["-c:v", "libvpx-vp9", "-deadline", "realtime", "-cpu-used", "8", "-b:v", "2M", "-pix_fmt", "yuv420p"]
    return ["-c:v", "libx264", "-preset", a.preset, "-pix_fmt", "yuv420p", "-profile:v", "high"]


def audio_args(a):
    if a.acodec == "none":
        return ["-an"]
    if a.acodec == "opus":
        return ["-c:a", "libopus", "-b:a", "128k"]
    return ["-c:a", "aac", "-b:a", "192k"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--seconds", type=float, default=10.0)
    ap.add_argument("--size", default="1280x720")
    ap.add_argument("--fps", type=int, default=30)
    ap.add_argument("--vcodec", choices=["h264", "hevc", "vp9"], default="h264")
    ap.add_argument("--rotate", type=int, choices=[0, 90, 180, 270], default=0)
    ap.add_argument("--rate", type=int, default=48_000)
    ap.add_argument("--acodec", choices=["aac", "opus", "none"], default="aac")
    ap.add_argument("--channels", type=int, choices=[1, 2], default=2)
    ap.add_argument("--beep-at", type=float, default=BEEP_MS / 1000)
    ap.add_argument("--preset", default="medium")
    a = ap.parse_args()
    beep_ms = round(a.beep_at * 1000)
    if beep_ms + SHOTS_MS[-1] + 500 > a.seconds * 1000:
        sys.exit("--seconds is too short for --beep-at")
    if a.acodec == "opus" and a.rate != 48_000:
        sys.exit("Opus is always 48 kHz")
    ffmpeg = shutil.which("ffmpeg") or "/usr/local/bin/ffmpeg"
    with tempfile.TemporaryDirectory() as tmp:
        out = os.path.join(tmp, "plain" + os.path.splitext(a.out)[1]) if a.rotate else a.out
        cmd = [ffmpeg, "-y", "-loglevel", "error"]
        cmd += ["-f", "lavfi", "-i", f"testsrc2=size={a.size}:rate={a.fps}:duration={a.seconds}"]
        if a.acodec != "none":
            wav = os.path.join(tmp, "audio.wav")
            write_wav(wav, make_audio(a.seconds, a.rate, beep_ms), a.rate, a.channels)
            cmd += ["-i", wav]
        cmd += video_args(a) + audio_args(a) + ["-shortest"]
        if not a.out.endswith(".webm"):
            cmd += ["-movflags", "+faststart"]
        cmd.append(out)
        subprocess.run(cmd, check=True)
        if a.rotate:
            # Tag only (stream copy, pixels stay as stored). ffmpeg's display rotation is
            # counter-clockwise; Android reports clockwise degrees.
            subprocess.run([
                ffmpeg, "-y", "-loglevel", "error", "-display_rotation", str((360 - a.rotate) % 360),
                "-i", out, "-c", "copy", "-movflags", "+faststart", a.out,
            ], check=True)
    splits = [s - (SHOTS_MS[i - 1] if i else 0) for i, s in enumerate(SHOTS_MS)]
    json.dump({
        "file": a.out, "beep_s": beep_ms / 1000, "beep_hz": BEEP_HZ,
        "shots_after_beep_s": [s / 1000 for s in SHOTS_MS],
        "splits_s": [s / 1000 for s in splits], "total_s": SHOTS_MS[-1] / 1000,
        "neighbor_shot_s": NEIGHBOR_MS / 1000,
        "audio": None if a.acodec == "none" else {"codec": a.acodec, "rate": a.rate, "channels": a.channels},
    }, sys.stdout, indent=2)
    print()


if __name__ == "__main__":
    main()
