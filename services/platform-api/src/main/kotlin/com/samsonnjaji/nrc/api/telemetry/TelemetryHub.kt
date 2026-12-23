package com.samsonnjaji.nrc.api.telemetry

import com.samsonnjaji.nrc.api.model.RobotStatusRecord
import com.samsonnjaji.nrc.domain.transport.TelemetryEnvelope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory live fan-out for a single API process. It retains only the latest snapshot
 * plus a bounded buffer; it is not a recording store or durable message broker.
 */
class TelemetryHub {
    private val streams = ConcurrentHashMap<String, MutableSharedFlow<TelemetryEnvelope>>()
    private val robots = ConcurrentHashMap<String, RobotStatusRecord>()

    private fun mutableStream(robotId: String): MutableSharedFlow<TelemetryEnvelope> =
        streams.computeIfAbsent(robotId) {
            MutableSharedFlow(
                replay = 1,
                extraBufferCapacity = 64,
                onBufferOverflow = BufferOverflow.DROP_OLDEST
            )
        }

    fun stream(robotId: String): SharedFlow<TelemetryEnvelope> = mutableStream(robotId)

    /** Robots that have sent telemetry since this process started, most recent first. */
    fun robots(): List<RobotStatusRecord> = robots.values.sortedByDescending { it.lastReceivedAtUnixMs }

    suspend fun publish(envelope: TelemetryEnvelope) {
        robots[envelope.robotId] = RobotStatusRecord(
            robotId = envelope.robotId,
            lastSequence = envelope.sequence,
            lastReceivedAtUnixMs = System.currentTimeMillis(),
            batteryPercent = envelope.payload.batteryPercent,
            emergencyStop = envelope.payload.emergencyStop
        )
        mutableStream(envelope.robotId).emit(envelope)
    }
}
