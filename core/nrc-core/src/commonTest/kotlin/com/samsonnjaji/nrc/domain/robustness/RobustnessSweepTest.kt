package com.samsonnjaji.nrc.domain.robustness

import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RobustnessSweepTest {
    private fun sweep(frames: List<RobotTelemetry>, provenance: InputProvenance = InputProvenance.SIMULATOR) =
        runRobustnessSweep(frames, "S1", 5L, "test frames", 0.7f, provenance)

    @Test
    fun everyConditionIsComparedOnTheSameFrames() {
        val frame = RobotTelemetry(
            detections = listOf(Detection("a", 0.95f, 0f), Detection("b", 0.8f, 0f)), inferenceLatencyMs = 10f
        )
        val report = sweep(listOf(frame, frame))
        assertEquals(EnvironmentScenario.entries, report.rows.map { it.scenario })
        assertEquals(100, report.rows.first().detectionsKeptPercent)
        // 0.95 * 0.84 = 0.798 stays above 0.7; 0.8 * 0.84 = 0.672 does not.
        assertEquals(50, report.rows.first { it.scenario == EnvironmentScenario.HEAVY_RAIN }.detectionsKeptPercent)
        assertEquals(EnvironmentScenario.DUST_SMOKE, report.hardest?.scenario)
        assertNull(report.rows.first().lidarRetainedPercent)
        assertContains(report.toMarkdown(), "Not calibrated weather physics")
    }

    @Test
    fun missingDetectionsAreReportedAsMissingNotZero() {
        val report = sweep(listOf(RobotTelemetry()))
        assertNull(report.rows.first().detectionsKeptPercent)
        assertNull(report.hardest)
    }

    @Test
    fun provenanceFollowsTheInput() {
        val stream = InputProvenance(ExperimentSourceType.PLATFORM_STREAM, "robot-7", "not reported", "not reported")
        val report = sweep(listOf(RobotTelemetry()), stream)
        assertEquals("robot-7", report.sourceId)
        assertEquals(ExperimentSourceType.PLATFORM_STREAM, report.sourceType)
        assertFailsWith<IllegalArgumentException> { sweep(emptyList()) }
    }
}
