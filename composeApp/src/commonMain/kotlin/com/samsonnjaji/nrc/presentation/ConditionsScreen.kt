package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.RobustnessEvaluator
import com.samsonnjaji.nrc.domain.robustness.RobustnessSweepReport
import com.samsonnjaji.nrc.domain.robustness.SweepRow
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConditionsScreen(state: ConsoleState, console: NrcConsole) {
    var scenario by rememberSaveable { mutableStateOf(EnvironmentScenario.FOG) }
    var threshold by rememberSaveable { mutableStateOf(0.7f) }
    val evaluator = remember { RobustnessEvaluator() }
    val frames = state.frames
    val latest = frames.lastOrNull()

    PageTitle("Conditions", "See how bad weather and poor light change what the robot perceives, on the same frames.")
    if (latest == null) {
        Panel("Waiting for telemetry") { Quiet("Conditions are applied to live or replayed frames. None have arrived yet.") }
        return
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 900.dp
        val picker = @Composable {
            Panel("Condition") {
                ChoiceList(EnvironmentScenario.entries, scenario, { scenario = it }, { it.displayName }, { summary(it) })
            }
        }
        val preview = @Composable {
            val report = evaluator.evaluate(latest, scenario, provenance = console.provenance())
            Panel(if (scenario == EnvironmentScenario.CLEAR) "Original frame" else "Frame in ${scenario.displayName.lowercase()}", aside = "live preview") {
                Row(horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
                    EventScope(listOf(report.stressedTelemetry), Modifier.weight(1.5f), aspect = 1.5f)
                    RangeScope(listOf(report.stressedTelemetry), Modifier.weight(1f))
                }
                Column {
                    Reading("LiDAR returns", "${report.retainedLidarPoints} of ${report.inputLidarPoints}")
                    Reading("Camera events", "${report.retainedEventSamples} of ${report.inputEventSamples}, plus ${report.addedNoiseEvents} noise")
                    Reading("Mean confidence", change(report.meanConfidenceBefore?.percent(), report.meanConfidenceAfter?.percent()))
                    Reading("Inference", "${report.latencyBeforeMs.fixed(1)} to ${report.latencyAfterMs.fixed(1)} ms")
                }
            }
        }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
                Column(Modifier.weight(1f)) { picker() }
                Column(Modifier.weight(1.8f)) { preview() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(PanelGap)) { picker(); preview() }
        }
    }

    Panel("Compare all conditions") {
        val input = state.player?.let { "all ${it.mission.recording.frameCount} frames of ${it.mission.header.name}" }
            ?: "the last ${state.liveFrames.size} live frames"
        Text(
            "Runs every condition over $input and counts the detections that stay above your confidence threshold.",
            Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Threshold ${threshold.percent()}", style = MaterialTheme.typography.bodyMedium.merge(Figures))
            Slider(threshold, { threshold = (it * 20).roundToInt() / 20f }, Modifier.widthIn(max = 320.dp).semantics { contentDescription = "Confidence threshold" })
        }
        PrimaryButton(if (state.sweepRunning) "Comparing" else "Compare conditions", { console.runSweep(threshold) }, enabled = !state.sweepRunning)
        state.sweep?.let { report ->
            HorizontalDivider(color = colors.line)
            SweepResult(report)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Export report", { console.exportReport(report, asJson = false) })
                SecondaryButton("Export JSON", { console.exportReport(report, asJson = true) })
                if (state.settings.mode != ConnectionMode.SIMULATOR) SecondaryButton("Publish to server", { console.publishReport(report) })
                SecondaryButton("Clear result", console::clearSweep)
            }
        }
    }
}

@Composable
fun SweepResult(report: RobustnessSweepReport) {
    val hardest = report.hardest
    Text(
        when {
            hardest == null -> "The input had no detections, so confidence could not be compared."
            hardest.detectionsKeptPercent == 100 -> "Every condition keeps all detections above ${report.confidenceThreshold.percent()}."
            else -> "${hardest.scenario.displayName} is hardest: ${hardest.detectionsKeptPercent}% of detections stay above ${report.confidenceThreshold.percent()}."
        },
        style = MaterialTheme.typography.titleMedium
    )
    Quiet("${report.inputDescription}, ${report.frameCount} frames. Source ${report.sourceId}. Model ${report.modelIdentifier} ${report.modelVersion}.")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 620.dp) SweepTable(report.rows) else SweepList(report.rows)
    }
    Text(report.limitation, Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SweepTable(rows: List<SweepRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Quiet("Condition", Modifier.weight(1.3f))
            Quiet("Detections kept", Modifier.weight(1.7f))
            listOf("Confidence", "LiDAR kept", "Events kept", "Inference").forEach { Cell(it, quiet = true) }
        }
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(row.scenario.displayName, Modifier.weight(1.3f), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.weight(1.7f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShareBar((row.detectionsKeptPercent ?: 0) / 100f, Modifier.weight(1f))
                    Text(row.detectionsKeptPercent.orNoData(), Modifier.widthIn(min = 44.dp), style = MaterialTheme.typography.bodyMedium.merge(Figures), textAlign = TextAlign.End)
                }
                Cell(row.meanConfidence?.percent() ?: "no data")
                Cell(row.lidarRetainedPercent.orNoData())
                Cell(row.eventsRetainedPercent.orNoData())
                Cell("${row.meanLatencyMs.fixed(1)} ms")
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(text: String, quiet: Boolean = false) = Text(
    text, Modifier.weight(1f), color = if (quiet) colors.quiet else colors.ink, textAlign = TextAlign.End, maxLines = 1,
    style = (if (quiet) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium).merge(Figures)
)

@Composable
private fun SweepList(rows: List<SweepRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { row ->
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(row.scenario.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text("${row.detectionsKeptPercent.orNoData()} kept", style = MaterialTheme.typography.bodyMedium.merge(Figures))
                }
                ShareBar((row.detectionsKeptPercent ?: 0) / 100f, Modifier.fillMaxWidth())
                Quiet(
                    "Confidence ${row.meanConfidence?.percent() ?: "no data"}, LiDAR ${row.lidarRetainedPercent.orNoData()}, " +
                        "events ${row.eventsRetainedPercent.orNoData()}, ${row.meanLatencyMs.fixed(1)} ms"
                )
            }
        }
    }
}

private fun summary(scenario: EnvironmentScenario): String? =
    if (scenario == EnvironmentScenario.CLEAR) "No change, for reference"
    else "Keeps ${scenario.lidarRetention.percent()} of LiDAR, scales confidence to ${scenario.detectionConfidenceScale.percent()}"

private fun change(before: String?, after: String?): String = if (before == null || after == null) "no data" else "$before to $after"
private fun Float.percent(): String = "${(this * 100).roundToInt()}%"
private fun Int?.orNoData(): String = this?.let { "$it%" } ?: "no data"
