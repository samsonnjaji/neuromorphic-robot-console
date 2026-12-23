package com.samsonnjaji.nrc.app

import com.samsonnjaji.nrc.data.demo.DemoTelemetryEngine
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.data.platform.NrcApiClient
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import com.samsonnjaji.nrc.data.platform.problem
import com.samsonnjaji.nrc.data.telemetry.ApiTelemetrySource
import com.samsonnjaji.nrc.data.telemetry.NrcTelemetrySource
import com.samsonnjaji.nrc.data.telemetry.StreamStats
import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.domain.mission.LoadedMission
import com.samsonnjaji.nrc.domain.mission.MissionFile
import com.samsonnjaji.nrc.domain.mission.MissionFormatException
import com.samsonnjaji.nrc.domain.mission.MissionHeader
import com.samsonnjaji.nrc.domain.mission.MissionRecorder
import com.samsonnjaji.nrc.domain.mission.MissionRecording
import com.samsonnjaji.nrc.domain.mission.summarize
import com.samsonnjaji.nrc.domain.mission.toCsv
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.robustness.ExperimentSourceType
import com.samsonnjaji.nrc.domain.robustness.InputProvenance
import com.samsonnjaji.nrc.domain.robustness.RobustnessSweepReport
import com.samsonnjaji.nrc.domain.robustness.runRobustnessSweep
import com.samsonnjaji.nrc.domain.robustness.toMarkdown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Everything the console can do, independent of how it is drawn.
 *
 * Replay only selects which frames are shown. It never writes to the live source, so opening or stepping
 * through a recording cannot change the simulator's emergency-stop state.
 */
class NrcConsole(private val scope: CoroutineScope, private val platform: NrcPlatform) {
    private val simulator = DemoTelemetryEngine()
    private val recorder = MissionRecorder()

    private var api: NrcApiClient? = null
    private var source: NrcTelemetrySource? = null
    private var sourceJob: Job? = null
    private var playerJob: Job? = null

    private val _state = MutableStateFlow(ConsoleState(settings = platform.initialSettings))
    val state: StateFlow<ConsoleState> = _state.asStateFlow()

    fun start() {
        scope.launch {
            val saved = platform.store.runCatching { read(SETTINGS_FILE) }.getOrNull()
                ?.let { runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull() }
            // Saved settings can predate a stricter rule; fall back to the simulator instead of failing to open.
            val settings = (saved ?: platform.initialSettings)
                .let { if (it.problem(platform.servedFrom) == null) it else it.copy(mode = ConnectionMode.SIMULATOR) }
            _state.update { it.copy(settings = settings) }
            connect(settings)
            refreshMissions()
        }
    }

    // region Connection

    fun problemWith(settings: AppSettings): String? = settings.problem(platform.servedFrom)

    fun applySettings(settings: AppSettings) {
        val previous = _state.value.settings
        _state.update { it.copy(settings = settings) }
        attempt("Settings could not be saved") {
            platform.store.write(SETTINGS_FILE, json.encodeToString(settings))
        }
        if (settings.copy(theme = previous.theme) != previous) {
            stopRecording()
            connect(settings)
        }
    }

    private fun connect(settings: AppSettings) {
        sourceJob?.cancel()
        source?.stop()
        api?.close()
        api = if (settings.mode == ConnectionMode.SIMULATOR) null else NrcApiClient(settings.serverUrl, settings.accessToken)
        val client = api
        val next: NrcTelemetrySource = when {
            client == null -> simulator
            settings.mode == ConnectionMode.RELAY -> ApiTelemetrySource(client, settings.robotId, DemoTelemetryEngine())
            else -> ApiTelemetrySource(client, settings.robotId)
        }
        source = next
        _state.update {
            it.copy(
                liveFrames = emptyList(), stats = StreamStats(), linkError = null,
                link = if (client == null) LinkStatus.SIMULATOR else LinkStatus.CONNECTING,
                experiments = ExperimentsState(), robots = RobotsState()
            )
        }
        sourceJob = scope.launch {
            var lastFrame = TimeSource.Monotonic.markNow()
            var framesThisConnection = 0
            next.start(this)
            launch {
                next.telemetry.collect { snapshot ->
                    if (snapshot == null) return@collect
                    lastFrame = TimeSource.Monotonic.markNow()
                    framesThisConnection += 1
                    onLiveFrame(snapshot)
                }
            }
            if (next is ApiTelemetrySource) {
                launch { next.connection.collect { if (it != TelemetryConnectionState.CONNECTED) framesThisConnection = 0 } }
                launch {
                    while (isActive) {
                        val status = linkStatus(next.connection.value, framesThisConnection, lastFrame.elapsedNow().inWholeMilliseconds)
                        _state.update { it.copy(link = status, linkError = next.error.value, stats = next.stats.value) }
                        delay(250)
                    }
                }
            }
        }
    }

