package com.fearmikey.thunderclap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Round-3 video logic: marker hints, trim to the run, export ETA, zoom anchor. */
class VideoRound3Test {
    private fun m(beep: Long, vararg shots: Long) = VideoMarkers(beep, shots.toList())

    @Test fun noHintsForACleanString() {
        // An indoor drill: 6 shots, even pace, similar levels.
        val mk = m(3220, 4510, 4680, 4810, 4970, 5140, 5290)
        val lv = listOf(30.8, 29.8, 26.5, 26.6, 23.9, 28.4)
        assertTrue(MarkerHints.find(mk, lv, null, null).isEmpty())
        // Same string with 6 rounds scored: nothing extra to point at.
        assertTrue(MarkerHints.find(mk, lv, null, 6).isEmpty())
    }

    @Test fun quieterGroupAfterAPauseIsFlaggedAsAfterTheString() {
        // An outdoor string: 5 shots, then handling noise 0.88 s later, quieter.
        val mk = m(1790, 2630, 2980, 3150, 3310, 3470, 4350, 4550, 4900, 5060, 5160, 5960)
        val lv = listOf(35.7, 31.8, 34.8, 34.9, 35.5, 35.9, 28.8, 25.4, 32.3, 26.6, 25.0)
        val h = MarkerHints.find(mk, lv, null, null)
        assertEquals((5..10).toSet(), h.keys)
        assertTrue(h.values.all { it == MarkerHint.AFTER_STRING })
    }

    @Test fun loudLaterArraysAreNotFlagged() {
        // A stage: three arrays with long transitions, all as loud.
        val mk = m(3960, 4950, 5320, 5650, 5930, 6130, 8410, 8730, 11510, 11780, 12260, 12550)
        val lv = listOf(37.9, 36.7, 37.1, 37.2, 39.6, 35.8, 39.5, 36.0, 33.9, 38.1, 36.1)
        assertTrue(MarkerHints.find(mk, lv, null, null).isEmpty())
        // 10 rounds scored for 11 shots: the shortest split for the pace (0.20 after 0.28) points at
        // the quieter shot of that pair.
        val h = MarkerHints.find(mk, lv, null, 10)
        assertEquals(mapOf(3 to MarkerHint.SHORT_SPLIT), h)
    }

    @Test fun echoSplitFlagsTheQuieterShotOfThePair() {
        val mk = m(1000, 2000, 2250, 2500, 2580, 2800)
        val lv = listOf(30.0, 30.0, 31.0, 24.0, 30.0)
        assertEquals(mapOf(3 to MarkerHint.ECHO), MarkerHints.find(mk, lv, null, null))
        // Without levels the later shot of the pair is the echo.
        assertEquals(mapOf(3 to MarkerHint.ECHO), MarkerHints.find(mk, emptyList(), null, null))
        // When the earlier one is quieter, that one is flagged.
        val lv2 = listOf(30.0, 30.0, 22.0, 31.0, 30.0)
        assertEquals(MarkerHint.ECHO, MarkerHints.find(mk, lv2, null, null)[2])
    }

    @Test fun fastEvenPairsAreNotEchoes() {
        // A fast shooter: 0.11-0.13 s splits, all as loud.
        val mk = m(3390, 4020, 4180, 4290, 4420, 4550, 4680)
        val lv = listOf(44.2, 44.4, 43.9, 44.4, 44.1, 43.9)
        assertTrue(MarkerHints.find(mk, lv, null, null).isEmpty())
    }

    @Test fun quietShotIsFlagged() {
        val mk = m(1000, 2000, 2300, 2600, 2900, 3200)
        val lv = listOf(35.0, 34.0, 25.0, 35.0, 36.0)
        assertEquals(mapOf(2 to MarkerHint.QUIET), MarkerHints.find(mk, lv, null, null))
    }

    @Test fun shotsAfterTheOfficialTimeAreFlagged() {
        val mk = m(1000, 2000, 2300, 2600, 2900, 3200)
        val lv = List(5) { 30.0 }
        // Official 1.65 s: shots at 1.90 and 2.20 (relative) come after it; 1.60 is within the slack.
        val h = MarkerHints.find(mk, lv, 1650, null)
        assertEquals(mapOf(3 to MarkerHint.AFTER_OFFICIAL, 4 to MarkerHint.AFTER_OFFICIAL), h)
    }

