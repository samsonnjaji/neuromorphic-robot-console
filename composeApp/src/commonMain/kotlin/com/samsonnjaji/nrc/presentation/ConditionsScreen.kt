package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.eventRate
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.domain.robustness.ConditionReport
import com.samsonnjaji.nrc.domain.robustness.ConditionRow
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.finding
import com.samsonnjaji.nrc.domain.robustness.ModelChange
import com.samsonnjaji.nrc.domain.robustness.notTested
import com.samsonnjaji.nrc.domain.robustness.sentence
import com.samsonnjaji.nrc.domain.robustness.twoEyes
import kotlin.math.roundToInt

@Composable
fun ConditionsScreen(state: ConsoleState, console: NrcConsole, wide: Boolean, openMissions: () -> Unit) {
    var threshold by rememberSaveable { mutableStateOf(0.7f) }
    val missions = state.comparableMissions
    val conditions = missions.mapNotNull { it.condition }.distinct().size

    PageTitle("Conditions", "Measure how weather and light change what this robot perceives, using your own recordings.", wide)
    if (conditions < 2) {
        Panel("Record at least two conditions") {
            Text(
                "Record the robot in clear conditions and again in rain, snow, fog, low light or dust. " +
                    "Then label each mission with its condition, and compare them here.",
                Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
            )
            Quiet(if (missions.isEmpty()) "No labelled missions of this robot yet." else "All labelled missions share one condition so far.")
            PrimaryButton("Open missions", openMissions)
        }
    }

    if (missions.isEmpty()) return
    val report = state.report
    if (report != null && wide) {
        Row(horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
            SetupPanel(state, console, threshold, { threshold = it }, conditions, Modifier.weight(1f))
            ResultPanel(state, console, report, Modifier.weight(2f))
        }
    } else {
        SetupPanel(state, console, threshold, { threshold = it }, conditions)
        if (report != null) ResultPanel(state, console, report)
    }
}

@Composable
private fun SetupPanel(
    state: ConsoleState, console: NrcConsole, threshold: Float, setThreshold: (Float) -> Unit, conditions: Int, modifier: Modifier = Modifier
) {
    val missions = state.comparableMissions
    Panel("Labelled missions", modifier, aside = "${missions.size}") {
        if (state.comparableRobots.size > 1) Row(Modifier.horizontalScroll(rememberScrollState())) {
            SegmentedChoice(state.comparableRobots, state.comparedRobot, { it?.let(console::compareRobot) }) { it.orEmpty() }
        }
        Column {
            EnvironmentScenario.entries.forEach { condition ->
                val matching = missions.filter { it.condition == condition }
                if (matching.isNotEmpty()) Reading(condition.displayName, "${missionCount(matching.size)}, ${matching.sumOf { it.frameCount }} frames")
            }
        }
        HorizontalDivider(color = colors.line)
        Row(Modifier.fillMaxWidth().widthIn(max = 420.dp)) {
            Text("Confidence threshold", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(threshold.percent(), style = MaterialTheme.typography.titleSmall.merge(Figures))
        }
        NrcSlider(threshold, { setThreshold((it * 20).roundToInt() / 20f) }, "Confidence threshold", Modifier.widthIn(max = 420.dp))
        Quiet("Counts the detections that reach this confidence in each condition.")
        PrimaryButton(
            if (state.comparing) "Measuring" else if (conditions > 1) "Compare conditions" else "Measure this condition",
            { console.compareConditions(threshold) }, enabled = !state.comparing
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultPanel(state: ConsoleState, console: NrcConsole, report: ConditionReport, modifier: Modifier = Modifier) {
    Panel(null, modifier) {
        ReportResult(report)
        FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Save proof report", { console.exportProof(report) })
            if (state.link != LinkStatus.NOT_SET_UP) SecondaryButton("Publish to server", { console.publishReport(report) })
            SecondaryButton("Export text", { console.exportReport(report, asJson = false) })
            SecondaryButton("Export JSON", { console.exportReport(report, asJson = true) })
            SecondaryButton("Clear result", console::clearReport)
        }
    }
}

@Composable
fun ReportResult(report: ConditionReport) {
    Text(
        report.finding(),
        Modifier.widthIn(max = 720.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall
    )
    Quiet("Robot ${report.robotId}, ${missionCount(report.missionNames.size)}.")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 620.dp) ReportTable(report.rows) else ReportList(report.rows)
    }
    Findings("Normal camera and event camera", report.rows.mapNotNull { it.twoEyes() })
    report.comparison?.let { Findings("From ${it.before} to ${it.after}", it.changes.map(ModelChange::sentence)) }
    Findings("What was not tested", report.notTested())
    Quiet(report.limitation, Modifier.widthIn(max = 600.dp))
}

@Composable
private fun Findings(title: String, lines: List<String>) {
    if (lines.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        lines.forEach { Text(it, Modifier.widthIn(max = 600.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun ReportTable(rows: List<ConditionRow>) {
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Quiet("Condition", Modifier.weight(1.3f))
            listOf("Missed", "False alarms", "Per minute").forEach { Cell(it, quiet = true) }
            Quiet("Confident", Modifier.weight(1.7f).padding(start = 12.dp))
            listOf("Per frame", "Inference").forEach { Cell(it, quiet = true) }
        }
        rows.forEach { row ->
            HorizontalDivider(color = colors.line)
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(row.condition.displayName, Modifier.weight(1.3f), style = MaterialTheme.typography.titleSmall)
                Cell(row.missed?.toString() ?: NOT_CHECKED)
                Cell(row.falseAlarms?.toString() ?: NOT_CHECKED)
                Cell(row.mistakesPerMinute?.fixed(1) ?: NOT_CHECKED)
                Row(Modifier.weight(1.7f).padding(start = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShareBar((row.confidentPercent ?: 0) / 100f, Modifier.weight(1f))
                    Text(row.confident(), Modifier.widthIn(min = 44.dp), style = MaterialTheme.typography.bodyMedium.merge(Figures), textAlign = TextAlign.End)
                }
                Cell(row.detectionsPerFrame?.fixed(1) ?: NO_DATA)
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
                    Text(row.condition.displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(row.confidentPercent?.let { "$it% confident" } ?: NO_DATA, style = MaterialTheme.typography.bodyMedium.merge(Figures))
                }
                ShareBar((row.confidentPercent ?: 0) / 100f, Modifier.fillMaxWidth())
                Text(
                    row.mistakesPerMinute?.let { "${row.missed} missed, ${mistakeCount(row.falseAlarms ?: 0, "false alarm")}, ${it.fixed(1)} mistakes per minute" } ?: "Nobody checked it for mistakes",
                    style = MaterialTheme.typography.bodyMedium.merge(Figures)
                )
                Quiet(
                    listOfNotNull(
                        row.meanConfidence?.let { "Mean confidence ${it.percent()}" },
                        row.detectionsPerFrame?.let { "${it.fixed(1)} detections per frame" },
                        row.meanLidarReturns?.let { "$it LiDAR returns" },
                        row.meanEventRateHz?.let { "${eventRate(it)} events/s" },
                        row.meanLatencyMs?.let { "${it.fixed(1)} ms inference" }
                    ).joinToString().ifEmpty { "The robot reported no perception data." }
                )
            }
        }
    }
}

private fun missionCount(count: Int): String = if (count == 1) "1 mission" else "$count missions"
private const val NO_DATA = "no data"
private const val NOT_CHECKED = "–"
private fun ConditionRow.confident(): String = confidentPercent?.let { "$it%" } ?: NO_DATA
private fun Float.percent(): String = "${(this * 100).roundToInt()}%"
