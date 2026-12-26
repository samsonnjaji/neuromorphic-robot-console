package com.samsonnjaji.nrc.domain.health

import com.samsonnjaji.nrc.domain.model.RobotTelemetry

enum class AlertSeverity { CRITICAL, WARNING }

data class TelemetryAlert(
    val severity: AlertSeverity,
    val title: String,
    val detail: String,
    /** Worth interrupting a person who is not looking at the app. */
    val urgent: Boolean = severity == AlertSeverity.CRITICAL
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
    if (telemetry.emergencyStop == true) {
        add(TelemetryAlert(AlertSeverity.CRITICAL, "Emergency stop is on", "The robot reports that its emergency stop is engaged."))
    }
    val battery = telemetry.batteryPercent
    if (battery != null && battery <= thresholds.batteryCriticalPercent) {
        add(TelemetryAlert(AlertSeverity.CRITICAL, "Battery critical", "$battery% left."))
    } else if (battery != null && battery <= thresholds.batteryWarningPercent) {
        add(TelemetryAlert(AlertSeverity.WARNING, "Battery low", "$battery% left.", urgent = true))
    }
    val latency = telemetry.inferenceLatencyMs
    if (latency != null && latency >= thresholds.latencyCriticalMs) {
        add(TelemetryAlert(AlertSeverity.CRITICAL, "Inference is very slow", "${latency.toInt()} ms per frame."))
    } else if (latency != null && latency >= thresholds.latencyWarningMs) {
        add(TelemetryAlert(AlertSeverity.WARNING, "Inference is slow", "${latency.toInt()} ms per frame."))
    }
    val cpu = telemetry.cpuLoadPercent
    if (cpu != null && cpu >= thresholds.cpuWarningPercent) {
        add(TelemetryAlert(AlertSeverity.WARNING, "CPU load high", "$cpu% in use."))
    }
    val nearest = telemetry.lidar.minOfOrNull { it.distanceMeters }
    if (nearest != null && nearest < thresholds.obstacleWarningMeters) {
        add(TelemetryAlert(AlertSeverity.WARNING, "Obstacle close", "${(nearest * 100).toInt()} cm from the robot."))
    }
}.sortedBy { it.severity }
