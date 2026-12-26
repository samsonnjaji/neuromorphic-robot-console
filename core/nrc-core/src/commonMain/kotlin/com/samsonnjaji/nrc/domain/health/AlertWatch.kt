package com.samsonnjaji.nrc.domain.health

import com.samsonnjaji.nrc.domain.model.RobotTelemetry

/** Decides when a person who is not looking at the app should hear about a robot. Each problem is reported once, when it starts. */
class AlertWatch {
    private val lastSeen = mutableMapOf<String, Long>()
    private var wasLive = false
    private var quietSince: Long? = null

    /** The urgent alerts that start with this snapshot. One that flickers within [CALM_MS] is still the same alert. */
    fun started(telemetry: RobotTelemetry, nowMs: Long): List<TelemetryAlert> {
        val urgent = evaluateAlerts(telemetry).filter { it.urgent }
        val fresh = urgent.filter { alert -> lastSeen[alert.title].let { it == null || nowMs - it > CALM_MS } }
        urgent.forEach { lastSeen[it.title] = nowMs }
        return fresh
    }

    /** Call regularly. A robot that was live and has been silent for [LOST_AFTER_MS] is reported once, until it is live again. */
    fun connection(live: Boolean, nowMs: Long): TelemetryAlert? {
        if (live) {
            wasLive = true
            quietSince = null
            return null
        }
        if (!wasLive) return null
        val since = quietSince ?: nowMs.also { quietSince = it }
        if (nowMs - since < LOST_AFTER_MS) return null
        wasLive = false
        return TelemetryAlert(AlertSeverity.CRITICAL, "Connection lost", "The robot has sent nothing for ${LOST_AFTER_MS / 1000} seconds.")
    }

    companion object {
        const val CALM_MS = 60_000L
        const val LOST_AFTER_MS = 10_000L
    }
}
