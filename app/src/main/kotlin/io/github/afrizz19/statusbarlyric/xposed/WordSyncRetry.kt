package io.github.afrizz19.statusbarlyric.xposed

/**
 * Decides when to ask again for word timings after a track got line-level lyrics only because
 * a provider was slow or failed ([io.github.afrizz19.statusbarlyric.api.FetchOutcome.Found.wordSyncPending]).
 *
 * The line lyrics stay on screen and cached meanwhile. Attempts are limited per play, and the
 * track gets a fresh set the next time it is played. Free of views so it can be unit-tested.
 */
internal class WordSyncRetry {

    private val pendingKeys = mutableSetOf<String>()
    private var attempts = 0
    private var nextAttemptAtMs = 0L

    /** A track started. One already known to be pending is retried right away. */
    fun onTrackStarted(nowMs: Long) {
        attempts = 0
        nextAttemptAtMs = nowMs
    }

    /** Records whether [trackKey] is still worth asking about, and restarts the cooldown. */
    fun onResult(trackKey: String, pending: Boolean, nowMs: Long) {
        if (pending) pendingKeys.add(trackKey) else pendingKeys.remove(trackKey)
        nextAttemptAtMs = nowMs + COOLDOWN_MS
    }

    fun shouldRetry(trackKey: String, nowMs: Long): Boolean =
        trackKey in pendingKeys && attempts < MAX_ATTEMPTS && nowMs >= nextAttemptAtMs

    fun onAttempt() {
        attempts++
    }

    /** Forgets tracks whose lyrics are no longer cached. */
    fun retainOnly(cachedKeys: Set<String>) {
        pendingKeys.retainAll(cachedKeys)
    }

    fun clear() {
        pendingKeys.clear()
        attempts = 0
        nextAttemptAtMs = 0L
    }

    companion object {
        const val COOLDOWN_MS = 5_000L
        const val MAX_ATTEMPTS = 3
    }
}
