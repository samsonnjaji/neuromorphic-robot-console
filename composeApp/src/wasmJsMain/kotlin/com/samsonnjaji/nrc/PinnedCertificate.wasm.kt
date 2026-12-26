package com.samsonnjaji.nrc.data.platform

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

// A browser can neither search the network nor choose which certificates to trust, so it never pairs with a robot.
actual fun pinnedHttpClient(fingerprint: String, configure: HttpClientConfig<*>.() -> Unit): HttpClient =
    throw UnsupportedOperationException("A browser cannot connect to a paired robot. Use the NRC app.")

actual fun pairingProof(plainCode: String, fingerprint: String): String =
    throw UnsupportedOperationException("A browser cannot pair with a robot. Use the NRC app.")
