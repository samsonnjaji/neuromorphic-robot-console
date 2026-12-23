package com.samsonnjaji.nrc.data.telemetry

import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * Read-only telemetry source consumed by the console.
 *
 * Sources may be local simulators or remote streams. Actuation remains a separate
 * capability and is intentionally not part of this interface.
 */
interface NrcTelemetrySource {
    /** The latest snapshot, or null until a remote source has delivered one. */
    val telemetry: StateFlow<RobotTelemetry?>
    val connection: StateFlow<TelemetryConnectionState>

    fun start(scope: CoroutineScope)
    fun stop()
}
