package com.samsonnjaji.nrc.data.platform

import kotlinx.serialization.Serializable

const val NEARBY_PORT = 8791
const val NEARBY_PROBE = "NRC?1"

/** A robot that shares itself on this network with `nrc-edge live --nearby`. */
data class NearbyRobot(
    val robotId: String, val computer: String, val url: String,
    /** The robot's claim to a certificate. It counts only when [proof] matches the pairing code. Null means no encryption. */
    val certificate: String? = null, val proof: String? = null
)

/** What a scanned QR code offers. The person confirms it before anything connects. */
data class PairingInvite(val settings: AppSettings) {
    val address: String get() = settings.serverUrl.substringAfter("://")
}

@Serializable
private data class NearbyAnswer(val nrc: Int, val name: String = "", val port: Int, val robots: List<String> = emptyList(),
    val cert: String? = null, val proof: String? = null
)

/** Reads an answer to a search. Anyone on the network can send one, so what does not fit is ignored. */
fun parseNearbyAnswer(host: String, text: String): List<NearbyRobot> {
    val answer = runCatching { NrcApiClient.json.decodeFromString<NearbyAnswer>(text) }.getOrNull() ?: return emptyList()
    if (answer.nrc != 1 || answer.port !in 1..65_535) return emptyList()
    // Only a private address can be a robot on this network, encrypted or not.
    if (AppSettings("http://$host:${answer.port}").problem() != null) return emptyList()
    val certificate = answer.cert?.takeIf(FINGERPRINT::matches)
    val scheme = if (certificate == null) "http" else "https"
    return answer.robots.map { NearbyRobot(it, answer.name.take(64), "$scheme://$host:${answer.port}", certificate, answer.proof) }
        .filter { AppSettings(it.url, it.robotId).problem() == null }
}

private val FINGERPRINT = Regex("[0-9a-f]{64}")

/** Reads the link in a robot's QR code. Links come from anywhere, so one that points outside this network is refused. */
fun parsePairingLink(link: String): PairingInvite? {
    val (start, rest) = link.split('#', '?', limit = 2).takeIf { it.size == 2 } ?: return null
    if (start.trimEnd('/') !in setOf("https://nrc.sionaglobal.com/pair", "nrc://pair")) return null
    val parts = rest.split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val address = "${parts["h"]}:${parts["p"]}"
    val settings = AppSettings(
        serverUrl = "https://$address", robotId = parts["r"].orEmpty(), accessToken = parts["c"].orEmpty(),
        certificate = parts["f"]?.takeIf(FINGERPRINT::matches) ?: return null
    )
    if (AppSettings("http://$address").problem() != null || settings.problem() != null || settings.accessToken.isEmpty()) return null
    return PairingInvite(settings)
}

/** The code as both sides count it: without the dash, in capitals. */
fun plainCode(code: String): String = code.replace("-", "").uppercase()
