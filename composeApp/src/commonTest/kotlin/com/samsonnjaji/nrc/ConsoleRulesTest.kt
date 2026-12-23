package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.STALE_AFTER_MS
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.app.linkStatus
import com.samsonnjaji.nrc.data.demo.DemoTelemetryEngine
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.data.platform.problem
import com.samsonnjaji.nrc.data.telemetry.reconnectDelayMs
import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsoleRulesTest {
    @Test
    fun aReplayedServerSnapshotIsNeverShownAsLive() {
        val connected = TelemetryConnectionState.CONNECTED
        assertEquals(LinkStatus.WAITING, linkStatus(connected, 0, 0))
        assertEquals(LinkStatus.STALE, linkStatus(connected, 1, 0))
        assertEquals(LinkStatus.LIVE, linkStatus(connected, 2, 100))
        assertEquals(LinkStatus.STALE, linkStatus(connected, 50, STALE_AFTER_MS + 1))
        assertEquals(LinkStatus.OFFLINE, linkStatus(TelemetryConnectionState.RECONNECTING, 50, 0))
    }

    @Test
    fun plainHttpIsLimitedToThisDevice() {
        fun check(url: String, servedFrom: String? = null) =
            AppSettings(mode = ConnectionMode.WATCH, serverUrl = url).problem(servedFrom)
        listOf("http://127.0.0.1:8080", "http://localhost:8080/", "https://nrc.example.org").forEach { assertNull(check(it), it) }
        listOf("http://nrc.example.org", "http://localhost.evil.org", "nrc.example.org", "https://a b", "https://user@host", "")
            .forEach { assertNotNull(check(it), it) }
        assertNull(check("http://lab.local:8080", servedFrom = "http://lab.local:8080"))
        assertNotNull(AppSettings(mode = ConnectionMode.WATCH, robotId = "../x").problem())
        assertNotNull(AppSettings(mode = ConnectionMode.WATCH, accessToken = "a b").problem())
    }

    @Test
    fun reconnectWaitsLongerEachTimeUpToALimit() {
        assertEquals(500, reconnectDelayMs(0, 1f))
        assertEquals(4_000, reconnectDelayMs(3, 1f))
        assertEquals(15_000, reconnectDelayMs(99, 1f))
        assertEquals(7_500, reconnectDelayMs(99, 0f))
    }

    @Test
    fun simulatorIsRepeatableStaysOnItsPathAndHoldsTheStop() {
        val first = DemoTelemetryEngine()
        val second = DemoTelemetryEngine()
        var sawDetection = false
        repeat(600) {
            first.step()
            second.step()
            val now = first.telemetry.value
            assertEquals(1.1f, hypot(now.xMeters, now.yMeters), 0.01f)
            assertTrue(now.lidar.all { it.distanceMeters in 0.05f..8.1f })
            assertTrue(now.events.all { it.x in 0f..1f && it.y in 0f..1f })
            sawDetection = sawDetection || now.detections.isNotEmpty()
        }
        assertEquals(first.telemetry.value, second.telemetry.value)
        assertTrue(sawDetection)

        first.triggerEmergencyStop()
        first.setTargetSpeed(0.5f)
        repeat(5) { first.step() }
        assertEquals(0f, first.telemetry.value.linearVelocityMps)
        first.resetEmergencyStop()
        repeat(5) { first.step() }
        assertEquals(0f, first.telemetry.value.linearVelocityMps, "resetting the stop must not start the robot")
    }

    @Test
    fun numbersKeepTheirWidth() {
        assertEquals("0.30", 0.3f.fixed(2))
        assertEquals("-0.05", (-0.05f).fixed(2))
        assertEquals("0.00", (-0.001f).fixed(2))
        assertEquals("12", 12.4f.fixed(0))
        assertEquals("no data", Float.NaN.fixed(1))
        assertEquals("1970-01-01 00:00 UTC", formatTimestamp(0))
    }
}