    private fun onLiveFrame(snapshot: RobotTelemetry) {
        if (recorder.isRecording) recorder.append(snapshot)
        _state.update { current ->
            current.copy(
                liveFrames = (current.liveFrames + snapshot).takeLast(ConsoleState.HISTORY_FRAMES),
                recording = current.recording?.let { RecordingProgress(recorder.frameCount, recorder.durationMs) }
            )
        }
        // The recorder stops itself at its frame limit; save what it captured.
        if (_state.value.recording != null && !recorder.isRecording) stopRecording()
    }

    fun refreshRobots() {
        val client = api ?: return
        _state.update { it.copy(robots = it.robots.copy(loading = true, error = null)) }
        scope.launch {
            val result = remote(client) { client.robots() }
            _state.update { it.copy(robots = RobotsState(error = result.exceptionOrNull()?.message, items = result.getOrNull())) }
        }
    }

    // endregion
    // region Simulator controls

    fun setTargetSpeed(metersPerSecond: Float) = simulator.setTargetSpeed(metersPerSecond)
    fun emergencyStop() = simulator.triggerEmergencyStop()
    fun resetEmergencyStop() = simulator.resetEmergencyStop()
    fun toggleDriving() = simulator.toggleMission()

    // endregion
    // region Missions

    fun startRecording() {
        closePlayer()
        recorder.start()
        _state.update { it.copy(recording = RecordingProgress()) }
    }

    fun stopRecording() {
        if (_state.value.recording == null) return
        val captured = recorder.stop()
        _state.update { it.copy(recording = null) }
        if (captured == null) return notify("Nothing was recorded because no telemetry arrived.")

        val settings = _state.value.settings
        val now = Clock.System.now().toEpochMilliseconds()
        val header = MissionHeader(
            id = newId(now),
            name = "Mission ${formatTimestamp(now)}",
            createdAtUnixMs = now,
            robotId = settings.robotId,
            sourceType = if (settings.mode == ConnectionMode.WATCH) ExperimentSourceType.PLATFORM_STREAM else ExperimentSourceType.SIMULATOR,
            source = when (settings.mode) {
                ConnectionMode.SIMULATOR -> "Built-in simulator"
                ConnectionMode.RELAY -> "Built-in simulator, relayed through ${settings.serverUrl}"
                ConnectionMode.WATCH -> "Live stream from ${settings.serverUrl}"
            },
            frameCount = captured.frameCount,
            durationMs = captured.durationMs
        )
        attempt("The mission could not be saved") {
            saveMission(header, captured)
            notify("${header.name} saved.")
        }
    }

    fun importMission() = attempt("The mission could not be imported") {
        val text = platform.openFile() ?: return@attempt
        val loaded = withContext(Dispatchers.Default) { MissionFile.decode(text) }
        val header = loaded.header.copy(
            // A fresh ID keeps an import from replacing a mission that is already here.
            id = newId(Clock.System.now().toEpochMilliseconds()),
            frameCount = loaded.recording.frameCount,
            durationMs = loaded.recording.durationMs
        )
        saveMission(header, loaded.recording)
        notify("${header.name} imported.")
    }

    private suspend fun saveMission(header: MissionHeader, recording: MissionRecording) {
        val text = withContext(Dispatchers.Default) { MissionFile.encode(header, recording) }
        platform.store.write(missionFile(header.id), text)
        refreshMissions()
    }

