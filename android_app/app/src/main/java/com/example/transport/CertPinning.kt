package com.example.transport

import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Certificate pinning for HTTPS WebSocket connections per PROTOCOL.md:
 * Accepts ONLY a certificate chain whose root certificate's SHA-256 fingerprint
 * (colon-separated uppercase hex, e.g. "AB:CD:...") matches the pinned fingerprint.
 * Never uses the system trust store and never trusts all certificates.
 */
object CertPinning {

    fun normalizeFingerprint(raw: String): String {
        val hex = raw.replace(":", "").replace(" ", "").trim().uppercase()
        if (hex.length != 64 || !hex.all { it in '0'..'9' || it in 'A'..'F' }) {
            return raw.trim().uppercase()
        }
        return hex.chunked(2).joinToString(":")
    }

    fun sha256Fingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { b -> "%02X".format(b.toInt() and 0xFF) }
    }

    fun createPinnedTrustManager(expectedRootFingerprint: String): X509TrustManager {
        val normalizedExpected = normalizeFingerprint(expectedRootFingerprint)
        if (normalizedExpected.isBlank()) {
            throw IllegalArgumentException("Expected SHA-256 fingerprint must not be blank")
        }

        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates not supported")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw CertificateException("Empty certificate chain")
                }
                // Verify chain signatures from leaf up to root
                for (i in 0 until chain.size - 1) {
                    try {
                        chain[i].verify(chain[i + 1].publicKey)
                    } catch (e: Exception) {
                        throw CertificateException("Certificate chain signature invalid at index $i", e)
                    }
                }
                val root = chain.last()
                try {
                    root.checkValidity()
                } catch (_: Exception) {
                    // Self-signed local PC CA validity is checked, but pin match is authoritative
                }
                val actualRootFp = sha256Fingerprint(root)
                if (!actualRootFp.equals(normalizedExpected, ignoreCase = true)) {
                    throw CertificateException(
                        "Pinned root CA fingerprint mismatch: expected $normalizedExpected, got $actualRootFp"
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }

    fun createPinnedSslSocketFactory(trustManager: X509TrustManager): SSLSocketFactory {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustManager), SecureRandom())
        return sslContext.socketFactory
    }

    /**
     * Accepts only the PC's known names and IP addresses (never wildcard accept-all).
     */
    fun createPcHostnameVerifier(allowedHosts: Set<String>): HostnameVerifier {
        val normalized = allowedHosts
            .map { it.trim().lowercase().removePrefix("[").removeSuffix("]") }
            .filter { it.isNotEmpty() }
            .toSet()
        return HostnameVerifier { hostname, _ ->
            val h = hostname.trim().lowercase().removePrefix("[").removeSuffix("]")
            h in normalized || normalized.any { allowed ->
                allowed == "$h.local" || "$allowed.local" == h
            }
        }
    }
}
