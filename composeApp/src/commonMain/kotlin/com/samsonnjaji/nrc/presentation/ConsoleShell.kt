package com.samsonnjaji.nrc.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.Player
import com.samsonnjaji.nrc.app.formatDuration
import com.samsonnjaji.nrc.domain.mission.FieldMark
import com.samsonnjaji.nrc.domain.mission.MistakeKind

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
                    StatusBar(state, console, screen, wide) { screen = Screen.SETTINGS }
                    state.player?.let { ReplayBar(it, state.twoEyes, console, wide) }
                    if (state.player == null && screen == Screen.LIVE) state.recording?.let {
                        BarSurface(wide) { FieldTest(it.marks, it.marks.isNotEmpty(), state.twoEyes, console, "Watch the robot. Tap when it gets something wrong.") }
                    }
                    // Each screen keeps its own scroll position from the top.
                    key(screen) {
                        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
                            val side = if (wide) 32.dp else 16.dp
                            Column(
                                Modifier.fillMaxWidth().widthIn(max = 1480.dp)
                                    .padding(start = side, end = side, top = 8.dp, bottom = if (wide) 32.dp else 120.dp),
                                verticalArrangement = Arrangement.spacedBy(PanelGap)
                            ) {
                                when (screen) {
                                    Screen.LIVE -> LiveScreen(state, console, wide) { screen = Screen.SETTINGS }
                                    Screen.CONDITIONS -> ConditionsScreen(state, console, wide) { screen = Screen.MISSIONS }
                                    Screen.MISSIONS -> MissionsScreen(state, console, wide) { screen = Screen.LIVE }
                                    Screen.EXPERIMENTS -> ExperimentsScreen(state, console, wide) { screen = Screen.SETTINGS }
                                    Screen.SETTINGS -> SettingsScreen(state, console, wide)
                                }
                            }
                        }
                    }
                }
            }
            if (!wide) FloatingBar(state, console, screen, Modifier.align(Alignment.BottomCenter)) { screen = it }
            state.invite?.let { invite ->
                val robot = invite.settings.robotId.ifEmpty { "this robot" }
                AlertDialog(
                    onDismissRequest = { console.answerInvite(false) },
                    title = { Text("Connect to $robot?") },
                    text = { Text("NRC will show live data from the robot at ${invite.address}. Continue only if you scanned the code on your own robot.") },
                    confirmButton = { PrimaryButton("Connect", { console.answerInvite(true); screen = Screen.LIVE }) },
                    dismissButton = { TextButton({ console.answerInvite(false) }) { Text("Cancel") } }
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 8.dp else 96.dp))
        }
    }
}