    @Test fun markersBeforeTheBeepAreNeverJudged() {
        val mk = m(1000, 500, 2000, 2300, 2600)
        val h = MarkerHints.find(mk, listOf(10.0, 30.0, 30.0, 30.0), null, null)
        assertTrue(0 !in h)
        assertTrue(MarkerHints.find(VideoMarkers(null, listOf(1L, 2L)), emptyList(), null, null).isEmpty())
    }

    @Test fun levelIsThePeakOfTheFirst40ms() {
        val env = VideoShotDetector.Envelope(DoubleArray(100) { if (it in 10..30) it.toDouble() else 0.0 }, 120, 512)
        // 48 kHz: hop 120 samples = 2.5 ms, 40 ms = 16 frames; frame of sample 10*120+256 is 10.
        assertEquals(25.0, MarkerHints.levelDb(env, 10L * 120 + 256, 48_000)!!, 0.0)
        assertNull(MarkerHints.levelDb(VideoShotDetector.Envelope(DoubleArray(0), 120, 512), 0, 48_000))
    }

    @Test fun trimToTheRun() {
        // 55 s clip, beep 1.79, last shot 3.47: 0:00 (clamped) to 6.47.
        assertEquals(ClipRange(0, 6470), ExportTrim.range(1790, 3470, 54_953))
        // Beep later in the clip: 2 s before it.
        assertEquals(ClipRange(21_440, 33_970), ExportTrim.range(23_440, 30_970, 40_000))
        // End clamped to the clip.
        assertEquals(ClipRange(1_960, 8_000), ExportTrim.range(3_960, 12_550, 8_000))
        // Nothing to cut: whole clip.
        assertNull(ExportTrim.range(1_000, 3_000, 6_100))
        // No shots: 3 s after the beep.
        assertEquals(ClipRange(8_000, 13_000), ExportTrim.range(10_000, null, 60_000))
        // Unknown duration: not clamped.
        assertEquals(ClipRange(0, 5_000), ExportTrim.range(1_000, 2_000, 0))
        assertEquals(12_530, ClipRange(21_440, 33_970).durationMs)
    }

    /** Elapsed ms when the export reaches media [pos]: setup, then [cost] ms per media ms by part. */
    private fun elapsedAt(pos: Long, setup: Long, busyFrom: Long, busyTo: Long, pre: Double, busy: Double, tail: Double): Long {
        val a = minOf(pos, busyFrom)
        val b = (minOf(pos, busyTo) - busyFrom).coerceAtLeast(0)
        val c = (pos - busyTo).coerceAtLeast(0)
        return setup + Math.round(a * pre + b * busy + c * tail)
    }

    @Test fun etaTimesTheRunAndTheStaticTailSeparately() {
        // A whole 55 s clip: beep at 2 s, last shot at 6 s, then 49 s of static HUD (about 4x faster).
        val clip = 55_000L
        val eta = EtaEstimator(clip, 2_000, 6_000)
        fun at(p: Int) = elapsedAt(clip * p / 100, 1_500, 2_000, 6_000, 2.0, 4.0, 1.0)
        assertNull(eta.add(500, 0))
        var last: Long? = null
        for (p in 1..9) last = eta.add(at(p), p)
        // At 9% (in the run): the truth is the rest of the run plus 49 s of fast tail.
        val truth = at(100) - at(9)
        val naive = at(9) * 91 / 9
        assertTrue("eta $last vs truth $truth", kotlin.math.abs(last!! - truth) < truth * 0.25)
        assertTrue("naive $naive should be far off", naive > truth * 2)
        // In the tail its own rate takes over: exact.
        for (p in 10..40) last = eta.add(at(p), p)
        assertEquals((at(100) - at(40)).toDouble(), last!!.toDouble(), 600.0)
    }

    @Test fun etaWaitsForProgressAndHandlesUnknownLength() {
        val eta = EtaEstimator(0)
        assertNull(eta.add(1_000, 0))
        assertNull(eta.add(2_000, 1))
        assertNull(eta.add(3_000, 2)) // too early
        // 1% per second after the first percent: at 10% after 11 s, 90 s left.
        assertEquals(90_000L, eta.add(11_000, 10))
        assertNull(eta.add(60_000, 100))
    }

