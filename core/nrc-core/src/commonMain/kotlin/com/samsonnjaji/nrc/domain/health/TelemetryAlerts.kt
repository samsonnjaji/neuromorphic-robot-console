package com.samsonnjaji.nrc.domain.health

import com.samsonnjaji.nrc.domain.model.RobotTelemetry

enum class AlertSeverity { CRITICAL, WARNING }

data class TelemetryAlert(
    val severity: AlertSeverity,
    val title: String,
    val detail: String
)

/** Display thresholds for the operator. They are not safety limits and trigger no robot action. */
data class AlertThresholds(
    val batteryWarningPercent: Int = 25,
    val batteryCriticalPercent: Int = 10,
    val latencyWarningMs: Float = 25f,
    val latencyCriticalMs: Float = 50f,
    val cpuWarningPercent: Int = 90,
    val obstacleWarningMeters: Float = 0.4f
)

fun evaluateAlerts(
    telemetry: RobotTelemetry,
    thresholds: AlertThresholds = AlertThresholds()
): List<TelemetryAlert> = buildList {
    if (telemetry.emergencyStop) {
        add(TelemetryAlert(AlertSeverity.CRITICAL, "Emergency stop is on", "Speed is held at zero until you reset it."))
    }
    val battery = telemetry.batteryPercent
    if (battery <= thresholds.batteryCriticalPercent) {
        add(TelemetryAlert(AlertSeverity.CRITICAL, "Battery critical", "$battery% left."))
    } else if (battery <= thresholds.batteryWarningPercent) {
        add(TelemetryAlert(AlertSeverity.WARNING, "Battery low", "$battery% left."))
    }
    val latency = telemetry.inferenceLatencyMs
    if (latency >= thresholds.latencyCriticalMs) {
        add(TelemetryAlert(AlertSeverity.CRITICAL, "Inference is very slow", "${latency.toInt()} ms per frame."))
    } else if (latency >= thresholds.latencyWarningMs) {
        add(TelemetryAlert(AlertSeverity.WARNING, "Inference is slow", "${latency.toInt()} ms per frame."))
    }
    if (telemetry.cpuLoadPercent >= thresholds.cpuWarningPercent) {
        add(TelemetryAlert(AlertSeverity.WARNING, "CPU load high", "${telemetry.cpuLoadPercent}% in use."))
    }
    val nearest = telemetry.lidar.minOfOrNull { it.distanceMeters }
    if (nearest != null && nearest < thresholds.obstacleWarningMeters) {
        add(TelemetryAlert(AlertSeverity.WARNING, "Obstacle close", "${(nearest * 100).toInt()} cm from the robot."))
    }
}.sortedBy { it.severity }