@Composable
private fun SideNavigation(selected: Screen, onSelect: (Screen) -> Unit) {
    Column(Modifier.width(224.dp).fillMaxHeight().background(colors.panel).padding(16.dp)) {
        Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(NrcLogo, null, Modifier.size(34.dp))
            Text("NRC", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.headlineSmall)
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Screen.entries.forEach { item ->
                val active = item == selected
                val fill by animateColorAsState(if (active) colors.raised else colors.raised.copy(alpha = 0f))
                val ink = if (active) colors.ink else colors.quiet
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(ControlShape).background(fill)
                        .selectable(active, role = Role.Tab) { onSelect(item) }.padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(item.icon, null, Modifier.size(20.dp), tint = ink)
                    Text(item.label, color = ink, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Navigation and the one main action, floating over the content of a narrow screen. Settings are in the bar at the top. */
@Composable
private fun FloatingBar(state: ConsoleState, console: NrcConsole, selected: Screen, modifier: Modifier, onSelect: (Screen) -> Unit) {
    Box(
        modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(colors.ground.copy(alpha = 0f), colors.ground))).padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 12.dp),
        Alignment.Center
    ) {
        Row(
            Modifier.widthIn(max = 440.dp).clip(CircleShape).background(colors.panelTop).border(1.dp, colors.line, CircleShape).padding(6.dp),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically
        ) {
            Row(Modifier.selectableGroup(), Arrangement.spacedBy(4.dp)) {
                (Screen.entries - Screen.SETTINGS).forEach { item ->
                    val active = item == selected
                    val fill by animateColorAsState(if (active) colors.ink else colors.raised)
                    Box(
                        Modifier.size(50.dp).clip(CircleShape).background(fill).selectable(active, role = Role.Tab) { onSelect(item) },
                        Alignment.Center
                    ) { Icon(item.icon, item.label, Modifier.size(22.dp), tint = if (active) colors.ground else colors.ink) }
                }
            }
            val recording = state.recording
            Button(
                if (recording != null) console::stopRecording else console::startRecording, Modifier.weight(1f).height(50.dp),
                enabled = recording != null || state.liveFrames.isNotEmpty(),
                shape = CircleShape, contentPadding = PaddingValues(horizontal = 10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent, contentColor = colors.onAccent, disabledContainerColor = colors.raised, disabledContentColor = colors.quiet
                )
            ) {
                if (recording == null) Icon(RecordIcon, null, Modifier.padding(end = 6.dp).size(18.dp))
                Text(if (recording == null) "Record" else "Stop ${formatDuration(recording.durationMs)}", maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Always on screen: which robot this is and whether the data is live. */
@Composable
private fun StatusBar(state: ConsoleState, console: NrcConsole, screen: Screen, wide: Boolean, openSettings: () -> Unit) {
    val robot = state.settings.robotId.ifEmpty { "No robot chosen" }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (wide) 32.dp else 16.dp, vertical = if (wide) 18.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (wide || screen == Screen.LIVE) robot else screen.label, Modifier.semantics { heading() },
                style = if (wide) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            LinkLine(state)
        }
        if (wide) {
            val recording = state.recording
            if (recording != null) PrimaryButton("Stop ${formatDuration(recording.durationMs)}", console::stopRecording)
            else if (state.liveFrames.isNotEmpty()) PrimaryButton("Record", console::startRecording)
        } else {
            val active = screen == Screen.SETTINGS
            IconButton(openSettings, Modifier.size(48.dp).clip(CircleShape).background(if (active) colors.ink else colors.raised)) {
                Icon(SettingsIcon, "Settings", Modifier.size(22.dp), tint = if (active) colors.ground else colors.ink)
            }
        }
    }
}

@Composable
private fun LinkLine(state: ConsoleState) {
    val (text, fault) = when (state.link) {
        LinkStatus.NOT_SET_UP -> "No server connected" to (state.linkError != null)
        LinkStatus.NO_ROBOT -> "Choose which robot to watch" to false
        LinkStatus.CONNECTING -> "Connecting" to false
        LinkStatus.WAITING -> "Connected, waiting for telemetry" to false
        LinkStatus.LIVE -> "Live, read-only" to false
        LinkStatus.STALE -> "No new telemetry, showing the last frame" to true
        LinkStatus.OFFLINE -> "Offline, reconnecting" to true
    }
    Row(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        val solid = state.link == LinkStatus.LIVE || fault
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (fault) colors.fault else if (solid) colors.ink else colors.quiet.copy(alpha = 0.5f)))
        Text(
            text, color = if (fault) colors.fault else colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ReplayBar(player: Player, twoEyes: Boolean, console: NrcConsole, wide: Boolean) {
    BarSurface(wide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Replaying ${player.mission.header.name}", Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            TextButton(console::closePlayer) { Text("Back to live") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton(if (player.playing) "Pause" else "Play", console::togglePlay)
            NrcSlider(
                player.positionMs.toFloat(), { console.seek(it.toLong()) }, "Replay position",
                Modifier.weight(1f), 0f..player.durationMs.coerceAtLeast(1).toFloat()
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
        val marks = player.mission.header.marks.orEmpty()
        FieldTest(marks, marks.any { it.offsetMs <= player.positionMs }, twoEyes, console, "Tap when the robot got something wrong.")
    }
}

@Composable
private fun BarSurface(wide: Boolean, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.padding(start = if (wide) 32.dp else 16.dp, end = if (wide) 32.dp else 16.dp, bottom = 12.dp).fillMaxWidth()
        .clip(PanelShape).background(colors.raised).padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
    content = content
)

/** Two large targets, usable without looking away from the robot for long. */
@Composable
private fun FieldTest(marks: List<FieldMark>, canUndo: Boolean, twoEyes: Boolean, console: NrcConsole, hint: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val missed = marks.count { it.kind == MistakeKind.MISSED }
        Text(
            if (marks.isEmpty()) hint else "$missed missed, ${mistakeCount(marks.size - missed, "false alarm")}",
            Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium.merge(Figures)
        )
        if (canUndo) TextButton(console::undoMark) { Text("Undo") }
    }
    if (twoEyes) Quiet("Normal camera", Modifier.padding(bottom = 6.dp))
    MistakeButtons { console.markMistake(it) }
    if (twoEyes) {
        Quiet("Event camera", Modifier.padding(top = 10.dp, bottom = 6.dp))
        MistakeButtons { console.markMistake(it, eventCamera = true) }
    }
}

@Composable
private fun MistakeButtons(mark: (MistakeKind) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.spacedBy(10.dp)) {
        MistakeKind.entries.forEach { kind ->
            Button(
                { mark(kind) }, Modifier.weight(1f).heightIn(min = 56.dp), shape = ControlShape, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.panelTop, contentColor = colors.ink)
            ) { Text(kind.displayName, textAlign = TextAlign.Center) }
        }
    }
}

internal fun mistakeCount(count: Int, one: String): String = if (count == 1) "1 $one" else "$count ${one}s"

private val REPLAY_SPEEDS = listOf(1f, 2f, 4f, 0.5f)
