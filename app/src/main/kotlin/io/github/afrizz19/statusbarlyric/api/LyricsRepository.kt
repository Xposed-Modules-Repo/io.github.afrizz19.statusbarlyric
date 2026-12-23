package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Fetches synced lyrics from the configured [providers], trying them in the user's order
 * until one has lyrics.
 *
 * When more than one provider is enabled, uses hedged fallback: if the primary provider
 * has not answered within [hedgeDelayMs], the next provider starts in parallel so a
 * stalled upstream never delays lyrics by a full socket timeout.
 *
 * The whole hedged fetch is bounded by [overallTimeoutMs]: a provider still running then
 * is abandoned and the fetch reports [FetchOutcome.Failed] (retryable, never cached as
 * "no lyrics").
 */
class LyricsRepository(
    private val providers: List<LyricsProvider> = listOf(
        LrcMuxApiClient(),
        BetterLyricsApiClient(),
        LrcLibApiClient(),
    ),
    private val hedgeDelayMs: Long = DEFAULT_HEDGE_DELAY_MS,
    private val wordUpgradeWaitMs: Long = DEFAULT_WORD_UPGRADE_WAIT_MS,
    private val overallTimeoutMs: Long = DEFAULT_OVERALL_TIMEOUT_MS,
    private val executor: ExecutorService = SHARED_EXECUTOR,
) {

    /**
     * @param durationMs track length in milliseconds, 0 if unknown. Improves matching.
     * @param providerOrder comma-separated provider ids, see [ProviderOrder.resolve].
     * @return the result, or null on any failure (network, non-200, empty, parse).
     */
    fun fetchLyrics(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        providerOrder: String? = null,
        preferWordSync: Boolean = false,
    ): LyricsResult? =
        (fetchLyricsOutcome(artist, title, album, durationMs, providerOrder, preferWordSync) as? FetchOutcome.Found)?.result

    /**
     * Fetches lyrics and applies [TranslationFilter]. Keeps the distinction between
     * "every provider confirmed there are none" ([FetchOutcome.Empty]) and "at least one
     * provider could not answer" ([FetchOutcome.Failed]), so a track is only cached as
     * lyric-less when nothing could have had it.
     *
     * When [preferWordSync] is true and a provider only returns line-level lyrics, the
     * repository keeps that result as a fallback and asks later providers for word timings, one
     * after the other (each bounded by [wordUpgradeWaitMs] so a slow one does not hold up display). If that
     * leaves a provider without a definitive answer, [FetchOutcome.Found.wordSyncPending] is set.
     */
    fun fetchLyricsOutcome(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        providerOrder: String? = null,
        preferWordSync: Boolean = false,
        wordUpgradeWaitMs: Long = this.wordUpgradeWaitMs,
    ): FetchOutcome {
        val byId = providers.associateBy { it.id }
        val selected = ProviderOrder.resolve(providerOrder, providers.map { it.id })
            .mapNotNull { byId[it] }
        if (selected.isEmpty()) return FetchOutcome.Empty
        if (selected.size == 1) {
            return fetchSingle(selected[0], artist, title, album, durationMs)
        }
        return fetchHedged(selected, artist, title, album, durationMs, preferWordSync, wordUpgradeWaitMs)
    }

    private fun fetchHedged(
        selected: List<LyricsProvider>,
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
        preferWordSync: Boolean,
        wordUpgradeWaitMs: Long,
    ): FetchOutcome {
        val completion = ExecutorCompletionService<IndexedOutcome>(executor)
        val futures = arrayOfNulls<Future<IndexedOutcome>>(selected.size)
        val outcomes = arrayOfNulls<FetchOutcome>(selected.size)
        var launched = 0
        var completed = 0

        fun launchNext() {
            val idx = launched++
            val provider = selected[idx]
            futures[idx] = completion.submit {
                IndexedOutcome(idx, fetchSingle(provider, artist, title, album, durationMs))
            }
        }

        // Start primary provider immediately.
        launchNext()
        val overallDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(overallTimeoutMs)
        var nextHedgeAtNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(hedgeDelayMs)
        var upgradeDeadlineNs: Long? = null

        try {
            while (completed < selected.size) {
                val nowNs = System.nanoTime()

                // Launch next provider if the previous one has been silent past hedgeDelayMs.
                if (launched < selected.size && nowNs >= nextHedgeAtNs) {
                    Log.i(TAG, "${selected[launched - 1].id} slow for $artist - $title, hedging with ${selected[launched].id}")
                    launchNext()
                    nextHedgeAtNs = nowNs + TimeUnit.MILLISECONDS.toNanos(hedgeDelayMs)
                }

                // Compute how long to wait for the next completion before either hedging or
                // returning a line-level fallback.
                val waitNs = computeNextWaitNs(
                    nowNs = nowNs,
                    hasMoreToLaunch = launched < selected.size,
                    nextHedgeAtNs = nextHedgeAtNs,
                    upgradeDeadlineNs = upgradeDeadlineNs,
                    overallDeadlineNs = overallDeadlineNs,
                )

                val future = completion.poll(waitNs.coerceAtLeast(1L), TimeUnit.NANOSECONDS)

                if (future == null) {
                    val afterNs = System.nanoTime()
                    if (upgradeDeadlineNs != null && afterNs >= upgradeDeadlineNs) {
                        break
                    }
                    if (afterNs >= overallDeadlineNs) {
                        Log.w(TAG, "no complete answer for $artist - $title within ${overallTimeoutMs}ms, giving up")
                        break
                    }
                    continue
                }

                val item = try {
                    future.get()
                } catch (_: Throwable) {
                    completed++
                    continue
                }
                outcomes[item.index] = item.outcome
                completed++

                when (val outcome = item.outcome) {
                    is FetchOutcome.Found -> {
                        val isWord = hasWordSync(outcome.result)
                        if (!preferWordSync) {
                            return outcome
                        }
                        if (isWord) {
                            val primaryFound = firstEarlierFound(outcomes, item.index)
                            if (primaryFound == null || isConsistentWordUpgrade(primaryFound.result, outcome.result)) {
                                // Either no earlier provider answered yet (hedged fast-path) or the
                                // word-timed upgrade is consistent with the primary provider's lyrics.
                                return outcome
                            }
                            Log.i(
                                TAG,
                                "Ignoring inconsistent word upgrade from ${selected[item.index].id} for $artist - $title; " +
                                    "keeping ${primaryFound.result.provider}",
                            )
                            continue
                        }
                        // Line-only result in karaoke mode: ask the next provider for word timings
                        // right away, capped by wordUpgradeWaitMs. One at a time, so the user's
                        // order decides between providers that both have them.
                        if (launched < selected.size) {
                            Log.i(
                                TAG,
                                "${selected[item.index].id} only had line lyrics for $artist - $title, " +
                                    "checking next provider for word timings",
                            )
                            launchNext()
                            nextHedgeAtNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(hedgeDelayMs)
                            upgradeDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(wordUpgradeWaitMs)
                        } else if (upgradeDeadlineNs == null) {
                            upgradeDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(wordUpgradeWaitMs)
                        }
                    }
                    FetchOutcome.Empty, FetchOutcome.Failed -> {
                        if (outcome == FetchOutcome.Failed && launched < selected.size) {
                            Log.i(TAG, "${selected[item.index].id} failed for $artist - $title, trying the next provider")
                        }
                        // Don't wait for hedgeDelayMs if an active provider already gave up.
                        if (launched < selected.size) {
                            launchNext()
                            nextHedgeAtNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(hedgeDelayMs)
                            if (upgradeDeadlineNs != null) {
                                upgradeDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(wordUpgradeWaitMs)
                            }
                        }
                    }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            for (f in futures) f?.cancel(false)
        }

        val found = outcomes.filterIsInstance<FetchOutcome.Found>()
        if (found.isNotEmpty()) {
            val primary = found.first()
            if (preferWordSync) {
                found.firstOrNull { candidate ->
                    hasWordSync(candidate.result) &&
                        (candidate === primary || isConsistentWordUpgrade(primary.result, candidate.result))
                }?.let { return it }
                // Null = still running at the deadline or never started.
                if (outcomes.any { it == null || it == FetchOutcome.Failed }) {
                    return primary.copy(wordSyncPending = true)
                }
            }
            return primary
        }
        // Only "no lyrics" when every provider answered so. A provider that failed, threw,
        // was still running at the deadline or never started leaves the track retryable.
        return if (outcomes.all { it == FetchOutcome.Empty }) FetchOutcome.Empty else FetchOutcome.Failed
    }

    private fun computeNextWaitNs(
        nowNs: Long,
        hasMoreToLaunch: Boolean,
        nextHedgeAtNs: Long,
        upgradeDeadlineNs: Long?,
        overallDeadlineNs: Long,
    ): Long {
        var wait = (overallDeadlineNs - nowNs).coerceAtLeast(0L)
        if (hasMoreToLaunch) wait = minOf(wait, (nextHedgeAtNs - nowNs).coerceAtLeast(0L))
        if (upgradeDeadlineNs != null) wait = minOf(wait, (upgradeDeadlineNs - nowNs).coerceAtLeast(0L))
        return wait
    }

    private fun fetchSingle(
        provider: LyricsProvider,
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
    ): FetchOutcome {
        val outcome = try {
            provider.fetch(artist, title, album, durationMs)
        } catch (t: Throwable) {
            Log.w(TAG, "${provider.id} threw for $artist - $title", t)
            FetchOutcome.Failed
        }
        return when (outcome) {
            is FetchOutcome.Found -> {
                val result = outcome.result
                val stripped = TranslationFilter.strip(result.lines)
                val filtered = if (stripped.size == result.lines.size) result else result.copy(lines = stripped)
                if (filtered.lines.isEmpty()) FetchOutcome.Empty
                else FetchOutcome.Found(filtered.copy(provider = provider.id))
            }
            FetchOutcome.Empty -> FetchOutcome.Empty
            FetchOutcome.Failed -> FetchOutcome.Failed
        }
    }

    private fun firstEarlierFound(outcomes: Array<FetchOutcome?>, beforeIndex: Int): FetchOutcome.Found? {
        for (i in 0 until beforeIndex) {
            val outcome = outcomes[i]
            if (outcome is FetchOutcome.Found) return outcome
        }
        return null
    }

    private fun hasWordSync(result: LyricsResult): Boolean =
        result.level == SyncLevel.WORD && result.lines.any { it.words != null }

    private data class IndexedOutcome(val index: Int, val outcome: FetchOutcome)

    internal companion object {
        private const val TAG = "LyricsRepository"
        private const val DEFAULT_HEDGE_DELAY_MS = 1_200L
        private const val DEFAULT_WORD_UPGRADE_WAIT_MS = 1_500L

        /**
         * Backstop for the whole hedged fetch. Each request is already capped by
         * [BoundedHttp.DEFAULT_TOTAL_TIMEOUT_MS], and BetterLyrics may make two in a row
         * (album fallback), so this only trips if a provider ignores its own limits.
         */
        private const val DEFAULT_OVERALL_TIMEOUT_MS = 25_000L
        private const val MAX_WORD_UPGRADE_SHIFT_MS = 6_000L

        /**
         * Verifies that a secondary provider's word-timed [candidate] actually matches the same
         * recording as the primary provider's line-timed [base]. Prevents a live cut, radio edit,
         * or wrong track match from overwriting accurate studio lyrics just because it has word
         * timestamps.
         */
        internal fun isConsistentWordUpgrade(base: LyricsResult, candidate: LyricsResult): Boolean {
            if (base.lines.isEmpty() || candidate.lines.isEmpty()) return false

            if (base.lines.size < 3 || candidate.lines.size < 3) {
                return kotlin.math.abs(candidate.lines.first().startMs - base.lines.first().startMs) <= MAX_WORD_UPGRADE_SHIFT_MS
            }

            val baseSamples = base.lines.asSequence()
                .map { it.startMs to normalizeForMatch(it.text) }
                .filter { it.second.isNotEmpty() }
                .take(10)
                .toList()
            val candidateLines = candidate.lines.map { it.startMs to normalizeForMatch(it.text) }
                .filter { it.second.isNotEmpty() }

            if (baseSamples.isEmpty() || candidateLines.isEmpty()) return false

            val shifts = mutableListOf<Long>()
            for ((baseStart, baseNorm) in baseSamples) {
                val baseWords = baseNorm.split(' ').toSet()
                // Compare with the closest occurrence, not the first: a repeated verse or chorus
                // would otherwise measure the gap between repeats instead of the timing shift.
                val shift = candidateLines
                    .filter { (_, candNorm) ->
                        candNorm == baseNorm || wordOverlap(baseWords, candNorm.split(' ').toSet()) >= 0.7
                    }
                    .minOfOrNull { (candStart, _) -> kotlin.math.abs(candStart - baseStart) }
                if (shift != null) shifts += shift
            }

            if (shifts.isEmpty()) {
                // Both have multi-line lyrics with zero overlapping lines in the opening section:
                // likely a completely different song or language.
                return false
            }

            shifts.sort()
            val medianShift = shifts[shifts.size / 2]
            return medianShift <= MAX_WORD_UPGRADE_SHIFT_MS
        }

        private fun normalizeForMatch(text: String): String =
            text.lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun wordOverlap(a: Set<String>, b: Set<String>): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            val common = a.count { it in b }
            return common.toDouble() / minOf(a.size, b.size).toDouble()
        }

        val SHARED_EXECUTOR: ExecutorService = ThreadPoolExecutor(
            4,
            4,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
        ) { r -> Thread(r, "lyric-provider").apply { isDaemon = true } }.apply {
            allowCoreThreadTimeOut(true)
        }
    }
}
