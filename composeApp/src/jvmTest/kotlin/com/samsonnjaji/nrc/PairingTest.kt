package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.data.platform.pairingProof
import com.samsonnjaji.nrc.data.platform.parsePairingLink
import com.samsonnjaji.nrc.data.platform.plainCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PairingTest {
    private val certificate = "ab".repeat(32)

    @Test
    fun theProofIsWhatTheRobotSends() {
        // The robot program checks the same value in test_nearby.py.
        assertEquals("a7d3360480944f34a8c711d89dbc0b0ebd2755493bf0a1380ecf58a283337775", pairingProof(plainCode("abcd-2345"), "00ff".repeat(16)))
    }

    @Test
    fun onlyACompleteLinkToThisNetworkIsAccepted() {
        val good = "h=192.168.1.7&p=8791&c=ABCD-2345&f=$certificate&r=rover-01"
        for (start in listOf("https://nrc.sionaglobal.com/pair/#", "https://nrc.sionaglobal.com/pair#", "nrc://pair?")) {
            val settings = assertNotNull(parsePairingLink(start + good), start).settings
            assertEquals(listOf("https://192.168.1.7:8791", "rover-01", "ABCD-2345", certificate), settings.run { listOf(serverUrl, robotId, accessToken, certificate) })
        }
        assertEquals("", parsePairingLink("nrc://pair?" + good.substringBefore("&r="))?.settings?.robotId, "a hub of several robots")
        listOf(
            good.replace("192.168.1.7", "8.8.8.8"), good.replace("192.168.1.7", "evil.example.org"), good.replace("192.168.1.7", "192.168.1.7@evil.org"),
            good.replace(certificate, "ab"), good.replace("ABCD-2345", ""), good.replace("rover-01", "../x"), good.replace("8791", "x"), ""
        ).forEach { assertNull(parsePairingLink("nrc://pair?$it"), it) }
        assertNull(parsePairingLink("https://evil.example.org/pair/#$good"))
        assertNull(parsePairingLink("nrc://pair"))
    }
}
