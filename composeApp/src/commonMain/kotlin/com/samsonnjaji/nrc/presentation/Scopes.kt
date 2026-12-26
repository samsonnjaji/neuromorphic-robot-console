package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private val WellShape = RoundedCornerShape(6.dp)

/** Event frame: the newest events at full strength over the fading trail of the frames before it. */
@Composable
fun EventScope(frames: List<RobotTelemetry>, modifier: Modifier = Modifier, aspect: Float = 1.6f) {
    val c = colors
    val latest = frames.lastOrNull()
    val on = latest?.events?.count { it.polarity > 0 } ?: 0
    val off = (latest?.events?.size ?: 0) - on
    Canvas(
        modifier.fillMaxWidth().aspectRatio(aspect).clipToBounds()
            .semantics { contentDescription = "Event camera: $on brightening and $off darkening events in this frame" }
    ) {
        for (i in 1..7) drawLine(c.line, Offset(size.width * i / 8, 0f), Offset(size.width * i / 8, size.height))
        for (i in 1..4) drawLine(c.line, Offset(0f, size.height * i / 5), Offset(size.width, size.height * i / 5))
        // Corner marks show where the sensor's frame ends.
        val arm = 16.dp.toPx()
        for (x in listOf(0f, size.width)) for (y in listOf(0f, size.height)) {
            val corner = Offset(x, y)
            drawLine(c.quiet, corner, Offset(if (x == 0f) arm else x - arm, y), 2.dp.toPx())
            drawLine(c.quiet, corner, Offset(x, if (y == 0f) arm else y - arm), 2.dp.toPx())
        }
        val trail = frames.takeLast(4)
        trail.forEachIndexed { age, frame ->
            val alpha = if (age == trail.lastIndex) 1f else 0.18f + 0.14f * age
            val side = 3.2.dp.toPx()
            frame.events.forEach { event ->
                drawRect(
                    (if (event.polarity > 0) c.on else c.off).copy(alpha = alpha),
                    Offset(event.x * size.width - side / 2, event.y * size.height - side / 2), Size(side, side)
                )
            }
        }
    }
}

/** A point of a 3D LiDAR scan in metres; [share] is its height, from 0 on the ground to 1 at [CLOUD_HEIGHT] and above. */
class CloudPoint(val ahead: Float, val left: Float, val share: Float)

private const val CLOUD_HEIGHT = 4f

/** Reads a scan of [RobotTelemetry.lidarCloud]. A scan that cannot be read has no points. */
fun lidarCloud(base64: String): List<CloudPoint> {
    val bytes = runCatching { Base64.decode(base64) }.getOrNull() ?: return emptyList()
    fun metres(at: Int) = ((bytes[at].toInt() and 0xFF) or (bytes[at + 1].toInt() shl 8)) / 100f
    val starts = (0..bytes.size - 6 step 6).toList()
    // A few stray points lie below the road.
    val ground = starts.map { metres(it + 4) }.sorted().getOrNull(starts.size / 20) ?: return emptyList()
    return starts.map { CloudPoint(metres(it), metres(it + 2), ((metres(it + 4) - ground) / CLOUD_HEIGHT).coerceIn(0f, 1f)) }
}

