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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.samsonnjaji.nrc.data.platform.ThemeChoice
import com.samsonnjaji.nrc.resources.Res
import com.samsonnjaji.nrc.resources.ubuntu_sans
import org.jetbrains.compose.resources.Font

/**
 * Orange marks the main action and measured shares. In the event view, orange and blue are the two polarities, always with a legend.
 * Red appears only for a stop, a fault or a critical alert. Everything else is neutral.
 */
@Immutable
data class NrcColors(
    val ground: Color,
    /** Ordinary surfaces: lists, forms and figures. Lit slightly from above. */
    val panelTop: Color,
    val panel: Color,
    /** Controls, one step above a panel. */
    val raised: Color,
    /** The face of an instrument, where sensor data is drawn. */
    val well: Color,
    val line: Color,
    val ink: Color,
    val quiet: Color,
    val accent: Color,
    val onAccent: Color,
    val on: Color,
    val off: Color,
    val stop: Color,
    val onStop: Color,
    /** The stop red, adjusted so it stays readable as text on a panel. */
    val fault: Color
)

private val Dark = NrcColors(
    ground = Color(0xFF0B0E12), panelTop = Color(0xFF1B232C), panel = Color(0xFF111820), raised = Color(0xFF2A3038), well = Color(0xFF0A1219),
    line = Color(0xFF29313A), ink = Color(0xFFF4F6F8), quiet = Color(0xFF9DA8B4), accent = Color(0xFFFF8A1F), onAccent = Color(0xFF1A0E02),
    on = Color(0xFFFF9A3D), off = Color(0xFF6FA8FF), stop = Color(0xFFD4352B), onStop = Color(0xFFFFFFFF), fault = Color(0xFFFF8C84)
)

/** The wells are the mid grey that event frames are conventionally drawn on. */
private val Light = NrcColors(
    ground = Color(0xFFEDF0F3), panelTop = Color(0xFFFFFFFF), panel = Color(0xFFFFFFFF), raised = Color(0xFFE3E8EC), well = Color(0xFFD9DFE5),
    line = Color(0xFFCFD6DD), ink = Color(0xFF12161B), quiet = Color(0xFF4F5966), accent = Color(0xFFEC6A00), onAccent = Color(0xFF1A0E02),
    on = Color(0xFF944800), off = Color(0xFF1A55C4), stop = Color(0xFFB3211A), onStop = Color(0xFFFFFFFF), fault = Color(0xFFB3211A)
)

private val LocalNrcColors = staticCompositionLocalOf { Dark }

val colors: NrcColors @Composable get() = LocalNrcColors.current

val PanelShape = RoundedCornerShape(22.dp)
val ControlShape = RoundedCornerShape(14.dp)

/** Equal-width figures keep live numbers from shifting. */
val Figures = TextStyle(fontFeatureSettings = "tnum")

/** Ubuntu Sans, bundled so NRC looks the same on every system. Its licence ships in composeResources/files. */
@Composable
private fun nrcType(): Typography {
    val family = FontFamily(
        listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map { Font(Res.font.ubuntu_sans, it) }
    )
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: Float = 0f) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp)
    return Typography(
        headlineLarge = style(46, 52, FontWeight.Light, -0.8f),
        headlineMedium = style(34, 40, FontWeight.Light, -0.4f),
        headlineSmall = style(26, 32, FontWeight.Normal, -0.2f),
        titleLarge = style(22, 28, FontWeight.Normal, -0.1f),
        titleMedium = style(17, 24, FontWeight.Medium),
        titleSmall = style(15, 20, FontWeight.Medium),
        bodyLarge = style(16, 24),
        bodyMedium = style(15, 22),
        bodySmall = style(13, 18),
        labelLarge = style(15, 20, FontWeight.SemiBold),
        labelMedium = style(13, 18, FontWeight.Medium),
        labelSmall = style(11, 16, FontWeight.Medium)
    )
}

@Composable
fun NrcTheme(choice: ThemeChoice, onShown: (dark: Boolean) -> Unit = {}, content: @Composable () -> Unit) {
    val dark = when (choice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
    }
    LaunchedEffect(dark) { onShown(dark) }
    val c = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        // Text buttons use this color, so it must be readable as text. The accent is not in the light theme.
        primary = c.on, onPrimary = c.ground, primaryContainer = c.raised, onPrimaryContainer = c.ink,
        secondary = c.quiet, onSecondary = c.ground, secondaryContainer = c.raised, onSecondaryContainer = c.ink,
        background = c.ground, onBackground = c.ink, surface = c.ground, onSurface = c.ink,
        surfaceVariant = c.panel, onSurfaceVariant = c.quiet, surfaceContainer = c.panel, surfaceContainerHigh = c.panel,
        surfaceContainerHighest = c.raised, outline = c.quiet, outlineVariant = c.line,
        error = c.fault, onError = c.ground, inverseSurface = c.ink, inverseOnSurface = c.ground, inversePrimary = c.ground
    )
    CompositionLocalProvider(LocalNrcColors provides c) {
        MaterialTheme(
            colorScheme = scheme,
            typography = nrcType(),
            shapes = Shapes(
                extraSmall = ControlShape, small = ControlShape, medium = PanelShape, large = PanelShape, extraLarge = PanelShape
            ),
            content = content
        )
    }
}
