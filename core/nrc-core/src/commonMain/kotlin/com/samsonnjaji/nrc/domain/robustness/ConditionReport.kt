package com.samsonnjaji.nrc.domain.robustness

import com.samsonnjaji.nrc.domain.mission.MissionRecording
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
    val meanLatencyMs: Float? = null
)

@Serializable
data class ConditionReport(
    val reportVersion: Int = 1,
    val id: String,
    val createdAtUnixMs: Long,
    val robotId: String,
    val confidenceThreshold: Float,
    val missionNames: List<String>,
    val rows: List<ConditionRow>,
    val limitation: String = CONDITION_REPORT_LIMITATION
) {
    /** The one condition that leaves the fewest confident detections; null while there is nothing to compare, or on a tie. */
    val hardest: ConditionRow?
        get() {
            val measured = rows.filter { it.confidentPercent != null }.sortedBy { it.confidentPercent }
            return measured.firstOrNull()?.takeIf { measured.size > 1 && it.confidentPercent != measured[1].confidentPercent }
        }
}

fun measureCondition(
    condition: EnvironmentScenario,
    recordings: List<MissionRecording>,
    confidenceThreshold: Float
): ConditionRow {
    val frames = recordings.flatMap { it.frames }.map { it.telemetry }
    val observed = frames.mapNotNull { it.detections }
    val confidences = observed.flatten().map { it.confidence }
    return ConditionRow(
        condition = condition,
        missionCount = recordings.size,
        frameCount = frames.size,
        confidentPercent = if (confidences.isEmpty()) null
        else (confidences.count { it >= confidenceThreshold } * 100f / confidences.size).roundToInt(),
        detectionsPerFrame = if (observed.isEmpty()) null else confidences.size.toFloat() / observed.size,
        meanConfidence = confidences.meanOrNull(),
        meanLidarReturns = frames.map { it.lidar.size.toFloat() }.filter { it > 0f }.meanOrNull()?.roundToInt(),
        meanEventRateHz = frames.mapNotNull { it.eventRateHz?.toFloat() }.meanOrNull()?.roundToInt(),
        meanLatencyMs = frames.mapNotNull { it.inferenceLatencyMs }.meanOrNull()
    )
}

private fun List<Float>.meanOrNull(): Float? = if (isEmpty()) null else average().toFloat()

fun ConditionReport.toMarkdown(): String = buildString {
    fun Float.short() = ((this * 10).roundToInt() / 10f).toString()
    appendLine("# NRC condition report $id").appendLine()
    appendLine("- Robot: $robotId")
    appendLine("- Missions: ${missionNames.joinToString()}")
    appendLine("- Confidence threshold: ${(confidenceThreshold * 100).roundToInt()}%").appendLine()
    appendLine("| Condition | Missions | Frames | Confident detections | Detections per frame | Mean confidence | LiDAR returns | Events/s | Inference ms |")
    appendLine("| --- | --- | --- | --- | --- | --- | --- | --- | --- |")
    rows.forEach { row ->
        val cells = listOf(
            row.condition.displayName, row.missionCount, row.frameCount, row.confidentPercent?.let { "$it%" },
            row.detectionsPerFrame?.short(), row.meanConfidence?.let { "${(it * 100).roundToInt()}%" },
            row.meanLidarReturns, row.meanEventRateHz, row.meanLatencyMs?.short()
        )
        appendLine(cells.joinToString(" | ", "| ", " |") { it?.toString() ?: "not reported" })
    }
    appendLine().appendLine(limitation)
}
