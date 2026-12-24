package com.samsonnjaji.nrc.domain.robustness

import com.samsonnjaji.nrc.domain.mission.LoadedMission
import com.samsonnjaji.nrc.domain.mission.MistakeKind
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

const val CONDITION_REPORT_LIMITATION: String =
    "Measured from recorded missions. Confidence is the model's own score, not accuracy against ground truth, " +
        "and the scenes can differ between missions. This is not a safety certification."

/** Measurements over every mission recorded in one condition. Null means the robot did not report that value. */
@Serializable
data class ConditionRow(
    val condition: EnvironmentScenario,
    val missionCount: Int,
    val frameCount: Int,
    /** Share of all detections at or above the chosen confidence. */
    val confidentPercent: Int? = null,
    val detectionsPerFrame: Float? = null,
    val meanConfidence: Float? = null,
    val meanLidarReturns: Int? = null,
    val meanEventRateHz: Int? = null,
    val meanLatencyMs: Float? = null,
    val durationMs: Long = 0,
    /** Only missions that a person checked say anything about mistakes. */
    val checkedMissionCount: Int = 0,
    val checkedDurationMs: Long = 0,
    val missed: Int? = null,
    val falseAlarms: Int? = null
) {
    val mistakes: Int? get() = missed?.let { it + (falseAlarms ?: 0) }
    val mistakesPerMinute: Float? get() = mistakes?.takeIf { checkedDurationMs > 0 }?.let { it * 60_000f / checkedDurationMs }
}

@Serializable
data class ConditionReport(
    val reportVersion: Int = 1,
    val id: String,
    val createdAtUnixMs: Long,
    val robotId: String,
    val confidenceThreshold: Float,
    val missionNames: List<String>,
    val rows: List<ConditionRow>,
    val limitation: String = CONDITION_REPORT_LIMITATION,
    /** The models named on the missions; empty when none was named. */
    val models: List<String> = emptyList()
) {
    /** The one condition that leaves the fewest confident detections; null while there is nothing to compare, or on a tie. */
    val hardest: ConditionRow?
        get() = single { row -> row.confidentPercent?.toFloat() }

    /** The one condition with the most marked mistakes per minute; null while there is nothing to compare, or on a tie. */
    val mostMistakes: ConditionRow?
        get() = single { row -> row.mistakesPerMinute?.let { -it } }

    private fun single(lowest: (ConditionRow) -> Float?): ConditionRow? {
        val measured = rows.filter { lowest(it) != null }.sortedBy { lowest(it) }
        return measured.firstOrNull()?.takeIf { measured.size > 1 && lowest(it) != lowest(measured[1]) }
    }
}

fun measureCondition(
    condition: EnvironmentScenario,
    missions: List<LoadedMission>,
    confidenceThreshold: Float
): ConditionRow {
    val frames = missions.flatMap { it.recording.frames }.map { it.telemetry }
    val checked = missions.filter { it.header.marks != null }
    fun marked(kind: MistakeKind) = if (checked.isEmpty()) null else checked.sumOf { mission -> mission.header.marks.orEmpty().count { it.kind == kind } }
    val observed = frames.mapNotNull { it.detections }
    val confidences = observed.flatten().map { it.confidence }
    return ConditionRow(
        condition = condition,
        missionCount = missions.size,
        frameCount = frames.size,
        confidentPercent = if (confidences.isEmpty()) null
        else (confidences.count { it >= confidenceThreshold } * 100f / confidences.size).roundToInt(),
        detectionsPerFrame = if (observed.isEmpty()) null else confidences.size.toFloat() / observed.size,
        meanConfidence = confidences.meanOrNull(),
        meanLidarReturns = frames.map { it.lidar.size.toFloat() }.filter { it > 0f }.meanOrNull()?.roundToInt(),
        meanEventRateHz = frames.mapNotNull { it.eventRateHz?.toFloat() }.meanOrNull()?.roundToInt(),
        meanLatencyMs = frames.mapNotNull { it.inferenceLatencyMs }.meanOrNull(),
        durationMs = missions.sumOf { it.recording.durationMs },
        checkedMissionCount = checked.size,
        checkedDurationMs = checked.sumOf { it.recording.durationMs },
        missed = marked(MistakeKind.MISSED),
        falseAlarms = marked(MistakeKind.FALSE_ALARM)
    )
}

private fun List<Float>.meanOrNull(): Float? = if (isEmpty()) null else average().toFloat()

internal fun Float.short(): String = ((this * 10).roundToInt() / 10f).toString()

fun ConditionReport.toMarkdown(): String = buildString {
    appendLine("# NRC condition report $id").appendLine()
    appendLine("- Robot: $robotId")
    appendLine("- Missions: ${missionNames.joinToString()}")
    appendLine("- Confidence threshold: ${(confidenceThreshold * 100).roundToInt()}%").appendLine()
    appendLine("| Condition | Missions | Frames | Missed | False alarms | Mistakes per minute | Confident detections | Detections per frame | Mean confidence | LiDAR returns | Events/s | Inference ms |")
    appendLine("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")
    rows.forEach { row ->
        val cells = listOf(
            row.condition.displayName, row.missionCount, row.frameCount,
            row.missed ?: "not checked", row.falseAlarms ?: "not checked", row.mistakesPerMinute?.short() ?: "not checked",
            row.confidentPercent?.let { "$it%" },
            row.detectionsPerFrame?.short(), row.meanConfidence?.let { "${(it * 100).roundToInt()}%" },
            row.meanLidarReturns, row.meanEventRateHz, row.meanLatencyMs?.short()
        )
        appendLine(cells.joinToString(" | ", "| ", " |") { it?.toString() ?: "not reported" })
    }
    appendLine().appendLine(limitation)
}
