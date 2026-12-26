package com.samsonnjaji.nrc.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.NearbyRobot

private const val PROJECT = "https://github.com/samsonnjaji/neuromorphic-robot-console"
private const val GUIDE = "https://nrc.sionaglobal.com/guide/"

@Composable
fun GuideButton() {
    val links = LocalUriHandler.current
    SecondaryButton("How to connect", { links.openUri(GUIDE) })
}

/** Finds robots that share themselves on this network, and pairs with one. */
@Composable
fun NearbyRobots(state: ConsoleState, console: NrcConsole) {
    val links = LocalUriHandler.current
    if (!console.canSearchNearby) {
        Quiet("A browser cannot search your Wi-Fi. To find a robot near you, use the NRC app for Android, Windows, macOS or Linux.")
        SecondaryButton("Get the app", { links.openUri("$PROJECT/releases/latest") })
        GuideButton()
        return
    }
    val nearby = state.nearby
    var chosen by remember(nearby.items) { mutableStateOf(nearby.items?.singleOrNull()) }
    nearby.items?.let { robots ->
        if (robots.isEmpty()) {
            Text("No robot answered. To share one:", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Step(1, "Connect the robot and this device to the same Wi-Fi.")
                Step(2, "Start the NRC program on the robot with the option --nearby. The guide has the commands to copy.")
                Step(3, "Search again, choose the robot and type the code it shows.")
            }
        } else Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            robots.forEach { robot -> NearbyRow(robot, robot == chosen, state.nearby.pairing, { chosen = robot }) { console.watchNearby(robot, it) } }
        }
    }
    nearby.error?.let { Problem(it) }
    when {
        nearby.searching -> SecondaryButton("Searching this Wi-Fi", {}, enabled = false)
        nearby.items == null -> PrimaryButton("Find robots on this Wi-Fi", console::searchNearby)
        else -> SecondaryButton("Search again", console::searchNearby, enabled = !nearby.pairing)
    }
    if (nearby.items.isNullOrEmpty()) GuideButton()
}

@Composable
private fun Step(number: Int, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("$number.", color = colors.quiet, style = MaterialTheme.typography.bodyLarge)
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun NearbyRow(robot: NearbyRobot, chosen: Boolean, pairing: Boolean, choose: () -> Unit, watch: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(ControlShape).background(colors.raised)) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !chosen, role = Role.Button, onClick = choose).padding(horizontal = 18.dp, vertical = 14.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(robot.robotId, style = MaterialTheme.typography.titleMedium)
                Quiet("On ${robot.computer.ifEmpty { "this network" }}, ${robot.url.substringAfter("://")}")
                if (robot.certificate == null) Quiet("Not encrypted. Update the NRC program on the robot.")
            }
            if (!chosen) Text("Choose", style = MaterialTheme.typography.labelLarge)
        }
        if (chosen) {
            var code by remember { mutableStateOf("") }
            Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Code shown by the robot", code, KeyboardType.Ascii, example = "ABCD-2345") { code = it }
                PrimaryButton(if (pairing) "Connecting" else "Watch ${robot.robotId}", { watch(code) }, enabled = code.isNotBlank() && !pairing)
            }
        }
    }
}
