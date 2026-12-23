package com.samsonnjaji.nrc.domain.mission

import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.robustness.ExperimentSourceType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MissionFileTest {
    private val recording = MissionRecording(
        (0..9).map { i ->
            RecordedTelemetryFrame(
                i * 100L,
                RobotTelemetry(
                    sequence = i.toLong(), timestampMs = i * 100L, xMeters = i * 0.5f, yMeters = 0f, linearVelocityMps = i / 10f,
                    inferenceLatencyMs = i + 1f, batteryPercent = 90 - i, emergencyStop = i in 3..4 || i == 7
                )
            )
        }
    )
    private val header = MissionHeader(
        id = "m1", name = "Test", createdAtUnixMs = 1L, robotId = "r",
        sourceType = ExperimentSourceType.PLATFORM_STREAM, source = "Server",
        frameCount = recording.frameCount, durationMs = recording.durationMs
    )
    private val text = MissionFile.encode(header, recording)

    @Test
    fun savedMissionLoadsUnchangedAndInOrder() {
        val loaded = MissionFile.decode(text)
        assertEquals(header, loaded.header)
        assertEquals(recording, loaded.recording)
        assertFalse(loaded.truncated)
    }

    @Test
    fun interruptedWriteKeepsCompleteFrames() {
        val loaded = MissionFile.decode(text.dropLast(20))
        assertEquals(9, loaded.recording.frameCount)
        assertTrue(loaded.truncated)
    }

    @Test
    fun damageInTheMiddleIsRejected() {
        val lines = text.trim().lines().toMutableList().also { it[4] = "{broken" }
        assertFailsWith<MissionFormatException> { MissionFile.decode(lines.joinToString("\n")) }
    }

    @Test
    fun outOfOrderFramesAreRejected() {
        val lines = text.trim().lines().toMutableList().also { it.add(2, it.removeAt(5)) }
        assertFailsWith<MissionFormatException> { MissionFile.decode(lines.joinToString("\n")) }
    }

    @Test
    fun wrongVersionAndForeignFilesAreRejected() {
        val future = text.replaceFirst("\"version\":1", "\"version\":2")
        assertTrue(assertFailsWith<MissionFormatException> { MissionFile.decode(future) }.message!!.contains("version 2"))
        listOf("", "hello", "{\"a\":1}", text.lines().first()).forEach {
            assertFailsWith<MissionFormatException> { MissionFile.decode(it) }
        }
    }

    @Test
    fun summaryAndCsvDescribeTheRecording() {
        val summary = recording.summarize()!!
        assertEquals(4.5f, summary.distanceMeters)
        assertEquals(10f, summary.p95LatencyMs)
        assertEquals(81, summary.minBatteryPercent)
        assertEquals(2, summary.emergencyStops)
        val csv = recording.toCsv().trim().lines()
        assertEquals(11, csv.size)
        assertEquals(1, csv.map { it.count { c -> c == ',' } }.distinct().size)
    }

    @Test
    fun valuesTheRobotNeverReportedStayUnknown() {
        val silent = MissionRecording(listOf(RecordedTelemetryFrame(0, RobotTelemetry(sequence = 1, timestampMs = 1))))
        assertEquals(MissionSummary(1, 0, null, null, null, null, null, null, null), silent.summarize())
        assertEquals("0,1,1,,,,,,,,,,,,,0,,,", silent.toCsv().trim().lines().last())
        val loaded = MissionFile.decode(MissionFile.encode(header.copy(frameCount = 1), silent))
        assertEquals(silent, loaded.recording)
    }

    @Test
    fun seekFindsTheFrameAtOrBeforeAnOffset() {
        assertEquals(0, recording.frameIndexAt(-5))
        assertEquals(2, recording.frameIndexAt(200))
        assertEquals(2, recording.frameIndexAt(299))
        assertEquals(9, recording.frameIndexAt(99_999))
    }
}
