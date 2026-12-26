package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.Player
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.app.formatDuration
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.domain.mission.MissionHeader
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario

@Composable
fun MissionsScreen(state: ConsoleState, console: NrcConsole, wide: Boolean, showReplay: () -> Unit) {
    var deleting by remember { mutableStateOf<MissionHeader?>(null) }
    var naming by remember { mutableStateOf<MissionHeader?>(null) }

    PageTitle("Missions", "Recordings stay on this device. Label each one with its conditions to compare them.", wide) {
        SecondaryButton("Import a file", console::importMission)
    }

    LaunchedEffect(state.settings.serverUrl) { console.refreshBlackBox() }
    val onRobot = state.blackBox.filter { saved -> state.missions.none { it.id == saved.id } }
    if (onRobot.isNotEmpty()) {
        Panel("Saved by the robot", aside = "${onRobot.size}") {
            Quiet("The robot kept the seconds around these alerts by itself. It deletes the oldest ones when new ones come.")
            onRobot.forEach { recording ->
                HorizontalDivider(color = colors.line)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(recording.name, style = MaterialTheme.typography.titleSmall)
                        Quiet("${formatTimestamp(recording.createdAtUnixMs)}, ${formatDuration(recording.durationMs)} long")
                    }
                    SecondaryButton("Save here", { console.saveBlackBox(recording) })
                }
            }
        }
    }

    state.player?.let { PlayerSummary(it, wide) }

    if (state.missions.isEmpty()) {
        Panel("No missions yet") { Quiet("Press Record while a robot is live, then stop. The mission appears here.") }
    } else {
        Panel(null) {
            state.missions.forEachIndexed { index, mission ->
                if (index > 0) HorizontalDivider(color = colors.line)
                MissionRow(mission, console, wide, { console.openMission(mission.id); showReplay() }, { naming = mission }) { deleting = mission }
            }
        }
    }

    naming?.let { mission ->
        // Offers the last name used, because a day of recordings usually shares one model.
        var name by remember(mission) { mutableStateOf(mission.model ?: state.missions.firstNotNullOfOrNull { it.model }.orEmpty()) }
        AlertDialog(
            onDismissRequest = { naming = null },
            title = { Text("Which model did the robot use?") },
            text = { Field("Model and version", name, KeyboardType.Text, example = "yolo-v8n 1.2") { name = it.take(80) } },
            confirmButton = { PrimaryButton("Save", { console.nameModel(mission.id, name); naming = null }) },
            dismissButton = { TextButton({ naming = null }) { Text("Cancel") } }
        )
    }

    deleting?.let { mission ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${mission.name}?") },
            text = { Text("The recording is removed from this device and can't be recovered.") },
            confirmButton = { StopButton("Delete mission", { console.deleteMission(mission.id); deleting = null }) },
            dismissButton = { TextButton({ deleting = null }) { Text("Keep it") } }
        )
    }
}

@Composable
private fun MissionRow(mission: MissionHeader, console: NrcConsole, wide: Boolean, replay: () -> Unit, nameModel: () -> Unit, delete: () -> Unit) {
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(mission.name, style = MaterialTheme.typography.titleMedium)
            Quiet("${formatDuration(mission.durationMs)} long, ${mission.frameCount} frames from ${mission.robotId}. ${mission.source}.")
            Quiet(listOfNotNull(mission.checkedText(), mission.model?.let { "Model $it" }).joinToString(". ") + ".")
        }
    }
    val actions: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ConditionMenu(mission, console)
            SecondaryButton("Replay", replay)
            Menu({ open -> IconButton(open) { Icon(MoreIcon, "More actions for ${mission.name}", tint = colors.ink) } }) { close ->
                DropdownMenuItem({ Text("Name the model") }, { close(); nameModel() })
                if (mission.marks == null) DropdownMenuItem({ Text("Checked, no mistakes") }, { close(); console.setMarks(mission.id, emptyList()) })
                else DropdownMenuItem({ Text("Remove the check") }, { close(); console.setMarks(mission.id, null) })
                DropdownMenuItem({ Text("Export mission") }, { close(); console.exportMission(mission, asCsv = false) })
                DropdownMenuItem({ Text("Export CSV") }, { close(); console.exportMission(mission, asCsv = true) })
                DropdownMenuItem({ Text("Delete", color = colors.fault) }, { close(); delete() })
            }
        }
    }
    if (wide) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { words(Modifier.weight(1f)); actions() }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { words(Modifier); actions() }
    }
}

private fun MissionHeader.checkedText(): String = marks.let {
    if (it == null) "Not checked for mistakes" else if (it.isEmpty()) "Checked, no mistakes" else "${mistakeCount(it.size, "mistake")} ${if (checkedWithLabels) "counted from the labels" else "marked"}"
}

/** The weather or light a mission was recorded in; the comparison groups missions by it. */
@Composable
private fun ConditionMenu(mission: MissionHeader, console: NrcConsole) {
    val current = mission.condition
    Menu({ open -> SecondaryButton(current?.displayName ?: "Add a label", open, icon = ChevronIcon) }) { close ->
        EnvironmentScenario.entries.forEach { condition ->
            DropdownMenuItem(
                { Text(condition.displayName) }, { close(); console.labelMission(mission.id, condition) },
                Modifier.semantics { selected = condition == current },
                trailingIcon = { if (condition == current) Icon(CheckIcon, null) }
            )
        }
        if (current != null) DropdownMenuItem({ Text("Remove the label") }, { close(); console.labelMission(mission.id, null) })
    }
}

@Composable
private fun Menu(anchor: @Composable (open: () -> Unit) -> Unit, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        anchor { open = true }
        DropdownMenu(open, { open = false }, containerColor = colors.panel, border = BorderStroke(1.dp, colors.line)) { items { open = false } }
    }
}

@Composable
private fun PlayerSummary(player: Player, wide: Boolean) {
    val summary = player.summary ?: return
    Panel("Summary of ${player.mission.header.name}") {
        if (player.mission.truncated) {
            Text(
                "This file ended early. ${summary.frameCount} of ${player.mission.header.frameCount} frames could be read.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        MetricGrid(
            listOf(
                Metric("Distance", summary.distanceMeters?.fixed(2), "m"),
                Metric("Mean speed", summary.meanSpeedMps?.fixed(2), "m/s"),
                Metric("Top speed", summary.maxSpeedMps?.fixed(2), "m/s"),
                Metric("Lowest battery", summary.minBatteryPercent?.toString(), "%"),
                Metric("Mean inference", summary.meanLatencyMs?.fixed(1), "ms"),
                Metric("Slowest 5% from", summary.p95LatencyMs?.fixed(1), "ms"),
                Metric("Emergency stops", summary.emergencyStops?.toString())
            ),
            if (wide) 4 else 2
        )
    }
}
