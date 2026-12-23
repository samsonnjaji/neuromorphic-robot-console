package com.samsonnjaji.nrc.domain.mission

import kotlin.math.ceil
import kotlin.math.hypot

data class MissionSummary(
    val frameCount: Int,
    val durationMs: Long,
    val distanceMeters: Float,
    val meanSpeedMps: Float,
    val maxSpeedMps: Float,
    val meanLatencyMs: Float,
    val p95LatencyMs: Float,
    val meanEventRateHz: Int,
    val minBatteryPercent: Int,
    val emergencyStops: Int
)

fun MissionRecording.summarize(): MissionSummary? {
    if (frames.isEmpty()) return null
    val samples = frames.map { it.telemetry }
    val latencies = samples.map { it.inferenceLatencyMs }.sorted()
    return MissionSummary(
        frameCount = frameCount,
        durationMs = durationMs,
        distanceMeters = samples.zipWithNext { a, b -> hypot(b.xMeters - a.xMeters, b.yMeters - a.yMeters) }.sum(),
        meanSpeedMps = samples.map { it.linearVelocityMps }.average().toFloat(),
        maxSpeedMps = samples.maxOf { it.linearVelocityMps },
        meanLatencyMs = latencies.average().toFloat(),
        p95LatencyMs = latencies[(ceil(latencies.size * 0.95).toInt() - 1).coerceAtLeast(0)],
        meanEventRateHz = samples.map { it.eventRateHz }.average().toInt(),
        minBatteryPercent = samples.minOf { it.batteryPercent },
        emergencyStops = (if (samples.first().emergencyStop) 1 else 0) +
            samples.zipWithNext().count { (a, b) -> !a.emergencyStop && b.emergencyStop }
    )
}

/** One row per frame. Every column is numeric or boolean, so no CSV quoting is needed. */
fun MissionRecording.toCsv(): String = buildString {
    append("offset_ms,sequence,source_timestamp_ms,battery_percent,linear_velocity_mps,angular_velocity_rad_s,")
    append("x_m,y_m,heading_rad,cpu_percent,inference_latency_ms,event_rate_hz,emergency_stop,")
    append("detections,mean_confidence,lidar_points,accel_x,accel_y,accel_z\n")
    frames.forEach { (offsetMs, t) ->
        val confidence = t.detections.takeIf { it.isNotEmpty() }?.map { it.confidence }?.average()
        append(
            listOf(
                offsetMs, t.sequence, t.timestampMs, t.batteryPercent, t.linearVelocityMps, t.angularVelocityRadS,
                t.xMeters, t.yMeters, t.headingRadians, t.cpuLoadPercent, t.inferenceLatencyMs, t.eventRateHz,
                t.emergencyStop, t.detections.size, confidence ?: "", t.lidar.size,
                t.imu.accelerationX, t.imu.accelerationY, t.imu.accelerationZ
            ).joinToString(",")
        ).append('\n')
    }
}

/** Index of the last frame at or before [offsetMs]; the first frame when the offset precedes it. */
fun MissionRecording.frameIndexAt(offsetMs: Long): Int {
    val found = frames.binarySearchBy(offsetMs) { it.offsetMs }
    return (if (found >= 0) found else -found - 2).coerceIn(0, (frames.size - 1).coerceAtLeast(0))
}
