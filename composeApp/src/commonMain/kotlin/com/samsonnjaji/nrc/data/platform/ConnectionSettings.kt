package com.samsonnjaji.nrc.data.platform

import kotlinx.serialization.Serializable

@Serializable
enum class ConnectionMode { SIMULATOR, WATCH, RELAY }

@Serializable
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    val mode: ConnectionMode = ConnectionMode.SIMULATOR,
    val serverUrl: String = "http://127.0.0.1:8080",
    val robotId: String = "nrc-simulator",
    val accessToken: String = "",
    val theme: ThemeChoice = ThemeChoice.SYSTEM
)

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "[::1]", "10.0.2.2")
private val URL_PATTERN = Regex("(https?)://(\\[[0-9a-fA-F:]+]|[A-Za-z0-9.-]+)(:\\d{1,5})?/?")
private val ROBOT_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")
private val TOKEN_PATTERN = Regex("[A-Za-z0-9._~-]*")

/**
 * Returns what to fix, or null when the settings are usable.
 * [servedFrom] is the origin of the web client, which may always talk to the server that delivered it.
 */
fun AppSettings.problem(servedFrom: String? = null): String? {
    if (mode == ConnectionMode.SIMULATOR) return null
    val url = URL_PATTERN.matchEntire(serverUrl)
        ?: return "Enter the server address as https://host or https://host:port."
    if (url.groupValues[1] == "http" && url.groupValues[2].lowercase() !in LOCAL_HOSTS && serverUrl.trimEnd('/') != servedFrom) {
        return "Use https:// for a remote server. Plain http:// works only for a server on this device."
    }
    if (!ROBOT_ID_PATTERN.matches(robotId)) return "A robot ID uses letters, numbers, dots, dashes and underscores."
    if (!TOKEN_PATTERN.matches(accessToken)) return "The access token contains characters NRC tokens never use."
    return null
}
