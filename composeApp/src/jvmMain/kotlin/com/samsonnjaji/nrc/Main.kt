package com.samsonnjaji.nrc

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.samsonnjaji.nrc.presentation.NrcLogo
import java.awt.Dimension

fun main() {
    val platform = DesktopPlatform()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "NRC",
            icon = NrcLogo,
            state = rememberWindowState(size = DpSize(1360.dp, 880.dp))
        ) {
            window.minimumSize = Dimension(380, 560)
            App(platform)
        }
    }
}
