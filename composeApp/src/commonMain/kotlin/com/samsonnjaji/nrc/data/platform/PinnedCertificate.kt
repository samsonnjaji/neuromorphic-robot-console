package com.samsonnjaji.nrc.data.platform

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig

/** Connects only to the holder of the certificate with this SHA-256 [fingerprint]. */
expect fun pinnedHttpClient(fingerprint: String, configure: HttpClientConfig<*>.() -> Unit): HttpClient

/** What a robot that knows the [plainCode] must answer for its certificate. Slow on purpose; call it off the main thread. */
expect fun pairingProof(plainCode: String, fingerprint: String): String
