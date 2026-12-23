package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Fetches synced lyrics from the [providers], picking the source for each song by itself: they
 * are tried in order until one has lyrics, or word timings when those are wanted.
 *
 * Uses hedged fallback: if the primary provider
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
     * @return the result, or null on any failure (network, non-200, empty, parse).
     */
    fun fetchLyrics(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        preferWordSync: Boolean = false,
    ): LyricsResult? =
        (fetchLyricsOutcome(artist, title, album, durationMs, preferWordSync) as? FetchOutcome.Found)?.result

    /**
     * Fetches lyrics and applies [TranslationFilter]. Keeps the distinction between
     * "every provider confirmed there are none" ([FetchOutcome.Empty]) and "at least one
     * provider could not answer" ([FetchOutcome.Failed]), so a track is only cached as
     * lyric-less when nothing could have had it.
     *
     * When [preferWordSync] is true and a provider only returns line-level lyrics, the
     * repository keeps that result as a fallback and asks later providers for word timings in
     * order. One that is silent for [hedgeDelayMs] is overtaken by the next, and every provider
     * asked gets [wordUpgradeWaitMs] to answer. If that leaves a provider without a definitive
     * answer, [FetchOutcome.Found.wordSyncPending] is set.
     *
     * @param shownLines line lyrics already on screen, when asking again for word timings only.
     *        Word lyrics must fit them; without any, they are returned as they are.
     * @param onLineLyrics called at most once, on the calling thread, with line lyrics that can
     *        be shown while word timings are still being looked for.
     */
    fun fetchLyricsOutcome(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        preferWordSync: Boolean = false,
        wordUpgradeWaitMs: Long = this.wordUpgradeWaitMs,
        shownLines: List<SyncedLine>? = null,
        onLineLyrics: (LyricsResult) -> Unit = {},
    ): FetchOutcome {
        if (providers.isEmpty()) return FetchOutcome.Empty
        if (providers.size == 1) {
            return fetchSingle(providers[0], artist, title, album, durationMs)
        }
        return fetchHedged(
            providers, artist, title, album, durationMs, preferWordSync, wordUpgradeWaitMs, shownLines, onLineLyrics,
        )
    }

    private fun fetchHedged(
        selected: List<LyricsProvider>,
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
        preferWordSync: Boolean,
        wordUpgradeWaitMs: Long,
        shownLines: List<SyncedLine>?,
        onLineLyrics: (LyricsResult) -> Unit,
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
        var handedOver = shownLines != null

        /** Asks the next provider now, giving it the full time to answer. */
        fun askNext() {
            launchNext()
            val nowNs = System.nanoTime()
            nextHedgeAtNs = nowNs + TimeUnit.MILLISECONDS.toNanos(hedgeDelayMs)
            if (upgradeDeadlineNs != null) {
                upgradeDeadlineNs = nowNs + TimeUnit.MILLISECONDS.toNanos(wordUpgradeWaitMs)
            }
        }

        try {
            while (completed < selected.size) {
                val nowNs = System.nanoTime()

                // Launch next provider if the previous one has been silent past hedgeDelayMs.
                if (launched < selected.size && nowNs >= nextHedgeAtNs) {
                    Log.i(TAG, "${selected[launched - 1].id} slow for $artist - $title, hedging with ${selected[launched].id}")
                    askNext()
                }

                // Compute how long to wait for the next completion before either hedging or
                // returning a line-level fallback.
                val waitNs = computeNextWaitNs(
                    nowNs = System.nanoTime(),
                    hasMoreToLaunch = launched < selected.size,
                    nextHedgeAtNs = nextHedgeAtNs,
                    upgradeDeadlineNs = upgradeDeadlineNs,
                    overallDeadlineNs = overallDeadlineNs,
                )

                val future = completion.poll(waitNs.coerceAtLeast(1L), TimeUnit.NANOSECONDS)

                if (future == null) {
                    val afterNs = System.nanoTime()
                    if (upgradeDeadlineNs?.let { afterNs >= it } == true) {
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
                            val base = shownLines ?: firstEarlierFound(outcomes, item.index)?.result?.lines
                            if (base == null || isConsistentWordUpgrade(base, outcome.result.lines)) {
                                // Either no earlier provider answered yet (hedged fast-path) or the
                                // word-timed upgrade is consistent with the lyrics it replaces.
                                return outcome
                            }
                            Log.i(
                                TAG,
                                "Ignoring inconsistent word upgrade from ${selected[item.index].id} for $artist - $title",
                            )
                            if (launched < selected.size) askNext()
                            continue
                        }
                        if (!handedOver) {
                            handedOver = true
                            onLineLyrics(outcome.result)
                        }
                        // Line-only result in karaoke mode: ask the next provider for word timings
                        // right away, capped by wordUpgradeWaitMs.
                        if (upgradeDeadlineNs == null) {
                            upgradeDeadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(wordUpgradeWaitMs)
                        }
                        if (launched < selected.size) {
                            Log.i(
                                TAG,
                                "${selected[item.index].id} only had line lyrics for $artist - $title, " +
                                    "checking next provider for word timings",
                            )
                            askNext()
                        }
                    }
                    FetchOutcome.Empty, FetchOutcome.Failed -> {
                        if (outcome == FetchOutcome.Failed && launched < selected.size) {
                            Log.i(TAG, "${selected[item.index].id} failed for $artist - $title, trying the next provider")
                        }
                        // Don't wait for hedgeDelayMs if an active provider already gave up.
                        if (launched < selected.size) askNext()
                    }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            for (f in futures) f?.cancel(false)
        }

        // Null = still running at the deadline or never started.
        val unanswered = outcomes.any { it == null || it == FetchOutcome.Failed }
        if (shownLines != null) {
            // Fitting word lyrics were returned above, so nothing beats what is on screen.
            return FetchOutcome.Found(LyricsResult(shownLines, SyncLevel.LINE), wordSyncPending = unanswered)
        }

        val found = outcomes.filterIsInstance<FetchOutcome.Found>()
        if (found.isNotEmpty()) {
            val primary = found.first()
            if (preferWordSync) {
                found.firstOrNull { candidate ->
                    hasWordSync(candidate.result) &&
                        (candidate === primary || isConsistentWordUpgrade(primary.result.lines, candidate.result.lines))
                }?.let { return it }
                if (unanswered) return primary.copy(wordSyncPending = true)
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

        /** Lines from the start of each version used to measure the shift between them. */
        private const val SHIFT_SAMPLE_LINES = 10

        /** How far two providers may differ on a single line of the same recording. */
        private const val SHIFT_TOLERANCE_MS = 1_500L

        /**
         * Verifies that a provider's word-timed [candidate] actually matches the same recording as
         * the line-timed [base] it would replace. Prevents a live cut, radio edit,
         * or wrong track match from overwriting accurate studio lyrics just because it has word
         * timestamps.
         */
        internal fun isConsistentWordUpgrade(base: List<SyncedLine>, candidate: List<SyncedLine>): Boolean {
            if (base.isEmpty() || candidate.isEmpty()) return false

            if (base.size < 3 || candidate.size < 3) {
                return kotlin.math.abs(candidate.first().startMs - base.first().startMs) <= MAX_WORD_UPGRADE_SHIFT_MS
            }

            val shiftMs = bestShiftMs(timedTexts(base), timedTexts(candidate))
            // Null = no line in common: likely a completely different song or language.
            return shiftMs != null && kotlin.math.abs(shiftMs) <= MAX_WORD_UPGRADE_SHIFT_MS
        }

        /**
         * How much later [candidate] runs than [base]: the one shift that lines up the most opening
         * lines of both. Looking at lines one by one does not work when they repeat, because each
         * then has a match close by even in a recording that is far off.
         */
        private fun bestShiftMs(base: List<TimedText>, candidate: List<TimedText>): Long? {
            // For every opening line, the shifts that would put it on an equal line of the other.
            val possibleShifts =
                base.take(SHIFT_SAMPLE_LINES).map { b -> candidate.filter { sameLine(b, it) }.map { it.startMs - b.startMs } } +
                    candidate.take(SHIFT_SAMPLE_LINES).map { c -> base.filter { sameLine(it, c) }.map { c.startMs - it.startMs } }

            return possibleShifts.flatten().distinct()
                .sortedBy { kotlin.math.abs(it) } // maxByOrNull keeps the first, so the smallest shift wins a tie.
                .maxByOrNull { shift ->
                    possibleShifts.count { line -> line.any { kotlin.math.abs(it - shift) <= SHIFT_TOLERANCE_MS } }
                }
        }

        private class TimedText(val startMs: Long, val text: String) {
            val words: Set<String> = text.split(' ').toSet()
        }

        private fun timedTexts(lines: List<SyncedLine>): List<TimedText> =
            lines.map { TimedText(it.startMs, normalizeForMatch(it.text)) }.filter { it.text.isNotEmpty() }

        private fun sameLine(a: TimedText, b: TimedText): Boolean =
            a.text == b.text || wordOverlap(a.words, b.words) >= 0.7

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
