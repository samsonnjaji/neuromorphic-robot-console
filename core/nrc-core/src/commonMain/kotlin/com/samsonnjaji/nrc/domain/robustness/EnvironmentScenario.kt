package com.samsonnjaji.nrc.domain.robustness

import kotlinx.serialization.Serializable

/** The conditions a recording was really made in, as labelled by the operator. */
@Serializable
enum class EnvironmentScenario(val displayName: String) {
    CLEAR("Clear"),
    HEAVY_RAIN("Heavy rain"),
    SNOW("Snow"),
    FOG("Fog"),
    LOW_LIGHT("Low light"),
    DUST_SMOKE("Dust / smoke")
}