/** Range scan around the robot with the direction of travel up, plus the path driven in the last 30 seconds. */
@Composable
fun RangeScope(frames: List<RobotTelemetry>, cloud: List<CloudPoint> = emptyList(), modifier: Modifier = Modifier) {
    val c = colors
    val latest = frames.lastOrNull()
    val nearest = latest?.lidar?.minOfOrNull { it.distanceMeters }
    val measurer = rememberTextMeasurer()
    val ringLabel = MaterialTheme.typography.labelSmall.copy(color = c.quiet)
    // Most of a 3D scan is near; its few far points would shrink everything else.
    val cloudReach = remember(cloud) { cloud.map { hypot(it.ahead, it.left) }.sorted().getOrNull(cloud.size * 19 / 20) }
    val description = "LiDAR scan: " + (nearest?.let { "nearest return ${it.fixedMeters()} away" } ?: if (cloud.isEmpty()) "no returns" else "${cloud.size} returns seen from above") +
        (latest?.radar?.minOfOrNull { it.distanceMeters }?.let { ". Radar: nearest return ${it.fixedMeters()} away" } ?: "")
    Canvas(
        modifier.fillMaxWidth().aspectRatio(1f).clipToBounds()
            .semantics { contentDescription = description }
    ) {
        if (latest == null) return@Canvas
        val range = ((latest.lidar.map { it.distanceMeters } + latest.radar.map { it.distanceMeters } + listOfNotNull(cloudReach)).maxOrNull() ?: 4f).coerceIn(2f, if (latest.radar.isEmpty()) 30f else 120f) * 1.05f
        val scale = size.minDimension / 2f / range
        val ringStep = listOf(1, 2, 5, 10, 20, 50).first { range / it <= 5f }
        var ring = ringStep
        while (ring < range) {
            drawCircle(c.quiet.copy(alpha = 0.35f), ring * scale, center, style = Stroke(1.dp.toPx()))
            val text = measurer.measure("$ring m", ringLabel)
            drawText(text, topLeft = Offset(center.x + 4.dp.toPx(), center.y + ring * scale - text.size.height - 1.dp.toPx()))
            ring += ringStep
        }

        // Low points first, so walls and trees stay visible above the ground. With radar, its colours mean speed.
        cloud.groupBy { (it.share * 7).toInt() }.entries.sortedBy { it.key }.forEach { (height, points) ->
            val places = points.map { Offset(center.x - it.left * scale, center.y - it.ahead * scale) }
            drawPoints(places, PointMode.Points, if (latest.radar.isEmpty()) lerp(c.off, c.on, height / 7f) else c.quiet, 1.4.dp.toPx())
        }

        val outline = Path()
        if (cloud.isEmpty()) latest.lidar.forEachIndexed { index, point ->
            // Robot frame: angle zero is ahead and angles grow to the left; ahead is up on screen.
            val at = Offset(
                center.x - sin(point.angleRadians) * point.distanceMeters * scale,
                center.y - cos(point.angleRadians) * point.distanceMeters * scale
            )
            if (index == 0) outline.moveTo(at.x, at.y) else outline.lineTo(at.x, at.y)
            drawCircle(c.ink, 1.8.dp.toPx(), at)
        }
        outline.close()
        drawPath(outline, c.ink.copy(alpha = 0.08f))

        val block = 7.dp.toPx()
        latest.radar.forEach { point ->
            val at = Offset(center.x - sin(point.angleRadians) * point.distanceMeters * scale, center.y - cos(point.angleRadians) * point.distanceMeters * scale)
            val closer = (point.speedMps ?: 0f) < -0.1f
            drawRect(if (closer) c.on else c.off, Offset(at.x - block / 2, at.y - block / 2), Size(block, block))
        }

        val x = latest.xMeters
        val y = latest.yMeters
        val heading = latest.headingRadians
        if (x != null && y != null && heading != null) {
            val driven = Path()
            frames.forEach { frame ->
                val dx = (frame.xMeters ?: return@forEach) - x
                val dy = (frame.yMeters ?: return@forEach) - y
                val ahead = dx * cos(heading) + dy * sin(heading)
                val left = -dx * sin(heading) + dy * cos(heading)
                val at = Offset(center.x - left * scale, center.y - ahead * scale)
                if (driven.isEmpty) driven.moveTo(at.x, at.y) else driven.lineTo(at.x, at.y)
            }
            drawPath(driven, c.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }

        val body = 9.dp.toPx()
        drawPath(
            Path().apply {
                moveTo(center.x, center.y - body)
                lineTo(center.x + body * 0.7f, center.y + body * 0.8f)
                lineTo(center.x - body * 0.7f, center.y + body * 0.8f)
                close()
            },
            c.accent
        )
    }
}

/**
 * Where each detection lies around the robot, like the heading tape of a cockpit: straight ahead in the middle.
 * It covers the front half, or the full circle when something is detected behind. The detection list carries the same values as text.
 */
@Composable
fun BearingTape(detections: List<Detection>, modifier: Modifier = Modifier) {
    val placed = detections.mapNotNull { d -> d.bearingDegrees?.let { d to it } }.sortedBy { it.second }
    val reach = if (placed.any { abs(it.second) > 90f }) 180 else 90
    val c = colors
    val measurer = rememberTextMeasurer()
    val scaleText = MaterialTheme.typography.labelSmall.copy(color = c.quiet)
    val nameText = MaterialTheme.typography.labelMedium.copy(color = c.ink)
    // Both rows of text grow with the reader's text size.
    val nameHeight = with(LocalDensity.current) { nameText.lineHeight.toDp() }
    val scaleHeight = with(LocalDensity.current) { scaleText.lineHeight.toDp() }
    Canvas(modifier.fillMaxWidth().height(nameHeight + 24.dp + scaleHeight).clearAndSetSemantics {}) {
        val inset = 16.dp.toPx()
        fun at(degrees: Float) = inset + (size.width - 2 * inset) * (degrees + reach) / (2 * reach)
        val ruler = (nameHeight + 13.dp).toPx()
        for (degrees in -reach..reach step reach / 18) {
            val major = degrees % (reach / 3) == 0
            drawLine(
                c.quiet.copy(alpha = if (major) 0.9f else 0.4f), Offset(at(degrees.toFloat()), ruler),
                Offset(at(degrees.toFloat()), ruler + (if (major) 8.dp else 4.dp).toPx()), 1.dp.toPx()
            )
            if (major) {
                val text = measurer.measure("${abs(degrees)}°", scaleText)
                drawText(text, topLeft = Offset(at(degrees.toFloat()) - text.size.width / 2f, ruler + 10.dp.toPx()))
            }
        }
        var free = 0f
        placed.forEach { (detection, bearing) ->
            val x = at(bearing)
            val half = 5.dp.toPx()
            drawPath(
                Path().apply { moveTo(x - half, ruler - 9.dp.toPx()); lineTo(x + half, ruler - 9.dp.toPx()); lineTo(x, ruler - 2.dp.toPx()); close() },
                c.ink
            )
            val text = measurer.measure(detection.label, nameText, maxLines = 1)
            val left = (x - text.size.width / 2f).coerceIn(0f, (size.width - text.size.width).coerceAtLeast(0f))
            // Names that would run into each other are left to the list; the marker stays.
            if (left >= free) {
                drawText(text, topLeft = Offset(left, 0f))
                free = left + text.size.width + 8.dp.toPx()
            }
        }
    }
}

/** Share of active neurons per layer over time: darker columns are quieter moments. */
@Composable
fun SpikeScope(frames: List<RobotTelemetry>, modifier: Modifier = Modifier) {
    val c = colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        frames.lastOrNull()?.snnLayers?.forEachIndexed { layerIndex, layer ->
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(layer.layerName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Quiet("${layer.activeNeurons} of ${layer.neuronCount} active, ${layer.spikesPerSecond.toInt()} spikes/s")
                }
                Canvas(Modifier.fillMaxWidth().height(36.dp).clip(WellShape).background(c.well)) {
                    val column = size.width / ConsoleState.HISTORY_FRAMES
                    val first = ConsoleState.HISTORY_FRAMES - frames.size
                    frames.forEachIndexed { index, frame ->
                        val ratio = frame.snnLayers.getOrNull(layerIndex)?.activeRatio ?: return@forEachIndexed
                        drawRect(c.ink.copy(alpha = ratio), Offset((first + index) * column, 0f), Size(column + 0.5f, size.height))
                    }
                }
            }
        }
    }
}

