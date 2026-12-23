package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.data.platform.FileDocumentStore
import com.samsonnjaji.nrc.data.platform.ThemeChoice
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NrcConsoleTest {
    /** Runs on one thread, as the app does on its main thread, with real time because replay follows the clock. */
    private fun console(platform: FakePlatform = FakePlatform(), test: suspend (NrcConsole) -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val scope = CoroutineScope(dispatcher)
            runBlocking(dispatcher) {
                val console = NrcConsole(scope, platform)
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
        return await { it.missions.isNotEmpty() }
    }

    @Test
    fun emergencyStopHoldsWhileAMissionReplays() = console { console ->
        val mission = console.record(6).missions.single()
        console.openMission(mission.id)
        console.await { it.player != null }
        console.emergencyStop()
        // Before 1.0 each replayed frame overwrote the live state and released the stop.
        console.await { it.player?.playing == false }
        console.closePlayer()
        val live = console.await { it.player == null && it.liveFrames.last().emergencyStop }
        assertEquals(0f, live.liveFrames.last().linearVelocityMps)
    }

    @Test
    fun missionsSurviveARestartAndReplayInOrder() {
        val platform = FakePlatform()
        console(platform) { it.record(6) }
        console(platform) { console ->
            val mission = console.await { it.missions.isNotEmpty() }.missions.single()
            assertEquals(ExperimentSourceType.SIMULATOR, mission.sourceType)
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
    fun comparisonRunsOnTheOpenMission() = console { console ->
        val mission = console.record(5).missions.single()
        console.openMission(mission.id)
        console.await { it.player != null }
        console.runSweep(0.7f)
        val report = assertNotNull(console.await { it.sweep != null }.sweep)
        assertEquals(mission.frameCount, report.frameCount)
        assertEquals("mission-${mission.id}", report.sourceId)
        assertFalse(console.await { !it.sweepRunning }.sweepRunning)
    }

    @Test
    fun settingsPersistAndUnsafeOnesFallBackToTheSimulator() {
        val platform = FakePlatform()
        console(platform) { console ->
            console.await { it.link == LinkStatus.SIMULATOR }
            console.applySettings(AppSettings(theme = ThemeChoice.LIGHT))
            withTimeout(5_000) { while ("settings.json" !in platform.documents) kotlinx.coroutines.delay(10) }
        }
        console(platform) { assertEquals(ThemeChoice.LIGHT, it.await { s -> s.settings.theme != ThemeChoice.SYSTEM }.settings.theme) }
        val unsafe = FakePlatform(AppSettings(mode = ConnectionMode.WATCH, serverUrl = "http://remote.example"))
        console(unsafe) { assertEquals(ConnectionMode.SIMULATOR, it.await { s -> s.link == LinkStatus.SIMULATOR }.settings.mode) }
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
