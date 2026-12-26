package com.samsonnjaji.nrc.app

import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.NearbyRobot
import com.samsonnjaji.nrc.data.platform.NrcApiClient
import com.samsonnjaji.nrc.data.platform.NrcApiException
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import com.samsonnjaji.nrc.data.platform.keepingChoicesOf
import com.samsonnjaji.nrc.data.platform.pairingProof
import com.samsonnjaji.nrc.data.platform.parsePairingLink
import com.samsonnjaji.nrc.data.platform.plainCode
import com.samsonnjaji.nrc.data.platform.problem
import com.samsonnjaji.nrc.data.telemetry.ApiTelemetrySource
import com.samsonnjaji.nrc.data.telemetry.NrcTelemetrySource
import com.samsonnjaji.nrc.data.telemetry.StreamStats
import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.domain.health.AlertWatch
import com.samsonnjaji.nrc.domain.health.TelemetryAlert
import com.samsonnjaji.nrc.domain.mission.FieldMark
import com.samsonnjaji.nrc.domain.mission.LoadedMission
import com.samsonnjaji.nrc.domain.mission.MissionFile
import com.samsonnjaji.nrc.domain.mission.MissionFormatException
import com.samsonnjaji.nrc.domain.mission.MissionHeader
import com.samsonnjaji.nrc.domain.mission.MissionRecorder
import com.samsonnjaji.nrc.domain.mission.MissionRecording
import com.samsonnjaji.nrc.domain.mission.MistakeKind
import com.samsonnjaji.nrc.domain.mission.summarize
import com.samsonnjaji.nrc.domain.mission.toCsv
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.robustness.ConditionReport
import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.ExperimentSourceType
import com.samsonnjaji.nrc.domain.robustness.measureMissions
import com.samsonnjaji.nrc.domain.robustness.toHtml
import com.samsonnjaji.nrc.domain.robustness.toMarkdown
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.TimeSource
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Everything the console can do, independent of how it is drawn.
 *
 * It only observes. Nothing here can command a robot, and replay never touches the live source.
 */
