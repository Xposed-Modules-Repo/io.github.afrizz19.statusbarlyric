package io.github.afrizz19.statusbarlyric.xposed

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordSyncRetryTest {

    private val cooldown = WordSyncRetry.COOLDOWN_MS

    @Test
    fun `retries a pending track only after the cooldown`() {
        val retry = WordSyncRetry()
        retry.onTrackStarted(0L)
        retry.onResult("a", pending = true, nowMs = 1_000L)

        assertFalse(retry.shouldRetry("a", 1_000L + cooldown - 1))
        assertTrue(retry.shouldRetry("a", 1_000L + cooldown))
        assertFalse(retry.shouldRetry("b", 1_000L + cooldown))
    }

    @Test
    fun `stops once the answer is definitive`() {
        val retry = WordSyncRetry()
        retry.onResult("a", pending = true, nowMs = 0L)
        retry.onResult("a", pending = false, nowMs = 0L)

        assertFalse(retry.shouldRetry("a", cooldown * 10))
    }

    @Test
    fun `attempts are limited per play and a replay retries right away`() {
        val retry = WordSyncRetry()
        retry.onTrackStarted(0L)
        retry.onResult("a", pending = true, nowMs = 0L)
        repeat(WordSyncRetry.MAX_ATTEMPTS) { retry.onAttempt() }
        assertFalse(retry.shouldRetry("a", cooldown * 10))

        retry.onTrackStarted(cooldown * 20)
        assertTrue(retry.shouldRetry("a", cooldown * 20))
    }

    @Test
    fun `forgets tracks dropped from the cache or cleared`() {
        val retry = WordSyncRetry()
        retry.onResult("a", pending = true, nowMs = 0L)
        retry.onResult("b", pending = true, nowMs = 0L)

        retry.retainOnly(setOf("b"))
        assertFalse(retry.shouldRetry("a", cooldown))
        assertTrue(retry.shouldRetry("b", cooldown))

        retry.clear()
        assertFalse(retry.shouldRetry("b", cooldown))
    }
}
