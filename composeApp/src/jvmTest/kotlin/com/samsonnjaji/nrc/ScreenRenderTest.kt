package com.samsonnjaji.nrc

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.samsonnjaji.nrc.api.model.RobotStatusRecord
import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NearbyState
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.app.RecordingProgress
import com.samsonnjaji.nrc.app.RobotsState
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.NearbyRobot
import com.samsonnjaji.nrc.data.platform.PairingInvite
import com.samsonnjaji.nrc.data.platform.ThemeChoice
import com.samsonnjaji.nrc.domain.mission.FieldMark
import com.samsonnjaji.nrc.domain.mission.MistakeKind
import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.NamedPicture
import com.samsonnjaji.nrc.domain.model.RadarPoint
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.EventCameraRow
import com.samsonnjaji.nrc.domain.robustness.ModelChange
import com.samsonnjaji.nrc.domain.robustness.ModelComparison
import com.samsonnjaji.nrc.presentation.ConsoleShell
import com.samsonnjaji.nrc.presentation.NrcTheme
import com.samsonnjaji.nrc.presentation.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws every screen at three sizes, and on a phone set to large text, in both themes. The images land in build/screenshots for review. */
class ScreenRenderTest {
    private val sizes = mapOf("phone" to (390 to 1500), "largetext" to (390 to 1900), "tablet" to (820 to 1500), "desktop" to (1400 to 1250))

