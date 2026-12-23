package com.samsonnjaji.nrc.domain.robustness

import com.samsonnjaji.nrc.domain.mission.MissionRecording
import com.samsonnjaji.nrc.domain.mission.RecordedTelemetryFrame
import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConditionReportTest {
    private fun recording(vararg confidences: Float?) = MissionRecording(
        confidences.mapIndexed { i, value ->
            RecordedTelemetryFrame(
                i * 100L,
                RobotTelemetry(detections = value?.let { listOf(Detection("cone", it)) }, inferenceLatencyMs = value?.let { 10f })
            )
        }
    )

    private fun report(vararg rows: ConditionRow) = ConditionReport(
        id = "r", createdAtUnixMs = 1, robotId = "rover", confidenceThreshold = 0.7f, missionNames = listOf("a", "b"), rows = rows.toList()
    )

    @Test
    fun rowsAreMeasuredAcrossAllMissionsOfACondition() {
        val row = measureCondition(EnvironmentScenario.FOG, listOf(recording(0.9f, 0.7f), recording(0.5f, 0.3f, null)), 0.7f)
        assertEquals(2, row.missionCount)
        assertEquals(5, row.frameCount)
        assertEquals(50, row.confidentPercent)
        assertEquals(1f, row.detectionsPerFrame)
        assertEquals(10f, row.meanLatencyMs)
    }

    @Test
    fun missingMeasurementsAreNotReportedAsZero() {
        val row = measureCondition(EnvironmentScenario.CLEAR, listOf(recording(null, null)), 0.7f)
        assertEquals(ConditionRow(EnvironmentScenario.CLEAR, 1, 2), row)
        assertContains(report(row).toMarkdown(), "| Clear | 1 | 2 | not reported |")
    }

    @Test
    fun hardestNeedsTwoMeasuredConditions() {
        val clear = measureCondition(EnvironmentScenario.CLEAR, listOf(recording(0.9f)), 0.7f)
        val fog = measureCondition(EnvironmentScenario.FOG, listOf(recording(0.4f)), 0.7f)
        assertNull(report(clear).hardest)
        assertNull(report(clear, clear.copy(condition = EnvironmentScenario.LOW_LIGHT)).hardest, "a tie names nobody")
        assertEquals(EnvironmentScenario.FOG, report(clear, fog).hardest?.condition)
    }
}