class NrcConsole(
    private val scope: CoroutineScope,
    private val platform: NrcPlatform,
    private val sourceFor: (NrcApiClient, String) -> NrcTelemetrySource = ::ApiTelemetrySource
) {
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
            val settings = saved ?: platform.initialSettings
            _state.update { it.copy(settings = settings) }
            connect(settings)
            watchInBackground(settings)
            refreshMissions()
            platform.openedLinks.collect { link ->
                val invite = parsePairingLink(link)
                if (invite == null) notify("This code cannot connect NRC to a robot. Start the robot program again and scan the new code.")
                else _state.update { it.copy(invite = invite) }
            }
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
        if (settings.keepingChoicesOf(previous) != previous) {
            stopRecording()
            connect(settings)
        }
        watchInBackground(settings)
    }

    val canAlertInBackground: Boolean get() = platform.backgroundWatch != null

    fun alertInBackground(on: Boolean) = attempt("Background alerts could not be turned on") {
        if (on && platform.backgroundWatch?.allow() != true) return@attempt notify("Allow notifications for NRC in the phone's settings first.")
        applySettings(_state.value.settings.copy(alertInBackground = on))
    }

    private fun watchInBackground(settings: AppSettings) {
        val background = platform.backgroundWatch ?: return
        if (settings.alertInBackground && source != null) background.start(settings.robotId) else background.stop()
    }

    private fun connect(settings: AppSettings) {
        sourceJob?.cancel()
        source?.stop()
        api?.close()
        // Saved settings can predate a stricter rule, so they are checked again before anything connects.
        val problem = settings.problem(platform.servedFrom)
        val client = if (problem == null) NrcApiClient(settings.serverUrl, settings.accessToken, settings.certificate) else null
        val next = client?.takeIf { settings.robotId.isNotEmpty() }?.let { sourceFor(it, settings.robotId) }
        api = client
        source = next
        _state.update {
            it.copy(
                liveFrames = emptyList(), stats = StreamStats(),
                linkError = problem.takeIf { settings.serverUrl.isNotEmpty() },
                link = when {
                    client == null -> LinkStatus.NOT_SET_UP
                    next == null -> LinkStatus.NO_ROBOT
                    else -> LinkStatus.CONNECTING
                },
                experiments = ExperimentsState(), robots = RobotsState(), blackBox = emptyList()
            )
        }
        if (client != null && next == null) refreshRobots()
        if (next == null) return
        sourceJob = scope.launch {
            val started = TimeSource.Monotonic.markNow()
            var lastFrame = started
            var framesThisConnection = 0
            val watch = AlertWatch()
            fun tell(alert: TelemetryAlert) {
                if (_state.value.settings.alertInBackground) platform.backgroundWatch?.alert("${settings.robotId}: ${alert.title}", alert.detail)
            }
            next.start(this)
            launch {
                next.telemetry.collect { snapshot ->
                    if (snapshot == null) return@collect
                    lastFrame = TimeSource.Monotonic.markNow()
                    framesThisConnection += 1
                    onLiveFrame(snapshot)
                    watch.started(snapshot, started.elapsedNow().inWholeMilliseconds).forEach(::tell)
                }
            }
            launch { next.connection.collect { if (it != TelemetryConnectionState.CONNECTED) framesThisConnection = 0 } }
            launch {
                while (isActive) {
                    val status = linkStatus(next.connection.value, framesThisConnection, lastFrame.elapsedNow().inWholeMilliseconds)
                    _state.update { it.copy(link = status, linkError = next.error.value, stats = next.stats.value) }
                    watch.connection(status == LinkStatus.LIVE, started.elapsedNow().inWholeMilliseconds)?.let(::tell)
                    delay(250)
                }
            }
        }
    }

    private fun onLiveFrame(snapshot: RobotTelemetry) {
        if (recorder.isRecording) recorder.append(snapshot)
        _state.update { current ->
            current.copy(
                liveFrames = (current.liveFrames + snapshot).takeLast(ConsoleState.HISTORY_FRAMES),
                recording = current.recording?.copy(frameCount = recorder.frameCount, durationMs = recorder.durationMs)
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
            // The settings may have changed while the old server was answering.
            if (api !== client) return@launch
            _state.update { it.copy(robots = RobotsState(error = result.exceptionOrNull()?.message, items = result.getOrNull())) }
        }
    }

    // endregion
    // region Robots on this network

    val canSearchNearby: Boolean get() = platform.searchNearby != null

    fun searchNearby() {
        val search = platform.searchNearby ?: return
        if (_state.value.nearby.searching) return
        _state.update { it.copy(nearby = it.nearby.copy(searching = true, error = null)) }
        scope.launch {
            val nearby = try {
                NearbyState(items = search())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                NearbyState(error = failure.message ?: "This network could not be searched.")
            }
            _state.update { it.copy(nearby = nearby) }
        }
    }

    /** Checks the code with the robot before anything is saved, so a typing mistake costs nothing. */
    fun watchNearby(robot: NearbyRobot, code: String) {
        val token = code.filterNot(Char::isWhitespace)
        pair(AppSettings(serverUrl = robot.url, robotId = robot.robotId, accessToken = token, certificate = robot.certificate.orEmpty()), robot.proof)
    }

    fun answerInvite(accept: Boolean) {
        val invite = _state.value.invite ?: return
        _state.update { it.copy(invite = null) }
        // The QR code came from the robot's own screen, so its certificate needs no further proof.
        if (accept) pair(invite.settings, proof = null, scanned = true)
    }

    private fun pair(robot: AppSettings, proof: String?, scanned: Boolean = false) {
        if (_state.value.nearby.pairing) return
        val current = _state.value.settings
        val settings = robot.copy(server = current.server ?: current.takeIf { it.serverUrl.isNotEmpty() })
        val name = robot.robotId.ifEmpty { "the robot" }
        if (settings.accessToken.isEmpty() || problemWith(settings) != null) {
            return _state.update { it.copy(nearby = it.nearby.copy(error = "Type the code as the robot shows it, for example ABCD-2345.")) }
        }
        _state.update { it.copy(nearby = it.nearby.copy(pairing = true, error = null)) }
        scope.launch {
            val wrongCode = "That is not the code of $name. Check it on the robot."
            // Without this proof another device could answer the search in the robot's name and receive the code.
            val proven = robot.certificate.isEmpty() || scanned ||
                withContext(Dispatchers.Default) { pairingProof(plainCode(robot.accessToken), robot.certificate) } == proof
            val error = if (!proven) wrongCode else check(settings, name, wrongCode)
            _state.update { it.copy(nearby = it.nearby.copy(pairing = false, error = error)) }
            if (error == null) applySettings(settings.keepingChoicesOf(_state.value.settings)) else if (scanned) notify(error)
        }
    }

    private suspend fun check(settings: AppSettings, name: String, wrongCode: String): String? {
        val client = NrcApiClient(settings.serverUrl, settings.accessToken, settings.certificate)
        return try {
            client.robots()
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (failure is NrcApiException && failure.status == 401) wrongCode
            else "$name did not answer. Check that it is still on this network, then search again."
        } finally {
            client.close()
        }
    }

    /** Leaves the nearby robot for the server that was used before. */
    fun returnToServer() {
        val current = _state.value.settings
        current.server?.let { applySettings(it.keepingChoicesOf(current)) }
    }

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
        val marks = _state.value.recording?.marks.orEmpty()
        _state.update { it.copy(recording = null) }
        if (captured == null) return notify("Nothing was recorded because no telemetry arrived.")

        val settings = _state.value.settings
        val now = Clock.System.now().toEpochMilliseconds()
        val header = MissionHeader(
            id = newId(now),
            name = "Mission ${formatTimestamp(now)}",
            createdAtUnixMs = now,
            robotId = settings.robotId,
            sourceType = ExperimentSourceType.PLATFORM_STREAM,
            source = "Live stream from ${settings.serverUrl}",
            frameCount = captured.frameCount,
            durationMs = captured.durationMs,
            // No taps can also mean that nobody was looking, so that is not saved as "no mistakes".
            marks = marks.ifEmpty { null }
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

    /** A server does not offer these, so any failure means there are none. */
    fun refreshBlackBox() {
        val client = api ?: return
        scope.launch {
            val saved = remote(client) { client.blackBoxRecordings() }.getOrDefault(emptyList())
            if (api === client) _state.update { it.copy(blackBox = saved) }
        }
    }

    /** Copies one from the robot into this device's missions. */
    fun saveBlackBox(recording: MissionHeader) = attempt("The recording could not be copied") {
        val client = api ?: return@attempt
        val text = remote(client) { client.blackBoxRecording(recording.id) }.getOrThrow()
        val loaded = withContext(Dispatchers.Default) { MissionFile.decode(text) }
        // The ID becomes a file name, so it is not taken from the network unchecked.
        if (!BLACK_BOX_ID.matches(loaded.header.id)) throw MissionFormatException("The robot sent an unusable name.")
        saveMission(loaded.header, loaded.recording)
        notify("${loaded.header.name} saved on this device.")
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

    /** Labels a mission with the conditions it was recorded in; null removes the label. */
    fun labelMission(id: String, condition: EnvironmentScenario?) = changeHeader(id) { it.copy(condition = condition) }

    /** Names the perception model that ran on the robot; an empty name removes it. */
    fun nameModel(id: String, model: String) = changeHeader(id) { it.copy(model = model.trim().ifEmpty { null }) }

    /** An empty list says that a person checked the mission and saw no mistake; null says that nobody checked it. */
    fun setMarks(id: String, marks: List<FieldMark>?) = changeHeader(id) { it.copy(marks = marks) }

    private val headerChange = Mutex()

    /** One change at a time: two quick taps must not overwrite each other. */
    private fun changeHeader(id: String, change: (MissionHeader) -> MissionHeader) = attempt("The change could not be saved") {
        headerChange.withLock {
            val mission = _state.value.player?.mission?.takeIf { it.header.id == id } ?: loadMission(id)
            val header = change(mission.header)
            saveMission(header, mission.recording)
            updatePlayer { if (it.mission.header.id == id) it.copy(mission = it.mission.copy(header = header)) else it }
        }
        // The report no longer matches what it was measured from.
        clearReport()
    }

    // endregion
    // region Field test

    /** Marks a mistake at this moment, in the mission being replayed or else in the one being recorded. */
    fun markMistake(kind: MistakeKind, eventCamera: Boolean = false) =
        changeMarks { marks, now -> (marks + FieldMark(now, kind, eventCamera)).sortedBy { it.offsetMs } }

    /** Removes the last mark up to this moment. */
    fun undoMark() = changeMarks { marks, now -> marks.filterIndexed { index, _ -> index != marks.indexOfLast { it.offsetMs <= now } } }

    private fun changeMarks(change: (List<FieldMark>, Long) -> List<FieldMark>) {
        val player = _state.value.player
        if (player != null) {
            changeHeader(player.mission.header.id) { it.copy(marks = change(it.marks.orEmpty(), player.positionMs)) }
        } else {
            _state.update { it.copy(recording = it.recording?.let { progress -> progress.copy(marks = change(progress.marks, progress.durationMs)) }) }
        }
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
    // region Conditions

    /** Measures every labelled mission of this robot, one condition at a time to bound memory. */
    fun compareConditions(confidenceThreshold: Float) {
        val state = _state.value
        val missions = state.comparableMissions
        if (missions.isEmpty() || state.comparing) return
        _state.update { it.copy(comparing = true) }
        attempt("The comparison failed") {
            try {
                val now = Clock.System.now().toEpochMilliseconds()
                val report = withContext(Dispatchers.Default) {
                    measureMissions("NRC-${newId(now)}", now, missions.first().robotId, missions, confidenceThreshold) { loadMission(it.id) }
                }
                _state.update { it.copy(report = report) }
            } finally {
                _state.update { it.copy(comparing = false) }
            }
        }
    }

    fun compareRobot(robotId: String) = _state.update { it.copy(chosenComparison = robotId, report = null) }

    fun clearReport() = _state.update { it.copy(report = null) }

    fun exportProof(report: ConditionReport) = attempt("The report could not be exported") {
        if (platform.saveFile("${report.id}.html", "text/html", report.toHtml(formatTimestamp(report.createdAtUnixMs)))) notify("Proof report saved. Open it in any browser.")
    }

    fun exportReport(report: ConditionReport, asJson: Boolean) = attempt("The report could not be exported") {
        val saved = if (asJson) {
            platform.saveFile("${report.id}.json", "application/json", prettyJson.encodeToString(report))
        } else {
            platform.saveFile("${report.id}.md", "text/markdown", report.toMarkdown())
        }
        if (saved) notify("Report exported.")
    }

    fun publishReport(report: ConditionReport) {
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
        val BLACK_BOX_ID = Regex("bb-[0-9a-f]{1,16}-[0-9a-f]{4}")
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