    private suspend fun refreshMissions() {
        val headers = platform.store.runCatching {
            list().filter { it.endsWith(MISSION_SUFFIX) }.mapNotNull { name ->
                runCatching { readFirstLine(name)?.let(MissionFile::decodeHeader) }.getOrNull()
                    // Files are looked up by ID, so one whose name and header disagree cannot be opened.
                    ?.takeIf { missionFile(it.id) == name }
            }
        }.getOrElse { return notify("Saved missions could not be read.") }
        _state.update { it.copy(missions = headers.sortedByDescending(MissionHeader::createdAtUnixMs)) }
    }

    private suspend fun loadMission(id: String): LoadedMission {
        val text = platform.store.read(missionFile(id)) ?: throw MissionFormatException("The mission file is missing.")
        return withContext(Dispatchers.Default) { MissionFile.decode(text) }
    }

    fun openMission(id: String) = attempt("The mission could not be opened") {
        val mission = loadMission(id)
        _state.update { it.copy(player = Player(mission, mission.recording.summarize())) }
        runPlayer()
    }

    fun deleteMission(id: String) = attempt("The mission could not be deleted") {
        if (_state.value.player?.mission?.header?.id == id) closePlayer()
        platform.store.delete(missionFile(id))
        refreshMissions()
        notify("Mission deleted.")
    }

    fun exportMission(header: MissionHeader, asCsv: Boolean) = attempt("The mission could not be exported") {
        val saved = if (asCsv) {
            platform.saveFile("${header.id}.csv", "text/csv", loadMission(header.id).recording.toCsv())
        } else {
            val text = platform.store.read(missionFile(header.id)) ?: throw MissionFormatException("The mission file is missing.")
            platform.saveFile(missionFile(header.id), "application/x-ndjson", text)
        }
        if (saved) notify("${header.name} exported.")
    }

    // endregion
    // region Replay

    fun togglePlay() {
        updatePlayer {
            val restart = !it.playing && it.positionMs >= it.durationMs
            it.copy(playing = !it.playing, positionMs = if (restart) 0 else it.positionMs)
        }
        runPlayer()
    }

    fun seek(positionMs: Long) = updatePlayer { it.copy(positionMs = positionMs.coerceIn(0, it.durationMs)) }
    fun setReplaySpeed(speed: Float) = updatePlayer { it.copy(speed = speed) }

    fun closePlayer() {
        playerJob?.cancel()
        _state.update { it.copy(player = null) }
    }

    private fun updatePlayer(change: (Player) -> Player) = _state.update { it.copy(player = it.player?.let(change)) }

    private fun runPlayer() {
        playerJob?.cancel()
        playerJob = scope.launch {
            var last = TimeSource.Monotonic.markNow()
            while (_state.value.player?.playing == true) {
                delay(50)
                val now = TimeSource.Monotonic.markNow()
                val elapsedMs = (now - last).inWholeMilliseconds
                last = now
                updatePlayer { player ->
                    if (!player.playing) return@updatePlayer player
                    val position = (player.positionMs + (elapsedMs * player.speed).toLong()).coerceAtMost(player.durationMs)
                    player.copy(positionMs = position, playing = position < player.durationMs)
                }
            }
        }
    }

    // endregion
    // region Robustness

    /** What the frames on screen came from. Unknown details are stated as unknown, never filled in. */
    fun provenance(): InputProvenance {
        val state = _state.value
        val player = state.player
        return when {
            player != null -> InputProvenance(
                player.mission.header.sourceType, "mission-${player.mission.header.id}", "not reported", "not reported"
            )
            state.settings.mode == ConnectionMode.WATCH ->
                InputProvenance(ExperimentSourceType.PLATFORM_STREAM, state.settings.robotId, "not reported", "not reported")
            else -> InputProvenance.SIMULATOR
        }
    }

