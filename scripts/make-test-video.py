#!/usr/bin/env python3
"""Build a synthetic test clip for video analysis (no binary goes in the repo).

Audio: quiet noise floor, a 2850 Hz timer beep and six gunshot-like bursts with a short echo
(same shapes as `Synth` in app/src/test/.../CoreTest.kt), plus one distant shot from a
neighboring bay that the analyzer should drop. Picture: ffmpeg's testsrc2.

    scripts/make-test-video.py out.mp4 [--seconds 10] [--size 1280x720] [--fps 30]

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

SR = 48_000
BEEP_MS = 4210
BEEP_HZ = 2850.0
BEEP_DUR_MS = 300
SHOTS_MS = [980, 1200, 1390, 1600, 1780, 1980]  # after the beep: splits 0.98 .22 .19 .21 .18 .20
NEIGHBOR_MS = 1470                                # distant shooter, about -24 dB


def db(x):
    return 10 ** (x / 20)


def make_audio(seconds):
    rnd = random.Random(1)
    floor = db(-45)
    buf = [(rnd.random() * 2 - 1) * floor for _ in range(int(SR * seconds))]

    def add_beep(at_ms, freq, dur_ms, vol=0.4, fade_ms=4):
        n = SR * dur_ms // 1000
        fade = min(n // 2, SR * fade_ms // 1000)
        start = at_ms * SR // 1000
        w = 2 * math.pi * freq / SR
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
        start = at_ms * SR // 1000
        length = SR // 8

        def burst(offset, amp):
            for i in range(length):
                idx = start + offset + i
                if idx >= len(buf):
                    break
                buf[idx] += (r.random() * 2 - 1) * amp * math.exp(-i / (SR * 0.012))

        burst(0, peak)
        burst(echo_ms * SR // 1000, peak * echo)

    add_beep(BEEP_MS, BEEP_HZ, BEEP_DUR_MS)
    for s in SHOTS_MS:
        add_shot(BEEP_MS + s)
    add_shot(BEEP_MS + NEIGHBOR_MS, peak=0.05)
    return buf


def write_wav(path, samples):
    with wave.open(path, "wb") as w:
        w.setnchannels(2)  # stereo like a phone recording; the app downmixes to mono
        w.setsampwidth(2)
        w.setframerate(SR)
        frames = bytearray()
        for s in samples:
            v = int(max(-1.0, min(1.0, s)) * 32767)
            frames += struct.pack("<hh", v, v)
        w.writeframes(bytes(frames))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--seconds", type=float, default=10.0)
    ap.add_argument("--size", default="1280x720")
    ap.add_argument("--fps", type=int, default=30)
    a = ap.parse_args()
    ffmpeg = shutil.which("ffmpeg") or "/usr/local/bin/ffmpeg"
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "audio.wav")
        write_wav(wav, make_audio(a.seconds))
        cmd = [
            ffmpeg, "-y", "-loglevel", "error",
            "-f", "lavfi", "-i", f"testsrc2=size={a.size}:rate={a.fps}:duration={a.seconds}",
            "-i", wav,
            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-profile:v", "high",
            "-c:a", "aac", "-b:a", "192k",
            "-shortest", "-movflags", "+faststart", a.out,
        ]
        subprocess.run(cmd, check=True)
    splits = [s - (SHOTS_MS[i - 1] if i else 0) for i, s in enumerate(SHOTS_MS)]
    json.dump({
        "file": a.out, "beep_s": BEEP_MS / 1000, "beep_hz": BEEP_HZ,
        "shots_after_beep_s": [s / 1000 for s in SHOTS_MS],
        "splits_s": [s / 1000 for s in splits], "total_s": SHOTS_MS[-1] / 1000,
        "neighbor_shot_s": NEIGHBOR_MS / 1000,
    }, sys.stdout, indent=2)
    print()


if __name__ == "__main__":
    main()