    @Test
    fun everyScreenDrawsAtEverySize() = runBlocking {
        val output = File("build/screenshots").apply { mkdirs() }
        val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))
        val console = NrcConsole(scope, FakePlatform().apply { backgroundWatch = FakeBackgroundWatch() }) { _, _ -> FakeRobot() }
        console.start()
        withTimeout(20_000) {
            console.state.first { it.liveFrames.size >= 100 }
            for ((count, condition) in listOf(EnvironmentScenario.CLEAR, EnvironmentScenario.FOG).withIndex()) {
                console.startRecording()
                console.state.first { (it.recording?.frameCount ?: 0) >= 5 }
                if (condition == EnvironmentScenario.FOG) { console.markMistake(MistakeKind.MISSED); console.markMistake(MistakeKind.FALSE_ALARM) }
                console.stopRecording()
                val mission = console.state.first { it.missions.size == count + 1 }.missions.first { it.condition == null }
                console.labelMission(mission.id, condition)
                console.state.first { it.comparableMissions.size == count + 1 }
            }
            console.compareConditions(0.8f)
            console.state.first { it.report != null }
            console.openMission(console.state.value.missions.first().id)
            console.state.first { it.player != null }
            console.togglePlay()
            console.clearNotice()
        }
        val replaying = console.state.value.copy(notice = null)
        val frozen = replaying.copy(player = null)
        val recording = frozen.copy(recording = RecordingProgress(180, 18_000, listOf(FieldMark(4_000, MistakeKind.MISSED), FieldMark(9_000, MistakeKind.MISSED), FieldMark(12_000, MistakeKind.FALSE_ALARM))))
        scope.cancel()
        // A robot with few sensors and a new installation must draw as well as a fully equipped robot.
        val sparse = frozen.copy(liveFrames = listOf(RobotTelemetry(sequence = 1, timestampMs = 1, linearVelocityMps = 0.2f)))
        // A picture with a clear left, right, top and bottom, so a wrong shape or crop shows.
        val picture = Surface.makeRasterN32Premul(480, 270).run {
            canvas.clear(0xFF35506B.toInt())
            canvas.drawRect(Rect.makeXYWH(0f, 170f, 480f, 100f), Paint().apply { color = 0xFF6B5A45.toInt() })
            canvas.drawRect(Rect.makeXYWH(300f, 110f, 60f, 100f), Paint().apply { color = 0xFFE0752C.toInt() })
            Base64.encode(makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG)!!.bytes)
        }
        val eyes = recording.copy(liveFrames = recording.liveFrames.mapIndexed { i, frame ->
            frame.copy(cameraJpeg = picture.takeIf { i % 5 == 0 }, eventDetections = listOf(Detection("Cone", 0.93f)),
                radar = listOf(RadarPoint(0.2f, 9f, -1.4f), RadarPoint(-0.4f, 14f, 0f), RadarPoint(-0.7f, 6f, 2f)))
        }, report = recording.report?.let { report ->
            val rows = report.rows.map { it.copy(checkedMissionCount = 1, checkedDurationMs = 60_000, missed = 4, falseAlarms = 1, eventCamera = EventCameraRow(80, 1f, 1, 1, 2f)) }
            report.copy(rows = rows, models = listOf("yolo 1", "yolo 2"), comparison = ModelComparison("yolo 1", "yolo 2", rows.map { ModelChange(it, it.copy(missed = 1)) }))
        })
        // Rings on the ground and one wall on the left.
        val scan = Base64.encode((0 until 6_000).flatMap { i ->
            val point = if (i % 4 == 0) listOf(i / 5 - 600, 900, i % 500) else (300 + i % 9 * 200).let { ring -> listOf((ring * cos(i * 0.01)).toInt(), (ring * sin(i * 0.01)).toInt(), -170) }
            point.flatMap { listOf(it.toByte(), (it shr 8).toByte()) }
        }.toByteArray())
        val cameras = frozen.copy(liveFrames = frozen.liveFrames.map { frame ->
            frame.copy(cameraJpeg = picture, eventPicture = picture, lidarCloud = scan, otherCameras = listOf("Left", "Right", "Rear").map { NamedPicture(it, picture) })
        })
        val fresh = ConsoleState(AppSettings(), link = LinkStatus.NOT_SET_UP)
        val choosing = fresh.copy(
            link = LinkStatus.NO_ROBOT, settings = CONNECTED_SETTINGS.copy(robotId = ""),
            robots = RobotsState(items = listOf(RobotStatusRecord("rover-01", 1, 1_798_000_000_000, 82), RobotStatusRecord("rover-02", 1, 1_798_000_000_000)))
        )
        val nearby = listOf(NearbyRobot("rover-01", "raspberrypi", "http://192.168.1.7:8791"), NearbyRobot("arm-02", "lab-pc", "http://192.168.1.9:8791"))
        val states = mapOf(
            "" to frozen, "replay-" to replaying, "recording-" to recording, "eyes-" to eyes, "cameras-" to cameras, "saved-" to frozen.copy(blackBox = frozen.missions.map { it.copy(id = "bb-${it.id}", name = "Black box, emergency stop", durationMs = 40_000) }), "sparse-" to sparse, "new-" to fresh, "choose-" to choosing,
            "invite-" to fresh.copy(invite = PairingInvite(AppSettings("https://192.168.1.7:8791", "rover-01"))),
            "nobody-" to fresh.copy(nearby = NearbyState(items = emptyList())),
            "pair-" to fresh.copy(nearby = NearbyState(items = nearby.take(1), error = "That is not the code of rover-01. Check it on the robot.")),
            "several-" to fresh.copy(nearby = NearbyState(items = nearby))
        )

        for ((sizeName, size) in sizes) for (theme in listOf(ThemeChoice.DARK, ThemeChoice.LIGHT)) for (screen in Screen.entries) for ((stateName, state) in states) {
            if (stateName == "saved-") { if (screen != Screen.MISSIONS) continue }
            else if (stateName.isNotEmpty() && screen != Screen.LIVE && screen != Screen.CONDITIONS) continue
            val scene = ImageComposeScene(size.first, size.second, Density(1f, if (sizeName == "largetext") 1.6f else 1f)) {
                NrcTheme(theme) { ConsoleShell(state, console, screen) }
            }
            val image = try {
                scene.render()
                scene.render(500_000_000)
            } finally {
                scene.close()
            }
            val pixels = Bitmap.makeFromImage(image)
            val colours = (0 until size.second step 7).flatMap { y -> (0 until size.first step 7).map { x -> pixels.getColor(x, y) } }.toSet()
            assertTrue(colours.size > 5, "$stateName$screen is blank at $sizeName size")
            File(output, "$sizeName-${theme.name.lowercase()}-$stateName${screen.name.lowercase()}.png")
                .writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
}
