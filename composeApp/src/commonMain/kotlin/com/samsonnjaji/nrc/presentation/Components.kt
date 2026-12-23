package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

val PanelGap = 12.dp

@Composable
fun Panel(title: String?, modifier: Modifier = Modifier, aside: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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

@Composable
fun PageTitle(title: String, explanation: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(explanation, Modifier.widthIn(max = 640.dp), color = colors.quiet, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = colors.quiet, style = MaterialTheme.typography.bodySmall.merge(Figures))

@Composable
fun Problem(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = colors.fault, style = MaterialTheme.typography.bodyMedium)

/** One measured value with its recent history. Screen readers get the value; the trace is visual only. */
@Composable
fun Reading(label: String, value: String, history: List<Float> = emptyList(), floor: Float? = 0f) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), color = colors.quiet, style = MaterialTheme.typography.bodyMedium)
        if (history.size > 1) Trace(history, floor, Modifier.weight(1.1f).height(26.dp))
        Text(
            value, Modifier.widthIn(min = 76.dp), style = MaterialTheme.typography.bodyLarge.merge(Figures),
            textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1
        )
    }
}

@Composable
private fun Trace(values: List<Float>, floor: Float?, modifier: Modifier) {
    val stroke = colors.quiet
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
        drawPath(path, stroke, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    Button(onClick, modifier.heightIn(min = 44.dp), enabled, shape = RoundedCornerShape(6.dp)) { Text(text, maxLines = 1) }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    OutlinedButton(
        onClick, modifier.heightIn(min = 44.dp), enabled, shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink)
    ) { Text(text, maxLines = 1) }

@Composable
fun StopButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Button(
        onClick, modifier.heightIn(min = 44.dp), shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = colors.stop, contentColor = colors.onStop)
    ) { Text(text, maxLines = 1) }

/** A single choice laid out as a list of labelled rows. */
@Composable
fun <T> ChoiceList(options: List<T>, selected: T, onSelect: (T) -> Unit, title: (T) -> String, detail: (T) -> String?) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val isSelected = option == selected
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (isSelected) colors.ink else Color.Transparent)
                    .selectable(isSelected, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center
            ) {
                val ink = if (isSelected) colors.ground else colors.ink
                Text(title(option), color = ink, style = MaterialTheme.typography.bodyLarge)
                detail(option)?.let {
                    Text(it, color = if (isSelected) ink.copy(alpha = 0.8f) else colors.quiet, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** A share of a whole, drawn on a track so that values in one column can be compared by length. */
@Composable
fun ShareBar(fraction: Float, modifier: Modifier = Modifier, color: Color = colors.ink) {
    val track = colors.line
    Canvas(modifier.height(6.dp).clearAndSetSemantics {}) {
        drawLine(track, Offset(0f, center.y), Offset(size.width, center.y), size.height)
        drawLine(color, Offset(0f, center.y), Offset(size.width * fraction.coerceIn(0f, 1f), center.y), size.height)
    }
}
