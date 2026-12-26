package com.samsonnjaji.nrc.app

import kotlin.math.abs
import kotlin.math.roundToLong

/** Fixed number of decimals, so live readouts keep their width. */
fun Float.fixed(decimals: Int): String {
    if (!isFinite()) return "no data"
    val scale = (1..decimals).fold(1L) { value, _ -> value * 10 }
    val scaled = (toDouble() * scale).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val whole = abs(scaled) / scale
    return if (decimals == 0) "$sign$whole" else "$sign$whole." + (abs(scaled) % scale).toString().padStart(decimals, '0')
}

/** Real event cameras send millions of events per second. */
fun eventRate(perSecond: Int): String = when {
    perSecond < 1_000 -> "$perSecond"
    perSecond < 1_000_000 -> "${(perSecond / 1_000f).fixed(1)}k"
    else -> "${(perSecond / 1_000_000f).fixed(1)}M"
}

fun formatDuration(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/** UTC, because the console compares runs from machines in different places. */
fun formatTimestamp(unixMs: Long): String =
    kotlin.time.Instant.fromEpochMilliseconds(unixMs).toString().take(16).replace('T', ' ') + " UTC"
