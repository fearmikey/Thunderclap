package com.fearmikey.thunderclap.ui.timer

import java.util.Locale

/** Small formatting helpers shared by the timer, drill and history screens. */
object Fmt {
    /** "1.5" / "2" style seconds for delays; both ends get a decimal unless both are whole. */
    fun delayRange(minMs: Long, maxMs: Long): Pair<String, String> {
        val whole = minMs % 1000 == 0L && maxMs % 1000 == 0L
        return if (whole) (minMs / 1000).toString() to (maxMs / 1000).toString()
        else oneDecimal(minMs) to oneDecimal(maxMs)
    }

    fun oneDecimal(ms: Long): String = String.format(Locale.US, "%.1f", ms / 1000.0)

    fun delay(ms: Long): String = if (ms % 1000 == 0L) (ms / 1000).toString() else oneDecimal(ms)

    /** "2,800" with the US grouping the mockups use. */
    fun grouped(n: Int): String = String.format(Locale.US, "%,d", n)
}
