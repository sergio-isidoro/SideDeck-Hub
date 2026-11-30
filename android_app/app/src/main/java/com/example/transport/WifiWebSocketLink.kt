package com.example.transport

import com.example.model.TransportKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wi-Fi WebSocket Link per PROTOCOL.md:
 * - Connects to ws://HOST:PORT/ws or wss://HOST:PORT/ws
 * - One JSON message per text frame, NO trailing newline
 * - NEVER sends an Origin header
 * - When https == true, pins root certificate SHA-256 via CertPinning (never system trust store)
 */
class WifiWebSocketLink(
    private val candidateUrls: List<Pair<String, String>>, // (host, wsUrl)
    private val https: Boolean,
    private val certFingerprint: String?,
    private val allowedHostnames: Set<String>,
    private val connectTimeoutMs: Long = 2000L,
    private val attemptTimeoutMs: Long = 3000L
) : Link {

    override val transportKind: TransportKind = TransportKind.WIFI

    private val incomingChannel = Channel<String>(capacity = 256)
    override val incoming: Flow<String> = incomingChannel.receiveAsFlow()

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var client: OkHttpClient? = null
    @Volatile
    var connectedHost: String? = null
        private set

    private val closed = AtomicBoolean(false)

    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (candidateUrls.isEmpty()) {
            throw IOException("No Wi-Fi host candidates provided")
        }

        val okClient = buildClient()
        client = okClient

        val deadlineMs = System.currentTimeMillis() + attemptTimeoutMs
        var lastError: Throwable? = null
        for ((host, url) in candidateUrls) {
            if (closed.get()) throw IOException("Link closed")
            val remainingMs = (deadlineMs - System.currentTimeMillis()).coerceAtMost(connectTimeoutMs)
            if (remainingMs <= 0L) break
            try {
                val ws = openSingle(okClient, url, remainingMs)
                webSocket = ws
                connectedHost = host
                return@withContext
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw IOException("Failed to connect to PC over Wi-Fi", lastError)
    }

    private fun buildClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // WebSocket stays open; watchdog handles dead links
            .writeTimeout(5, TimeUnit.SECONDS)
            .pingInterval(0, TimeUnit.MILLISECONDS) // Protocol uses app-level JSON ping every 2s

        if (https) {
            val fp = certFingerprint
            if (fp.isNullOrBlank()) {
                throw IOException("HTTPS enabled without pinned certificate fingerprint")
            }
            val tm = CertPinning.createPinnedTrustManager(fp)
            val sslFactory = CertPinning.createPinnedSslSocketFactory(tm)
            val allAllowed = allowedHostnames + candidateUrls.map { it.first }
            builder
                .sslSocketFactory(sslFactory, tm)
                .hostnameVerifier(CertPinning.createPcHostnameVerifier(allAllowed))
        }
        return builder.build()
    }

    private suspend fun openSingle(okClient: OkHttpClient, url: String, timeoutMs: Long): WebSocket {
        val opened = CompletableDeferred<WebSocket>()
        // Explicitly build request with NO Origin header
        val request = Request.Builder()
            .url(url)
            .removeHeader("Origin")
            .build()

        // Only the socket in use (the candidate that connected) may feed or end the incoming messages. A candidate
        // given up on (too slow: cancelled) still reports its failure ("Canceled") afterwards, and used to close
        // the channel the one that did connect was using: the PC approved the phone, the app never saw it.
        val ws = okClient.newWebSocket(request, object : WebSocketListener() {
            private fun mine(webSocket: WebSocket) = this@WifiWebSocketLink.webSocket === webSocket

            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!opened.complete(webSocket) || closed.get()) webSocket.close(1000, null)   // too late: not used
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (!closed.get() && mine(webSocket)) {
                    incomingChannel.trySend(text)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (!opened.isCompleted) {
                    opened.completeExceptionally(IOException("WebSocket closing ($code): $reason"))
                }
                if (mine(webSocket)) incomingChannel.close()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!opened.isCompleted) {
                    opened.completeExceptionally(IOException("WebSocket closed ($code): $reason"))
                }
                if (mine(webSocket)) incomingChannel.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!opened.isCompleted) {
                    opened.completeExceptionally(t)
                }
                if (mine(webSocket)) incomingChannel.close(t)
            }
        })

        return try {
            withTimeout(timeoutMs.coerceAtLeast(250L)) {
                opened.await()
            }
        } catch (e: Throwable) {
            ws.cancel()
            throw e
        }
    }

    override suspend fun send(json: String): Boolean = withContext(Dispatchers.IO) {
        val ws = webSocket ?: return@withContext false
        if (closed.get()) return@withContext false
        // One JSON message per text frame, no trailing newline
        ws.send(json.trimEnd('\r', '\n'))
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try {
                webSocket?.close(1000, "bye")
            } catch (_: Exception) {
                webSocket?.cancel()
            }
            webSocket = null
            incomingChannel.close()
            client?.dispatcher?.executorService?.shutdown()
            client = null
        }
    }
}
