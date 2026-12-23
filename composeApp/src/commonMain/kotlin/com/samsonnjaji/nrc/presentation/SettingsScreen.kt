package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.data.platform.ThemeChoice

const val APP_VERSION = "1.0.0"

@Composable
fun SettingsScreen(state: ConsoleState, console: NrcConsole) {
    var draft by remember(state.settings) { mutableStateOf(state.settings) }
    val problem = console.problemWith(draft)

    PageTitle("Settings", "Connect the NRC server that your robot sends telemetry to.")
    Panel("Server and robot") {
        Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("Server address, such as https://nrc.example.org", draft.serverUrl, KeyboardType.Uri) { draft = draft.copy(serverUrl = it.trim()) }
            Field("Access token, if the server needs one", draft.accessToken, KeyboardType.Password, secret = true) {
                draft = draft.copy(accessToken = it.trim())
            }
            Field("Robot ID, or leave empty to choose below", draft.robotId, KeyboardType.Ascii) { draft = draft.copy(robotId = it.trim()) }
        }
        if (problem != null && draft.serverUrl.isNotEmpty()) Problem(problem)
        PrimaryButton("Save and connect", { console.applySettings(draft) }, enabled = problem == null && draft != state.settings)
    }

    if (state.link != LinkStatus.NOT_SET_UP) {
        Panel("Robots on this server") {
            state.linkError?.let { Problem(it) }
            if (state.link != LinkStatus.NO_ROBOT) Column {
                Reading("Frames received", state.stats.accepted.toString())
                Reading("Frames missed", state.stats.missed.toString())
                Reading("Frames rejected", state.stats.rejected.toString())
            }
            RobotList(state, console)
        }
    }

    Panel("Appearance") {
        ChoiceList(
            ThemeChoice.entries, state.settings.theme, { console.applySettings(state.settings.copy(theme = it)) },
            title = {
                when (it) {
                    ThemeChoice.SYSTEM -> "Match this device"
                    ThemeChoice.LIGHT -> "Light"
                    ThemeChoice.DARK -> "Dark"
                }
            },
            detail = { null }
        )
    }

    Panel("About NRC $APP_VERSION") {
        Text(
            "NRC observes robots and measures perception. It is not a safety-rated controller and never sends commands to a robot. " +
                "Keep a hardware emergency stop that does not depend on this app.",
            Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** Every robot the server has heard from, to choose which one to watch. */
@Composable
fun RobotList(state: ConsoleState, console: NrcConsole) {
    state.robots.error?.let { Problem(it) }
    state.robots.items?.let { robots ->
        if (robots.isEmpty()) Quiet("No robot has sent telemetry since the server started. Start the edge gateway on the robot.")
        robots.forEach { robot ->
            SecondaryButton(
                "Watch ${robot.robotId}",
                { console.applySettings(state.settings.copy(robotId = robot.robotId)) },
                enabled = robot.robotId != state.settings.robotId
            )
            Quiet("Last seen ${formatTimestamp(robot.lastReceivedAtUnixMs)}" + (robot.batteryPercent?.let { ", battery $it%" } ?: ""))
        }
    }
    SecondaryButton(
        if (state.robots.loading) "Looking for robots" else if (state.robots.items == null) "Show robots" else "Refresh the list",
        console::refreshRobots, enabled = !state.robots.loading
    )
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType, secret: Boolean = false, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None
)
