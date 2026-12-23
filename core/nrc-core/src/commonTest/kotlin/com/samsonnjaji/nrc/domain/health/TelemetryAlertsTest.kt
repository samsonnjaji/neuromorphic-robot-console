package com.samsonnjaji.nrc.domain.health

import com.samsonnjaji.nrc.domain.model.LidarPoint
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals

class TelemetryAlertsTest {
    @Test
    fun valuesARobotDoesNotReportRaiseNoAlerts() = assertEquals(emptyList(), evaluateAlerts(RobotTelemetry()))

    @Test
    fun criticalAlertsComeBeforeWarnings() {
        val alerts = evaluateAlerts(
            RobotTelemetry(
                batteryPercent = 20,
                inferenceLatencyMs = 60f,
                emergencyStop = true,
                lidar = listOf(LidarPoint(0f, 0.2f))
            )
        )
        assertEquals(
            listOf("Emergency stop is on", "Inference is very slow", "Battery low", "Obstacle close"),
            alerts.map { it.title }
        )
    }
}
