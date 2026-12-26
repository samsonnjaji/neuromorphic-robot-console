package com.samsonnjaji.nrc.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Detection(
    val label: String,
    val confidence: Float,
    /** Positive to the right. Null when the camera's geometry is unknown. */
    val bearingDegrees: Float? = null
)

@Serializable
data class LidarPoint(
    val angleRadians: Float,
    val distanceMeters: Float
)

/** Angles grow to the left, as in ROS. */
@Serializable
data class RadarPoint(
    val angleRadians: Float,
    val distanceMeters: Float,
    /** Along the line of sight; negative comes closer. Null when the radar does not measure it. */
    val speedMps: Float? = null
)

@Serializable
data class EventSample(
    val x: Float,
    val y: Float,
    val polarity: Int
)

@Serializable
data class ImuReading(
    val accelerationX: Float,
    val accelerationY: Float,
    val accelerationZ: Float,
    val angularVelocityZ: Float
)

@Serializable
data class SnnLayerActivity(
    val layerName: String,
    val activeNeurons: Int,
    val neuronCount: Int,
    val spikesPerSecond: Float,
    val meanMembranePotentialMv: Float
) {
    val activeRatio: Float
        get() = if (neuronCount <= 0) 0f
        else (activeNeurons.toFloat() / neuronCount).coerceIn(0f, 1f)
}

/** A picture of one more camera; [name] is where it looks, such as "Left". */
@Serializable
data class NamedPicture(val name: String, val jpeg: String)

/**
 * One telemetry snapshot. Null means the robot does not report that value, or stopped reporting it;
 * publishers must never fill a gap with a plausible number.
 */
@Serializable
data class RobotTelemetry(
    val sequence: Long = 0,
    val timestampMs: Long = 0,
    val batteryPercent: Int? = null,
    val linearVelocityMps: Float? = null,
    val angularVelocityRadS: Float? = null,
    val xMeters: Float? = null,
    val yMeters: Float? = null,
    val headingRadians: Float? = null,
    val cpuLoadPercent: Int? = null,
    val inferenceLatencyMs: Float? = null,
    val eventRateHz: Int? = null,
    val emergencyStop: Boolean? = null,
    /** An empty list means a detector is running and sees nothing. */
    val detections: List<Detection>? = null,
    /** What a second detector sees with the event camera, for comparing the two cameras. */
    val eventDetections: List<Detection>? = null,
    /** A small JPEG in base64, present only in the snapshot that carries a new picture. */
    val cameraJpeg: String? = null,
    /** New pictures of the cameras besides the main one. */
    val otherCameras: List<NamedPicture> = emptyList(),
    val snnLayers: List<SnnLayerActivity> = emptyList(),
    val lidar: List<LidarPoint> = emptyList(),
    val radar: List<RadarPoint> = emptyList(),
    val events: List<EventSample> = emptyList(),
    /** All events of about 33 ms as a PNG in base64, present only in the snapshot that carries a new picture. */
    val eventPicture: String? = null,
    /** A new scan of a 3D LiDAR in base64: centimetres ahead, to the left and up, each a little-endian 16-bit number. */
    val lidarCloud: String? = null,
    val imu: ImuReading? = null
)