    fun runSweep(confidenceThreshold: Float) {
        val state = _state.value
        val player = state.player
        val frames = player?.mission?.recording?.frames?.map { it.telemetry } ?: state.liveFrames
        if (frames.isEmpty() || state.sweepRunning) return
        val provenance = provenance()
        _state.update { it.copy(sweepRunning = true) }
        attempt("The comparison failed") {
            try {
                val now = Clock.System.now().toEpochMilliseconds()
                val report = withContext(Dispatchers.Default) {
                    runRobustnessSweep(
                        frames, "NRC-${newId(now)}", now,
                        inputDescription = player?.mission?.header?.name ?: "Latest live telemetry",
                        confidenceThreshold = confidenceThreshold,
                        provenance = provenance
                    )
                }
                _state.update { it.copy(sweep = report) }
            } finally {
                _state.update { it.copy(sweepRunning = false) }
            }
        }
    }

    fun clearSweep() = _state.update { it.copy(sweep = null) }

    fun exportReport(report: RobustnessSweepReport, asJson: Boolean) = attempt("The report could not be exported") {
        val saved = if (asJson) {
            platform.saveFile("${report.experimentId}.json", "application/json", prettyJson.encodeToString(report))
        } else {
            platform.saveFile("${report.experimentId}.md", "text/markdown", report.toMarkdown())
        }
        if (saved) notify("Report exported.")
    }

    fun publishReport(report: RobustnessSweepReport) {
        val client = api ?: return
        attempt("The report could not be published") {
            remote(client) { client.publishReport("Condition comparison ${formatTimestamp(report.createdAtUnixMs)}", report) }.getOrThrow()
            notify("Report published to the server.")
            refreshExperiments()
        }
    }

    // endregion
    // region Experiments

    fun refreshExperiments() {
        val client = api ?: return
        _state.update { it.copy(experiments = it.experiments.copy(loading = true, error = null)) }
        scope.launch {
            val result = remote(client) { client.experiments() }
            _state.update { current ->
                current.copy(
                    experiments = current.experiments.copy(
                        loading = false,
                        error = result.exceptionOrNull()?.message,
                        items = result.getOrDefault(current.experiments.items)
                    )
                )
            }
        }
    }

    fun selectExperiment(id: String?) {
        val client = api ?: return
        _state.update { it.copy(experiments = it.experiments.copy(selectedId = id, runs = null, error = null)) }
        if (id == null) return
        scope.launch {
            val result = remote(client) { client.runs(id) }
            _state.update { current ->
                // Another experiment may have been opened while this one was loading.
                if (current.experiments.selectedId != id) current
                else current.copy(experiments = current.experiments.copy(runs = result.getOrNull(), error = result.exceptionOrNull()?.message))
            }
        }
    }

    // endregion

    fun notify(message: String) = _state.update { it.copy(notice = message) }
    fun clearNotice() = _state.update { it.copy(notice = null) }

    private suspend fun <T> remote(client: NrcApiClient, block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(IllegalStateException(client.describe(failure)))
    }

    private fun attempt(problem: String, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                notify("$problem. ${failure.message.orEmpty()}".trim())
            }
        }
    }

    private fun newId(now: Long): String = now.toString(36) + "-" + Random.nextInt(36 * 36, 36 * 36 * 36).toString(36)

    private fun missionFile(id: String) = id + MISSION_SUFFIX

    private companion object {
        const val SETTINGS_FILE = "settings.json"
        const val MISSION_SUFFIX = ".nrc.jsonl"
        val json = Json { ignoreUnknownKeys = true }
        val prettyJson = Json { prettyPrint = true; encodeDefaults = true }
    }
}

internal const val STALE_AFTER_MS = 3_000L

/**
 * The server replays its last snapshot to every new viewer, so one frame proves nothing about now:
 * the link counts as live only from the second frame on.
 */
internal fun linkStatus(connection: TelemetryConnectionState, framesThisConnection: Int, sinceLastFrameMs: Long): LinkStatus =
    when (connection) {
        TelemetryConnectionState.CONNECTED -> when {
            framesThisConnection == 0 -> LinkStatus.WAITING
            framesThisConnection == 1 || sinceLastFrameMs > STALE_AFTER_MS -> LinkStatus.STALE
            else -> LinkStatus.LIVE
        }
        TelemetryConnectionState.DISCONNECTED, TelemetryConnectionState.CONNECTING -> LinkStatus.CONNECTING
        TelemetryConnectionState.RECONNECTING, TelemetryConnectionState.FAILED -> LinkStatus.OFFLINE
    }