    @Test fun exportMarkerIsFoundInMoovAfterABigMdat() {
        fun box(type: String, body: ByteArray): ByteArray =
            java.nio.ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()
        val ftyp = box("ftyp", "isom0000".toByteArray())
        val mdat = box("mdat", ByteArray(200_000) { 7 })
        val keys = box("keys", VideoExportMarker.KEY.toByteArray())
        val moov = box("moov", box("meta", keys))
        fun isExport(b: ByteArray) = VideoExportMarker.isExport(java.io.ByteArrayInputStream(b))
        assertTrue(isExport(ftyp + mdat + moov))
        // moov first (fast start), and a 64-bit sized mdat.
        val big = java.nio.ByteBuffer.allocate(16 + 1_000).putInt(1).put("mdat".toByteArray()).putLong(16L + 1_000).array()
        assertTrue(isExport(ftyp + moov + mdat))
        assertTrue(isExport(ftyp + big + moov))
        // A camera clip, a truncated file and something that isn't an MP4 at all.
        assertTrue(!isExport(ftyp + mdat + box("moov", box("meta", box("keys", "com.android.capture.fps".toByteArray())))))
        assertTrue(!isExport((ftyp + mdat + moov).copyOf(ftyp.size + 1_000)))
        assertTrue(!isExport("not a video at all".toByteArray()))
        assertTrue(!isExport(ByteArray(0)))
    }

    @Test fun audioEditMediaTimeIsFoundAndCopiedBack() {
        fun box(type: String, body: ByteArray): ByteArray =
            java.nio.ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()
        fun hdlr(kind: String) = box("hdlr", ByteArray(8) + kind.toByteArray() + ByteArray(12))
        fun mdhd(scale: Int) = box("mdhd", java.nio.ByteBuffer.allocate(24).putInt(0).putInt(0).putInt(0).putInt(scale).putInt(1000).putInt(0).array())
        fun elst(vararg e: Pair<Int, Int>): ByteArray {
            val b = java.nio.ByteBuffer.allocate(8 + 12 * e.size).putInt(0).putInt(e.size)
            e.forEach { (d, t) -> b.putInt(d).putInt(t).putInt(0x10000) }
            return box("elst", b.array())
        }
        fun trak(kind: String, scale: Int, el: ByteArray?) =
            box("trak", (if (el != null) box("edts", el) else ByteArray(0)) + box("mdia", mdhd(scale) + hdlr(kind)))
        // Source: video edit 40, audio edit skipping 2112 samples of priming at 44.1 kHz.
        val source = trak("vide", 600, elst(22896 to 40)) + trak("soun", 44100, elst(22847 to 2112))
        val s = Mp4AudioEdit.find(source)!!
        assertEquals(2112L, s.value)
        assertEquals(44100L, s.timescale)
        // Trimmed export: empty edit, then media time 0 (the priming skip is gone).
        val export = trak("vide", 90000, null) + trak("soun", 44100, elst(67 to -1, 136069 to 0))
        val e = Mp4AudioEdit.find(export)!!
        assertEquals(0L, e.value)
        assertEquals(2112L, Mp4AudioEdit.fixFor(s, e))
        // The field points at the right bytes: patch and read back.
        val patched = export.copyOf()
        java.nio.ByteBuffer.wrap(patched).putInt(e.offset, 2112)
        assertEquals(2112L, Mp4AudioEdit.find(patched)!!.value)
        // Different timescales are converted; nothing to do when the source has no priming edit or
        // the export kept it, or when there is no audio track.
        assertEquals(2298L, Mp4AudioEdit.fixFor(s, e.copy(timescale = 48000)))
        assertNull(Mp4AudioEdit.fixFor(s.copy(value = 0), e))
        assertNull(Mp4AudioEdit.fixFor(s, e.copy(value = 2112)))
        assertNull(Mp4AudioEdit.find(trak("vide", 600, elst(1 to 0))))
        assertNull(Mp4AudioEdit.fixFor(null, e))
        // Finding moov in a file, after mdat.
        val file = box("ftyp", "isom".toByteArray()) + box("mdat", ByteArray(5000)) + box("moov", export)
        val (pos, moov) = Mp4AudioEdit.locateMoov(java.io.ByteArrayInputStream(file))!!
        assertEquals(file.size - export.size.toLong(), pos)
        assertTrue(moov.contentEquals(export))
    }

    @Test fun zoomAnchorPrefersSelectionThenPlayheadThenCenter() {
        val w = WaveWindow(4_000, 9_000)
        assertEquals(6_000, w.zoomAnchor(6_000, 0))
        assertEquals(7_000, w.zoomAnchor(null, 7_000))
        assertEquals(7_000, w.zoomAnchor(20_000, 7_000))
        // Playhead parked at 0:00, nothing selected: the middle of the view, not the start of the clip.
        assertEquals(8_500, w.zoomAnchor(null, 0))
        val z = w.zoomed(0.5, w.zoomAnchor(null, 0), 60_000)
        assertTrue(z.contains(8_500) && z.startMs > 4_000)
    }
}
