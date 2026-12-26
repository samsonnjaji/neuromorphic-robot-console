package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.eventRate
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.domain.health.AlertSeverity
import com.samsonnjaji.nrc.domain.health.evaluateAlerts
import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun LiveScreen(state: ConsoleState, console: NrcConsole, wide: Boolean, openSettings: () -> Unit) {
    val frames = state.frames
    val latest = frames.lastOrNull()
    if (latest == null) {
        val robot = state.settings.robotId
        when (state.link) {
            LinkStatus.NOT_SET_UP -> Welcome(
                "See what your robot sees",
                "NRC shows live telemetry from your robot. Find a robot on the same Wi-Fi, or connect the server that your robot sends to.", wide
            ) {
                state.linkError?.let { Problem(it) }
                NearbyRobots(state, console)
                SecondaryButton("Connect a server", openSettings)
            }
            LinkStatus.NO_ROBOT -> Welcome(
                "Choose a robot",
                if (state.robots.error == null) "These robots have sent telemetry to your server." else "NRC could not get the list of robots from your server.", wide
            ) {
                RobotList(state, console)
                if (state.robots.error != null) PrimaryButton("Open settings", openSettings)
                if (state.robots.items.isNullOrEmpty()) GuideButton()
            }
            else -> Welcome(
                if (state.link == LinkStatus.WAITING) "Waiting for $robot" else "Connecting",
                state.linkError ?: if (state.link == LinkStatus.WAITING) {
                    "The server is reachable, but $robot has not sent anything. Check the robot ID, or start the edge gateway on the robot."
                } else {
                    "Reaching ${state.settings.serverUrl}."
                },
                wide
            ) { SecondaryButton("Open settings", openSettings) }
        }
        return
    }

    Alerts(latest)
    if (wide) {
        if (frames.any { it.hasPicture }) {
            SideBySide({ PicturePanel(frames, latest, it) }, { CameraPanel(frames, latest, it) }, firstWeight = 1f)
            SideBySide({ DetectionsPanel(latest, it) }, { RangePanel(frames, latest, it) })
            ReadingsPanel(frames, latest, 4)
        } else {
            SideBySide({ CameraPanel(frames, latest, it) }, { RangePanel(frames, latest, it) })
            SideBySide({ ReadingsPanel(frames, latest, 4, it) }, { DetectionsPanel(latest, it) })
        }
        NetworkPanel(frames)
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val roomy = maxWidth >= 600.dp
            Column(verticalArrangement = Arrangement.spacedBy(PanelGap)) {
                MetricTiles(
                    listOf(
                        Metric("Speed", latest.linearVelocityMps?.fixed(2), "m/s"),
                        Metric("Nearest", latest.lidar.minOfOrNull { it.distanceMeters }?.fixed(1), "m"),
                        Metric("Battery", latest.batteryPercent?.toString(), "%")
                    )
                )
                if (frames.any { it.hasPicture }) PicturePanel(frames, latest)
                CameraPanel(frames, latest)
                if (roomy) {
                    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(PanelGap)) {
                        DetectionsPanel(latest, Modifier.weight(1f).fillMaxHeight())
                        RangePanel(frames, latest, Modifier.weight(1f).fillMaxHeight())
                    }
                    ReadingsPanel(frames, latest, 3)
                } else {
                    DetectionsPanel(latest)
                    ReadingsPanel(frames, latest, 2)
                    RangePanel(frames, latest)
                }
                NetworkPanel(frames)
            }
        }
    }
}

/** Two panels of equal height, the first one wider unless [firstWeight] says otherwise. */
@Composable
private fun SideBySide(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit, firstWeight: Float = 1.5f) {
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(PanelGap)) {
        first(Modifier.weight(firstWeight).fillMaxHeight())
        second(Modifier.weight(1f).fillMaxHeight())
    }
}

/** What the Live screen shows until there is something to watch. */
@Composable
private fun Welcome(title: String, explanation: String, wide: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(title, Modifier.semantics { heading() }, style = if (wide) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium)
            Text(explanation, Modifier.widthIn(max = 460.dp), color = colors.quiet, style = MaterialTheme.typography.bodyLarge)
            content()
        }
    }
    if (wide) {
        Row(Modifier.fillMaxWidth().padding(top = 48.dp), Arrangement.spacedBy(48.dp), Alignment.CenterVertically) {
            words(Modifier.weight(1f))
            Box(Modifier.weight(1f), Alignment.Center) { EventRobot(Modifier.widthIn(max = 480.dp)) }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp)) {
            EventRobot(Modifier.widthIn(max = 180.dp))
            words(Modifier)
        }
    }
}

