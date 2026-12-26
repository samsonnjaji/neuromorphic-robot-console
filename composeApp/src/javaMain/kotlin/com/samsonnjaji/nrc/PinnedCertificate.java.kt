package com.samsonnjaji.nrc.data.platform

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.cio.CIO
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.net.ssl.X509TrustManager

private const val PROOF_ROUNDS = 200_000

actual fun pinnedHttpClient(fingerprint: String, configure: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(CIO) {
    engine { https { trustManager = OnlyThisCertificate(fingerprint) } }
    configure()
}

/** Stricter than the usual check: no authority can vouch for a robot, so only the paired certificate itself is accepted. */
private class OnlyThisCertificate(private val fingerprint: String) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val shown = MessageDigest.getInstance("SHA-256").digest(chain.first().encoded)
        if (shown.toHexString() != fingerprint) throw CertificateException("This is not the robot that was paired.")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = throw CertificateException("Not a server.")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

actual fun pairingProof(plainCode: String, fingerprint: String): String {
    val salt = "nrc-pair-1:$fingerprint".encodeToByteArray()
    val spec = PBEKeySpec(plainCode.toCharArray(), salt, PROOF_ROUNDS, 256)
    return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.toHexString()
}
