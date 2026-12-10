package tachiyomi.domain.related.service

import kotlin.time.Duration.Companion.minutes

/**
 * Skips a provider that keeps failing, so an outage costs one round of timeouts and not one per opened entry.
 *
 * After [failureThreshold] failures in a row the provider is "open" for [cooldownMillis]. When the cooldown is over
 * one request is let through: a success closes the breaker, a failure opens it again for another cooldown.
 * State is in memory and shared by everything that uses the same instance.
 */
class ProviderCircuitBreaker(
    private val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    private val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private class State(var failures: Int = 0, var openedAt: Long = 0L)

    private val states = mutableMapOf<String, State>()

    /** Whether [providerId] is to be skipped right now. */
    @Synchronized
    fun isOpen(providerId: String): Boolean {
        val state = states[providerId] ?: return false
        return state.failures >= failureThreshold && clock() - state.openedAt < cooldownMillis
    }

    @Synchronized
    fun recordSuccess(providerId: String) {
        states.remove(providerId)
    }

    @Synchronized
    fun recordFailure(providerId: String) {
        val state = states.getOrPut(providerId) { State() }
        state.failures++
        // Every failure at or over the threshold restarts the cooldown, so a failed trial request waits again.
        if (state.failures >= failureThreshold) state.openedAt = clock()
    }

    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 3
        val DEFAULT_COOLDOWN_MILLIS: Long = 10.minutes.inWholeMilliseconds
    }
}
