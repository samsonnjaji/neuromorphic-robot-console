package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.api.model.ExperimentRunRecord
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.data.platform.NrcApiClient
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.RobustnessSweepReport

@Composable
fun ExperimentsScreen(state: ConsoleState, console: NrcConsole, openSettings: () -> Unit) {
    PageTitle("Experiments", "Shared records on your NRC server: published comparisons and runs created by the edge gateway.")
    if (state.settings.mode == ConnectionMode.SIMULATOR) {
        Panel("Connect a server to share experiments") {
            Text(
                "The simulator works on its own. To publish results and see your team's experiments, connect to an NRC server.",
                style = MaterialTheme.typography.bodyMedium
            )
            PrimaryButton("Open settings", openSettings)
        }
        return
    }

    val experiments = state.experiments
    LaunchedEffect(state.settings) { console.refreshExperiments() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(if (experiments.loading) "Refreshing" else "Refresh", console::refreshExperiments, enabled = !experiments.loading)
    }
    experiments.error?.let { Problem(it) }
    if (experiments.items.isEmpty() && !experiments.loading && experiments.error == null) {
        Panel("No experiments yet") { Quiet("Compare conditions, then choose Publish to server.") }
    }
    experiments.items.forEach { experiment ->
        val open = experiment.id == experiments.selectedId
        Panel(experiment.name, aside = formatTimestamp(experiment.createdAtUnixMs)) {
            if (experiment.description.isNotBlank()) Text(experiment.description, style = MaterialTheme.typography.bodyMedium)
            Quiet(
                "${scenarioName(experiment.scenario)}. Source ${experiment.sourceId} (${experiment.sourceType.readable()}). " +
                    "Model ${experiment.modelIdentifier} ${experiment.modelVersion}."
            )
            SecondaryButton(if (open) "Hide runs" else "Show runs", { console.selectExperiment(if (open) null else experiment.id) })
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
        runCatching { NrcApiClient.json.decodeFromJsonElement(RobustnessSweepReport.serializer(), summary) }.getOrNull()
    }
    if (report != null) SweepResult(report) else summary.forEach { (name, value) -> Quiet("$name: $value") }
}

private fun scenarioName(value: String): String = when (value) {
    NrcApiClient.ALL_CONDITIONS -> "All conditions"
    else -> EnvironmentScenario.entries.find { it.name == value }?.displayName ?: value
}

private fun String.readable(): String = lowercase().replace('_', ' ')
