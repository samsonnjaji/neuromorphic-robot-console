package com.samsonnjaji.nrc.domain.robustness

import com.samsonnjaji.nrc.domain.mission.FieldMark
import com.samsonnjaji.nrc.domain.mission.LoadedMission
import com.samsonnjaji.nrc.domain.mission.MissionHeader
import com.samsonnjaji.nrc.domain.mission.MissionRecording
import com.samsonnjaji.nrc.domain.mission.MistakeKind.FALSE_ALARM
import com.samsonnjaji.nrc.domain.mission.MistakeKind.MISSED
import com.samsonnjaji.nrc.domain.mission.RecordedTelemetryFrame
import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConditionReportTest {
    private fun mission(recording: MissionRecording, marks: List<FieldMark>? = null) = LoadedMission(
        MissionHeader(
            id = "m", name = "m", createdAtUnixMs = 1, robotId = "rover", sourceType = ExperimentSourceType.PLATFORM_STREAM, source = "test",
            frameCount = recording.frameCount, durationMs = recording.durationMs, marks = marks
        ),
        recording, truncated = false
    )

    private fun recording(vararg confidences: Float?) = mission(frames(*confidences))

    private fun frames(vararg confidences: Float?) = MissionRecording(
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
        assertEquals(ConditionRow(EnvironmentScenario.CLEAR, 1, 2, durationMs = 100), row)
        assertContains(report(row).toMarkdown(), "| Clear | 1 | 2 | not checked | not checked | not checked | not reported |")
    }

    @Test
    fun hardestNeedsTwoMeasuredConditions() {
        val clear = measureCondition(EnvironmentScenario.CLEAR, listOf(recording(0.9f)), 0.7f)
        val fog = measureCondition(EnvironmentScenario.FOG, listOf(recording(0.4f)), 0.7f)
        assertNull(report(clear).hardest)
        assertNull(report(clear, clear.copy(condition = EnvironmentScenario.LOW_LIGHT)).hardest, "a tie names nobody")
        assertEquals(EnvironmentScenario.FOG, report(clear, fog).hardest?.condition)
    }

    /** A minute of empty frames; the marks alone decide the result. */
    private fun minute(vararg marks: FieldMark) =
        mission(MissionRecording(listOf(RecordedTelemetryFrame(0, RobotTelemetry()), RecordedTelemetryFrame(60_000, RobotTelemetry()))), marks.toList())

    @Test
    fun onlyCheckedMissionsCountTowardsMistakes() {
        val unchecked = minute().let { it.copy(header = it.header.copy(marks = null)) }
        val nobody = measureCondition(EnvironmentScenario.FOG, listOf(unchecked), 0.7f)
        assertNull(nobody.mistakesPerMinute, "an unchecked mission is not a perfect one")

        val clean = measureCondition(EnvironmentScenario.CLEAR, listOf(minute()), 0.7f)
        assertEquals(0f, clean.mistakesPerMinute)

        val fog = measureCondition(EnvironmentScenario.FOG, listOf(minute(FieldMark(5, MISSED), FieldMark(9, MISSED), FieldMark(9, FALSE_ALARM)), minute(), unchecked), 0.7f)
        assertEquals(listOf(2, 1, 2, 3), listOf(fog.missed, fog.falseAlarms, fog.checkedMissionCount, fog.missionCount))
        assertEquals(1.5f, fog.mistakesPerMinute)
        assertEquals(EnvironmentScenario.FOG, report(clean, fog).mostMistakes?.condition)
        assertNull(report(clean, nobody).mostMistakes, "one checked condition compares with nothing")
    }

    @Test
    fun theProofReportSaysWhatWasNotTestedAndEscapesNames() {
        val fog = measureCondition(EnvironmentScenario.FOG, listOf(minute(FieldMark(5, MISSED)), minute().let { it.copy(header = it.header.copy(marks = null)) }), 0.7f)
        val page = report(fog).copy(missionNames = listOf("<script>alert(1)</script>"), robotId = "rover & co").toHtml("today")
        assertContains(page, "rover &amp; co makes 1.0 mistakes per minute in fog.")
        assertContains(page, "Not recorded: clear, heavy rain, snow, low light, dust / smoke.")
        assertContains(page, "Fog: only 1 of 2 missions were checked for mistakes.")
        assertContains(page, "The perception model was not named.")
        assertContains(page, "&lt;script&gt;")
        assertEquals(false, "<script" in page)
    }

    @Test
    fun eachCameraIsCountedByItsOwnMarks() {
        val both = minute(FieldMark(1, MISSED), FieldMark(2, MISSED), FieldMark(3, FALSE_ALARM, eventCamera = true)).let { mission ->
            mission.copy(recording = MissionRecording(mission.recording.frames.map { it.copy(telemetry = it.telemetry.copy(eventDetections = listOf(Detection("cone", 0.9f)))) }))
        }
        val row = measureCondition(EnvironmentScenario.LOW_LIGHT, listOf(both), 0.7f)
        assertEquals(2f to 1f, row.mistakesPerMinute to row.eventCamera?.mistakesPerMinute)
        assertEquals("Low light: the event camera made fewer mistakes, 1.0 per minute against 2.0.", row.twoEyes())
        assertNull(measureCondition(EnvironmentScenario.FOG, listOf(minute()), 0.7f).twoEyes(), "one detector is not two eyes")
    }

    @Test
    fun theTwoNewestModelsAreComparedOnlyInConditionsBothSaw() {
        fun by(model: String?, at: Long, condition: EnvironmentScenario, vararg marks: FieldMark) =
            minute(*marks).let { it.copy(header = it.header.copy(id = "$model$at", model = model, createdAtUnixMs = at, condition = condition)) }
        val missions = listOf(
            by("v3", 30, EnvironmentScenario.FOG, FieldMark(1, MISSED)), by("v3", 31, EnvironmentScenario.CLEAR, FieldMark(1, MISSED)),
            by("v2", 20, EnvironmentScenario.FOG, FieldMark(1, MISSED), FieldMark(2, MISSED)), by("v2", 21, EnvironmentScenario.CLEAR),
            by("v2", 22, EnvironmentScenario.LOW_LIGHT), by("v1", 1, EnvironmentScenario.FOG), by(null, 2, EnvironmentScenario.FOG)
        )
        val report = measureMissions("r", 1, "rover", missions.map { it.header }, 0.7f) { header -> missions.first { it.header == header } }
        val comparison = report.comparison!!
        assertEquals("v2" to "v3", comparison.before to comparison.after)
        assertEquals(
            listOf("Clear: Worse. 0.0 mistakes per minute before, 1.0 after.", "Fog: Better. 2.0 mistakes per minute before, 1.0 after."),
            comparison.changes.map { it.sentence() }
        )
        assertNull(measureMissions("r", 1, "rover", missions.filter { it.header.model == "v2" }.map { it.header }, 0.7f) { missions[0] }.comparison)
    }
}
