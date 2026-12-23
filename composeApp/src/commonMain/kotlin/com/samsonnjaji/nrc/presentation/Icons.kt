package com.samsonnjaji.nrc.presentation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

private fun icon(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round)
        .build()

val LiveIcon = icon("Live", "M3 12h4l3-7 4 14 3-7h4")
val ConditionsIcon = icon("Conditions", "M7 15a4 4 0 0 1 0-8 5.5 5.5 0 0 1 10.5 1.2A3.5 3.5 0 0 1 17.500 15ZM8 18v2M12 18v3M16 18v2")
val MissionsIcon = icon("Missions", "M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18ZM10 8.500v7l6-3.500Z")
val ExperimentsIcon = icon("Experiments", "M4 20V4M4 20h16M8 16v-4M12 16V8M16 16v-6")
val SettingsIcon = icon("Settings", "M4 7h8M18 7h2M15 4v6M4 17h2M12 17h8M9 14v6")
val ChevronIcon = icon("Choose", "M7 10l5 5 5-5")
val RecordIcon = icon("Record", "M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16ZM12 9.500a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5Z")
val MoreIcon = icon("More", "M4.500 12a.5 .5 0 1 0 1 0a.5 .5 0 1 0-1 0M11.500 12a.5 .5 0 1 0 1 0a.5 .5 0 1 0-1 0M18.500 12a.5 .5 0 1 0 1 0a.5 .5 0 1 0-1 0")
val CheckIcon = icon("Chosen", "M5 12.500l4.500 4.500L19 7.500")

/** A disc moving right, as an event camera sees it: ON events on the leading edge, OFF events behind. */
object NrcLogo : Painter() {
    private val leading = PathParser().parsePathString("M58,24 A30,30 0 0 1 58,84 A40,40 0 0 0 58,24 Z").toPath()
    private val trailing = PathParser().parsePathString("M50,24 A30,30 0 0 0 50,84 A40,40 0 0 1 50,24 Z").toPath()
    override val intrinsicSize = Size(108f, 108f)

    override fun DrawScope.onDraw() = scale(size.minDimension / 72f, Offset.Zero) {
        drawContext.transform.translate(-18f, -18f)
        drawPath(leading, Color(0xFFF5B041))
        drawPath(trailing, Color(0xFF6FA8FF))
    }
}
