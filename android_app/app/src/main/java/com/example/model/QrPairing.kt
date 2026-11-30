package com.example.model

import java.net.URI
import java.net.URLDecoder

data class QrPairPayload(
    val version: Int,
    val code: String,
    val port: Int,
    val mdnsName: String?,
    val hosts: List<String>,
    val https: Boolean,
    val fingerprint: String?
) {
    /**
     * Ordered candidate URLs per PROTOCOL.md:
     * Try ws(s)://NAME.local:PORT/ws first (if n is present), then each IP of h in order.
     */
    fun candidateWebSocketUrls(): List<Pair<String, String>> {
        val scheme = if (https) "wss" else "ws"
        // the PC's IP addresses first (its default-route one leads), then its .local name: a phone may resolve
        // .local slowly or not at all, and waiting for it made pairing slow (each attempt waits up to 2 s)
        val result = mutableListOf<Pair<String, String>>()
        for (ip in hosts) {
            if (ip.isNotBlank()) {
                val formattedHost = if (ip.contains(":") && !ip.startsWith("[")) "[$ip]" else ip
                result += ip to "$scheme://$formattedHost:$port/ws"
            }
        }
        if (!mdnsName.isNullOrBlank()) {
            val host = if (mdnsName.endsWith(".local", ignoreCase = true)) mdnsName else "$mdnsName.local"
            result += host to "$scheme://$host:$port/ws"
        }
        return result
    }

    fun allowedHostnames(): Set<String> {
        val set = mutableSetOf<String>()
        if (!mdnsName.isNullOrBlank()) {
            set += mdnsName.lowercase()
            set += "${mdnsName.lowercase()}.local"
        }
        hosts.forEach { if (it.isNotBlank()) set += it.lowercase() }
        return set
    }
}

object QrPairParser {
    fun parse(raw: String): QrPairPayload? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("sidedeck://pair", ignoreCase = true) && !trimmed.startsWith("pcdash://pair", ignoreCase = true)) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("sidedeck", ignoreCase = true) && !uri.scheme.equals("pcdash", ignoreCase = true)) return null
        if (!uri.host.equals("pair", ignoreCase = true)) return null

        val query = uri.rawQuery ?: return null
        val params = parseQuery(query)

        val version = params["v"]?.toIntOrNull() ?: 1
        val code = params["c"]?.trim().orEmpty()
        if (code.length != 6 || !code.all { it.isDigit() }) return null

        val port = params["p"]?.toIntOrNull() ?: 47801
        if (port !in 1..65535) return null

        val name = params["n"]?.trim()?.takeIf { it.isNotEmpty() }
        val hosts = params["h"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

        if (name == null && hosts.isEmpty()) return null

        val https = params["s"] == "1" || params["s"].equals("true", ignoreCase = true)
        val fingerprint = params["f"]?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (https && fingerprint.isNullOrBlank()) return null

        return QrPairPayload(
            version = version,
            code = code,
            port = port,
            mdnsName = name,
            hosts = hosts,
            https = https,
            fingerprint = fingerprint
        )
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (pair in rawQuery.split("&")) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            out[decode(key)] = decode(value)
        }
        return out
    }

    private fun decode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (_: Exception) {
        s
    }
}
