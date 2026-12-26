package com.samsonnjaji.nrc.domain.mission

import com.samsonnjaji.nrc.domain.robustness.EnvironmentScenario
import com.samsonnjaji.nrc.domain.robustness.ExperimentSourceType
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val MISSION_FILE_FORMAT = "nrc-mission"
const val MISSION_FILE_VERSION = 1

@Serializable
enum class MistakeKind(val displayName: String) {
    MISSED("Missed it"),
    FALSE_ALARM("False alarm")
}

/** A moment at which a person saw the robot get something wrong. [eventCamera] is true when the detector on the event camera did. */
@Serializable
data class FieldMark(val offsetMs: Long, val kind: MistakeKind, val eventCamera: Boolean = false)

@Serializable
data class MissionHeader(
    val format: String = MISSION_FILE_FORMAT,
    val version: Int = MISSION_FILE_VERSION,
    val id: String,
    val name: String,
    val createdAtUnixMs: Long,
    val robotId: String,
    val sourceType: ExperimentSourceType,
    /** Where the frames came from, in words the operator sees. */
    val source: String,
    val frameCount: Int,
    val durationMs: Long,
    /** The conditions it was recorded in, or null until the operator says. */
    val condition: EnvironmentScenario? = null,
    /** Null until a person has checked the mission. Empty means checked, and no mistake was seen. */
    val marks: List<FieldMark>? = null,
    /** The marks come from comparing the detections with a dataset's labels, not from a person. */
    val checkedWithLabels: Boolean = false,
    /** The perception model that ran on the robot, as the operator names it. */
    val model: String? = null
)

data class LoadedMission(
    val header: MissionHeader,
    val recording: MissionRecording,
    /** True when the file ended early, for example after an interrupted write or copy. */
    val truncated: Boolean
)

class MissionFormatException(message: String) : Exception(message)

/** Version 1 mission files are JSON Lines: one header line, then one line per telemetry frame. */
object MissionFile {
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun encode(header: MissionHeader, recording: MissionRecording): String = buildString {
        append(json.encodeToString(header)).append('\n')
        recording.frames.forEach { append(json.encodeToString(it)).append('\n') }
    }

    fun decodeHeader(line: String): MissionHeader {
        val header = try {
            json.decodeFromString<MissionHeader>(line)
        } catch (_: SerializationException) {
            throw MissionFormatException("This is not an NRC mission file.")
        } catch (_: IllegalArgumentException) {
            throw MissionFormatException("This is not an NRC mission file.")
        }
        if (header.format != MISSION_FILE_FORMAT) {
            throw MissionFormatException("This is not an NRC mission file.")
        }
        if (header.version != MISSION_FILE_VERSION) {
            throw MissionFormatException(
                "This mission uses file version ${header.version}. This app reads version $MISSION_FILE_VERSION."
            )
        }
        return header
    }

    fun decode(text: String): LoadedMission {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        val header = decodeHeader(lines.firstOrNull() ?: throw MissionFormatException("The mission file is empty."))
        val frames = ArrayList<RecordedTelemetryFrame>(lines.size - 1)
        for (index in 1 until lines.size) {
            val frame = try {
                json.decodeFromString<RecordedTelemetryFrame>(lines[index])
            } catch (_: IllegalArgumentException) {
                // Only the last line can be cut short by an interrupted write; earlier damage is corruption.
                if (index == lines.lastIndex) break
                throw MissionFormatException("The mission file is damaged at line ${index + 1}.")
            }
            val previous = frames.lastOrNull()?.offsetMs ?: 0L
            if (frame.offsetMs < previous) {
                throw MissionFormatException("Frames are out of order at line ${index + 1}.")
            }
            frames += frame
        }
        if (frames.isEmpty()) throw MissionFormatException("The mission file has no readable frames.")
        return LoadedMission(header, MissionRecording(frames), truncated = frames.size < header.frameCount)
    }
}
