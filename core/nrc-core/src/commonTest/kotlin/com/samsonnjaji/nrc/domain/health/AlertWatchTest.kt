package com.samsonnjaji.nrc.domain.health

import com.samsonnjaji.nrc.domain.model.LidarPoint
import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AlertWatchTest {
    private val watch = AlertWatch()
    private fun titles(telemetry: RobotTelemetry, at: Long) = watch.started(telemetry, at).map { it.title }

    @Test
    fun aProblemIsReportedOnceAndAgainOnlyAfterACalmMinute() {
        val stopped = RobotTelemetry(emergencyStop = true)
        assertEquals(listOf("Emergency stop is on"), titles(stopped, 0))
        assertEquals(emptyList(), titles(stopped, 50_000))
        assertEquals(emptyList(), titles(stopped, 100_000), "it never went away")
        assertEquals(listOf("Emergency stop is on"), titles(stopped, 161_000))
    }

    @Test
    fun aFallingBatteryIsReportedAtBothLevelsAndSmallWarningsStayInTheApp() {
        assertEquals(listOf("Battery low"), titles(RobotTelemetry(batteryPercent = 24), 0))
        assertEquals(listOf("Battery critical"), titles(RobotTelemetry(batteryPercent = 9), 10))
        assertEquals(emptyList(), titles(RobotTelemetry(cpuLoadPercent = 99, lidar = listOf(LidarPoint(0f, 0.1f))), 20))
    }

    @Test
    fun onlyARobotThatWasLiveCanBeLost() {
        assertNull(watch.connection(false, 0))
        assertNull(watch.connection(false, 60_000), "it never answered")
        assertNull(watch.connection(true, 61_000))
        assertNull(watch.connection(false, 62_000))
        assertNull(watch.connection(false, 71_000))
        assertNotNull(watch.connection(false, 72_000))
        assertNull(watch.connection(false, 90_000))
    }
}
