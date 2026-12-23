package com.samsonnjaji.nrc.data.platform

import kotlinx.serialization.Serializable

const val NEARBY_PORT = 8791
const val NEARBY_PROBE = "NRC?1"

/** A robot that shares itself on this network with `nrc-edge live --nearby`. */
data class NearbyRobot(val robotId: String, val computer: String, val url: String)

@Serializable
private data class NearbyAnswer(val nrc: Int, val name: String = "", val port: Int, val robots: List<String> = emptyList())

/** Reads an answer to a search. Anyone on the network can send one, so what does not fit is ignored. */
fun parseNearbyAnswer(host: String, text: String): List<NearbyRobot> {
    val answer = runCatching { NrcApiClient.json.decodeFromString<NearbyAnswer>(text) }.getOrNull() ?: return emptyList()
    if (answer.nrc != 1 || answer.port !in 1..65_535) return emptyList()
    return answer.robots.map { NearbyRobot(it, answer.name.take(64), "http://$host:${answer.port}") }
        .filter { AppSettings(it.url, it.robotId).problem() == null }
}