/**
 * A robot as an event camera would see it while it moves to the right: edges that lead brighten, edges that trail darken.
 * An illustration for empty screens, never shown beside robot data.
 */
@Composable
fun EventRobot(modifier: Modifier = Modifier) {
    val c = colors
    val events = remember {
        val outline = listOf(
            Path().apply { addRoundRect(RoundRect(30f, 10f, 70f, 40f, CornerRadius(15f)), Path.Direction.Clockwise) },
            Path().apply { addRoundRect(RoundRect(36f, 18f, 64f, 33f, CornerRadius(7.5f)), Path.Direction.Clockwise) },
            Path().apply { addOval(Rect(41f, 21f, 49f, 29f), Path.Direction.Clockwise) },
            Path().apply { addOval(Rect(52f, 21f, 60f, 29f), Path.Direction.Clockwise) },
            Path().apply { addRoundRect(RoundRect(25f, 20f, 30f, 31f, CornerRadius(2.5f)), Path.Direction.Clockwise) },
            Path().apply { addRoundRect(RoundRect(70f, 20f, 75f, 31f, CornerRadius(2.5f)), Path.Direction.Clockwise) },
            line(50f, 4f, 50f, 10f), line(44f, 45f, 44f, 40f), line(56f, 40f, 56f, 45f), line(30f, 78f, 34f, 72f), line(66f, 72f, 70f, 78f),
            Path().apply { addRoundRect(RoundRect(24f, 45f, 76f, 72f, CornerRadius(10f)), Path.Direction.Clockwise) },
            Path().apply { addRoundRect(RoundRect(37f, 52f, 63f, 65f, CornerRadius(4f)), Path.Direction.Clockwise) },
            Path().apply { addOval(Rect(12f, 74f, 34f, 96f), Path.Direction.Clockwise) }, Path().apply { addOval(Rect(18f, 80f, 28f, 90f), Path.Direction.Clockwise) },
            Path().apply { addOval(Rect(66f, 74f, 88f, 96f), Path.Direction.Clockwise) }, Path().apply { addOval(Rect(72f, 80f, 82f, 90f), Path.Direction.Clockwise) }
        )
        val random = Random(11)
        outline.flatMap { path ->
            val measure = PathMeasure().apply { setPath(path, false) }
            List((measure.length * 7).toInt()) {
                val at = random.nextFloat() * measure.length
                val point = measure.getPosition(at)
                // Contrast changes most where an edge crosses the direction of travel.
                val across = measure.getTangent(at).y
                val lag = random.nextFloat() * random.nextFloat() * 5f
                Triple(point.x - lag, point.y + random.nextFloat() * 0.7f, (0.22f + 0.78f * abs(across)) * (1f - lag / 6f) * if (across >= 0f) 1f else -1f)
            }
        }
    }
    Canvas(modifier.aspectRatio(1f).clearAndSetSemantics {}) {
        val unit = size.minDimension / 100f
        val side = unit * 0.62f
        events.forEach { (x, y, strength) ->
            drawRect((if (strength > 0) c.on else c.off).copy(alpha = abs(strength)), Offset(x * unit, y * unit), Size(side, side))
        }
    }
}

private fun line(x1: Float, y1: Float, x2: Float, y2: Float) = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }

private fun Float.fixedMeters(): String = "${(this * 100).toInt()} centimetres"
