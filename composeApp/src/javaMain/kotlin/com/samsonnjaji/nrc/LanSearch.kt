package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.data.platform.NEARBY_PORT
import com.samsonnjaji.nrc.data.platform.NEARBY_PROBE
import com.samsonnjaji.nrc.data.platform.NearbyRobot
import com.samsonnjaji.nrc.data.platform.parseNearbyAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

private const val ROUNDS = 4
private const val ROUND_MS = 500L

/** Asks every network this device is on which robots are there, and collects the answers for two seconds. */
suspend fun searchLan(): List<NearbyRobot> = withContext(Dispatchers.IO) {
    // Each network has its own address for "everyone"; the general one would reach only one network.
    val everyone = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }
    check(everyone.isNotEmpty()) { "This device is not on a Wi-Fi or wired network." }
    // The robot program can also run on this computer.
    val targets = everyone + InetAddress.getByName("127.0.0.1")
    val question = NEARBY_PROBE.encodeToByteArray()
    val found = mutableListOf<NearbyRobot>()
    DatagramSocket().use { socket ->
        socket.broadcast = true
        val answer = DatagramPacket(ByteArray(8_192), 8_192)
        // Wi-Fi drops some broadcasts, so ask more than once.
        repeat(ROUNDS) {
            targets.forEach { runCatching { socket.send(DatagramPacket(question, question.size, it, NEARBY_PORT)) } }
            val end = System.nanoTime() + ROUND_MS * 1_000_000
            while (true) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) break
                socket.soTimeout = left.toInt()
                try {
                    answer.length = answer.data.size
                    socket.receive(answer)
                } catch (_: SocketTimeoutException) {
                    break
                }
                val sender = answer.address as? Inet4Address ?: continue
                found += parseNearbyAnswer(sender.hostAddress.orEmpty(), answer.data.decodeToString(0, answer.length))
            }
        }
    }
    // One robot answers once for each network it shares with this device.
    found.distinctBy { it.robotId to it.computer }.sortedBy { it.robotId }
}
