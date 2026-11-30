package com.example.protocol

import com.example.model.HistoryPoint
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class FrameDecodeResult(
    val values: Map<String, Double?>,
    val needsKey: Boolean,
    val timestampMs: Long
)

/**
 * Stateful decoder for compact keyframe (`k`), delta (`d`), and legacy v1 (`data`) frames
 * per PROTOCOL.md sections 2, 3, and 11.
 *
 * Keeps a 2-hour rolling history per sensor (`[timeMs, value]`).
 */
class FrameDecoder(
    private val maxHistoryMs: Long = 2L * 60L * 60L * 1000L
) {
    private var subscribedIds: List<String> = emptyList()
    private var currentValues: Array<Double?> = emptyArray()
    private var lastFrameNumber: Long? = null
    private val historyMap = linkedMapOf<String, ArrayDeque<HistoryPoint>>()

    @Synchronized
    fun onSubscribed(ids: List<String>) {
        subscribedIds = ids.toList()
        currentValues = arrayOfNulls(ids.size)
        lastFrameNumber = null
    }

    @Synchronized
    fun subscribedIds(): List<String> = subscribedIds

    @Synchronized
    fun idsWithoutHistory(): List<String> =
        subscribedIds.filter { id -> historyMap[id].isNullOrEmpty() }

    @Synchronized
    fun currentSnapshot(): Map<String, Double?> {
        val out = linkedMapOf<String, Double?>()
        for (i in subscribedIds.indices) {
            out[subscribedIds[i]] = currentValues.getOrNull(i)
        }
        return out
    }

    @Synchronized
    fun historySnapshot(): Map<String, List<HistoryPoint>> =
        historyMap.mapValues { it.value.toList() }

    @Synchronized
    fun historyFor(sensorId: String): List<HistoryPoint> =
        historyMap[sensorId]?.toList().orEmpty()

    @Synchronized
    fun clearAll() {
        subscribedIds = emptyList()
        currentValues = emptyArray()
        lastFrameNumber = null
        historyMap.clear()
    }

    @Synchronized
    fun decodeKeyframe(n: Long, t: Long, vArray: JsonArray): FrameDecodeResult {
        val size = subscribedIds.size
        if (currentValues.size != size) {
            currentValues = arrayOfNulls(size)
        }
        for (i in 0 until size) {
            val el = vArray.getOrNull(i)
            currentValues[i] = if (el == null || el is JsonNull) null else el.jsonPrimitive.doubleOrNull
        }
        lastFrameNumber = n
        appendAllSubscribedToHistory(t)
        return FrameDecodeResult(
            values = currentSnapshot(),
            needsKey = false,
            timestampMs = t
        )
    }

    @Synchronized
    fun decodeDelta(n: Long, t: Long, changes: JsonArray): FrameDecodeResult {
        val prev = lastFrameNumber
        val gap = prev == null || n != prev + 1L
        lastFrameNumber = n

        // Changes is a flat array: [index, value, index, value, ...]
        var i = 0
        while (i + 1 < changes.size) {
            val idx = changes[i].jsonPrimitive.intOrNull
            val valEl = changes[i + 1]
            val value = if (valEl is JsonNull) null else valEl.jsonPrimitive.doubleOrNull
            if (idx != null && idx in currentValues.indices) {
                currentValues[idx] = value
            }
            i += 2
        }

        // PROTOCOL.md section 3: on EVERY frame (k or d, even empty delta),
        // add the current value of all subscribed sensors to the chart history.
        appendAllSubscribedToHistory(t)

        return FrameDecodeResult(
            values = currentSnapshot(),
            needsKey = gap,
            timestampMs = t
        )
    }

    @Synchronized
    fun decodeLegacyV1(t: Long, vObj: JsonObject): FrameDecodeResult {
        val out = linkedMapOf<String, Double?>()
        for ((id, el) in vObj) {
            val value = if (el is JsonNull) null else el.jsonPrimitive.doubleOrNull
            out[id] = value
            if (value != null) {
                appendPoint(id, t, value)
            }
        }
        // Sync into currentValues if subscribed
        for (i in subscribedIds.indices) {
            val id = subscribedIds[i]
            if (out.containsKey(id)) {
                currentValues[i] = out[id]
            }
        }
        return FrameDecodeResult(
            values = out,
            needsKey = false,
            timestampMs = t
        )
    }

    /**
     * Prepends PC history points (5 s apart, up to 2 h) before any live points already collected.
     */
    @Synchronized
    fun prependHistory(series: Map<String, List<HistoryPoint>>, nowMs: Long = System.currentTimeMillis()) {
        val cutoff = nowMs - maxHistoryMs
        for ((id, incoming) in series) {
            if (incoming.isEmpty()) continue
            val existing = historyMap.getOrPut(id) { ArrayDeque() }
            val firstLiveTime = existing.firstOrNull()?.timeMs ?: Long.MAX_VALUE
            val merged = ArrayDeque<HistoryPoint>(incoming.size + existing.size)
            for (pt in incoming) {
                if (pt.timeMs >= cutoff && pt.timeMs < firstLiveTime) {
                    merged.addLast(pt)
                }
            }
            for (pt in existing) {
                if (pt.timeMs >= cutoff) {
                    merged.addLast(pt)
                }
            }
            historyMap[id] = merged
        }
    }

    private fun appendAllSubscribedToHistory(t: Long) {
        val cutoff = t - maxHistoryMs
        for (i in subscribedIds.indices) {
            val value = currentValues[i] ?: continue
            appendPoint(subscribedIds[i], t, value, cutoff)
        }
    }

    private fun appendPoint(id: String, t: Long, value: Double, cutoff: Long = t - maxHistoryMs) {
        val deque = historyMap.getOrPut(id) { ArrayDeque() }
        deque.addLast(HistoryPoint(t, value))
        while (deque.isNotEmpty() && deque.first().timeMs < cutoff) {
            deque.removeFirst()
        }
    }
}
