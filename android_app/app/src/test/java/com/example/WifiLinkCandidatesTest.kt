package com.example

import com.example.transport.WifiWebSocketLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

/**
 * QR pairing tries the PC's addresses one after the other. One that doesn't answer in time is given up on
 * (cancelled), and OkHttp reports that cancellation ("Canceled") a moment later: it must not end the messages
 * of the address that did connect (the PC approved the phone, and the app showed "Canceled").
 */
class WifiLinkCandidatesTest {

    /** a port that accepts the connection and never answers the WebSocket handshake */
    private fun silentServer(): ServerSocket {
        val s = ServerSocket(0)
        thread(isDaemon = true) { runCatching { while (true) s.accept() } }
        return s
    }

    /** a minimal WebSocket server: answers the handshake, then after [delayMs] sends one text frame */
    private fun wsServer(text: String, delayMs: Long): ServerSocket {
        val s = ServerSocket(0)
        thread(isDaemon = true) {
            runCatching {
                val c = s.accept()
                val input = c.getInputStream().bufferedReader()
                var key = ""
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Sec-WebSocket-Key:", true)) key = line.substringAfter(':').trim()
                }
                val accept = Base64.getEncoder().encodeToString(
                    MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
                val out = c.getOutputStream()
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray())
                out.flush()
                Thread.sleep(delayMs)
                val payload = text.toByteArray()
                out.write(byteArrayOf(0x81.toByte(), payload.size.toByte()) + payload)
                out.flush()
                Thread.sleep(5_000)
            }
        }
        return s
    }

    @Test
    fun aSlowAddressGivenUpOnDoesNotEndTheOneThatConnected() = runBlocking {
        val slow = silentServer()
        val good = wsServer("{\"type\":\"auth\",\"state\":\"approved\"}", delayMs = 900)
        val link = WifiWebSocketLink(
            candidateUrls = listOf(
                "slow" to "ws://127.0.0.1:${slow.localPort}/ws",
                "good" to "ws://127.0.0.1:${good.localPort}/ws"
            ),
            https = false, certFingerprint = null, allowedHostnames = emptySet(),
            connectTimeoutMs = 500L, attemptTimeoutMs = 4_000L
        )
        link.connect()
        assertEquals("good", link.connectedHost)
        val msg = withTimeout(5_000L) { link.incoming.first() }
        assertEquals("{\"type\":\"auth\",\"state\":\"approved\"}", msg)
        link.close()
        slow.close(); good.close()
    }
}
