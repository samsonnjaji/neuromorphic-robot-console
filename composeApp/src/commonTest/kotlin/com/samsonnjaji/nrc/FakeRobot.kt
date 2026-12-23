package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.telemetry.NrcTelemetrySource
import com.samsonnjaji.nrc.data.telemetry.StreamStats
import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.domain.model.Detection
import com.samsonnjaji.nrc.domain.model.EventSample
import com.samsonnjaji.nrc.domain.model.ImuReading
import com.samsonnjaji.nrc.domain.model.LidarPoint
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.model.SnnLayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

val CONNECTED_SETTINGS = AppSettings(serverUrl = "http://127.0.0.1:1", robotId = "rover-01")

/** Stands in for the network in tests. It never ships with the app. */
class FakeRobot(private val frame: (Int) -> RobotTelemetry = ::fakeFrame) : NrcTelemetrySource {
    override val telemetry = MutableStateFlow<RobotTelemetry?>(null)
    override val connection = MutableStateFlow(TelemetryConnectionState.DISCONNECTED)
    override val error = MutableStateFlow<String?>(null)
    override val stats = MutableStateFlow(StreamStats())
    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        connection.value = TelemetryConnectionState.CONNECTED
        job = scope.launch {
            var step = 0
            while (isActive) {
                telemetry.value = frame(step++)
                stats.value = StreamStats(accepted = step.toLong())
                delay(20)
            }
        }
    }

    override fun stop() {
        job?.cancel()
    }
}

fun fakeFrame(step: Int): RobotTelemetry {
    val t = step * 0.1f
    val heading = t * 0.3f
    return RobotTelemetry(
        sequence = step.toLong(), timestampMs = step * 100L,
        batteryPercent = 87, linearVelocityMps = 0.34f, angularVelocityRadS = 0.3f,
        xMeters = 1.1f * sin(heading), yMeters = -1.1f * cos(heading), headingRadians = heading,
        cpuLoadPercent = 40 + (8 * sin(t)).toInt(), inferenceLatencyMs = 10f + 2 * sin(t * 1.7f), eventRateHz = 32_000 + (6_000 * sin(t)).toInt(),
        emergencyStop = false,
        detections = listOf(Detection("Cone", 0.86f, 12f), Detection("Crate", 0.74f, -20f)),
        snnLayers = listOf(
            SnnLayerActivity("Event encoder", 60 + (20 * sin(t)).toInt(), 128, 3_100f, -58f),
            SnnLayerActivity("Hidden layer", 90 + (30 * cos(t)).toInt(), 256, 2_600f, -61f)
        ),
        // A square room seen from its middle.
        lidar = List(120) { i ->
            val angle = (2 * PI * i / 120).toFloat()
            LidarPoint(angle, 3f / max(abs(cos(angle + heading)), abs(sin(angle + heading))))
        },
        events = List(120) { i -> EventSample(((i % 4) * 0.22f + 0.1f + t * 0.05f + (i % 3) * 0.004f) % 1f, 0.3f + (i / 4) * 0.014f, if (i % 2 == 0) 1 else -1) },
        imu = ImuReading(0.03f, 0.1f, 9.81f, 0.3f)
    )
}
