package com.example.transport

import com.example.model.TransportKind
import kotlinx.coroutines.flow.Flow

interface Link {
    val transportKind: TransportKind
    suspend fun connect()
    suspend fun send(json: String): Boolean
    val incoming: Flow<String>
    fun close()
}
