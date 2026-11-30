package com.example.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.example.model.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bluetooth RFCOMM Link per PROTOCOL.md:
 * Connects to SDP service UUID 7c3e2a14-5b8d-4f6e-9a1c-2d4b6e8f0a13 using a secure RFCOMM socket.
 * One UTF-8 JSON message per line ('\n'). Reads on an IO coroutine with a line buffer.
 */
class BluetoothRfcommLink(
    private val context: Context,
    private val btAddress: String,
    private val connectTimeoutMs: Long = 3_000L
) : Link {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("7c3e2a14-5b8d-4f6e-9a1c-2d4b6e8f0a13")
    }

    override val transportKind: TransportKind = TransportKind.BLUETOOTH

    private val incomingChannel = Channel<String>(capacity = 256)
    override val incoming: Flow<String> = incomingChannel.receiveAsFlow()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var readerJob: Job? = null

    @Volatile
    private var socket: BluetoothSocket? = null
    @Volatile
    private var writer: BufferedWriter? = null
    private val writeLock = Any()
    private val closed = AtomicBoolean(false)

    @SuppressLint("MissingPermission")
    override suspend fun connect() = withContext(Dispatchers.IO) {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = btManager?.adapter
            ?: throw IOException("Bluetooth adapter unavailable")
        if (!adapter.isEnabled) {
            throw IOException("Bluetooth is turned off")
        }

        val device = adapter.getRemoteDevice(btAddress)
        try {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
        } catch (_: SecurityException) {
            // Ignore if BLUETOOTH_SCAN not granted yet
        }

        val rfcommSocket = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
        socket = rfcommSocket
        val timedOut = AtomicBoolean(false)
        val timeoutJob = ioScope.launch {
            delay(connectTimeoutMs)
            if (!closed.get()) {
                timedOut.set(true)
                try {
                    rfcommSocket.close()
                } catch (_: Exception) {
                }
            }
        }
        try {
            rfcommSocket.connect()
        } catch (e: Exception) {
            timeoutJob.cancel()
            try {
                rfcommSocket.close()
            } catch (_: Exception) {
            }
            if (socket === rfcommSocket) socket = null
            if (timedOut.get()) {
                throw IOException("Bluetooth RFCOMM connection timed out after ${connectTimeoutMs}ms to $btAddress", e)
            }
            throw IOException("Bluetooth RFCOMM connection failed to $btAddress", e)
        } finally {
            timeoutJob.cancel()
        }

        if (closed.get()) {
            try {
                rfcommSocket.close()
            } catch (_: Exception) {
            }
            if (socket === rfcommSocket) socket = null
            throw IOException("Bluetooth RFCOMM link closed during connect")
        }

        writer = BufferedWriter(OutputStreamWriter(rfcommSocket.outputStream, StandardCharsets.UTF_8))

        val reader = BufferedReader(InputStreamReader(rfcommSocket.inputStream, StandardCharsets.UTF_8))
        readerJob = ioScope.launch {
            try {
                while (isActive && !closed.get()) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        incomingChannel.send(trimmed)
                    }
                }
            } catch (e: Exception) {
                if (!closed.get()) {
                    incomingChannel.close(e)
                }
            } finally {
                incomingChannel.close()
            }
        }
    }

    override suspend fun send(json: String): Boolean = withContext(Dispatchers.IO) {
        if (closed.get()) return@withContext false
        val w = writer ?: return@withContext false
        try {
            synchronized(writeLock) {
                w.write(json.replace("\n", "").replace("\r", ""))
                w.write("\n")
                w.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            readerJob?.cancel()
            try {
                writer?.close()
            } catch (_: Exception) {
            }
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            writer = null
            socket = null
            incomingChannel.close()
            ioScope.cancel()
        }
    }
}
