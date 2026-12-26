package com.samsonnjaji.nrc.data.telemetry

import com.samsonnjaji.nrc.data.platform.NrcApiClient
import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.transport.EnvelopeValidation
import com.samsonnjaji.nrc.domain.transport.TelemetryEnvelope
import com.samsonnjaji.nrc.domain.transport.TelemetryStreamGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

data class StreamStats(val accepted: Long = 0, val rejected: Long = 0, val missed: Long = 0)

/** Read-only view of one robot through the Platform API. */
class ApiTelemetrySource(
    private val api: NrcApiClient,
    private val robotId: String
) : NrcTelemetrySource {
    private val _telemetry = MutableStateFlow<RobotTelemetry?>(null)
    override val telemetry: StateFlow<RobotTelemetry?> = _telemetry.asStateFlow()

    private val _connection = MutableStateFlow(TelemetryConnectionState.DISCONNECTED)
    override val connection: StateFlow<TelemetryConnectionState> = _connection.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    override val error: StateFlow<String?> = _error.asStateFlow()

    private val _stats = MutableStateFlow(StreamStats())
    override val stats: StateFlow<StreamStats> = _stats.asStateFlow()

    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch { receive() }
    }

    override fun stop() {
        job?.cancel()
        job = null
        _connection.value = TelemetryConnectionState.DISCONNECTED
    }

    private suspend fun CoroutineScope.receive() {
        var failures = 0
        while (isActive) {
            _connection.value =
                if (failures == 0) TelemetryConnectionState.CONNECTING else TelemetryConnectionState.RECONNECTING
            // Sequences are only comparable within one connection.
            val guard = TelemetryStreamGuard(robotId)
            try {
                api.streamTelemetry(robotId, onOpen = {
                    failures = 0
                    _error.value = null
                    _connection.value = TelemetryConnectionState.CONNECTED
                }) { envelope -> accept(guard, envelope) }
                _error.value = "The server closed the stream."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _error.value = api.describe(failure)
            }
            _connection.value = TelemetryConnectionState.RECONNECTING
            delay(reconnectDelayMs(failures++, Random.nextFloat()))
        }
    }

    private fun accept(guard: TelemetryStreamGuard, envelope: TelemetryEnvelope?) {
        val previous = guard.lastSequence()
        val stats = _stats.value
        if (envelope == null || guard.validate(envelope) != EnvelopeValidation.ACCEPTED) {
            _stats.value = stats.copy(rejected = stats.rejected + 1)
            return
        }
        _stats.value = stats.copy(accepted = stats.accepted + 1, missed = stats.missed + missedBetween(previous, envelope.sequence))
        _telemetry.value = envelope.payload
    }
}

/** Senders start counting from the clock, so a very large step is a restart or a sender that does not count, not lost messages. */
internal fun missedBetween(previous: Long, current: Long): Long =
    (current - previous - 1).takeIf { previous >= 0 && it <= 10_000 } ?: 0

/** Doubles from half a second up to 15 seconds, with jitter so many clients do not reconnect together. */
internal fun reconnectDelayMs(failures: Int, jitter: Float): Long {
    val base = (500L shl failures.coerceIn(0, 5)).coerceAtMost(15_000L)
    return (base * (0.5f + 0.5f * jitter)).toLong()
}
