package io.github.ra1nify.realos.util

/**
 * Host resources registered by the current module generation.
 *
 * A hook that hands an object to the host (observer, receiver, listener, worker thread) registers
 * its release action here at install time, so the action still runs when the owning spec forgets to
 * call it from `onHotReloadCleanup`. Ordered cleanup stays in the spec; this only covers releases
 * that are idempotent and order independent.
 */
object ModuleTeardown {

    private const val TAG = "RealOS-Teardown"

    private val lock = Any()

    private val actions = LinkedHashMap<String, () -> Unit>()

    /** Registers, or replaces, the release action stored under [key]. */
    fun register(key: String, action: () -> Unit) {
        synchronized(lock) { actions[key] = action }
    }

    /** Runs every registered action once in registration order, then clears them. */
    fun runAll(): Int {
        val pending = synchronized(lock) {
            actions.entries.map { it.key to it.value }.also { actions.clear() }
        }
        for ((key, action) in pending) {
            runCatching { action() }
                .onFailure { RealOSLog.w(TAG, "teardown failed for $key", it) }
        }
        return pending.size
    }
}
