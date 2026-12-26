package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

val PanelGap = 16.dp

/** A surface. With [instrument] it is the face that sensor data is drawn on. */
@Composable
fun Panel(
    title: String?, modifier: Modifier = Modifier, aside: String? = null, instrument: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier.fillMaxWidth().clip(PanelShape).background(if (instrument) SolidColor(colors.well) else Brush.verticalGradient(listOf(colors.panelTop, colors.panel)))
            .border(1.dp, colors.line, PanelShape).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (aside != null) Quiet(aside)
            }
        }
        content()
    }
}

/** What a screen is for and the actions that apply to all of it. On a narrow screen the bar above already names it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageTitle(title: String, explanation: String, wide: Boolean, actions: (@Composable () -> Unit)? = null) {
    FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(16.dp), itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (wide) Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Text(explanation, color = colors.quiet, style = MaterialTheme.typography.bodyMedium)
        }
        if (actions != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
    }
}

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = colors.quiet, style = MaterialTheme.typography.bodySmall.merge(Figures))

@Composable
fun Problem(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = colors.fault, style = MaterialTheme.typography.bodyMedium)

/** One measured value. A null [value] was not reported, which is never the same as zero. */
class Metric(
    val label: String, val value: String?, val unit: String = "", val history: List<Float> = emptyList(), val floor: Float? = 0f,
    /** Set only for a value with a true maximum, which is then drawn as a ring. */
    val share: Float? = null
)

/** Measured values as large figures in a ruled grid, each over its recent history. */
@Composable
fun MetricGrid(metrics: List<Metric>, columns: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        metrics.chunked(columns).forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = colors.line)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { MetricCell(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The few values to read at a glance, each on its own tile. */
@Composable
fun MetricTiles(metrics: List<Metric>) {
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.forEach { metric ->
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(ControlShape).background(Brush.verticalGradient(listOf(colors.panelTop, colors.panel)))
                    .border(1.dp, colors.line, ControlShape).padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics(mergeDescendants = true) { if (metric.value == null) stateDescription = NOT_REPORTED }
            ) {
                Figure(metric)
                Text(metric.label, color = colors.quiet, maxLines = 1, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Screen readers get the value; the trace and the ring are visual only. */
@Composable
private fun MetricCell(metric: Metric, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(metric.label, color = colors.quiet, maxLines = 2, style = MaterialTheme.typography.labelMedium)
        if (metric.value == null) {
            Box(Modifier.heightIn(min = 30.dp), Alignment.CenterStart) {
                Text(NOT_REPORTED, color = colors.quiet, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
            }
            return@Column
        }
        if (metric.share != null) {
            Ring(metric.share, Modifier.padding(top = 4.dp).size(64.dp)) {
                Text(metric.value + metric.unit, maxLines = 1, softWrap = false, style = MaterialTheme.typography.titleSmall.merge(Figures))
            }
            return@Column
        }
        Figure(metric)
        if (metric.history.size > 1) Trace(metric.history, metric.floor, Modifier.fillMaxWidth().height(30.dp).padding(top = 6.dp))
    }
}

/** The value with its unit in small type; with very large text the unit moves to its own line. One text, so that a tile knows how tall it gets. */
@Composable
private fun Figure(metric: Metric) {
    val unit = MaterialTheme.typography.bodySmall.merge(Figures).toSpanStyle().copy(color = colors.quiet)
    val text = buildAnnotatedString {
        append(metric.value ?: "\u2013")
        if (metric.value != null && metric.unit.isNotEmpty()) withStyle(unit) { append(" " + metric.unit.replace("/", "/$WORD_JOINER")) }
    }
    Text(text, style = MaterialTheme.typography.headlineSmall.merge(Figures))
}

/** A share of a true maximum as an open dial. */
@Composable
fun Ring(share: Float, modifier: Modifier, content: @Composable () -> Unit) {
    val track = colors.quiet.copy(alpha = 0.28f)
    val ink = colors.ink
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.matchParentSize().clearAndSetSemantics {}) {
            val width = 3.5.dp.toPx()
            val inset = Offset(width / 2, width / 2)
            val face = Size(size.width - width, size.height - width)
            drawArc(track, 135f, 270f, false, inset, face, style = Stroke(width, cap = StrokeCap.Round))
            if (share > 0f) drawArc(ink, 135f, 270f * share.coerceAtMost(1f), false, inset, face, style = Stroke(width, cap = StrokeCap.Round))
        }
        content()
    }
}

const val NOT_REPORTED = "Not reported"

/** Keeps a unit such as m/s on one line. */
private const val WORD_JOINER = "\u2060"

/** A label and its value on one ruled line. */
@Composable
fun Reading(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), color = colors.quiet, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium.merge(Figures), textAlign = TextAlign.End)
    }
}

