package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.Player
import com.samsonnjaji.nrc.app.formatDuration

enum class Screen(val label: String, val icon: ImageVector) {
    LIVE("Live", LiveIcon),
    CONDITIONS("Conditions", ConditionsIcon),
    MISSIONS("Missions", MissionsIcon),
    EXPERIMENTS("Experiments", ExperimentsIcon),
    SETTINGS("Settings", SettingsIcon)
}

@Composable
fun ConsoleShell(state: ConsoleState, console: NrcConsole, startScreen: Screen = Screen.LIVE) {
    var screen by rememberSaveable { mutableStateOf(startScreen) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        snackbar.showSnackbar(notice)
        console.clearNotice()
    }

    Surface(Modifier.fillMaxSize(), color = colors.ground, contentColor = colors.ink) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth >= 840.dp
            Row(Modifier.fillMaxSize()) {
                if (wide) SideNavigation(screen) { screen = it }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    StatusBar(state, console, wide)
                    state.player?.let { ReplayBar(it, console, wide) }
                    // Each screen keeps its own scroll position from the top.
                    key(screen) {
                        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
                            Column(
                                Modifier.fillMaxWidth().widthIn(max = 1480.dp).padding(horizontal = if (wide) 24.dp else 12.dp, vertical = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(PanelGap)
                            ) {
                                when (screen) {
                                    Screen.LIVE -> LiveScreen(state, console) { screen = Screen.SETTINGS }
                                    Screen.CONDITIONS -> ConditionsScreen(state, console)
                                    Screen.MISSIONS -> MissionsScreen(state, console) { screen = Screen.LIVE }
                                    Screen.EXPERIMENTS -> ExperimentsScreen(state, console) { screen = Screen.SETTINGS }
                                    Screen.SETTINGS -> SettingsScreen(state, console)
                                }
                            }
                        }
                    }
                    if (!wide) BottomNavigation(screen) { screen = it }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 8.dp else 72.dp))
        }
    }
}

@Composable
private fun SideNavigation(selected: Screen, onSelect: (Screen) -> Unit) {
    Column(
        Modifier.width(196.dp).fillMaxHeight().background(colors.panel).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(Modifier.padding(start = 6.dp, top = 6.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(NrcLogo, null, Modifier.size(32.dp))
            Text("NRC", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Screen.entries.forEach { item ->
                val active = item == selected
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (active) colors.ink else Color.Transparent)
                        .selectable(active, role = Role.Tab) { onSelect(item) }.padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    val ink = if (active) colors.ground else colors.ink
                    Icon(item.icon, null, Modifier.size(20.dp), tint = ink)
                    Text(item.label, color = ink, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun BottomNavigation(selected: Screen, onSelect: (Screen) -> Unit) {
    Row(Modifier.fillMaxWidth().background(colors.panel).selectableGroup()) {
        Screen.entries.forEach { item ->
            val active = item == selected
            Column(
                Modifier.weight(1f).heightIn(min = 60.dp).selectable(active, role = Role.Tab) { onSelect(item) }.padding(top = 8.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (active) colors.ink else Color.Transparent).padding(horizontal = 14.dp, vertical = 3.dp)) {
                    Icon(item.icon, null, Modifier.size(20.dp), tint = if (active) colors.ground else colors.quiet)
                }
                Text(
                    item.label, color = if (active) colors.ink else colors.quiet, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Visible, style = MaterialTheme.typography.labelMedium.copy(fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp))
                )
            }
        }
    }
}

/** Always on screen: which robot this is, whether the data is live, and the stop. */
@Composable
private fun StatusBar(state: ConsoleState, console: NrcConsole, wide: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (wide) 24.dp else 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (state.simulatorControls) "Simulated robot" else state.settings.robotId,
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            LinkLine(state)
        }
        val recording = state.recording
        if (recording == null) {
            SecondaryButton("Record", console::startRecording, enabled = state.liveFrames.isNotEmpty())
        } else {
            SecondaryButton("Stop ${formatDuration(recording.durationMs)}", console::stopRecording)
        }
        if (state.simulatorControls) {
            if (state.liveFrames.lastOrNull()?.emergencyStop == true) {
                SecondaryButton("Reset stop", console::resetEmergencyStop)
            } else {
                StopButton(if (wide) "Emergency stop" else "E-stop", console::emergencyStop, Modifier.semantics { contentDescription = "Emergency stop" })
            }
        }
    }
}

@Composable
private fun LinkLine(state: ConsoleState) {
    val (text, fault) = when (state.link) {
        LinkStatus.SIMULATOR -> "No hardware connected" to false
        LinkStatus.CONNECTING -> "Connecting" to false
        LinkStatus.WAITING -> "Connected, waiting for telemetry" to false
        LinkStatus.LIVE -> (if (state.settings.mode == com.samsonnjaji.nrc.data.platform.ConnectionMode.RELAY) "Live relay of simulated data" else "Live, read-only") to false
        LinkStatus.STALE -> "No new telemetry, showing the last frame" to true
        LinkStatus.OFFLINE -> "Offline, reconnecting" to true
    }
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        val solid = state.link == LinkStatus.LIVE || state.link == LinkStatus.SIMULATOR || fault
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (fault) colors.fault else if (solid) colors.ink else colors.line))
        Text(
            text, color = if (fault) colors.fault else colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ReplayBar(player: Player, console: NrcConsole, wide: Boolean) {
    Column(Modifier.fillMaxWidth().background(colors.line).padding(horizontal = if (wide) 24.dp else 12.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Replaying ${player.mission.header.name}", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            TextButton(console::closePlayer) { Text("Back to live") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton(if (player.playing) "Pause" else "Play", console::togglePlay)
            Slider(
                value = player.positionMs.toFloat(),
                onValueChange = { console.seek(it.toLong()) },
                valueRange = 0f..player.durationMs.coerceAtLeast(1).toFloat(),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Replay position" }
            )
            Text(
                "${formatDuration(player.positionMs)} / ${formatDuration(player.durationMs)}",
                style = MaterialTheme.typography.bodyMedium.merge(Figures), maxLines = 1
            )
            val next = REPLAY_SPEEDS[(REPLAY_SPEEDS.indexOf(player.speed) + 1) % REPLAY_SPEEDS.size]
            TextButton(
                { console.setReplaySpeed(next) },
                Modifier.semantics { contentDescription = "Replay speed ${player.speed} times. Change to $next times" }
            ) { Text(player.speed.toString().removeSuffix(".0") + "×") }
        }
    }
}

private val REPLAY_SPEEDS = listOf(1f, 2f, 4f, 0.5f)
