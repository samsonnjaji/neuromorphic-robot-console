package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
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
        val robot = state.settings.robotId
        when (state.link) {
            LinkStatus.NOT_SET_UP -> Panel("Connect your NRC server") {
                state.linkError?.let { Problem(it) }
                Text(
                    "NRC shows live telemetry that your robot sends to an NRC server. Enter the server address and access token to begin.",
                    Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
                )
                PrimaryButton("Connect a server", openSettings)
            }
            LinkStatus.NO_ROBOT -> Panel("Choose a robot") {
                RobotList(state, console)
                if (state.robots.error != null) PrimaryButton("Open settings", openSettings)
            }
            else -> Panel("No telemetry yet") {
                Text(
                    state.linkError ?: if (state.link == LinkStatus.WAITING) {
                        "The server is reachable, but $robot has not sent anything. Check the robot ID, or start the edge gateway on the robot."
                    } else {
                        "Connecting to ${state.settings.serverUrl}."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                SecondaryButton("Open settings", openSettings)
            }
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
    Panel("Event camera", aside = latest.eventRateHz?.let(::eventRate)) {
        if (latest.eventRateHz == null && latest.events.isEmpty()) {
            Quiet("This robot does not report an event camera.")
            Detections(latest)
            return@Panel
        }
        EventScope(frames)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("■ Getting brighter", color = colors.on, style = MaterialTheme.typography.bodySmall)
            Text("■ Getting darker", color = colors.off, style = MaterialTheme.typography.bodySmall)
        }
        Detections(latest)
    }
}

@Composable
private fun Detections(latest: RobotTelemetry) {
    val detections = latest.detections
    if (detections == null) return Quiet("This robot does not report detections.")
    if (detections.isEmpty()) return Quiet("Nothing detected in view.")
    detections.forEach { detection ->
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(detection.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            detection.bearingDegrees?.roundToInt()?.let { degrees ->
                Quiet(
                    when {
                        degrees > 0 -> "$degrees° right"
                        degrees < 0 -> "${abs(degrees)}° left"
                        else -> "straight ahead"
                    }
                )
            }
            ShareBar(detection.confidence, Modifier.weight(0.7f))
            Text("${(detection.confidence * 100).roundToInt()}% sure", style = MaterialTheme.typography.bodyMedium.merge(Figures))
        }
    }
}

@Composable
private fun RangePanel(frames: List<RobotTelemetry>, latest: RobotTelemetry) {
    val hasPath = latest.xMeters != null && latest.yMeters != null && latest.headingRadians != null
    Panel("LiDAR and path", aside = if (latest.lidar.isEmpty()) null else "${latest.lidar.size} returns") {
        if (latest.lidar.isEmpty() && !hasPath) return@Panel Quiet("This robot does not report LiDAR or odometry.")
        RangeScope(frames)
        Quiet(if (hasPath) "Heading is up. The line is the path of the last 30 seconds." else "Heading is up. This robot does not report its position.")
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
            Measured("Speed", frames, { "${it.fixed(2)} m/s" }) { it.linearVelocityMps }
            Measured("Turn rate", frames, { "${it.fixed(2)} rad/s" }, floor = null) { it.angularVelocityRadS }
            Measured("Inference", frames, { "${it.fixed(1)} ms" }) { it.inferenceLatencyMs }
            Measured("Event rate", frames, { eventRate(it.toInt()) }) { it.eventRateHz?.toFloat() }
            Measured("CPU", frames, { "${it.roundToInt()}%" }) { it.cpuLoadPercent?.toFloat() }
            Measured("Battery", frames, { "${it.roundToInt()}%" }) { it.batteryPercent?.toFloat() }
            Reading("Emergency stop", when (latest.emergencyStop) { true -> "On"; false -> "Off"; null -> NOT_REPORTED })
        }
        Quiet(
            listOfNotNull(
                latest.xMeters?.let { x -> latest.yMeters?.let { y -> "Position ${x.fixed(2)}, ${y.fixed(2)} m." } },
                latest.imu?.let { "Acceleration ${it.accelerationX.fixed(2)}, ${it.accelerationY.fixed(2)}, ${it.accelerationZ.fixed(2)} m/s²." },
                "Frame ${latest.sequence}."
            ).joinToString(" ")
        )
    }
}

@Composable
private fun Measured(
    label: String, frames: List<RobotTelemetry>, format: (Float) -> String, floor: Float? = 0f, value: (RobotTelemetry) -> Float?
) = Reading(label, value(frames.last())?.let(format) ?: NOT_REPORTED, frames.mapNotNull(value), floor)

private const val NOT_REPORTED = "Not reported"
private fun eventRate(perSecond: Int): String = if (perSecond < 1000) "$perSecond events/s" else "${(perSecond / 1000f).fixed(1)}k events/s"
