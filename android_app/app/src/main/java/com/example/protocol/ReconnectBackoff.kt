package com.example.protocol

/**
 * Reconnect back-off policy:
 * - Foreground: try again at once (0 s, using alternate transport first when available),
 *   then 1, 2, 3, 5 s and every 5 s after that (never > 5 s).
 * - Background (screen off): 3, 5, 10, 20, 30 s and every 30 s after that
 *   (or 0 s first when switching to an alternate transport).
 */
class ReconnectBackoff {
    private val foregroundScheduleSec = intArrayOf(0, 1, 2, 3, 5)
    private val backgroundScheduleSec = intArrayOf(3, 5, 10, 20, 30)
    private var attempt = 0

    fun reset() {
        attempt = 0
    }

    /**
     * Returns delay in milliseconds before the next reconnect attempt.
     */
    fun nextDelayMs(
        foreground: Boolean = true,
        hasAlternateTransport: Boolean = false
    ): Long {
        if (foreground) {
            val seconds = foregroundScheduleSec[attempt.coerceIn(0, foregroundScheduleSec.lastIndex)]
            attempt++
            return seconds * 1000L
        }
        if (attempt == 0 && hasAlternateTransport) {
            attempt = 1
            return 0L
        }
        val idx = if (hasAlternateTransport) attempt - 1 else attempt
        val seconds = backgroundScheduleSec[idx.coerceIn(0, backgroundScheduleSec.lastIndex)]
        attempt++
        return seconds * 1000L
    }

    fun currentAttempt(): Int = attempt
}
