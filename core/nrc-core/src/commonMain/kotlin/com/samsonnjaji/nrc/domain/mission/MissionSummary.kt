package com.samsonnjaji.nrc.domain.mission

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

/** Null means the robot never reported the values that measurement needs. */
data class MissionSummary(
    val frameCount: Int,
    val durationMs: Long,
    val distanceMeters: Float?,
    val meanSpeedMps: Float?,
    val maxSpeedMps: Float?,
    val meanLatencyMs: Float?,
    val p95LatencyMs: Float?,
    val minBatteryPercent: Int?,
    val emergencyStops: Int?
)

fun MissionRecording.summarize(): MissionSummary? {
    if (frames.isEmpty()) return null
    val samples = frames.map { it.telemetry }
    val positions = samples.mapNotNull { t -> t.xMeters?.let { x -> t.yMeters?.let { y -> x to y } } }
    val speeds = samples.mapNotNull { it.linearVelocityMps }
    val latencies = samples.mapNotNull { it.inferenceLatencyMs }.sorted()
    val stops = samples.mapNotNull { it.emergencyStop }
    return MissionSummary(
        frameCount = frameCount,
        durationMs = durationMs,
        distanceMeters = positions.takeIf { it.size > 1 }
            ?.zipWithNext { a, b -> hypot(b.first - a.first, b.second - a.second) }?.sum(),
        meanSpeedMps = speeds.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
        // Reversing counts too, so compare magnitudes.
        maxSpeedMps = speeds.maxOfOrNull { abs(it) },
        meanLatencyMs = latencies.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
        p95LatencyMs = latencies.getOrNull(ceil(latencies.size * 0.95).toInt() - 1),
        minBatteryPercent = samples.mapNotNull { it.batteryPercent }.minOrNull(),
        emergencyStops = stops.firstOrNull()?.let { first ->
            (if (first) 1 else 0) + stops.zipWithNext().count { (a, b) -> !a && b }
        }
    )
}

/** One row per frame; a cell is empty when the robot did not report it. Every value is numeric or boolean, so nothing needs quoting. */
fun MissionRecording.toCsv(): String = buildString {
    append("offset_ms,sequence,source_timestamp_ms,battery_percent,linear_velocity_mps,angular_velocity_rad_s,")
    append("x_m,y_m,heading_rad,cpu_percent,inference_latency_ms,event_rate_hz,emergency_stop,")
    append("detections,mean_confidence,lidar_points,accel_x,accel_y,accel_z\n")
    frames.forEach { (offsetMs, t) ->
        val confidence = t.detections?.takeIf { it.isNotEmpty() }?.map { it.confidence }?.average()
        append(
            listOf(
                offsetMs, t.sequence, t.timestampMs, t.batteryPercent, t.linearVelocityMps, t.angularVelocityRadS,
                t.xMeters, t.yMeters, t.headingRadians, t.cpuLoadPercent, t.inferenceLatencyMs, t.eventRateHz,
                t.emergencyStop, t.detections?.size, confidence, t.lidar.size,
                t.imu?.accelerationX, t.imu?.accelerationY, t.imu?.accelerationZ
            ).joinToString(",") { it?.toString().orEmpty() }
        ).append('\n')
    }
}

/** Index of the last frame at or before [offsetMs]; the first frame when the offset precedes it. */
fun MissionRecording.frameIndexAt(offsetMs: Long): Int {
    val found = frames.binarySearchBy(offsetMs) { it.offsetMs }
    return (if (found >= 0) found else -found - 2).coerceIn(0, (frames.size - 1).coerceAtLeast(0))
}
