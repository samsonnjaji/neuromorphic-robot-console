package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.Player
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.app.formatDuration
import com.samsonnjaji.nrc.domain.mission.MissionHeader

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MissionsScreen(state: ConsoleState, console: NrcConsole, showReplay: () -> Unit) {
    var deleting by remember { mutableStateOf<MissionHeader?>(null) }

    PageTitle("Missions", "Recordings stay on this device. Replay one, compare conditions on it, or export it to share.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.recording == null) PrimaryButton("Record a mission", console::startRecording, enabled = state.liveFrames.isNotEmpty())
        else PrimaryButton("Stop and save", console::stopRecording)
        SecondaryButton("Import a file", console::importMission)
    }

    state.player?.let { PlayerSummary(it) }

    if (state.missions.isEmpty()) {
        Panel("No missions yet") { Quiet("Record a few seconds of telemetry and the mission will appear here.") }
    }
    state.missions.forEach { mission ->
        Panel(mission.name, aside = formatDuration(mission.durationMs)) {
            Quiet("${mission.source}. Robot ${mission.robotId}, ${mission.frameCount} frames.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("Replay", { console.openMission(mission.id); showReplay() })
                SecondaryButton("Export mission", { console.exportMission(mission, asCsv = false) })
                SecondaryButton("Export CSV", { console.exportMission(mission, asCsv = true) })
                SecondaryButton("Delete", { deleting = mission })
            }
        }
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
private fun PlayerSummary(player: Player) {
    val summary = player.summary ?: return
    Panel("Summary of ${player.mission.header.name}") {
        if (player.mission.truncated) {
            Text(
                "This file ended early. ${summary.frameCount} of ${player.mission.header.frameCount} frames could be read.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Column {
            Reading("Distance", "${summary.distanceMeters.fixed(2)} m")
            Reading("Mean and top speed", "${summary.meanSpeedMps.fixed(2)} and ${summary.maxSpeedMps.fixed(2)} m/s")
            Reading("Inference, mean and 95th percentile", "${summary.meanLatencyMs.fixed(1)} and ${summary.p95LatencyMs.fixed(1)} ms")
            Reading("Lowest battery", "${summary.minBatteryPercent}%")
            Reading("Emergency stops", summary.emergencyStops.toString())
        }
    }
}
