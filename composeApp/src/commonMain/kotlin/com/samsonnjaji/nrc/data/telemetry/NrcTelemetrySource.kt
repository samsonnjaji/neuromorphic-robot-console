package com.samsonnjaji.nrc.data.telemetry

import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * Read-only telemetry source consumed by the console.
 *
 * Actuation is a separate capability and is intentionally not part of this interface.
 */
interface NrcTelemetrySource {
    /** The latest snapshot, or null until the source has delivered one. */
    val telemetry: StateFlow<RobotTelemetry?>
    val connection: StateFlow<TelemetryConnectionState>

    /** Why the last connection attempt failed, in words for the operator. */
    val error: StateFlow<String?>
    val stats: StateFlow<StreamStats>

    fun start(scope: CoroutineScope)
    fun stop()
}
