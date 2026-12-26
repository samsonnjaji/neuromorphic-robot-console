package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.app.ConsoleState
import com.samsonnjaji.nrc.app.LinkStatus
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.NearbyRobot
import com.samsonnjaji.nrc.data.platform.NrcApiClient
import com.samsonnjaji.nrc.data.platform.parseNearbyAnswer
import com.samsonnjaji.nrc.domain.transport.TelemetryEnvelope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class NearbyRobotsTest {
    @Test
    fun onlyUsableAnswersAreShown() {
        assertEquals(
            listOf(NearbyRobot("rover-01", "pi", "http://192.168.1.7:8791")),
            parseNearbyAnswer("192.168.1.7", """{"nrc":1,"name":"pi","port":8791,"robots":["rover-01","../x",""," "],"new":2}""")
                .filter { it.robotId.isNotEmpty() }
        )
        listOf("", "{}", "[1]", """{"nrc":2,"port":1,"robots":["a"]}""", """{"nrc":1,"port":0,"robots":["a"]}""")
            .forEach { assertEquals(emptyList(), parseNearbyAnswer("192.168.1.7", it), it) }
        // An answer from outside this network would send the code over the internet unencrypted.
        assertEquals(emptyList(), parseNearbyAnswer("8.8.8.8", """{"nrc":1,"port":8791,"robots":["a"]}"""))
    }

    /** The real robot program and the real search, pairing and stream. NRC_TEST_NEARBY_COMMAND starts the program. */
    @Test
    fun aRobotIsFoundPairedAndWatchedWithoutAServer() {
        val command = System.getenv("NRC_TEST_NEARBY_COMMAND") ?: return println("Skipped: NRC_TEST_NEARBY_COMMAND is not set.")
        val program = ProcessBuilder(command.split(' ')).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        try {
            val code = program.inputReader().readLine().substringAfterLast(' ')
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
                val scope = CoroutineScope(dispatcher)
                runBlocking(dispatcher) {
                    try {
                        watchNearby(scope, code)
                    } finally {
                        scope.cancel()
                    }
                }
            }
        } finally {
            program.descendants().forEach { it.destroy() }
            program.destroy()
        }
    }

    private suspend fun watchNearby(scope: CoroutineScope, code: String) {
        val home = AppSettings(serverUrl = "https://nrc.example.org", accessToken = "home-token")
        val console = NrcConsole(scope, FakePlatform(home).apply { searchNearby = ::searchLan })
        console.start()
        console.searchNearby()
        // The program shares nothing until a robot has posted.
        assertEquals(emptyList(), console.await { it.nearby.items != null }.nearby.items)

        val stopped = AtomicBoolean(false)
        val host = System.getenv("NRC_TEST_NEARBY_HOST") ?: "127.0.0.1"
        scope.launch(Dispatchers.IO) {
            val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
            var step = 1
            while (isActive) {
                val frame = fakeFrame(step++).copy(emergencyStop = stopped.get())
                val envelope = TelemetryEnvelope(robotId = "rover-01", sequence = frame.sequence, timestampUnixMs = frame.timestampMs, payload = frame)
                val request = HttpRequest.newBuilder(URI("http://$host:8791/api/v1/robots/rover-01/telemetry"))
                    .header("Authorization", "Bearer $code")
                    .POST(HttpRequest.BodyPublishers.ofString(NrcApiClient.json.encodeToString(envelope))).build()
                check(http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 202)
                delay(50)
            }
        }
        delay(500)
        console.searchNearby()
        val robot = console.await { !it.nearby.searching && it.nearby.items?.size == 1 }.nearby.items!!.single()
        println("Found $robot")
        assertEquals("rover-01", robot.robotId)
        assertNotNull(robot.certificate, "openssl is needed for this test")
        // Another device that claims the robot's name with its own certificate cannot know the code.
        console.watchNearby(robot.copy(certificate = "ab".repeat(32)), code)
        assertContains(console.await { it.nearby.error != null }.nearby.error!!, "not the code")
        assertFailsWith<Exception> { NrcApiClient(robot.url, code, "ab".repeat(32)).robots() }

        console.watchNearby(robot, "ABCD-2222")
        assertContains(console.await { it.nearby.error != null && !it.nearby.pairing }.nearby.error!!, "not the code")
        assertEquals(home, console.state.value.settings)

        console.watchNearby(robot, code.lowercase())
        val live = console.await { it.link == LinkStatus.LIVE && it.liveFrames.size > 20 }
        assertEquals(0, live.stats.rejected)
        assertEquals(87, live.liveFrames.last().batteryPercent)

        if ("--black-box" in System.getenv("NRC_TEST_NEARBY_COMMAND")) {
            stopped.set(true)
            console.await { it.liveFrames.last().emergencyStop == true }
            delay(500)
            console.refreshBlackBox()
            val saved = console.await { it.blackBox.isNotEmpty() }.blackBox.first()
            assertEquals("Black box, emergency stop", saved.name)
            console.saveBlackBox(saved)
            console.await { state -> state.missions.any { it.id == saved.id } }
            console.openMission(saved.id)
            val replayed = console.await { it.player != null }.player!!.mission.recording.frames
            assertEquals(false to true, replayed.first().telemetry.emergencyStop to replayed.last().telemetry.emergencyStop)
        }

        console.returnToServer()
        assertEquals(home, console.state.value.settings)
    }

    private suspend fun NrcConsole.await(condition: (ConsoleState) -> Boolean): ConsoleState =
        withTimeout(15_000) { state.first(condition) }
}
