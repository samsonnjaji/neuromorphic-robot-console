package com.samsonnjaji.nrc.domain.robustness

import kotlinx.serialization.Serializable

/** Declared origin of an experiment's data. Simulated origins exist so such data can never pass as physical. */
@Serializable
enum class ExperimentSourceType {
    SIMULATOR,
    ROS2_LIVE,
    MCAP_RECORDING,
    ROS_BAG_RECORDING,
    CARLA_SIMULATION,
    ISAAC_SIMULATION,

    /** Telemetry read from the Platform API, whose upstream origin is not declared in the envelope. */
    PLATFORM_STREAM
}