@Composable
private fun Alerts(latest: RobotTelemetry) {
    evaluateAlerts(latest).forEach { alert ->
        val critical = alert.severity == AlertSeverity.CRITICAL
        val ink = if (critical) colors.onStop else colors.ink
        Row(
            Modifier.fillMaxWidth().clip(ControlShape).background(if (critical) colors.stop else colors.raised)
                .semantics(mergeDescendants = true) { liveRegion = if (critical) LiveRegionMode.Assertive else LiveRegionMode.Polite }
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(alert.title, color = ink, style = MaterialTheme.typography.titleMedium)
            Text(alert.detail, color = ink, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val RobotTelemetry.hasPicture get() = cameraJpeg != null || otherCameras.isNotEmpty()

/** The newest picture of every camera. */
@Composable
private fun PicturePanel(frames: List<RobotTelemetry>, latest: RobotTelemetry, modifier: Modifier = Modifier) {
    val others = frames.asReversed().flatMap { frame -> frame.otherCameras.map { it to frame.timestampMs } }.distinctBy { (camera) -> camera.name }.sortedBy { (camera) -> camera.name }
    Panel(if (others.isEmpty()) "Camera" else "Cameras", modifier, instrument = true) {
        frames.lastOrNull { it.cameraJpeg != null }?.let { CameraPicture(it.cameraJpeg!!, it.timestampMs, latest, "What the robot's camera sees") }
        if (others.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            others.forEach { (camera, takenMs) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CameraPicture(camera.jpeg, takenMs, latest, "What the ${camera.name.lowercase()} camera sees")
                    Quiet(camera.name)
                }
            }
            // One or two more cameras stay smaller than the main picture.
            repeat(3 - others.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A picture that stopped arriving is never shown as if it were current. */
@Composable
private fun CameraPicture(jpeg: String, takenMs: Long, latest: RobotTelemetry, description: String) {
    val image = remember(jpeg) { runCatching { Base64.decode(jpeg).decodeToImageBitmap() }.getOrNull() }
    if (latest.timestampMs - takenMs > PICTURE_STALE_MS) return Quiet("The camera picture stopped arriving.")
    if (image == null) return Quiet("The robot sent a picture that cannot be shown.")
    Image(
        image, description, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height).clip(ControlShape)
    )
}

private const val PICTURE_STALE_MS = 3_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CameraPanel(frames: List<RobotTelemetry>, latest: RobotTelemetry, modifier: Modifier = Modifier) {
    val rate = latest.eventRateHz
    Panel("Event camera", modifier, aside = rate?.let { "${eventRate(it)} events/s" }, instrument = true) {
        if (rate == null && latest.events.isEmpty() && frames.none { it.eventPicture != null }) return@Panel Quiet("This robot does not report an event camera.")
        val picture = frames.lastOrNull { it.eventPicture != null }
        if (picture == null) EventScope(frames) else CameraPicture(picture.eventPicture!!, picture.timestampMs, latest, "What the event camera sees")
        if (latest.detections?.any { it.bearingDegrees != null } == true) BearingTape(latest.detections.orEmpty())
        if (picture != null) return@Panel Quiet("White is getting brighter, blue is getting darker.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("■ Getting brighter", color = colors.on, style = MaterialTheme.typography.bodySmall)
            Text("■ Getting darker", color = colors.off, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DetectionsPanel(latest: RobotTelemetry, modifier: Modifier = Modifier) {
    val detections = latest.detections
    Panel("Detections", modifier, aside = detections?.size?.toString()) {
        val second = latest.eventDetections
        if (detections == null && second == null) return@Panel Quiet("This robot does not report detections.")
        if (second == null) return@Panel DetectionList(detections.orEmpty())
        Text("Normal camera", style = MaterialTheme.typography.titleSmall)
        if (detections == null) Quiet("No detector is reporting.") else DetectionList(detections)
        HorizontalDivider(color = colors.line)
        Text("Event camera", style = MaterialTheme.typography.titleSmall)
        DetectionList(second)
    }
}

@Composable
private fun DetectionList(detections: List<Detection>) {
    if (detections.isEmpty()) return Quiet("Nothing detected in view.")
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        detections.forEach { detection ->
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    Text(detection.label, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleSmall)
                    Quiet(detection.bearingDegrees?.roundToInt()?.let(::bearing).orEmpty(), Modifier.weight(1f).alignByBaseline())
                    Text("${(detection.confidence * 100).roundToInt()}% sure", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium.merge(Figures))
                }
                ShareBar(detection.confidence, Modifier.fillMaxWidth())
            }
        }
    }
}

private fun bearing(degrees: Int): String = when {
    degrees > 0 -> "$degrees° right"
    degrees < 0 -> "${abs(degrees)}° left"
    else -> "straight ahead"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RangePanel(frames: List<RobotTelemetry>, latest: RobotTelemetry, modifier: Modifier = Modifier) {
    val hasPath = latest.xMeters != null && latest.yMeters != null && latest.headingRadians != null
    val scan = frames.lastOrNull { it.lidarCloud != null && latest.timestampMs - it.timestampMs <= PICTURE_STALE_MS }?.lidarCloud
    val cloud = remember(scan) { scan?.let(::lidarCloud).orEmpty() }
    val returns = if (cloud.isEmpty()) latest.lidar.size else cloud.size
    Panel(if (latest.radar.isEmpty()) "LiDAR and path" else "Radar, LiDAR and path", modifier, aside = when { returns == 0 -> null; cloud.isEmpty() -> "$returns returns"; else -> "$returns points shown" }, instrument = true) {
        if (returns == 0 && latest.radar.isEmpty() && !hasPath) return@Panel Quiet("This robot does not report LiDAR or odometry.")
        RangeScope(frames, cloud)
        if (cloud.isNotEmpty() && latest.radar.isEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("■ Ground", color = colors.off, style = MaterialTheme.typography.bodySmall)
                Text("■ 4 m higher", color = colors.on, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (latest.radar.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("■ Radar, coming closer", color = colors.on, style = MaterialTheme.typography.bodySmall)
                Text("■ Radar, moving away or still", color = colors.off, style = MaterialTheme.typography.bodySmall)
            }
        }
        Quiet(if (hasPath) "Heading is up. The line is the path of the last 30 seconds." else "Heading is up. This robot does not report its position.")
    }
}

@Composable
private fun NetworkPanel(frames: List<RobotTelemetry>) {
    Panel("Spiking network", aside = "Last 30 seconds") {
        if (frames.last().snnLayers.isEmpty()) Quiet("This robot does not report spiking activity.") else SpikeScope(frames)
    }
}

@Composable
private fun ReadingsPanel(frames: List<RobotTelemetry>, latest: RobotTelemetry, columns: Int, modifier: Modifier = Modifier) {
    fun measured(label: String, unit: String, floor: Float? = 0f, format: (Float) -> String, value: (RobotTelemetry) -> Float?) =
        Metric(label, value(latest)?.let(format), unit, frames.mapNotNull(value), floor)
    val speed = measured("Speed", "m/s", format = { it.fixed(2) }) { it.linearVelocityMps }
    val battery = Metric("Battery", latest.batteryPercent?.toString(), "%", share = latest.batteryPercent?.let { it / 100f })
    val others = listOf(
        measured("Turn rate", "rad/s", floor = null, format = { it.fixed(2) }) { it.angularVelocityRadS },
        measured("Inference", "ms", format = { it.fixed(1) }) { it.inferenceLatencyMs },
        measured("Event rate", "events/s", format = { eventRate(it.toInt()) }) { it.eventRateHz?.toFloat() },
        Metric("CPU", latest.cpuLoadPercent?.toString(), "%", share = latest.cpuLoadPercent?.let { it / 100f }),
        Metric("Emergency stop", when (latest.emergencyStop) { true -> "On"; false -> "Off"; null -> null }),
        Metric("Position", latest.xMeters?.let { x -> latest.yMeters?.let { y -> "${x.fixed(1)}, ${y.fixed(1)}" } }, "m")
    )
    Panel("Readings", modifier, aside = "Frame ${latest.sequence}") {
        // Narrow layouts already show speed and battery on the tiles at the top.
        MetricGrid(if (columns == 4) listOf(speed) + others.take(4) + battery + others.drop(4) else others, columns)
        latest.imu?.let { Quiet("Acceleration ${it.accelerationX.fixed(2)}, ${it.accelerationY.fixed(2)}, ${it.accelerationZ.fixed(2)} m/s²") }
    }
}
