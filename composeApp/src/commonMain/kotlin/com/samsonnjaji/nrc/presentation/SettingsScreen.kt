package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.data.platform.ThemeChoice

const val APP_VERSION = "1.4.0"

@Composable
fun SettingsScreen(state: ConsoleState, console: NrcConsole, wide: Boolean) {
    var draft by remember(state.settings) { mutableStateOf(state.settings) }
    val problem = console.problemWith(draft)

    PageTitle("Settings", "Choose where NRC gets its telemetry from.", wide)
    Section("Nearby robots", "Watch a robot on the same Wi-Fi. It needs no server and no internet.", wide) {
        NearbyRobots(state, console)
        state.settings.server?.let { SecondaryButton("Return to ${it.serverUrl.substringAfter("://")}", console::returnToServer) }
    }
    Section("Server", "Watch a robot from anywhere. The access token is the password of your NRC server, and it stays on this device.", wide) {
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("Server address", draft.serverUrl, KeyboardType.Uri, example = "https://nrc.example.org") { draft = draft.copy(serverUrl = it.trim()) }
            Field("Access token (optional)", draft.accessToken, KeyboardType.Password, secret = true) {
                draft = draft.copy(accessToken = it.trim())
            }
            Field("Robot ID (optional)", draft.robotId, KeyboardType.Ascii) { draft = draft.copy(robotId = it.trim()) }
        }
        if (problem != null && draft.serverUrl.isNotEmpty()) Problem(problem)
        PrimaryButton("Save and connect", {
            // Another address replaces the server that a nearby robot had set aside.
            console.applySettings(if (draft.serverUrl == state.settings.serverUrl) draft else draft.copy(server = null, certificate = ""))
        }, enabled = problem == null && draft != state.settings)
    }

    if (state.link != LinkStatus.NOT_SET_UP) {
        Section("Robots", "Choose which robot to watch. The list shows every robot this server has heard from since it started.", wide) {
            state.linkError?.let { Problem(it) }
            RobotList(state, console)
            if (state.link != LinkStatus.NO_ROBOT) {
                HorizontalDivider(color = colors.line)
                Text("Frames from ${state.settings.robotId}", style = MaterialTheme.typography.titleSmall)
                MetricGrid(
                    listOf(
                        Metric("Received", state.stats.accepted.toString()),
                        Metric("Missed", state.stats.missed.toString()),
                        Metric("Rejected", state.stats.rejected.toString())
                    ),
                    3
                )
            }
        }
    }

    if (console.canAlertInBackground) {
        Section("Phone alerts", "Get a notification for a low battery, an emergency stop or a lost connection while you use other apps.", wide) {
            Row(
                Modifier.fillMaxWidth().widthIn(max = 560.dp).toggleable(state.settings.alertInBackground, role = Role.Switch, onValueChange = console::alertInBackground),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically
            ) {
                Text("Alert me when NRC is not on screen", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Switch(state.settings.alertInBackground, null, colors = SwitchDefaults.colors(checkedTrackColor = colors.accent, checkedThumbColor = colors.onAccent))
            }
            Quiet("NRC stays connected and uses more battery. Closing NRC from the list of recent apps stops it.")
        }
    }

    Section("Appearance", "Dark suits a control room. Light is easier to read outdoors.", wide) {
        SegmentedChoice(
            ThemeChoice.entries, state.settings.theme, { console.applySettings(state.settings.copy(theme = it)) },
            title = {
                when (it) {
                    ThemeChoice.SYSTEM -> "Automatic"
                    ThemeChoice.LIGHT -> "Light"
                    ThemeChoice.DARK -> "Dark"
                }
            }
        )
    }

    Section("About", "NRC $APP_VERSION", wide) {
        Text(
            "NRC observes robots and measures perception. It is not a safety-rated controller and never sends commands to a robot. " +
                "Keep a hardware emergency stop that does not depend on this app.",
            Modifier.widthIn(max = 600.dp), style = MaterialTheme.typography.bodyMedium
        )
        Quiet("Set in Ubuntu Sans by Canonical, under the Ubuntu Font Licence 1.0.")
    }
}

/** A group of settings with its explanation beside it, or above it on a narrow screen. */
@Composable
private fun Section(title: String, explanation: String, wide: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Quiet(explanation)
        }
    }
    if (wide) {
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            words(Modifier.width(240.dp).padding(top = 20.dp))
            Panel(null, Modifier.weight(1f), content = content)
        }
    } else {
        Panel(null) { words(Modifier); content() }
    }
}

/** Every robot the server has heard from, to choose which one to watch. */
@Composable
fun RobotList(state: ConsoleState, console: NrcConsole) {
    state.robots.error?.let { Problem(it) }
    state.robots.items?.let { robots ->
        if (robots.isEmpty()) Quiet("No robot has sent telemetry since the server started. Start the edge gateway on the robot.")
        else Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            robots.forEach { robot ->
                val watching = robot.robotId == state.settings.robotId
                Row(
                    Modifier.fillMaxWidth().clip(ControlShape).background(colors.raised)
                        .clickable(enabled = !watching, role = Role.Button) { console.applySettings(state.settings.copy(robotId = robot.robotId)) }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(robot.robotId, style = MaterialTheme.typography.titleMedium)
                        Quiet("Last seen ${formatTimestamp(robot.lastReceivedAtUnixMs)}" + (robot.batteryPercent?.let { ", battery $it%" } ?: ""))
                    }
                    Text(if (watching) "Watching" else "Watch", color = if (watching) colors.quiet else colors.ink, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    SecondaryButton(
        if (state.robots.loading) "Looking for robots" else if (state.robots.items == null) "Show robots" else "Refresh the list",
        console::refreshRobots, enabled = !state.robots.loading
    )
}

@Composable
internal fun Field(label: String, value: String, type: KeyboardType, secret: Boolean = false, example: String? = null, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, placeholder = example?.let { { Text(it) } }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    shape = ControlShape, colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.quiet.copy(alpha = 0.6f)),
    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None
)
