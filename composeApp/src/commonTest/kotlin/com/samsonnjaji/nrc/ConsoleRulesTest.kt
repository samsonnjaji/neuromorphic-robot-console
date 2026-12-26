package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.STALE_AFTER_MS
import com.samsonnjaji.nrc.app.eventRate
import com.samsonnjaji.nrc.app.fixed
import com.samsonnjaji.nrc.app.formatTimestamp
import com.samsonnjaji.nrc.app.linkStatus
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.problem
import com.samsonnjaji.nrc.data.telemetry.missedBetween
import com.samsonnjaji.nrc.data.telemetry.reconnectDelayMs
import com.samsonnjaji.nrc.data.transport.TelemetryConnectionState
import com.samsonnjaji.nrc.presentation.lidarCloud
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
    fun plainHttpIsLimitedToThisDeviceAndNetwork() {
        fun check(url: String, servedFrom: String? = null) =
            AppSettings(serverUrl = url).problem(servedFrom)
        listOf("http://127.0.0.1:8080", "http://localhost:8080/", "https://nrc.example.org", "http://192.168.1.7:8791", "http://10.0.0.4", "http://172.20.3.4:80").forEach { assertNull(check(it), it) }
        listOf("http://nrc.example.org", "http://localhost.evil.org", "http://192.168.1.7.evil.org", "http://172.32.0.1", "http://8.8.8.8", "nrc.example.org", "https://a b", "https://user@host", "")
            .forEach { assertNotNull(check(it), it) }
        assertNull(check("http://lab.local:8080", servedFrom = "http://lab.local:8080"))
        val local = AppSettings(serverUrl = "http://localhost:8080")
        assertNull(local.problem(), "a robot can be chosen later")
        assertNotNull(local.copy(robotId = "../x").problem())
        assertNotNull(local.copy(accessToken = "a b").problem())
    }

    @Test
    fun reconnectWaitsLongerEachTimeUpToALimit() {
        assertEquals(500, reconnectDelayMs(0, 1f))
        assertEquals(4_000, reconnectDelayMs(3, 1f))
        assertEquals(15_000, reconnectDelayMs(99, 1f))
        assertEquals(7_500, reconnectDelayMs(99, 0f))
    }

    @Test
    fun aRestartIsNotCountedAsMissedMessages() {
        assertEquals(0, missedBetween(-1, 1_798_000_000_000_000))
        assertEquals(0, missedBetween(5, 6))
        assertEquals(3, missedBetween(5, 9))
        assertEquals(0, missedBetween(1_798_000_000_000_000, 1_798_000_000_100_000))
    }

    @Test
    fun aLidarScanIsReadInMetres() {
        // 3 m ahead, 1.5 m to the right, 1.7 m below the sensor; then the same place 2 m higher.
        val scan = lidarCloud("LAFq/1b/LAFq/x4A")
        assertEquals(listOf(3f to -1.5f, 3f to -1.5f), scan.map { it.ahead to it.left })
        assertEquals(listOf(0f, 0.5f), scan.map { it.share })
        assertEquals(emptyList(), lidarCloud("not a scan"))
        assertEquals(emptyList(), lidarCloud(""))
    }

    @Test
    fun numbersKeepTheirWidth() {
        assertEquals("0.30", 0.3f.fixed(2))
        assertEquals("-0.05", (-0.05f).fixed(2))
        assertEquals("0.00", (-0.001f).fixed(2))
        assertEquals("12", 12.4f.fixed(0))
        assertEquals("no data", Float.NaN.fixed(1))
        assertEquals(listOf("950", "26.0k", "9.7M"), listOf(950, 26_000, 9_694_577).map(::eventRate))
        assertEquals("1970-01-01 00:00 UTC", formatTimestamp(0))
    }
}
