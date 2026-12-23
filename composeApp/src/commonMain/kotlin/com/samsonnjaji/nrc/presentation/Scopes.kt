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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.math.cos
import kotlin.math.sin

private val WellShape = RoundedCornerShape(3.dp)

/** Event frame: the newest events at full strength over the fading trail of the frames before it. */
@Composable
fun EventScope(frames: List<RobotTelemetry>, modifier: Modifier = Modifier, aspect: Float = 1.6f) {
    val c = colors
    val latest = frames.lastOrNull()
    val on = latest?.events?.count { it.polarity > 0 } ?: 0
    val off = (latest?.events?.size ?: 0) - on
    Canvas(
        modifier.fillMaxWidth().aspectRatio(aspect).clip(WellShape).background(c.well)
            .semantics { contentDescription = "Event camera: $on brightening and $off darkening events in this frame" }
    ) {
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

/** Range scan around the robot with the direction of travel up, plus the path driven in the last 30 seconds. */
@Composable
fun RangeScope(frames: List<RobotTelemetry>, modifier: Modifier = Modifier) {
    val c = colors
    val latest = frames.lastOrNull()
    val nearest = latest?.lidar?.minOfOrNull { it.distanceMeters }
    val description = "LiDAR scan: " + (nearest?.let { "nearest return ${it.fixedMeters()} away" } ?: "no returns")
    Canvas(
        modifier.fillMaxWidth().aspectRatio(1f).clip(WellShape).background(c.well)
            .semantics { contentDescription = description }
    ) {
        if (latest == null) return@Canvas
        val range = (latest.lidar.maxOfOrNull { it.distanceMeters } ?: 4f).coerceIn(2f, 30f) * 1.05f
        val scale = size.minDimension / 2f / range
        val ringStep = if (range > 12f) 5 else 1
        var ring = ringStep
        while (ring < range) {
            drawCircle(c.line, ring * scale, center, style = Stroke(1.dp.toPx()))
            ring += ringStep
        }

        val outline = Path()
        latest.lidar.forEachIndexed { index, point ->
            // Robot frame: angle zero is ahead and angles grow to the left; ahead is up on screen.
            val at = Offset(
                center.x - sin(point.angleRadians) * point.distanceMeters * scale,
                center.y - cos(point.angleRadians) * point.distanceMeters * scale
            )
            if (index == 0) outline.moveTo(at.x, at.y) else outline.lineTo(at.x, at.y)
            drawCircle(c.ink, 1.8.dp.toPx(), at)
        }
        outline.close()
        drawPath(outline, c.ink.copy(alpha = 0.06f))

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
            drawPath(driven, c.quiet, style = Stroke(1.5.dp.toPx()))
        }

        val body = 9.dp.toPx()
        drawPath(
            Path().apply {
                moveTo(center.x, center.y - body)
                lineTo(center.x + body * 0.7f, center.y + body * 0.8f)
                lineTo(center.x - body * 0.7f, center.y + body * 0.8f)
                close()
            },
            c.ink
        )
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
                    Text(layer.layerName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Quiet("${layer.activeNeurons} of ${layer.neuronCount} active, ${layer.spikesPerSecond.toInt()} spikes/s")
                }
                Canvas(Modifier.fillMaxWidth().height(28.dp).clip(WellShape).background(c.well)) {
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

private fun Float.fixedMeters(): String = "${(this * 100).toInt()} centimetres"
