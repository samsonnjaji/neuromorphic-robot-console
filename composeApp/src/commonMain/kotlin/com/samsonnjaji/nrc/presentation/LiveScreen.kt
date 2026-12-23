package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.domain.health.AlertSeverity
import com.samsonnjaji.nrc.domain.health.evaluateAlerts
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun LiveScreen(state: ConsoleState, console: NrcConsole, openSettings: () -> Unit) {
    val frames = state.frames
    val latest = frames.lastOrNull()
    if (latest == null) {
        Panel("No telemetry yet") {
            Text(
                state.linkError ?: if (state.link == LinkStatus.WAITING) {
                    "The server is reachable, but ${state.settings.robotId} has not sent anything. Check the robot ID, or start the robot's publisher."
                } else {
                    "Connecting to ${state.settings.serverUrl}."
                },
                style = MaterialTheme.typography.bodyMedium
            )
            SecondaryButton("Open settings", openSettings)
        }
        return
    }

    Alerts(latest)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 900.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
                Column(Modifier.weight(1.65f), verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                    CameraPanel(frames, latest)
                    NetworkPanel(frames)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                    RangePanel(frames, latest)
                    ReadingsPanel(frames, latest)
                    if (state.simulatorControls && state.player == null) DrivePanel(latest, console)
                }
            }
        } else {
            val sideBySide = maxWidth >= 600.dp
            Column(verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                if (sideBySide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
                        Column(Modifier.weight(1.4f)) { CameraPanel(frames, latest) }
                        Column(Modifier.weight(1f)) { RangePanel(frames, latest) }
                    }
                } else {
                    CameraPanel(frames, latest)
                }
                ReadingsPanel(frames, latest)
                if (state.simulatorControls && state.player == null) DrivePanel(latest, console)
                if (!sideBySide) RangePanel(frames, latest)
                NetworkPanel(frames)
            }
        }
    }
}

@Composable
private fun Alerts(latest: RobotTelemetry) {
    evaluateAlerts(latest).forEach { alert ->
        val critical = alert.severity == AlertSeverity.CRITICAL
        val ink = if (critical) colors.onStop else colors.ink
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (critical) colors.stop else colors.line)
                .semantics(mergeDescendants = true) { liveRegion = if (critical) LiveRegionMode.Assertive else LiveRegionMode.Polite }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(alert.title, color = ink, style = MaterialTheme.typography.titleMedium)
            Text(alert.detail, color = ink, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CameraPanel(frames: List<RobotTelemetry>, latest: RobotTelemetry) {
    Panel("Event camera", aside = "${(latest.eventRateHz / 1000f).fixed(1)}k events/s") {
        EventScope(frames)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("■ Getting brighter", color = colors.on, style = MaterialTheme.typography.bodySmall)
            Text("■ Getting darker", color = colors.off, style = MaterialTheme.typography.bodySmall)
        }
        if (latest.detections.isEmpty()) {
            Quiet("Nothing detected in view.")
        } else {
            latest.detections.forEach { detection ->
                val degrees = detection.bearingDegrees.roundToInt()
                val direction = when {
                    degrees > 0 -> "$degrees° right"
                    degrees < 0 -> "${abs(degrees)}° left"
                    else -> "straight ahead"
                }
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(detection.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Quiet(direction)
                    ShareBar(detection.confidence, Modifier.weight(0.7f))
                    Text("${(detection.confidence * 100).roundToInt()}% sure", style = MaterialTheme.typography.bodyMedium.merge(Figures))
                }
            }
        }
    }
}

@Composable
private fun RangePanel(frames: List<RobotTelemetry>, latest: RobotTelemetry) {
    Panel("LiDAR and path", aside = "${latest.lidar.size} returns") {
        RangeScope(frames)
        Quiet("Heading is up. The line is the path of the last 30 seconds.")
    }
}

@Composable
private fun NetworkPanel(frames: List<RobotTelemetry>) {
    Panel("Spiking network", aside = "last 30 seconds") {
        if (frames.last().snnLayers.isEmpty()) Quiet("This robot does not report spiking activity.") else SpikeScope(frames)
    }
}

@Composable
private fun ReadingsPanel(frames: List<RobotTelemetry>, latest: RobotTelemetry) {
    Panel("Readings") {
        Column {
            Reading("Speed", "${latest.linearVelocityMps.fixed(2)} m/s", frames.map { it.linearVelocityMps })
            Reading("Inference", "${latest.inferenceLatencyMs.fixed(1)} ms", frames.map { it.inferenceLatencyMs })
            Reading("Event rate", "${(latest.eventRateHz / 1000f).fixed(1)}k/s", frames.map { it.eventRateHz.toFloat() })
            Reading("CPU", "${latest.cpuLoadPercent}%", frames.map { it.cpuLoadPercent.toFloat() })
            Reading("Battery", "${latest.batteryPercent}%")
            Reading("Turn rate", "${latest.angularVelocityRadS.fixed(2)} rad/s", frames.map { it.angularVelocityRadS }, floor = null)
        }
        Quiet(
            "Position ${latest.xMeters.fixed(2)}, ${latest.yMeters.fixed(2)} m. Acceleration " +
                "${latest.imu.accelerationX.fixed(2)}, ${latest.imu.accelerationY.fixed(2)}, ${latest.imu.accelerationZ.fixed(2)} m/s². " +
                "Frame ${latest.sequence}."
        )
    }
}

@Composable
private fun DrivePanel(latest: RobotTelemetry, console: NrcConsole) {
    Panel("Drive the simulator", aside = "${latest.targetSpeedMps.fixed(2)} m/s target") {
        Slider(
            value = latest.targetSpeedMps,
            onValueChange = console::setTargetSpeed,
            valueRange = 0f..0.5f,
            enabled = !latest.emergencyStop,
            modifier = Modifier.semantics { contentDescription = "Target speed" }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(if (latest.missionRunning) "Pause driving" else "Resume driving", console::toggleDriving, enabled = !latest.emergencyStop)
            Quiet("Only the simulator responds. NRC never sends commands to a robot.", Modifier.weight(1f))
        }
    }
}
