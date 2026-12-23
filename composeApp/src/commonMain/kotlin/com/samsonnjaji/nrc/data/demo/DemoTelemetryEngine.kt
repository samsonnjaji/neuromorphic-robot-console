package com.samsonnjaji.nrc.data.demo

import com.samsonnjaji.nrc.core.safety.SafetyEnvelope
import com.samsonnjaji.nrc.data.telemetry.NrcTelemetrySource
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Hardware-free 10 Hz simulator: a robot circles a walled room past furniture, door frames and a walking person.
 * LiDAR, camera events and detections all come from that one scene, so they agree with each other.
 * The same number of steps always gives the same telemetry.
 */
class DemoTelemetryEngine(
    private val safety: SafetyEnvelope = SafetyEnvelope()
) : NrcTelemetrySource {
    private var previousBearings = emptyMap<Int, Float>()
    private var tick = 0L

    private val _telemetry = MutableStateFlow(
        snapshot(RobotTelemetry(targetSpeedMps = 0.35f, xMeters = PATH_RADIUS, headingRadians = HALF_PI), 0L)
    )
    override val telemetry: StateFlow<RobotTelemetry> = _telemetry.asStateFlow()

    private val _connection = MutableStateFlow(TelemetryConnectionState.DISCONNECTED)
    override val connection: StateFlow<TelemetryConnectionState> = _connection.asStateFlow()

    private var job: Job? = null

    override fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        _connection.value = TelemetryConnectionState.CONNECTED
        job = scope.launch {
            while (isActive) {
                delay(STEP_MS)
                step()
            }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
        _connection.value = TelemetryConnectionState.DISCONNECTED
    }

    fun step() {
        tick += 1
        _telemetry.value = snapshot(_telemetry.value, tick)
    }

    fun setTargetSpeed(requestedMps: Float) {
        val current = _telemetry.value
        _telemetry.value = current.copy(targetSpeedMps = safety.limitLinearSpeed(requestedMps, current.emergencyStop))
    }

    fun triggerEmergencyStop() {
        _telemetry.value = _telemetry.value.copy(emergencyStop = true, targetSpeedMps = 0f, linearVelocityMps = 0f)
    }

    /** Clears the stop but leaves the target speed at zero, so the robot never moves off by itself. */
    fun resetEmergencyStop() {
        _telemetry.value = _telemetry.value.copy(emergencyStop = false)
    }

    fun toggleMission() {
        _telemetry.value = _telemetry.value.copy(missionRunning = !_telemetry.value.missionRunning)
    }

    private fun snapshot(previous: RobotTelemetry, step: Long): RobotTelemetry {
        val seconds = step * STEP_MS / 1000f
        val target = safety.limitLinearSpeed(previous.targetSpeedMps, previous.emergencyStop)
        val velocity = if (previous.missionRunning && !previous.emergencyStop) target * 0.96f else 0f
        val turnRate = velocity / PATH_RADIUS
        val heading = previous.headingRadians + if (step == 0L) 0f else turnRate * STEP_MS / 1000f
        val x = PATH_RADIUS * cos(heading - HALF_PI)
        val y = PATH_RADIUS * sin(heading - HALF_PI)

        val random = Random(step)
        val obstacles = FURNITURE + Obstacle("Pedestrian", 1.6f * sin(seconds * 0.45f), 1.8f, 0.24f)
        val lidar = List(LIDAR_RAYS) { index ->
            val angle = index * 2f * PI.toFloat() / LIDAR_RAYS
            val range = castRay(x, y, heading + angle, obstacles) + (random.nextFloat() - 0.5f) * 0.02f
            LidarPoint(angle, range.coerceAtLeast(0.05f))
        }

        val visible = obstacles.mapNotNull { it.seenFrom(x, y, heading) }.sortedBy { it.distance }
        // Door frames give the camera edges to see but are part of the room, so nothing detects them.
        val edges = visible + DOOR_FRAMES.mapNotNull { it.seenFrom(x, y, heading) }
        val events = edges.flatMap { edgeEvents(it, random) } +
            List(NOISE_EVENTS) { EventSample(random.nextFloat(), random.nextFloat(), if (random.nextBoolean()) 1 else -1) }
        previousBearings = edges.associate { it.id to it.bearing }

        val activity = (events.size.toFloat() / MAX_EVENTS).coerceIn(0f, 1f)
        val wobble = sin(seconds * 2.3f)
        return previous.copy(
            sequence = step,
            timestampMs = step * STEP_MS,
            batteryPercent = (100 - step / 900).coerceAtLeast(12).toInt(),
            targetSpeedMps = target,
            linearVelocityMps = velocity,
            angularVelocityRadS = turnRate,
            xMeters = x,
            yMeters = y,
            headingRadians = heading,
            cpuLoadPercent = (24 + 38 * activity + 3 * wobble).roundToInt().coerceIn(5, 95),
            inferenceLatencyMs = 6.5f + 7f * activity + 0.5f * wobble,
            eventRateHz = events.size * 300,
            lidar = lidar,
            events = events,
            snnLayers = listOf(
                layer("Event encoder", 128, 0.08f + 0.70f * activity, 48f, wobble),
                layer("ALIF hidden layer", 256, 0.05f + 0.42f * activity, 34f, -wobble),
                layer("Decision layer", 32, 0.06f + 0.16f * visible.size, 60f, wobble)
            ),
            imu = ImuReading(
                accelerationX = 0.03f * wobble,
                accelerationY = velocity * turnRate,
                accelerationZ = 9.81f + 0.02f * sin(seconds * 3.1f),
                angularVelocityZ = turnRate
            ),
            detections = visible.map {
                Detection(it.label, (0.98f - 0.05f * it.distance + 0.01f * wobble).coerceIn(0f, 1f), it.bearing * TO_DEGREES)
            }
        )
    }

    /** An event camera reports change only: a moving object lights up at its edges and a still one vanishes. */
    private fun edgeEvents(seen: SeenObstacle, random: Random): List<EventSample> {
        val movement = seen.bearing - (previousBearings[seen.id] ?: seen.bearing)
        val count = (abs(movement) * EVENTS_PER_RADIAN).roundToInt().coerceAtMost(MAX_EDGE_EVENTS)
        val halfHeight = (0.55f / seen.distance).coerceAtMost(0.46f)
        return List(count) { index ->
            val rightEdge = index % 2 == 0
            val height = random.nextFloat() * 2f - 1f
            // A person's outline narrows above the shoulders; everything else here is a box or a post.
            val outline = if (seen.label != "Pedestrian") 1f else if (height < -0.62f) 0.42f else 0.85f
            val edge = seen.bearing + (if (rightEdge) seen.halfWidth else -seen.halfWidth) * outline
            EventSample(
                x = (0.5f + edge / FIELD_OF_VIEW + (random.nextFloat() - 0.5f) * 0.02f).coerceIn(0f, 1f),
                y = (0.52f + height * halfHeight).coerceIn(0f, 1f),
                polarity = if (rightEdge == (movement > 0f)) 1 else -1
            )
        }
    }

    private fun layer(name: String, neurons: Int, ratio: Float, spikesPerActiveNeuron: Float, wobble: Float): SnnLayerActivity {
        val active = (neurons * (ratio + 0.02f * wobble)).roundToInt().coerceIn(0, neurons)
        return SnnLayerActivity(name, active, neurons, active * spikesPerActiveNeuron, -66f + 12f * active / neurons)
    }

    private data class SeenObstacle(val id: Int, val label: String, val distance: Float, val bearing: Float, val halfWidth: Float)

    private data class Obstacle(val label: String, val x: Float, val y: Float, val radius: Float) {
        /** Bearing is positive to the right of the robot's heading, matching image x. */
        fun seenFrom(robotX: Float, robotY: Float, heading: Float): SeenObstacle? {
            val distance = hypot(x - robotX, y - robotY)
            val offset = heading - atan2(y - robotY, x - robotX)
            val bearing = atan2(sin(offset), cos(offset))
            if (abs(bearing) > FIELD_OF_VIEW / 2f) return null
            return SeenObstacle(hashCode().takeIf { label != "Pedestrian" } ?: 0, label, distance, bearing, asin((radius / distance).coerceAtMost(1f)))
        }
    }

    private fun castRay(x: Float, y: Float, angle: Float, obstacles: List<Obstacle>): Float {
        val dx = cos(angle)
        val dy = sin(angle)
        val wallX = if (abs(dx) < 1e-6f) MAX_RANGE else ((if (dx > 0) ROOM_HALF_X else -ROOM_HALF_X) - x) / dx
        val wallY = if (abs(dy) < 1e-6f) MAX_RANGE else ((if (dy > 0) ROOM_HALF_Y else -ROOM_HALF_Y) - y) / dy
        return obstacles.fold(minOf(wallX, wallY, MAX_RANGE)) { nearest, obstacle ->
            val toX = obstacle.x - x
            val toY = obstacle.y - y
            val along = toX * dx + toY * dy
            val insideSquared = obstacle.radius * obstacle.radius - (toX * toX + toY * toY - along * along)
            if (along <= 0f || insideSquared < 0f) nearest else minOf(nearest, along - sqrt(insideSquared))
        }
    }

    private companion object {
        val FURNITURE = listOf(
            Obstacle("Crate", -2.1f, -1.5f, 0.32f),
            Obstacle("Pillar", 2.35f, 1.3f, 0.2f),
            Obstacle("Chair", 1.9f, -1.7f, 0.26f),
            Obstacle("Cone", -2.4f, 0.7f, 0.16f)
        )
        val DOOR_FRAMES = listOf(
            Obstacle("Frame", 2.95f, -0.5f, 0.05f), Obstacle("Frame", 2.95f, 0.4f, 0.05f),
            Obstacle("Frame", -0.5f, -2.45f, 0.05f), Obstacle("Frame", 0.5f, -2.45f, 0.05f),
            Obstacle("Frame", -2.95f, -0.4f, 0.05f), Obstacle("Frame", -1.2f, 2.45f, 0.05f)
        )
        const val STEP_MS = 100L
        const val LIDAR_RAYS = 120
        const val PATH_RADIUS = 1.1f
        const val ROOM_HALF_X = 3f
        const val ROOM_HALF_Y = 2.5f
        const val MAX_RANGE = 8f
        const val FIELD_OF_VIEW = 1.4f
        const val NOISE_EVENTS = 8
        const val MAX_EDGE_EVENTS = 70
        const val MAX_EVENTS = 220
        const val EVENTS_PER_RADIAN = 1_600f
        const val HALF_PI = (PI / 2).toFloat()
        const val TO_DEGREES = (180 / PI).toFloat()
    }
}
