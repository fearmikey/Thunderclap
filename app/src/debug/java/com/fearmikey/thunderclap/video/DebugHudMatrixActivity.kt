package com.fearmikey.thunderclap.video

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.Log
import androidx.core.graphics.createBitmap
import com.fearmikey.thunderclap.core.HitFactorTimeline
import com.fearmikey.thunderclap.core.Hits
import com.fearmikey.thunderclap.core.HudBox
import com.fearmikey.thunderclap.core.HudCorner
import com.fearmikey.thunderclap.core.HudLayout
import com.fearmikey.thunderclap.core.OverlayStyle
import com.fearmikey.thunderclap.core.PowerFactor
import com.fearmikey.thunderclap.core.Scorecard
import com.fearmikey.thunderclap.core.ShotString
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Debug-only HUD layout matrix: renders the overlay for every layout, corner and size on 720p/1080p
 * landscape and portrait frames with the longest realistic content (16 shots, 108.42 s, par, hits
 * with penalties; and a fast 15-shot run with HF 12.3456), mid-run and finished, gauge on, then
 * checks that no two panels overlap and none leaves the frame. Logs `HUDCHECK` lines and writes JPEGs
 * to `files/hud/` (pull with run-as):
 * `adb shell am start -n com.fearmikey.thunderclap/.video.DebugHudMatrixActivity`.
 */
class DebugHudMatrixActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val out = File(filesDir, "hud").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val labels = HudLabels.from(this)
        val only = intent.getStringExtra("only")
        thread {
            val renderer = HudRenderer(labels)
            var cases = 0
            var bad = 0
            val long = ShotString(
                listOf(2100L, 2400, 2700, 9800, 10050, 10300, 30400, 30700, 31000, 55500, 55800, 56100, 80100, 80400, 108100, 108420),
                listOf(100_000L),
            )
            val longScore = Scorecard(Hits(a = 10, c = 3, d = 1, miss = 2, noShoot = 1, procedural = 1), PowerFactor.MAJOR)
            val fast = ShotString(listOf(1100L, 1350, 1600, 1850, 3100, 3330, 3560, 3800, 5000, 5250, 5500, 6700, 6950, 7200, 9720), listOf(9_000L))
            val fastScore = Scorecard(Hits(a = 24), PowerFactor.MINOR, officialTimeMs = 9_720)
            val contents = listOf(Triple("long", long, longScore), Triple("fast", fast, fastScore))
            val frames = listOf(1280 to 720, 720 to 1280, 1920 to 1080, 1080 to 1920)
            for ((fw, fh) in frames) for (layout in HudLayout.entries) for (corner in HudCorner.entries)
                for (size in listOf(60, 100, 150)) for ((cname, string, score) in contents) for (state in listOf("mid", "end")) {
                    val name = "${fw}x${fh}_${layout}_${corner}_${size}_${cname}_$state"
                    if (only != null && !name.contains(only)) continue
                    val style = OverlayStyle(layout = layout, corner = corner, sizePercent = size)
                    val t = if (state == "mid") string.shotsMs[9] + 400 else string.totalMs!! + 1000
                    val gauge = HitFactorTimeline.of(string, score)
                    val bmp = createBitmap(fw, fh)
                    val c = Canvas(bmp)
                    background(c, fw, fh)
                    renderer.draw(c, fw, fh, string, t, style, score = score, gauge = gauge)
                    val p = renderer.lastPlacement!!
                    val problems = check(p.boxes, fw, fh) +
                        (if (p.gauge == null) listOf("gauge missing") else emptyList()) +
                        (if (state == "end" && p.score == null) listOf("score missing") else emptyList()) +
                        (if (p.scoreScale < 0.999f && p.score != null) listOf("score shrunk ${String.format(Locale.US, "%.2f", p.scoreScale)}") else emptyList()) +
                        (if (p.gaugeScale < 0.999f && p.gauge != null) listOf("gauge shrunk ${String.format(Locale.US, "%.2f", p.gaugeScale)}") else emptyList())
                    cases++
                    val hard = problems.filter { !it.contains("shrunk") }
                    if (hard.isNotEmpty()) bad++
                    if (problems.isNotEmpty()) Log.w(TAG, "HUDCHECK $name ${problems.joinToString("; ")}")
                    File(out, "$name.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    bmp.recycle()
                }
            Log.i(TAG, "HUDCHECK done: $cases cases, $bad with overlaps/out of frame/missing panels")
            runOnUiThread { finish() }
        }
    }

    private fun background(c: Canvas, w: Int, h: Int) {
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF5A6B4A.toInt(), 0xFF9AA6B0.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    private fun check(boxes: List<HudBox>, w: Int, h: Int): List<String> {
        val out = mutableListOf<String>()
        boxes.forEachIndexed { i, a ->
            if (a.left < -0.5f || a.top < -0.5f || a.right > w + 0.5f || a.bottom > h + 0.5f) out += "box $i off frame $a"
            for (j in i + 1 until boxes.size) {
                val b = boxes[j]
                if (a.left < b.right - 0.5f && b.left < a.right - 0.5f && a.top < b.bottom - 0.5f && b.top < a.bottom - 0.5f) out += "boxes $i/$j overlap"
            }
        }
        return out
    }

    private companion object {
        const val TAG = "TcHud"
    }
}
