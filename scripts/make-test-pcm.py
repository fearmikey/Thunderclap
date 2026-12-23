#!/usr/bin/env python3
"""Make a synthetic microphone recording for the debug FileMicSource (emulators have no mic audio).

Output: raw 48 kHz mono float32 little-endian, no header (what FileMicSource reads from
files/mic.pcm). Content: a quiet noise floor, our start beep at --beep-ms (default 2.050 s,
2332 Hz, 300 ms) and gunshot-like bursts with an echo at the given splits after the beep
(the same shapes as `Synth` in app/src/test/.../CoreTest.kt).

Use it with a drill whose start is Fixed 2.0 s: the mic file starts when Start is pressed, so the
scheduled beep lands at ~2.0 s and the file's beep at 2.05 s stands in for the speaker->mic latency.
--no-beep leaves the beep out to exercise the timestamp fallback instead.

  python3 scripts/make-test-pcm.py out.pcm
  adb push out.pcm /data/local/tmp/mic.pcm
  adb shell run-as com.fearmikey.thunderclap cp /data/local/tmp/mic.pcm files/mic.pcm
  adb shell am start -n com.fearmikey.thunderclap/.MainActivity --ez debug_file_mic true
"""
import argparse
import math
import random
import struct

SR = 48_000


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--beep-ms", type=int, default=2050)
    ap.add_argument("--pitch", type=float, default=2332.0)
    ap.add_argument("--beep-dur", type=int, default=300)
    ap.add_argument("--splits", default="0.98,0.22,0.19,0.21,0.18,0.20", help="seconds: draw, then shot-to-shot")
    ap.add_argument("--seconds", type=float, default=9.0)
    ap.add_argument("--no-beep", action="store_true")
    a = ap.parse_args()

    rnd = random.Random(1)
    floor = 10 ** (-55 / 20)
    buf = [(rnd.random() * 2 - 1) * floor for _ in range(int(SR * a.seconds))]

    if not a.no_beep:
        n = SR * a.beep_dur // 1000
        fade = min(n // 2, SR * 4 // 1000)
        start = a.beep_ms * SR // 1000
        w = 2 * math.pi * a.pitch / SR
        for i in range(n):
            if i < fade:
                env = 0.5 - 0.5 * math.cos(math.pi * i / fade)
            elif i >= n - fade:
                env = 0.5 - 0.5 * math.cos(math.pi * (n - 1 - i) / fade)
            else:
                env = 1.0
            if start + i < len(buf):
                buf[start + i] += 0.3 * env * math.sin(w * i)

    def burst(at, amp, seed):
        r = random.Random(seed)
        for i in range(SR // 8):
            idx = at + i
            if idx >= len(buf):
                break
            buf[idx] += (r.random() * 2 - 1) * amp * math.exp(-i / (SR * 0.012))

    t = 0.0
    for k, s in enumerate(float(x) for x in a.splits.split(",")):
        t += s
        at = int((a.beep_ms / 1000 + t) * SR)
        burst(at, 0.8, 7 + k)
        burst(at + 35 * SR // 1000, 0.8 * 0.35, 100 + k)

    with open(a.out, "wb") as f:
        f.write(struct.pack("<%df" % len(buf), *[max(-1.0, min(1.0, x)) for x in buf]))
    shots = []
    t = 0.0
    for s in a.splits.split(","):
        t += float(s)
        shots.append(round(t, 2))
    print(f"wrote {a.out}: {len(buf)} samples, beep {'none' if a.no_beep else a.beep_ms} ms, shots after beep {shots}")


if __name__ == "__main__":
    main()
