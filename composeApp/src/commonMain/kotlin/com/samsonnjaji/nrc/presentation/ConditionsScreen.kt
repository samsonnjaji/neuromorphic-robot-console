package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.domain.robustness.ConditionReport
import com.samsonnjaji.nrc.domain.robustness.ConditionRow
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConditionsScreen(state: ConsoleState, console: NrcConsole, openMissions: () -> Unit) {
    var threshold by rememberSaveable { mutableStateOf(0.7f) }
    val missions = state.comparableMissions
    val conditions = missions.mapNotNull { it.condition }.distinct().size

    PageTitle("Conditions", "Measure how weather and light change what this robot perceives, using your own recordings.")
    if (conditions < 2) {
        Panel("Record at least two conditions") {
            Text(
                "Record the robot in clear conditions and again in fog, rain, low light or dust. " +
                    "Then label each mission with its condition, and compare them here.",
                Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
            )
            Quiet(if (missions.isEmpty()) "No labelled missions of this robot yet." else "All labelled missions share one condition so far.")
            PrimaryButton("Open missions", openMissions)
        }
    }

    if (missions.isNotEmpty()) {
        Panel("Labelled missions", aside = "${missions.size}") {
            Column {
                EnvironmentScenario.entries.forEach { condition ->
                    val matching = missions.filter { it.condition == condition }
                    if (matching.isNotEmpty()) Reading(condition.displayName, "${missionCount(matching.size)}, ${matching.sumOf { it.frameCount }} frames")
                }
            }
            Text(
                "Counts the detections that reach your confidence threshold in each condition.",
                Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Threshold ${threshold.percent()}", style = MaterialTheme.typography.bodyMedium.merge(Figures))
                Slider(threshold, { threshold = (it * 20).roundToInt() / 20f }, Modifier.widthIn(max = 320.dp).semantics { contentDescription = "Confidence threshold" })
            }
            PrimaryButton(if (state.comparing) "Comparing" else "Compare conditions", { console.compareConditions(threshold) }, enabled = !state.comparing && conditions > 1)
            state.report?.let { report ->
                HorizontalDivider(color = colors.line)
                ReportResult(report)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Export report", { console.exportReport(report, asJson = false) })
                    SecondaryButton("Export JSON", { console.exportReport(report, asJson = true) })
                    if (state.link != LinkStatus.NOT_SET_UP) SecondaryButton("Publish to server", { console.publishReport(report) })
                    SecondaryButton("Clear result", console::clearReport)
                }
            }
        }
    }
}

@Composable
fun ReportResult(report: ConditionReport) {
    val hardest = report.hardest
    Text(
        if (report.rows.count { it.confidentPercent != null } < 2) "There are not enough detections to compare confidence."
        else if (hardest == null) "No single condition is hardest in these recordings."
        else "${hardest.condition.displayName} is hardest: ${hardest.confidentPercent}% of detections reach ${report.confidenceThreshold.percent()} confidence.",
        style = MaterialTheme.typography.titleMedium
    )
    Quiet("Robot ${report.robotId}, ${missionCount(report.missionNames.size)}.")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 620.dp) ReportTable(report.rows) else ReportList(report.rows)
    }
    Text(report.limitation, Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ReportTable(rows: List<ConditionRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Quiet("Condition", Modifier.weight(1.3f))
            Quiet("Confident detections", Modifier.weight(1.7f))
            listOf("Confidence", "Per frame", "LiDAR returns", "Events/s", "Inference").forEach { Cell(it, quiet = true) }
        }
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(row.condition.displayName, Modifier.weight(1.3f), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.weight(1.7f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShareBar((row.confidentPercent ?: 0) / 100f, Modifier.weight(1f))
                    Text(row.confident(), Modifier.widthIn(min = 44.dp), style = MaterialTheme.typography.bodyMedium.merge(Figures), textAlign = TextAlign.End)
                }
                Cell(row.meanConfidence?.percent() ?: NO_DATA)
                Cell(row.detectionsPerFrame?.fixed(1) ?: NO_DATA)
                Cell(row.meanLidarReturns?.toString() ?: NO_DATA)
                Cell(row.meanEventRateHz?.toString() ?: NO_DATA)
                Cell(row.meanLatencyMs?.let { "${it.fixed(1)} ms" } ?: NO_DATA)
            }
        }
    }
}

@Composable
private fun RowScope.Cell(text: String, quiet: Boolean = false) = Text(
    text, Modifier.weight(1f), color = if (quiet) colors.quiet else colors.ink, textAlign = TextAlign.End, maxLines = 1,
    style = (if (quiet) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium).merge(Figures)
)

@Composable
private fun ReportList(rows: List<ConditionRow>) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { row ->
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(row.condition.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(row.confidentPercent?.let { "$it% confident" } ?: NO_DATA, style = MaterialTheme.typography.bodyMedium.merge(Figures))
                }
                ShareBar((row.confidentPercent ?: 0) / 100f, Modifier.fillMaxWidth())
                Quiet(
                    listOfNotNull(
                        row.meanConfidence?.let { "Mean confidence ${it.percent()}" },
                        row.detectionsPerFrame?.let { "${it.fixed(1)} detections per frame" },
                        row.meanLidarReturns?.let { "$it LiDAR returns" },
                        row.meanEventRateHz?.let { "$it events/s" },
                        row.meanLatencyMs?.let { "${it.fixed(1)} ms inference" }
                    ).joinToString().ifEmpty { "The robot reported no perception data." }
                )
            }
        }
    }
}

private fun missionCount(count: Int): String = if (count == 1) "1 mission" else "$count missions"
private const val NO_DATA = "no data"
private fun ConditionRow.confident(): String = confidentPercent?.let { "$it%" } ?: NO_DATA
private fun Float.percent(): String = "${(this * 100).roundToInt()}%"
