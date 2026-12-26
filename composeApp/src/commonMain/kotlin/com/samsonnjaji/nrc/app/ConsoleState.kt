package com.samsonnjaji.nrc.app

import com.samsonnjaji.nrc.api.model.ExperimentRecord
import com.samsonnjaji.nrc.api.model.ExperimentRunRecord
import com.samsonnjaji.nrc.api.model.RobotStatusRecord
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.NearbyRobot
import com.samsonnjaji.nrc.data.platform.PairingInvite
import com.samsonnjaji.nrc.data.telemetry.StreamStats
import com.samsonnjaji.nrc.domain.mission.FieldMark
import com.samsonnjaji.nrc.domain.mission.LoadedMission
import com.samsonnjaji.nrc.domain.mission.MissionHeader
import com.samsonnjaji.nrc.domain.mission.MissionSummary
import com.samsonnjaji.nrc.domain.mission.frameIndexAt
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.robustness.ConditionReport

enum class LinkStatus { NOT_SET_UP, NO_ROBOT, CONNECTING, WAITING, LIVE, STALE, OFFLINE }

data class RecordingProgress(val frameCount: Int = 0, val durationMs: Long = 0, val marks: List<FieldMark> = emptyList())

data class Player(
    val mission: LoadedMission,
    val summary: MissionSummary?,
    val positionMs: Long = 0,
    val playing: Boolean = true,
    val speed: Float = 1f
) {
    val durationMs: Long get() = mission.recording.durationMs
    val frameIndex: Int get() = mission.recording.frameIndexAt(positionMs)
}

data class ExperimentsState(
    val loading: Boolean = false,
    val error: String? = null,
    val items: List<ExperimentRecord> = emptyList(),
    val selectedId: String? = null,
    val runs: List<ExperimentRunRecord>? = null
)

data class RobotsState(
    val loading: Boolean = false,
    val error: String? = null,
    val items: List<RobotStatusRecord>? = null
)

data class NearbyState(
    val searching: Boolean = false,
    val pairing: Boolean = false,
    val error: String? = null,
    /** Null until the first search ends. */
    val items: List<NearbyRobot>? = null
)

data class ConsoleState(
    val settings: AppSettings,
    val link: LinkStatus = LinkStatus.CONNECTING,
    val linkError: String? = null,
    val stats: StreamStats = StreamStats(),
    /** The most recent live snapshots, oldest first. */
    val liveFrames: List<RobotTelemetry> = emptyList(),
    val recording: RecordingProgress? = null,
    val missions: List<MissionHeader> = emptyList(),
    val player: Player? = null,
    val report: ConditionReport? = null,
    val comparing: Boolean = false,
    val chosenComparison: String? = null,
    val experiments: ExperimentsState = ExperimentsState(),
    val robots: RobotsState = RobotsState(),
    val nearby: NearbyState = NearbyState(),
    /** A scanned QR code that waits for a yes or no. */
    val invite: PairingInvite? = null,
    /** Recordings the robot saved by itself around an alert, and still holds. */
    val blackBox: List<MissionHeader> = emptyList(),
    val notice: String? = null
) {
    /** What the console shows: the replay while one is open, otherwise live telemetry. */
    val frames: List<RobotTelemetry>
        get() = player?.let { open ->
            val end = open.frameIndex + 1
            open.mission.recording.frames.subList((end - HISTORY_FRAMES).coerceAtLeast(0), end).map { it.telemetry }
        } ?: liveFrames

    /** The robot runs a second detector on its event camera, so mistakes are marked for each camera. */
    val twoEyes: Boolean get() = frames.any { it.eventDetections != null }

    /** Every robot, or dataset, with a labelled mission. */
    val comparableRobots: List<String> get() = missions.filter { it.condition != null }.map { it.robotId }.distinct()

    /** The one to compare: chosen by the operator, or else the robot on screen, or else the newest. */
    val comparedRobot: String?
        get() = comparableRobots.let { all -> chosenComparison?.takeIf { it in all } ?: settings.robotId.takeIf { it in all } ?: all.firstOrNull() }

    /** Missions a condition comparison can use: labelled ones of one robot. */
    val comparableMissions: List<MissionHeader>
        get() = comparedRobot.let { robot -> missions.filter { it.condition != null && it.robotId == robot } }

    companion object {
        /** Thirty seconds at 10 Hz. */
        const val HISTORY_FRAMES = 300
    }
}
