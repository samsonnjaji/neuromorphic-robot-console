package com.samsonnjaji.nrc.api

import com.samsonnjaji.nrc.domain.model.RobotTelemetry
import com.samsonnjaji.nrc.domain.transport.TelemetryEnvelope
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodedPath
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApiSecurityTest {
    private val token = "test-token-that-is-long-enough"
    private val envelope = NrcJson.encodeToString(
        TelemetryEnvelope(robotId = "r1", sequence = 1, timestampUnixMs = 1, payload = RobotTelemetry(sequence = 1))
    )

    @Test
    fun tokenProtectsEverythingExceptHealthChecks() = testApplication {
        application { module(apiToken = token) }
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/health").status)
        assertEquals(HttpStatusCode.OK, client.get("/api/v1/ready").status)
        listOf(null, "Bearer wrong", token.dropLast(1)).forEach { value ->
            val response = client.get("/api/v1/experiments") { value?.let { header(HttpHeaders.Authorization, it) } }
            assertEquals(HttpStatusCode.Unauthorized, response.status, "Authorization: $value")
        }
        val allowed = client.get("/api/v1/experiments") { header(HttpHeaders.Authorization, "Bearer $token") }
        assertEquals(HttpStatusCode.OK, allowed.status)
    }

    @Test
    fun alternativeSpellingsOfAPathCannotSkipTheToken() = testApplication {
        application { module(apiToken = token) }
        // The router decodes escapes and ignores repeated slashes, so these all reach the same route.
        listOf("//api/v1/experiments", "/%61pi/v1/experiments", "/api//v1/experiments", "/api/v1/%65xperiments").forEach { path ->
            val response = client.get { url { encodedPath = path } }
            assertEquals(HttpStatusCode.Unauthorized, response.status, path)
        }
    }

    @Test
    fun plainHttpThroughAProxyMovesToHttps() = testApplication {
        application { module(apiToken = token) }
        val browser = createClient { followRedirects = false }
        suspend fun via(scheme: String?) = browser.get("/api/v1/health?a=1") {
            header(HttpHeaders.Host, "nrc.example.org")
            scheme?.let { header(HttpHeaders.XForwardedProto, it) }
        }
        val plain = via("http")
        assertEquals(HttpStatusCode.PermanentRedirect, plain.status)
        assertEquals("https://nrc.example.org/api/v1/health?a=1", plain.headers[HttpHeaders.Location])
        assertEquals("max-age=31536000", via("https").headers[HttpHeaders.StrictTransportSecurity])
        // No proxy: a server on this machine or a health check keeps plain http.
        assertEquals(HttpStatusCode.OK, via(null).status)
    }

    @Test
    fun rebindingADomainToThisMachineIsRejectedWithoutAToken() = testApplication {
        application { module() }
        suspend fun via(host: String) = client.get("/api/v1/robots") { header(HttpHeaders.Host, host) }.status
        listOf("localhost:8080", "127.0.0.1:8080", "10.0.2.2:8080", "[::1]:8080").forEach {
            assertEquals(HttpStatusCode.OK, via(it), it)
        }
        listOf("evil.example:8080", "127.0.0.1.evil.example").forEach {
            assertEquals(HttpStatusCode.Forbidden, via(it), it)
        }
    }

    @Test
    fun browserSocketAuthenticatesThroughSubprotocol() = testApplication {
        application { module(apiToken = token) }
        val sockets = createClient { install(WebSockets) }
        assertFailsWith<Exception> { sockets.webSocket("/api/v1/robots/r1/stream") { incoming.receive() } }
        client.post("/api/v1/robots/r1/telemetry") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(envelope)
        }
        val offered = TOKEN_SUBPROTOCOL_PREFIX + token
        sockets.webSocket("/api/v1/robots/r1/stream", { header(HttpHeaders.SecWebSocketProtocol, offered) }) {
            assertEquals(offered, call.response.headers[HttpHeaders.SecWebSocketProtocol])
            assertContains((incoming.receive() as Frame.Text).readText(), "\"robotId\":\"r1\"")
        }
    }

    @Test
    fun otherSitesCannotUseTheApiThroughABrowser() = testApplication {
        application { module() }
        suspend fun from(origin: String) =
            client.get("/api/v1/robots") { header(HttpHeaders.Origin, origin) }.status
        assertEquals(HttpStatusCode.OK, from("http://localhost"))
        listOf("https://evil.example", "http://localhost.evil.example", "null").forEach {
            assertEquals(HttpStatusCode.Forbidden, from(it), it)
        }
    }

    @Test
    fun exposureBeyondLoopbackRequiresAStrongToken() {
        requireSafeExposure("127.0.0.1", null)
        requireSafeExposure("0.0.0.0", token)
        assertFailsWith<IllegalArgumentException> { requireSafeExposure("0.0.0.0", null) }
        assertFailsWith<IllegalArgumentException> { requireSafeExposure("127.0.0.1", "short") }
    }

    @Test
    fun badRequestsGetStructuredErrorsAndARequestId() = testApplication {
        application { module() }
        val broken = client.post("/api/v1/experiments") {
            contentType(ContentType.Application.Json)
            setBody("{\"nope\":")
        }
        assertEquals(HttpStatusCode.BadRequest, broken.status)
        assertContains(broken.bodyAsText(), "invalid_request_body")
        assertEquals(true, broken.headers[HttpHeaders.XRequestId]?.isNotBlank())

        val huge = client.post("/api/v1/experiments") {
            contentType(ContentType.Application.Json)
            setBody("\"" + "x".repeat(2 * 1024 * 1024) + "\"")
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, huge.status)
    }

    @Test
    fun robotListAndReadinessReflectState() = testApplication {
        application { module(databaseReady = { false }) }
        assertEquals("[]", client.get("/api/v1/robots").bodyAsText())
        client.post("/api/v1/robots/r1/telemetry") {
            contentType(ContentType.Application.Json)
            setBody(envelope)
        }
        assertContains(client.get("/api/v1/robots").bodyAsText(), "\"lastSequence\":1")
        val ready = client.get("/api/v1/ready")
        assertEquals(HttpStatusCode.ServiceUnavailable, ready.status)
        assertContains(ready.bodyAsText(), "unreachable")
    }
}
