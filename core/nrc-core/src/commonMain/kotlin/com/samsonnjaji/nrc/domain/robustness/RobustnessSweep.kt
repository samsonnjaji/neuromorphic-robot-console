package com.samsonnjaji.nrc.domain.robustness

import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

const val SWEEP_LIMITATION: String =
    "Synthetic perturbations with illustrative coefficients. Not calibrated weather physics, " +
        "measured model accuracy or a safety certification."

@Serializable
data class SweepRow(
    val scenario: EnvironmentScenario,
    val lidarRetainedPercent: Int?,
    val eventsRetainedPercent: Int?,
    val meanConfidence: Float?,
    val meanLatencyMs: Float,
    /** Share of input detections whose confidence stays at or above the report threshold. */
    val detectionsKeptPercent: Int?
)

@Serializable
data class RobustnessSweepReport(
    val reportVersion: Int = 1,
    val experimentId: String,
    val createdAtUnixMs: Long,
    val sourceType: ExperimentSourceType,
    val sourceId: String,
    val modelIdentifier: String,
    val modelVersion: String,
    val inputDescription: String,
    val frameCount: Int,
    val confidenceThreshold: Float,
    val rows: List<SweepRow>,
    val limitation: String = SWEEP_LIMITATION
) {
    /** The condition that loses the most detections, then the most confidence; null without detections. */
    val hardest: SweepRow?
        get() = rows.filter { it.scenario != EnvironmentScenario.CLEAR && it.meanConfidence != null }
            .minWithOrNull(compareBy({ it.detectionsKeptPercent ?: 100 }, { it.meanConfidence }))
}

/** Runs every environment profile over the same frames, so the rows are directly comparable. */
fun runRobustnessSweep(
    frames: List<RobotTelemetry>,
    experimentId: String,
    createdAtUnixMs: Long,
    inputDescription: String,
    confidenceThreshold: Float,
    provenance: InputProvenance,
    evaluator: RobustnessEvaluator = RobustnessEvaluator()
): RobustnessSweepReport {
    require(frames.isNotEmpty()) { "A sweep needs at least one frame." }
    require(confidenceThreshold in 0f..1f) { "The confidence threshold must be between 0 and 1." }

    val inputDetections = frames.sumOf { it.detections.size }
    val rows = EnvironmentScenario.entries.map { scenario ->
        val reports = frames.map { evaluator.evaluate(it, scenario, experimentId, provenance) }
        val confidences = reports.flatMap { report -> report.stressedTelemetry.detections.map { it.confidence } }
        SweepRow(
            scenario = scenario,
            lidarRetainedPercent = percent(reports.sumOf { it.retainedLidarPoints }, reports.sumOf { it.inputLidarPoints }),
            eventsRetainedPercent = percent(reports.sumOf { it.retainedEventSamples }, reports.sumOf { it.inputEventSamples }),
            meanConfidence = confidences.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            meanLatencyMs = reports.map { it.latencyAfterMs }.average().toFloat(),
            detectionsKeptPercent = percent(confidences.count { it >= confidenceThreshold }, inputDetections)
        )
    }
    return RobustnessSweepReport(
        experimentId = experimentId,
        createdAtUnixMs = createdAtUnixMs,
        sourceType = provenance.sourceType,
        sourceId = provenance.sourceId,
        modelIdentifier = provenance.modelIdentifier,
        modelVersion = provenance.modelVersion,
        inputDescription = inputDescription,
        frameCount = frames.size,
        confidenceThreshold = confidenceThreshold,
        rows = rows
    )
}

fun RobustnessSweepReport.toMarkdown(): String = buildString {
    appendLine("# NRC robustness report $experimentId")
    appendLine()
    appendLine("- Input: $inputDescription ($frameCount frames)")
    appendLine("- Source: ${sourceType.name}, $sourceId")
    appendLine("- Model: $modelIdentifier $modelVersion")
    appendLine("- Confidence threshold: ${(confidenceThreshold * 100).roundToInt()}%")
    appendLine("- Created: $createdAtUnixMs (Unix ms)")
    appendLine()
    appendLine("| Condition | LiDAR kept | Events kept | Mean confidence | Detections kept | Latency |")
    appendLine("| --- | ---: | ---: | ---: | ---: | ---: |")
    rows.forEach { row ->
        appendLine(
            "| ${row.scenario.displayName} | ${row.lidarRetainedPercent.orNone()} | ${row.eventsRetainedPercent.orNone()} | " +
                "${row.meanConfidence?.let { (it * 100).roundToInt() }.orNone()} | ${row.detectionsKeptPercent.orNone()} | " +
                "${(row.meanLatencyMs * 10).roundToInt() / 10f} ms |"
        )
    }
    appendLine()
    appendLine("**Limitation:** $limitation")
}

private fun Int?.orNone(): String = this?.let { "$it%" } ?: "no data"

private fun percent(part: Int, total: Int): Int? =
    if (total <= 0) null else (part.toFloat() / total * 100f).roundToInt()
