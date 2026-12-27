package ru.tac721991.pjcancc4

/**
 * Foreground-only retry policy. An address is supplied only after explicit selection
 * by the user. Verification is repeated on every connection; the selection may
 * be retained even if the first handshake fails. Never selects a discovered device.
 */
internal class ReconnectPolicy(val remembered: () -> String?) {
    var enabled = true
    var foreground = false
    var paused = false
        private set
    private var failures = 0

    val target: String?
        get() = if (enabled && foreground && !paused) remembered() else null

    fun pause() { paused = true; failures = 0 }
    fun resume() { paused = false; failures = 0 }
    fun healthy() { failures = 0 }

    /** 2, 5, 10, 20, 30 s; capped to avoid a fast retry loop. */
    fun nextDelayMs(): Long {
        val delays = longArrayOf(2_000, 5_000, 10_000, 20_000, 30_000)
        val delay = delays[failures.coerceAtMost(delays.lastIndex)]
        failures = (failures + 1).coerceAtMost(delays.lastIndex)
        return delay
    }
}
