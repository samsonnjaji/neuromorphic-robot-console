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
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.data.platform.ThemeChoice

const val APP_VERSION = "1.0.0"

@Composable
fun SettingsScreen(state: ConsoleState, console: NrcConsole) {
    var draft by remember(state.settings) { mutableStateOf(state.settings) }
    val problem = console.problemWith(draft)

    PageTitle("Settings", "Choose where telemetry comes from.")
    Panel("Telemetry source") {
        ChoiceList(
            ConnectionMode.entries, draft.mode, { draft = draft.copy(mode = it) },
            title = {
                when (it) {
                    ConnectionMode.SIMULATOR -> "Built-in simulator"
                    ConnectionMode.WATCH -> "Watch a robot"
                    ConnectionMode.RELAY -> "Test a server with simulated data"
                }
            },
            detail = {
                when (it) {
                    ConnectionMode.SIMULATOR -> "Works offline, needs no robot"
                    ConnectionMode.WATCH -> "Read-only stream from an NRC server"
                    ConnectionMode.RELAY -> "Sends the simulator through the server and shows what comes back"
                }
            }
        )
        if (draft.mode != ConnectionMode.SIMULATOR) {
            Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Server address", draft.serverUrl, KeyboardType.Uri) { draft = draft.copy(serverUrl = it.trim()) }
                Field("Robot ID", draft.robotId, KeyboardType.Ascii) { draft = draft.copy(robotId = it.trim()) }
                Field("Access token, if the server needs one", draft.accessToken, KeyboardType.Password, secret = true) {
                    draft = draft.copy(accessToken = it.trim())
                }
            }
        }
        if (problem != null) Problem(problem)
        PrimaryButton("Save and connect", { console.applySettings(draft) }, enabled = problem == null && draft != state.settings)
    }

    if (state.settings.mode != ConnectionMode.SIMULATOR) {
        Panel("Connection") {
            state.linkError?.let { Problem(it) }
            Column {
                Reading("Frames received", state.stats.accepted.toString())
                Reading("Frames missed", state.stats.missed.toString())
                Reading("Frames rejected", state.stats.rejected.toString())
            }
            SecondaryButton(if (state.robots.loading) "Looking for robots" else "Find robots on this server", console::refreshRobots, enabled = !state.robots.loading)
            state.robots.error?.let { Problem(it) }
            state.robots.items?.let { robots ->
                if (robots.isEmpty()) Quiet("No robot has sent telemetry since the server started.")
                robots.forEach { robot ->
                    SecondaryButton(
                        "Watch ${robot.robotId}",
                        { console.applySettings(state.settings.copy(mode = ConnectionMode.WATCH, robotId = robot.robotId)) },
                        enabled = robot.robotId != state.settings.robotId || state.settings.mode != ConnectionMode.WATCH
                    )
                    Quiet("Last seen ${formatTimestamp(robot.lastReceivedAtUnixMs)}, battery ${robot.batteryPercent}%")
                }
            }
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
            "NRC observes robots and tests perception. It is not a safety-rated controller and never sends commands to a robot. " +
                "Keep a hardware emergency stop that does not depend on this app.",
            Modifier.widthIn(max = 640.dp), style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType, secret: Boolean = false, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None
)
