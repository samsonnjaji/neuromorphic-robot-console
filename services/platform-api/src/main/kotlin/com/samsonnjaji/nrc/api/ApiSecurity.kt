package com.samsonnjaji.nrc.api

import com.samsonnjaji.nrc.api.model.ApiError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.request.host
import io.ktor.server.request.path
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingNode
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest

/** Browsers cannot set an Authorization header on a WebSocket, so the token travels as a subprotocol. */
const val TOKEN_SUBPROTOCOL_PREFIX = "nrc.token."

private val TOKEN_PATTERN = Regex("[A-Za-z0-9._~-]{24,256}")
private val PUBLIC_PATHS = setOf("/api/v1/health", "/api/v1/ready")

/** Fails startup instead of exposing an unauthenticated API beyond this machine. */
fun requireSafeExposure(host: String, token: String?) {
    if (token != null) {
        require(TOKEN_PATTERN.matches(token)) {
            "NRC_API_TOKEN must be 24 to 256 characters from A-Z, a-z, 0-9, '.', '_', '~' and '-'."
        }
        return
    }
    require(InetAddress.getByName(host).isLoopbackAddress) {
        "NRC_API_TOKEN is required when NRC_API_HOST ($host) is reachable from other machines."
    }
}

/** Sends plain http visitors to https when a TLS proxy reports their scheme, so no one types a token on an unencrypted page. */
fun Application.requireHttpsBehindProxy() {
    intercept(ApplicationCallPipeline.Plugins) {
        when (call.request.header(HttpHeaders.XForwardedProto)?.lowercase()) {
            "https" -> call.response.header(HttpHeaders.StrictTransportSecurity, "max-age=31536000")
            "http" -> {
                call.response.header(HttpHeaders.Location, "https://${call.request.host()}${call.request.uri}")
                call.respond(HttpStatusCode.PermanentRedirect)
                finish()
            }
        }
    }
}

/**
 * Attached to the API route instead of matching paths itself: the router decodes escapes and ignores repeated
 * slashes, so a separate path check could be skipped with another spelling such as `//api/v1/robots`.
 */
fun Route.installApiSecurity(token: String?) {
    (this as RoutingNode).intercept(ApplicationCallPipeline.Plugins) {
        if (call.request.path() in PUBLIC_PATHS) return@intercept

        // Without a token only this machine may call. A hostile page can point its own domain here, so reject names.
        if (token == null && !isLocalOrAddress(call.request.host())) {
            call.respond(HttpStatusCode.Forbidden, ApiError("forbidden_host", "Set NRC_API_TOKEN to use the NRC API through a host name."))
            return@intercept finish()
        }

        // WebSockets skip the browser's same-origin policy, so reject pages served by other sites.
        val origin = call.request.header(HttpHeaders.Origin)
        if (origin != null && !call.isSameOrigin(origin)) {
            call.respond(HttpStatusCode.Forbidden, ApiError("forbidden_origin", "This origin may not use the NRC API."))
            return@intercept finish()
        }

        if (token == null) return@intercept
        val offeredProtocol = call.request.header(HttpHeaders.SecWebSocketProtocol)
            ?.split(',')?.map { it.trim() }?.firstOrNull { it.startsWith(TOKEN_SUBPROTOCOL_PREFIX) }
        val bearer = call.request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")
        val presented = bearer ?: offeredProtocol?.removePrefix(TOKEN_SUBPROTOCOL_PREFIX)
        if (presented == null || !MessageDigest.isEqual(presented.toByteArray(), token.toByteArray())) {
            call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
            call.respond(HttpStatusCode.Unauthorized, ApiError("unauthorized", "A valid NRC API token is required."))
            return@intercept finish()
        }
        // The browser closes the socket unless the server confirms the subprotocol it offered.
        if (offeredProtocol != null) call.response.header(HttpHeaders.SecWebSocketProtocol, offeredProtocol)
    }
}

private fun isLocalOrAddress(host: String): Boolean =
    host.equals("localhost", ignoreCase = true) || host.startsWith("[") || ':' in host ||
        Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(host)

private fun ApplicationCall.isSameOrigin(origin: String): Boolean {
    val uri = runCatching { URI(origin) }.getOrNull() ?: return false
    val originPort = if (uri.port != -1) uri.port else if (uri.scheme == "https") 443 else 80
    // A TLS proxy forwards the public Host header, where https has no explicit port.
    val requestPort = request.header(HttpHeaders.Host)?.substringAfterLast(':', "")?.toIntOrNull()
    return uri.host.equals(request.host(), ignoreCase = true) &&
        (requestPort == null || requestPort == originPort)
}
