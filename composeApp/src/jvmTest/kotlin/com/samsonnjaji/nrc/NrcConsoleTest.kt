package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.FileDocumentStore
import com.samsonnjaji.nrc.domain.mission.MistakeKind
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.ExperimentSourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NrcConsoleTest {
    /** Runs on one thread, as the app does on its main thread, with real time because replay follows the clock. */
    private fun console(platform: FakePlatform = FakePlatform(), robot: FakeRobot = FakeRobot(), test: suspend (NrcConsole) -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val scope = CoroutineScope(dispatcher)
            runBlocking(dispatcher) {
                val console = NrcConsole(scope, platform) { _, _ -> robot }
                console.start()
                try {
                    test(console)
                } finally {
                    scope.cancel()
                }
            }
        }
    }

    private suspend fun NrcConsole.await(condition: (ConsoleState) -> Boolean): ConsoleState =
        withTimeout(10_000) { state.first(condition) }

    private suspend fun NrcConsole.record(frames: Int): ConsoleState {
        await { it.liveFrames.isNotEmpty() }
        startRecording()
        await { (it.recording?.frameCount ?: 0) >= frames }
        stopRecording()
        return await { it.recording == null && it.missions.isNotEmpty() }
    }

    @Test
    fun missionsSurviveARestartAndReplayInOrder() {
        val platform = FakePlatform()
        console(platform) { it.record(6) }
        console(platform) { console ->
            val mission = console.await { it.missions.isNotEmpty() }.missions.single()
            assertEquals(ExperimentSourceType.PLATFORM_STREAM, mission.sourceType)
            console.openMission(mission.id)
            val player = assertNotNull(console.await { it.player != null }.player)
            console.togglePlay()
            console.seek(player.durationMs)
            assertEquals(player.mission.recording.frames.last().telemetry, console.state.value.frames.last())
            console.seek(0)
            assertEquals(player.mission.recording.frames.first().telemetry, console.state.value.frames.single())
            console.deleteMission(mission.id)
            console.await { it.missions.isEmpty() && it.player == null }
        }
        assertTrue(platform.documents.keys.none { it.endsWith(".nrc.jsonl") })
    }

    @Test
    fun exportedMissionImportsAsASeparateCopy() {
        val platform = FakePlatform()
        console(platform) { console ->
            val mission = console.record(4).missions.single()
            console.exportMission(mission, asCsv = false)
            console.await { it.notice?.contains("exported") == true }
            platform.fileToOpen = platform.exported.values.single()
            console.importMission()
            val missions = console.await { it.missions.size == 2 }.missions
            assertEquals(2, missions.map { it.id }.distinct().size)

            platform.fileToOpen = "not a mission"
            console.importMission()
            console.await { it.notice?.contains("not an NRC mission file") == true }
        }
    }

    @Test
    fun aFailedSaveIsReported() = console(FakePlatform().apply { failWrites = true }) { console ->
        console.await { it.liveFrames.isNotEmpty() }
        console.startRecording()
        console.await { (it.recording?.frameCount ?: 0) >= 2 }
        console.stopRecording()
        assertContains(console.await { it.notice != null }.notice!!, "The disk is full.")
    }

    @Test
    fun conditionsAreComparedFromLabelledMissions() {
        val platform = FakePlatform()
        // Fog lowers the confidence the fake robot reports.
        val foggy = FakeRobot { step -> fakeFrame(step).let { f -> f.copy(detections = f.detections?.map { it.copy(confidence = 0.5f) }) } }
        console(platform) { console ->
            val mission = console.record(4).missions.single()
            console.labelMission(mission.id, EnvironmentScenario.CLEAR)
            console.await { it.comparableMissions.size == 1 }
        }
        console(platform, foggy) { console ->
            console.await { it.liveFrames.isNotEmpty() && it.missions.size == 1 }
            console.startRecording()
            console.await { (it.recording?.frameCount ?: 0) >= 4 }
            console.stopRecording()
            val unlabelled = console.await { it.missions.size == 2 }.missions.single { it.condition == null }
            console.labelMission(unlabelled.id, EnvironmentScenario.FOG)
            console.await { it.comparableMissions.size == 2 }
            console.compareConditions(0.7f)
            val report = assertNotNull(console.await { it.report != null }.report)
            assertEquals(listOf(EnvironmentScenario.CLEAR to 100, EnvironmentScenario.FOG to 0), report.rows.map { it.condition to it.confidentPercent })
            console.labelMission(unlabelled.id, null)
            console.await { it.comparableMissions.size == 1 && it.report == null }
        }
    }

    @Test
    fun mistakesAreMarkedLiveAndInReplayAndReachTheReport() {
        val platform = FakePlatform()
        console(platform) { console ->
            console.await { it.liveFrames.isNotEmpty() }
            console.startRecording()
            console.await { (it.recording?.frameCount ?: 0) >= 2 }
            console.markMistake(MistakeKind.MISSED)
            console.markMistake(MistakeKind.FALSE_ALARM)
            console.undoMark()
            console.await { (it.recording?.frameCount ?: 0) >= 6 }
            console.stopRecording()
            val mission = console.await { it.missions.isNotEmpty() }.missions.single()
            assertEquals(listOf(MistakeKind.MISSED), mission.marks?.map { it.kind })

            console.openMission(mission.id)
            console.await { it.player != null }
            console.togglePlay()
            console.seek(Long.MAX_VALUE)
            // Two quick taps: each one rewrites the file, and neither may be lost.
            console.markMistake(MistakeKind.FALSE_ALARM)
            console.markMistake(MistakeKind.MISSED)
            val marks = console.await { it.player?.mission?.header?.marks?.size == 3 }.player!!.mission.header.marks!!
            assertEquals(marks.sortedBy { it.offsetMs }, marks)
            console.seek(0)
            console.undoMark()
            console.nameModel(mission.id, " yolo 2 ")
            console.labelMission(mission.id, EnvironmentScenario.FOG)
            val saved = console.await { it.missions.single().condition != null }.missions.single()
            assertEquals("yolo 2" to 3, saved.model to saved.marks?.size)

            console.compareConditions(0.7f)
            val report = assertNotNull(console.await { it.report != null }.report)
            assertEquals(2 to 1, report.rows.single().let { it.missed to it.falseAlarms })
            console.exportProof(report)
            console.await { it.notice?.contains("Proof report") == true }
            assertContains(platform.exported.values.single(), "yolo 2")
        }
    }

    @Test
    fun aMissionWithoutTapsIsNotSavedAsFaultless() = console { console ->
        val mission = console.record(3).missions.single()
        assertNull(mission.marks)
        console.setMarks(mission.id, emptyList())
        console.await { it.missions.single().marks?.isEmpty() == true }
    }

    @Test
    fun aProblemReachesThePhoneOnlyWhenAskedFor() {
        val watch = FakeBackgroundWatch()
        val platform = FakePlatform().apply { backgroundWatch = watch }
        console(platform, FakeRobot { step -> fakeFrame(step).copy(emergencyStop = step >= 10) }) { console ->
            console.await { it.liveFrames.isNotEmpty() }
            assertNull(watch.watching)
            watch.allowed = false
            console.alertInBackground(true)
            assertContains(console.await { it.notice != null }.notice!!, "Allow notifications")
            watch.allowed = true
            console.alertInBackground(true)
            console.await { it.settings.alertInBackground && it.liveFrames.last().emergencyStop == true }
            assertEquals("rover-01", watch.watching)
        }
        // A new start watches at once, and reports the lasting stop a single time.
        console(platform, FakeRobot { step -> fakeFrame(step).copy(emergencyStop = true) }) { console ->
            watch.alerts.clear()
            console.await { it.liveFrames.size > 10 }
            assertEquals(listOf("rover-01: Emergency stop is on"), watch.alerts)
            console.alertInBackground(false)
            console.await { !it.settings.alertInBackground }
            assertNull(watch.watching)
        }
    }

    @Test
    fun nothingConnectsUntilAServerAndRobotAreChosen() {
        val platform = FakePlatform(AppSettings())
        console(platform) { console ->
            assertEquals(0, console.await { it.link == LinkStatus.NOT_SET_UP }.liveFrames.size)
            console.applySettings(CONNECTED_SETTINGS.copy(robotId = ""))
            console.await { it.link == LinkStatus.NO_ROBOT }
            console.applySettings(CONNECTED_SETTINGS)
            console.await { it.link == LinkStatus.LIVE }
            withTimeout(5_000) { while (platform.documents["settings.json"]?.contains("rover-01") != true) kotlinx.coroutines.delay(10) }
        }
        console(platform) { assertEquals("rover-01", it.await { s -> s.link == LinkStatus.LIVE }.settings.robotId) }
        val unsafe = FakePlatform(CONNECTED_SETTINGS.copy(serverUrl = "http://remote.example"))
        console(unsafe) { assertContains(it.await { s -> s.linkError != null }.linkError!!, "https://") }
    }

    @Test
    fun fileStoreReplacesFilesAndRejectsPaths() = runBlocking {
        val directory = Files.createTempDirectory("nrc-store")
        val store = FileDocumentStore(directory.resolve("data").toString())
        assertEquals(emptyList(), store.list())
        store.write("a.txt", "one\ntwo")
        store.write("a.txt", "three\nfour")
        assertEquals(listOf("a.txt"), store.list())
        assertEquals("three\nfour", store.read("a.txt"))
        assertEquals("three", store.readFirstLine("a.txt"))
        assertFailsWith<IllegalArgumentException> { store.read("../a.txt") }
        store.delete("a.txt")
        assertNull(store.read("a.txt"))
        directory.toFile().deleteRecursively()
        Unit
    }
}
