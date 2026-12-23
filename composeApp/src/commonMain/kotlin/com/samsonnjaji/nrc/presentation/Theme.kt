package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.samsonnjaji.nrc.data.platform.ThemeChoice

/**
 * The two hues are the two polarities of an event camera and appear only in data.
 * Red appears only for a stop, a fault or a critical alert. Everything else is neutral.
 */
@Immutable
data class NrcColors(
    val ground: Color,
    val panel: Color,
    val well: Color,
    val line: Color,
    val ink: Color,
    val quiet: Color,
    val on: Color,
    val off: Color,
    val stop: Color,
    val onStop: Color,
    /** The stop red, adjusted so it stays readable as text on a panel. */
    val fault: Color
)

private val Dark = NrcColors(
    ground = Color(0xFF1B1F24), panel = Color(0xFF252A31), well = Color(0xFF14171B), line = Color(0xFF3A414B),
    ink = Color(0xFFECEFF2), quiet = Color(0xFFA6B0BB), on = Color(0xFFF5B041), off = Color(0xFF6FA8FF),
    stop = Color(0xFFD4352B), onStop = Color(0xFFFFFFFF), fault = Color(0xFFFF8C84)
)

/** The wells are the mid grey that event frames are conventionally drawn on. */
private val Light = NrcColors(
    ground = Color(0xFFE3E6E9), panel = Color(0xFFF8F9FA), well = Color(0xFFD5DADF), line = Color(0xFFBFC6CD),
    ink = Color(0xFF1A1E23), quiet = Color(0xFF505A65), on = Color(0xFF9A4B00), off = Color(0xFF1A55C4),
    stop = Color(0xFFB3211A), onStop = Color(0xFFFFFFFF), fault = Color(0xFFB3211A)
)

private val LocalNrcColors = staticCompositionLocalOf { Dark }

val colors: NrcColors @Composable get() = LocalNrcColors.current

/** Equal-width figures keep live numbers from shifting. */
val Figures = TextStyle(fontFeatureSettings = "tnum")

private val NrcType = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 14.sp, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontSize = 12.sp, letterSpacing = 0.sp)
    )
}

@Composable
fun NrcTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = when (choice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
    }
    val c = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.ink, onPrimary = c.ground, primaryContainer = c.line, onPrimaryContainer = c.ink,
        secondary = c.quiet, onSecondary = c.ground, secondaryContainer = c.line, onSecondaryContainer = c.ink,
        background = c.ground, onBackground = c.ink, surface = c.ground, onSurface = c.ink,
        surfaceVariant = c.panel, onSurfaceVariant = c.quiet, surfaceContainer = c.panel, surfaceContainerHigh = c.panel,
        surfaceContainerHighest = c.line, outline = c.quiet, outlineVariant = c.line,
        error = c.fault, onError = c.ground, inverseSurface = c.ink, inverseOnSurface = c.ground, inversePrimary = c.ground
    )
    CompositionLocalProvider(LocalNrcColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            typography = NrcType,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(6.dp),
                medium = RoundedCornerShape(6.dp), large = RoundedCornerShape(8.dp)
            ),
            content = content
        )
    }
}
