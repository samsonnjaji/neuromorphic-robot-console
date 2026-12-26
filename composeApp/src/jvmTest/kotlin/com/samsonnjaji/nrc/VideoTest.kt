package com.samsonnjaji.nrc

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.ThemeChoice
import com.samsonnjaji.nrc.presentation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

private const val FPS = 10
private const val APP_HEIGHT = 1380f

class VideoTest {
    private val out = File("build/video").apply { mkdirs() }
    private var count = 0

    /** Draws one part of the film; [content] gets the time inside the part in milliseconds. */
    private fun part(ms: Long, still: Boolean, content: @Composable (Long) -> Unit) {
        var now by mutableStateOf(0L)
        val scene = ImageComposeScene(1920, 1080, Density(1f)) { NrcTheme(ThemeChoice.DARK) { Box(Modifier.fillMaxSize().background(colors.ground)) { CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides colors.ink) { content(now) } } } }
        try {
            scene.render(); var bytes: ByteArray? = null
            for (i in 0 until ms * FPS / 1000) {
                now = i * 1000 / FPS
                if (!still || bytes == null) { scene.render(500_000_000 + now * 1_000_000); bytes = scene.render(500_000_000 + now * 1_000_000 + 1).encodeToData(EncodedImageFormat.PNG)!!.bytes }
                File(out, "%05d.png".format(count++)).writeBytes(bytes)
            }
        } finally { scene.close() }
    }

    @Composable private fun Words(title: String, lines: List<String>, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(26.dp)) {
        Text(title, fontSize = 62.sp, lineHeight = 70.sp, style = MaterialTheme.typography.headlineLarge)
        lines.forEach { Text(it, fontSize = 32.sp, lineHeight = 44.sp, color = colors.quiet, style = MaterialTheme.typography.bodyLarge) }
    }

    @Composable private fun WithApp(state: ConsoleState, console: NrcConsole, screen: Screen, title: String, lines: List<String>, extra: @Composable () -> Unit) = Row(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalDensity provides Density(1080 / APP_HEIGHT)) { Box(Modifier.width(1180.dp).fillMaxHeight()) { ConsoleShell(state, console, screen) } }
        Box(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, top = 90.dp, bottom = 48.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(44.dp)) { Words(title, lines); extra() }
            Text("Recording: M3ED dataset, University of Pennsylvania, CC BY-SA 4.0", Modifier.align(Alignment.BottomStart), fontSize = 21.sp, lineHeight = 28.sp, color = colors.quiet)
        }
    }

    @Test
    fun film() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))
        val platform = FakePlatform(AppSettings())
        val console = NrcConsole(scope, platform) { _, _ -> FakeRobot() }
        console.start()
        withTimeout(300_000) {
            for ((n, file) in File(System.getenv("NRC_REAL")).listFiles()!!.sortedBy { it.name }.withIndex()) {
                platform.fileToOpen = file.readText(); console.importMission(); console.state.first { it.missions.size == n + 1 }
            }
            console.compareRobot("dataset"); console.compareConditions(0.7f)
            val compared = console.state.first { it.report != null }.copy(notice = null)
            suspend fun drive(name: String): ConsoleState {
                val mission = console.state.value.missions.single { it.name.contains(name) && it.name.contains("large") }
                console.openMission(mission.id)
                return console.state.first { it.player?.mission?.header?.id == mission.id }.copy(notice = null).also { console.closePlayer() }
            }
            check(compared.report!!.rows.map { it.condition.name } == listOf("CLEAR", "LOW_LIGHT"))
            val day = drive("day"); val night = drive("night")

            part(4_000, true) {
                Column(Modifier.fillMaxSize().padding(horizontal = 220.dp), Arrangement.Center) {
                    Image(NrcLogo, null, Modifier.size(130.dp)); Spacer(Modifier.height(48.dp))
                    Words("NRC with real recordings", listOf("A real car in Philadelphia with an event camera and a LiDAR, by day and at night, replayed in the NRC app."))
                }
            }
            for ((state, title, lines) in listOf(
                Triple(day, "By day", listOf("The event camera below draws every change in light, as Prophesee's Metavision does.", "The LiDAR shows its whole scan.")),
                Triple(night, "At night", listOf("The same car and place.", "The normal cameras are almost black. The event camera and the LiDAR still see."))
            )) part(state.player!!.durationMs, false) { ms ->
                WithApp(state.copy(player = state.player!!.copy(positionMs = ms, playing = true)), console, Screen.LIVE, title, lines) {
                    val player = state.player!!.copy(positionMs = ms)
                    val jpeg = player.mission.recording.frames.take(player.frameIndex + 1).last { it.telemetry.eventPicture != null }.telemetry.eventPicture!!
                    val picture = remember(jpeg) { org.jetbrains.skia.Image.makeFromEncoded(java.util.Base64.getDecoder().decode(jpeg)).toComposeImageBitmap() }
                    Image(picture, null, Modifier.fillMaxWidth().aspectRatio(picture.width / picture.height.toFloat()).clip(RoundedCornerShape(18.dp)))
                }
            }
            part(11_000, true) {
                WithApp(compared, console, Screen.CONDITIONS, "The comparison", listOf(
                    "Detections that the model is at least 70% sure of:")) {
                    val rows = compared.report!!.rows
                    for ((row, words) in rows.zip(listOf("by day", "at night"))) Row(verticalAlignment = Alignment.Bottom) {
                        Text("${row.confidentPercent}%", fontSize = 128.sp, lineHeight = 132.sp, color = colors.accent, style = MaterialTheme.typography.headlineLarge)
                        Text(words, Modifier.padding(start = 24.dp, bottom = 22.dp), fontSize = 44.sp)
                    }
                    Text("This is how sure the model is, not how often it is right. Nobody has counted its mistakes in these drives yet.", fontSize = 32.sp, lineHeight = 44.sp, color = colors.quiet)
                }
            }
            part(6_000, true) {
                Column(Modifier.fillMaxSize().padding(horizontal = 220.dp), Arrangement.Center) {
                    Words("nrc.sionaglobal.com", listOf(
                        "Next: the first test on a real robot.",
                        "Recordings: M3ED by K. Chaney, F. Cladera, Z. Wang, A. Bisulco, M. A. Hsieh, C. Korpela, V. Kumar, C. J. Taylor and K. Daniilidis, University of Pennsylvania, CC BY-SA 4.0. Changed: made smaller and shown inside NRC. This video has the same license.",
                        "Detections: Faster R-CNN from torchvision."))
                }
            }
        }
        scope.cancel()
    }
}
