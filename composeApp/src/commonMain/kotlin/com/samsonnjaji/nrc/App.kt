package com.samsonnjaji.nrc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import com.samsonnjaji.nrc.presentation.ConsoleShell
import com.samsonnjaji.nrc.presentation.NrcTheme

@Composable
fun App(platform: NrcPlatform) {
    val scope = rememberCoroutineScope()
    val console = remember { NrcConsole(scope, platform) }
    LaunchedEffect(console) { console.start() }
    val state by console.state.collectAsState()
    NrcTheme(state.settings.theme, platform::onThemeShown) { ConsoleShell(state, console) }
}
