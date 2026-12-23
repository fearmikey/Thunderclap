package com.fearmikey.thunderclap.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Real-clip report (not a pass/fail test): runs the video analysis on mono float32 LE files named
 * `<name>.<sampleRate>.f32` in the directory given by the THUNDERCLAP_REAL_CLIPS environment variable
 * and prints what it finds. Skipped when the variable is unset (CI, other machines).
 * Make the files with: ffmpeg -i clip.mp4 -ac 1 -f f32le -acodec pcm_f32le clip.48000.f32
 */
class RealClipReport {
    @Test fun report() {
        val dir = System.getenv("THUNDERCLAP_REAL_CLIPS")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        val out = StringBuilder()
        dir!!.listFiles { f -> f.name.endsWith(".f32") }!!.sortedBy { it.name }.forEach { f ->
            val sr = f.name.split('.')[1].toInt()
            val bytes = f.readBytes()
            val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val samples = FloatArray(fb.remaining()).also { fb.get(it) }
            val audio = VideoAudio(samples, sr)
            val beeps = VideoAnalysis.beepCandidates(audio)
            out.append("== ${f.name} ${audio.durationMs} ms, ${beeps.size} beep candidates\n")
            beeps.forEach { b ->
                out.append("  beep ${MediaTime.precise(audio.msOf(b.startSample))} ${b.freqHz.toInt()} Hz ")
                    .append("${b.durationMs(sr)} ms tonal ${"%.2f".format(b.tonality)} ${"%.1f".format(b.levelDbfs)} dBFS\n")
            }
            val env = VideoShotDetector.envelope(samples, sr)
            for (preset in listOf(DetectionPreset.OUTDOOR, DetectionPreset.INDOOR)) {
                val b = beeps.firstOrNull() ?: break
                val m = VideoAnalysis.markersFromBeep(audio, b, beeps, DetectionConfig.preset(preset), env = env)
                val all = VideoShotDetector.detect(samples, sr, VideoDetectionConfig.forPreset(preset), b.endSample, env = env)
                out.append("  all impulses after beep: ${all.size}\n")
                val s = m.toShotString()
                out.append("  $preset: ${s.shotCount} shots, total ${s.totalMs?.let(TimeFormat::seconds)}\n")
                out.append("    shots(media): ${m.shotsMs.joinToString(" ") { MediaTime.precise(it) }}\n")
                val kept = m.shotsMs.mapNotNull { t -> all.minByOrNull { kotlin.math.abs(audio.msOf(it.sample) - t) } }
                out.append("    highs vs the rest (voice under -28 dB): ${kept.mapNotNull { it.highsDb }.joinToString(" ") { "%.0f".format(it) }}\n")
                out.append("    splits: ${s.splitsMs.joinToString(" ") { TimeFormat.seconds(it) }}\n")
            }
        }
        println(out)
        File(dir, "report.txt").writeText(out.toString())
    }
}
