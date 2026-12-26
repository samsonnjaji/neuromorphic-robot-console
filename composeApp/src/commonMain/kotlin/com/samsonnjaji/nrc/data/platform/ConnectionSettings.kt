package com.samsonnjaji.nrc.data.platform

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeChoice { SYSTEM, LIGHT, DARK }

@Serializable
data class AppSettings(
    /** Empty until the operator connects a server. */
    val serverUrl: String = "",
    /** Empty until the operator chooses a robot. */
    val robotId: String = "",
    val accessToken: String = "",
    /** The SHA-256 of the certificate of a paired robot. Empty for a server, whose certificate an authority vouches for. */
    val certificate: String = "",
    val theme: ThemeChoice = ThemeChoice.DARK,
    /** Keep watching and send notifications while the app is not on screen. */
    val alertInBackground: Boolean = false,
    /** The server to return to after watching a nearby robot. */
    val server: AppSettings? = null
)

/** Choices about this app that stay the same whichever robot or server it watches. */
fun AppSettings.keepingChoicesOf(other: AppSettings): AppSettings = copy(theme = other.theme, alertInBackground = other.alertInBackground)

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "[::1]", "10.0.2.2")
/** Addresses that exist only inside a private network. */
private val PRIVATE_ADDRESS = Regex("(10(\\.\\d{1,3}){3}|192\\.168(\\.\\d{1,3}){2}|172\\.(1[6-9]|2\\d|3[01])(\\.\\d{1,3}){2}|169\\.254(\\.\\d{1,3}){2})")
private val URL_PATTERN = Regex("(https?)://(\\[[0-9a-fA-F:]+]|[A-Za-z0-9.-]+)(:\\d{1,5})?/?")
private val ROBOT_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")
private val TOKEN_PATTERN = Regex("[A-Za-z0-9._~-]*")

/**
 * Returns what to fix, or null when the settings are usable.
 * [servedFrom] is the origin of the web client, which may always talk to the server that delivered it.
 */
fun AppSettings.problem(servedFrom: String? = null): String? {
    val url = URL_PATTERN.matchEntire(serverUrl)
        ?: return "Enter the server address as https://host or https://host:port."
    val host = url.groupValues[2].lowercase()
    if (url.groupValues[1] == "http" && host !in LOCAL_HOSTS && !PRIVATE_ADDRESS.matches(host) && serverUrl.trimEnd('/') != servedFrom) {
        return "Use https:// for a remote server. Plain http:// works only on this device or your own network."
    }
    if (robotId.isNotEmpty() && !ROBOT_ID_PATTERN.matches(robotId)) return "A robot ID uses letters, numbers, dots, dashes and underscores."
    if (!TOKEN_PATTERN.matches(accessToken)) return "The access token contains characters NRC tokens never use."
    return null
}
