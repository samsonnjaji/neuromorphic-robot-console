package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.api.model.ExperimentRunRecord
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.data.platform.NrcApiClient
import com.samsonnjaji.nrc.domain.robustness.ConditionReport
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario

@Composable
fun ExperimentsScreen(state: ConsoleState, console: NrcConsole, wide: Boolean, openSettings: () -> Unit) {
    val experiments = state.experiments
    PageTitle("Experiments", "Shared records on your NRC server: published comparisons and runs created by the edge gateway.", wide) {
        if (state.link != LinkStatus.NOT_SET_UP) {
            SecondaryButton(if (experiments.loading) "Refreshing" else "Refresh", console::refreshExperiments, enabled = !experiments.loading)
        }
    }
    if (state.link == LinkStatus.NOT_SET_UP) {
        Panel("Connect a server to share experiments") {
            Text(
                "Connect to an NRC server to publish results and see your team's experiments.",
                style = MaterialTheme.typography.bodyMedium
            )
            PrimaryButton("Open settings", openSettings)
        }
        return
    }

    LaunchedEffect(state.settings) { console.refreshExperiments() }
    experiments.error?.let { Problem(it) }
    if (experiments.items.isEmpty()) {
        if (!experiments.loading && experiments.error == null) Panel("No experiments yet") { Quiet("Compare conditions, then choose Publish to server.") }
        return
    }
    Panel(null) {
        experiments.items.forEachIndexed { index, experiment ->
            val open = experiment.id == experiments.selectedId
            if (index > 0) HorizontalDivider(color = colors.line)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(experiment.name, style = MaterialTheme.typography.titleMedium)
                    if (experiment.description.isNotBlank()) Text(experiment.description, style = MaterialTheme.typography.bodyMedium)
                    Quiet(
                        "${formatTimestamp(experiment.createdAtUnixMs)}. ${scenarioName(experiment.scenario)}. " +
                            "Source ${experiment.sourceId} (${experiment.sourceType.readable()}). " +
                            "Model ${setOf(experiment.modelIdentifier, experiment.modelVersion).joinToString(" ")}."
                    )
                }
                SecondaryButton(if (open) "Hide runs" else "Show runs", { console.selectExperiment(if (open) null else experiment.id) })
            }
            if (open) {
                val runs = experiments.runs
                when {
                    runs == null -> if (experiments.error == null) Quiet("Loading runs")
                    runs.isEmpty() -> Quiet("This experiment has no runs.")
                    else -> runs.forEach { Run(it) }
                }
            }
        }
    }
}

@Composable
private fun Run(run: ExperimentRunRecord) {
    Text("Run ${run.status.readable()}, ${formatTimestamp(run.updatedAtUnixMs)}", style = MaterialTheme.typography.bodyMedium)
    if (run.failureReason.isNotBlank()) Problem(run.failureReason)
    val summary = run.resultSummary ?: return
    val report = remember(summary) {
        runCatching { NrcApiClient.json.decodeFromJsonElement(ConditionReport.serializer(), summary) }.getOrNull()
    }
    if (report != null) ReportResult(report) else summary.forEach { (name, value) -> Quiet("$name: $value") }
}

private fun scenarioName(value: String): String = when (value) {
    NrcApiClient.ALL_CONDITIONS -> "All conditions"
    else -> EnvironmentScenario.entries.find { it.name == value }?.displayName ?: value
}

private fun String.readable(): String = lowercase().replace('_', ' ')