@Composable
private fun Trace(values: List<Float>, floor: Float?, modifier: Modifier) {
    val stroke = colors.ink.copy(alpha = 0.8f)
    Canvas(modifier.clearAndSetSemantics {}) {
        val low = minOf(floor ?: values.min(), values.min())
        val span = values.max() - low
        val path = Path()
        values.forEachIndexed { index, value ->
            val x = size.width * index / (values.size - 1)
            // Kept off the edges; a value that never changes runs through the middle.
            val level = if (span > 0f) (value - low) / span else 0.5f
            val y = size.height * (0.92f - 0.84f * level)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, stroke, style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))
        path.lineTo(size.width, size.height)
        path.lineTo(0f, size.height)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(stroke.copy(alpha = 0.32f), Color.Transparent)))
    }
}

@Composable
private fun NrcButton(text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, fill: Color, ink: Color, icon: ImageVector? = null) =
    Button(
        onClick, modifier.heightIn(min = 44.dp), enabled, shape = ControlShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = fill, contentColor = ink, disabledContainerColor = colors.quiet.copy(alpha = 0.14f), disabledContentColor = colors.quiet.copy(alpha = 0.7f)
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Text(text, maxLines = 1, softWrap = false)
        if (icon != null) Icon(icon, null, Modifier.padding(start = 6.dp).size(18.dp))
    }

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    NrcButton(text, onClick, modifier, enabled, colors.accent, colors.onAccent)

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) =
    NrcButton(text, onClick, modifier, enabled, colors.raised, colors.ink, icon)

@Composable
fun StopButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    NrcButton(text, onClick, modifier, true, colors.stop, colors.onStop)

/** One choice out of a few, side by side. */
@Composable
fun <T> SegmentedChoice(options: List<T>, selected: T, onSelect: (T) -> Unit, title: (T) -> String) {
    Row(Modifier.clip(ControlShape).background(colors.raised).padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val chosen = option == selected
            Box(
                Modifier.heightIn(min = 44.dp).clip(ControlShape).background(if (chosen) colors.ink else Color.Transparent)
                    .selectable(chosen, role = Role.RadioButton) { onSelect(option) }.padding(horizontal = 12.dp),
                Alignment.Center
            ) { Text(title(option), color = if (chosen) colors.ground else colors.ink, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NrcSlider(value: Float, onChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f) {
    val tint = SliderDefaults.colors(thumbColor = colors.ink, activeTrackColor = colors.accent, inactiveTrackColor = colors.quiet.copy(alpha = 0.35f))
    Slider(
        value, onChange, modifier.semantics { contentDescription = label }, valueRange = range, colors = tint,
        thumb = { Box(Modifier.size(20.dp).clip(CircleShape).background(colors.ink)) },
        track = { SliderDefaults.Track(it, Modifier.height(4.dp), colors = tint, drawStopIndicator = null, thumbTrackGapSize = 0.dp) }
    )
}

/** A share of a whole as a row of lit segments, so that values in one column can be compared by length. */
@Composable
fun ShareBar(fraction: Float, modifier: Modifier = Modifier) {
    val lit = colors.accent
    val unlit = colors.quiet.copy(alpha = 0.28f)
    Canvas(modifier.height(18.dp).clearAndSetSemantics {}) {
        val pitch = 9.dp.toPx()
        val count = (size.width / pitch).toInt().coerceIn(5, 50)
        val step = size.width / count
        val bar = Size(step * 0.62f, size.height)
        val filled = (fraction.coerceIn(0f, 1f) * count).roundToInt()
        repeat(count) { drawRoundRect(if (it < filled) lit else unlit, Offset(it * step, 0f), bar, CornerRadius(bar.width / 2)) }
    }
}
