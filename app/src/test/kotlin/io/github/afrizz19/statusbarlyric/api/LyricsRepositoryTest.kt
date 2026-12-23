package io.github.afrizz19.statusbarlyric.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LyricsRepositoryTest {

    private class FakeProvider(
        override val id: String,
        private val outcome: () -> FetchOutcome,
    ) : LyricsProvider {
        var calls = 0

        override fun fetch(artist: String, title: String, album: String, durationMs: Long): FetchOutcome {
            calls++
            return outcome()
        }
    }

    private fun found(text: String) = FetchOutcome.Found(
        LyricsResult(listOf(SyncedLine(startMs = 1000L, text = text)), SyncLevel.LINE, source = "upstream")
    )

    private fun foundWords(text: String) = FetchOutcome.Found(
        LyricsResult(
            listOf(
                SyncedLine(
                    startMs = 1000L,
                    text = text,
                    endMs = 2000L,
                    words = listOf(TimedWord(text, 1000L, 2000L)),
                )
            ),
            SyncLevel.WORD,
            source = "upstream",
        )
    )

    private fun fetch(repo: LyricsRepository, order: String? = null, preferWordSync: Boolean = false) =
        repo.fetchLyricsOutcome("Artist", "Title", providerOrder = order, preferWordSync = preferWordSync)

    @Test
    fun `first provider with lyrics wins and the second is not asked`() {
        val a = FakeProvider("lrcmux") { found("from a") }
        val b = FakeProvider("betterlyrics") { found("from b") }

        val outcome = fetch(LyricsRepository(listOf(a, b))) as FetchOutcome.Found

        assertEquals("from a", outcome.result.lines.single().text)
        assertEquals("lrcmux", outcome.result.provider)
        assertEquals("upstream", outcome.result.source)
        assertEquals(1, a.calls)
        assertEquals(0, b.calls)
    }

    @Test
    fun `falls back when the first provider has no lyrics`() {
        val a = FakeProvider("lrcmux") { FetchOutcome.Empty }
        val b = FakeProvider("betterlyrics") { found("from b") }

        val outcome = fetch(LyricsRepository(listOf(a, b))) as FetchOutcome.Found

        assertEquals("betterlyrics", outcome.result.provider)
    }

    @Test
    fun `falls back when the first provider fails`() {
        val a = FakeProvider("lrcmux") { FetchOutcome.Failed }
        val b = FakeProvider("betterlyrics") { found("from b") }

        val outcome = fetch(LyricsRepository(listOf(a, b)))

        assertEquals("betterlyrics", (outcome as FetchOutcome.Found).result.provider)
    }

    @Test
    fun `a provider that throws counts as failed and does not stop the chain`() {
        val a = FakeProvider("lrcmux") { error("boom") }
        val b = FakeProvider("betterlyrics") { found("from b") }

        assertTrue(fetch(LyricsRepository(listOf(a, b))) is FetchOutcome.Found)
    }

    @Test
    fun `only reports empty when every provider confirmed there is nothing`() {
        val a = FakeProvider("lrcmux") { FetchOutcome.Empty }
        val b = FakeProvider("betterlyrics") { FetchOutcome.Empty }

        assertEquals(FetchOutcome.Empty, fetch(LyricsRepository(listOf(a, b))))
    }

    @Test
    fun `empty from one provider and a failure from the other stays retryable`() {
        val a = FakeProvider("lrcmux") { FetchOutcome.Empty }
        val b = FakeProvider("betterlyrics") { FetchOutcome.Failed }

        assertEquals(FetchOutcome.Failed, fetch(LyricsRepository(listOf(a, b))))
    }

    @Test
    fun `provider order setting decides who is asked first`() {
        val a = FakeProvider("lrcmux") { found("from a") }
        val b = FakeProvider("betterlyrics") { found("from b") }

        val outcome = fetch(LyricsRepository(listOf(a, b)), order = "betterlyrics,lrcmux") as FetchOutcome.Found

        assertEquals("betterlyrics", outcome.result.provider)
        assertEquals(0, a.calls)
    }

    @Test
    fun `single provider setting never asks the other one`() {
        val a = FakeProvider("lrcmux") { FetchOutcome.Empty }
        val b = FakeProvider("betterlyrics") { found("from b") }

        assertEquals(FetchOutcome.Empty, fetch(LyricsRepository(listOf(a, b)), order = "lrcmux"))
        assertEquals(0, b.calls)
    }

    @Test
    fun `fetchLyrics returns null when nothing is found`() {
        val repo = LyricsRepository(listOf(FakeProvider("lrcmux") { FetchOutcome.Failed }))

        assertNull(repo.fetchLyrics("Artist", "Title"))
    }

    @Test
    fun `provider order resolves ids case-insensitively without repeats`() {
        val all = listOf("lrcmux", "betterlyrics")

        assertEquals(listOf("betterlyrics", "lrcmux"), ProviderOrder.resolve(" BetterLyrics ; lrcmux,betterlyrics", all))
        assertEquals(listOf("lrcmux"), ProviderOrder.resolve("lrcmux", all))
    }

    @Test
    fun `provider order drops unknown ids and falls back to the default order`() {
        val all = listOf("lrcmux", "betterlyrics")

        assertEquals(listOf("betterlyrics"), ProviderOrder.resolve("nope,betterlyrics", all))
        assertEquals(all, ProviderOrder.resolve("nope", all))
        assertEquals(all, ProviderOrder.resolve("", all))
        assertEquals(all, ProviderOrder.resolve(null, all))
    }

    @Test
    fun `preferWordSync upgrades line result from first provider to word result from second`() {
        val a = FakeProvider("betterlyrics") { found("line only") }
        val b = FakeProvider("lrcmux") { foundWords("word timed") }

        val outcome = fetch(
            LyricsRepository(listOf(a, b)),
            order = "betterlyrics,lrcmux",
            preferWordSync = true,
        ) as FetchOutcome.Found

        assertEquals("lrcmux", outcome.result.provider)
        assertEquals(SyncLevel.WORD, outcome.result.level)
        assertEquals("word timed", outcome.result.lines.single().text)
        assertEquals(1, a.calls)
        assertEquals(1, b.calls)
    }

    @Test
    fun `preferWordSync keeps first provider line result when second has no word timing or fails`() {
        val a1 = FakeProvider("betterlyrics") { found("from first") }
        val b1 = FakeProvider("lrcmux") { found("from second") }
        val lineOnly = fetch(LyricsRepository(listOf(a1, b1)), order = "betterlyrics,lrcmux", preferWordSync = true) as FetchOutcome.Found
        assertEquals("betterlyrics", lineOnly.result.provider)
        assertEquals("from first", lineOnly.result.lines.single().text)

        val a2 = FakeProvider("betterlyrics") { found("from first") }
        val b2 = FakeProvider("lrcmux") { FetchOutcome.Failed }
        val afterFail = fetch(LyricsRepository(listOf(a2, b2)), order = "betterlyrics,lrcmux", preferWordSync = true) as FetchOutcome.Found
        assertEquals("betterlyrics", afterFail.result.provider)
    }

    @Test
    fun `preferWordSync stops immediately when first provider already has word timing`() {
        val a = FakeProvider("betterlyrics") { foundWords("already word timed") }
        val b = FakeProvider("lrcmux") { foundWords("other") }

        val outcome = fetch(LyricsRepository(listOf(a, b)), order = "betterlyrics,lrcmux", preferWordSync = true) as FetchOutcome.Found

        assertEquals("betterlyrics", outcome.result.provider)
        assertEquals(1, a.calls)
        assertEquals(0, b.calls)
    }

    @Test
    fun `stalled primary provider triggers hedged fallback without waiting for full timeout`() {
        val slowPrimary = FakeProvider("betterlyrics") {
            Thread.sleep(800)
            FetchOutcome.Failed
        }
        val fastFallback = FakeProvider("lrcmux") { found("fast fallback") }
        val repo = LyricsRepository(
            providers = listOf(slowPrimary, fastFallback),
            hedgeDelayMs = 40L,
            wordUpgradeWaitMs = 40L,
        )

        val startMs = System.currentTimeMillis()
        val outcome = fetch(repo, order = "betterlyrics,lrcmux", preferWordSync = true) as FetchOutcome.Found
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals("lrcmux", outcome.result.provider)
        assertEquals("fast fallback", outcome.result.lines.single().text)
        assertTrue("expected hedged fallback well under 800ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun `word upgrade wait is bounded so a slow secondary does not delay line lyrics`() {
        val fastLine = FakeProvider("betterlyrics") { found("line now") }
        val slowSecondary = FakeProvider("lrcmux") {
            Thread.sleep(800)
            foundWords("too late")
        }
        val repo = LyricsRepository(
            providers = listOf(fastLine, slowSecondary),
            hedgeDelayMs = 40L,
            wordUpgradeWaitMs = 50L,
        )

        val startMs = System.currentTimeMillis()
        val outcome = fetch(repo, order = "betterlyrics,lrcmux", preferWordSync = true) as FetchOutcome.Found
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals("betterlyrics", outcome.result.provider)
        assertEquals("line now", outcome.result.lines.single().text)
        assertTrue("expected bounded upgrade wait under 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun `preferWordSync rejects mismatched live recording word upgrade and keeps primary studio lyrics`() {
        val studioLine = FetchOutcome.Found(
            LyricsResult(
                lines = listOf(
                    SyncedLine(5107L, "To the tempo of your uptight"),
                    SyncedLine(7374L, "Is the flicker of a street light"),
                    SyncedLine(10483L, "You know this moment, don't ya"),
                ),
                level = SyncLevel.LINE,
                source = "betterlyrics",
            )
        )
        val liveWord = FetchOutcome.Found(
            LyricsResult(
                lines = listOf(
                    SyncedLine(4214L, "So all I wanna say is", 5348L, listOf(TimedWord("So", 4214L, 5348L))),
                    SyncedLine(14911L, "Then this one is for you", 15919L, listOf(TimedWord("Then", 14911L, 15919L))),
                    SyncedLine(37025L, "To the tempo of your uptight", 39387L, listOf(TimedWord("To", 37025L, 39387L))),
                    SyncedLine(39387L, "Is the flicker of a street light?", 41035L, listOf(TimedWord("Is", 39387L, 41035L))),
                ),
                level = SyncLevel.WORD,
                source = "kugou",
            )
        )
        val a = FakeProvider("betterlyrics") { studioLine }
        val b = FakeProvider("lrcmux") { liveWord }

        val outcome = fetch(
            LyricsRepository(listOf(a, b)),
            order = "betterlyrics,lrcmux",
            preferWordSync = true,
        ) as FetchOutcome.Found

        assertEquals("betterlyrics", outcome.result.provider)
        assertEquals(SyncLevel.LINE, outcome.result.level)
        assertEquals(5107L, outcome.result.lines.first().startMs)
    }

    @Test
    fun `preferWordSync accepts matching studio word upgrade within timing tolerance`() {
        val studioLine = FetchOutcome.Found(
            LyricsResult(
                lines = listOf(
                    SyncedLine(5107L, "To the tempo of your uptight"),
                    SyncedLine(7374L, "Is the flicker of a street light"),
                    SyncedLine(10483L, "You know this moment, don't ya"),
                ),
                level = SyncLevel.LINE,
                source = "betterlyrics",
            )
        )
        val studioWord = FetchOutcome.Found(
            LyricsResult(
                lines = listOf(
                    SyncedLine(5250L, "To the tempo of your uptight", 7400L, listOf(TimedWord("To", 5250L, 5500L))),
                    SyncedLine(7500L, "Is the flicker of a street light", 9700L, listOf(TimedWord("Is", 7500L, 7700L))),
                    SyncedLine(10600L, "You know this moment, don't you", 13300L, listOf(TimedWord("You", 10600L, 10800L))),
                ),
                level = SyncLevel.WORD,
                source = "lrcmux",
            )
        )
        val a = FakeProvider("betterlyrics") { studioLine }
        val b = FakeProvider("lrcmux") { studioWord }

        val outcome = fetch(
            LyricsRepository(listOf(a, b)),
            order = "betterlyrics,lrcmux",
            preferWordSync = true,
        ) as FetchOutcome.Found

        assertEquals("lrcmux", outcome.result.provider)
        assertEquals(SyncLevel.WORD, outcome.result.level)
    }

    /** A verse of five lines sung twice in a row, 27 s apart, with every line moved by [offsetMs]. */
    private fun repeatedVerse(offsetMs: Long, words: Boolean): FetchOutcome.Found {
        val verse = listOf(
            500L to "Morning comes too early",
            6_600L to "Coffee on the counter",
            13_700L to "Yellow taxi waiting",
            18_100L to "Nobody remembers",
            22_100L to "Where we parked",
        )
        val lines = listOf(0L, 27_000L).flatMap { repeat ->
            verse.map { (start, text) ->
                val at = start + repeat + offsetMs
                SyncedLine(at, text, at + 2_000L, if (words) listOf(TimedWord(text, at, at + 2_000L)) else null)
            }
        }
        return FetchOutcome.Found(LyricsResult(lines, if (words) SyncLevel.WORD else SyncLevel.LINE))
    }

    @Test
    fun `preferWordSync accepts word upgrade when the opening lines repeat`() {
        val a = FakeProvider("betterlyrics") { repeatedVerse(offsetMs = 0L, words = false) }
        val b = FakeProvider("lrcmux") { repeatedVerse(offsetMs = 200L, words = true) }

        val outcome = fetch(
            LyricsRepository(listOf(a, b)),
            order = "betterlyrics,lrcmux",
            preferWordSync = true,
        ) as FetchOutcome.Found

        assertEquals("lrcmux", outcome.result.provider)
        assertEquals(SyncLevel.WORD, outcome.result.level)
    }

    @Test
    fun `preferWordSync still rejects a shifted recording when the opening lines repeat`() {
        val a = FakeProvider("betterlyrics") { repeatedVerse(offsetMs = 0L, words = false) }
        val b = FakeProvider("lrcmux") { repeatedVerse(offsetMs = 40_000L, words = true) }

        val outcome = fetch(
            LyricsRepository(listOf(a, b)),
            order = "betterlyrics,lrcmux",
            preferWordSync = true,
        ) as FetchOutcome.Found

        assertEquals("betterlyrics", outcome.result.provider)
        assertEquals(SyncLevel.LINE, outcome.result.level)
    }

    private fun wordFetch(repo: LyricsRepository, waitMs: Long? = null): FetchOutcome.Found {
        val order = "betterlyrics,lrcmux"
        val outcome = if (waitMs == null) {
            repo.fetchLyricsOutcome("Artist", "Title", providerOrder = order, preferWordSync = true)
        } else {
            repo.fetchLyricsOutcome(
                "Artist", "Title", providerOrder = order, preferWordSync = true, wordUpgradeWaitMs = waitMs,
            )
        }
        return outcome as FetchOutcome.Found
    }

    @Test
    fun `line lyrics are marked word pending when the other provider failed`() {
        val repo = LyricsRepository(
            listOf(FakeProvider("betterlyrics") { found("line") }, FakeProvider("lrcmux") { FetchOutcome.Failed })
        )

        assertTrue(wordFetch(repo).wordSyncPending)
    }

    @Test
    fun `line lyrics are not word pending when every provider gave a definitive answer`() {
        for (second in listOf(found("other line"), FetchOutcome.Empty)) {
            val repo = LyricsRepository(
                listOf(FakeProvider("betterlyrics") { found("line") }, FakeProvider("lrcmux") { second })
            )
            assertEquals(false, wordFetch(repo).wordSyncPending)
        }
    }

    @Test
    fun `slow word lyrics are pending at first and found by a retry that waits longer`() {
        val repo = LyricsRepository(
            providers = listOf(
                FakeProvider("betterlyrics") { found("line") },
                FakeProvider("lrcmux") {
                    Thread.sleep(300)
                    foundWords("word")
                },
            ),
            wordUpgradeWaitMs = 50L,
        )

        val first = wordFetch(repo)
        assertEquals(SyncLevel.LINE, first.result.level)
        assertTrue(first.wordSyncPending)

        val retry = wordFetch(repo, waitMs = 5_000L)
        assertEquals(SyncLevel.WORD, retry.result.level)
        assertEquals(false, retry.wordSyncPending)
    }

    @Test
    fun `third provider is asked for word timings only when the first two have none`() {
        val order = "betterlyrics,lrcmux,lrclib"
        val a = FakeProvider("betterlyrics") { found("line") }
        val lineOnly = FakeProvider("lrcmux") { found("line") }
        val worded = FakeProvider("lrcmux") { foundWords("second") }
        val c = FakeProvider("lrclib") { foundWords("third") }

        val viaThird = fetch(LyricsRepository(listOf(a, lineOnly, c)), order, preferWordSync = true)
        assertEquals("lrclib", (viaThird as FetchOutcome.Found).result.provider)
        assertEquals(1, c.calls)

        val viaSecond = fetch(LyricsRepository(listOf(a, worded, c)), order, preferWordSync = true)
        assertEquals("lrcmux", (viaSecond as FetchOutcome.Found).result.provider)
        assertEquals(1, c.calls)
    }

    @Test
    fun `legacy two-provider orders gain lrclib while single choices stay`() {
        assertEquals("betterlyrics,lrcmux,lrclib", ProviderOrder.upgradeLegacy("betterlyrics,lrcmux"))
        assertEquals("lrcmux", ProviderOrder.upgradeLegacy("lrcmux"))
        assertEquals("lrclib,lrcmux,betterlyrics", ProviderOrder.upgradeLegacy("lrclib,lrcmux,betterlyrics"))
    }

    // ---- overall deadline ----

    /** Runs [block] with a private pool, so providers left blocked can't starve the shared one. */
    private fun withHangingProviders(block: (hang: () -> FetchOutcome, executor: ExecutorService) -> Unit) {
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(4) { r -> Thread(r).apply { isDaemon = true } }
        try {
            block({
                release.await()
                FetchOutcome.Empty
            }, executor)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    private fun timed(block: () -> FetchOutcome): Pair<FetchOutcome, Long> {
        val start = System.nanoTime()
        val outcome = block()
        return outcome to TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
    }

    @Test
    fun `providers that never answer are abandoned at the overall deadline and stay retryable`() =
        withHangingProviders { hang, executor ->
            val repo = LyricsRepository(
                providers = listOf(FakeProvider("lrcmux", hang), FakeProvider("betterlyrics", hang)),
                hedgeDelayMs = 20L,
                overallTimeoutMs = 300L,
                executor = executor,
            )

            val (outcome, tookMs) = timed { fetch(repo) }

            assertEquals(FetchOutcome.Failed, outcome)
            assertTrue("expected to give up near 300ms, took ${tookMs}ms", tookMs < 2_000L)
        }

    @Test
    fun `empty from one provider while the other hangs is not cached as no lyrics`() =
        withHangingProviders { hang, executor ->
            val repo = LyricsRepository(
                providers = listOf(FakeProvider("lrcmux") { FetchOutcome.Empty }, FakeProvider("betterlyrics", hang)),
                hedgeDelayMs = 20L,
                overallTimeoutMs = 300L,
                executor = executor,
            )

            val (outcome, tookMs) = timed { fetch(repo) }

            assertEquals(FetchOutcome.Failed, outcome)
            assertTrue("expected to give up near 300ms, took ${tookMs}ms", tookMs < 2_000L)
        }

    @Test
    fun `lyrics found before the overall deadline are kept even if another provider hangs`() =
        withHangingProviders { hang, executor ->
            val repo = LyricsRepository(
                providers = listOf(FakeProvider("lrcmux", hang), FakeProvider("betterlyrics") { found("from b") }),
                hedgeDelayMs = 20L,
                wordUpgradeWaitMs = 20L,
                overallTimeoutMs = 300L,
                executor = executor,
            )

            val (outcome, tookMs) = timed { fetch(repo, preferWordSync = true) }

            assertEquals("betterlyrics", (outcome as FetchOutcome.Found).result.provider)
            assertTrue("expected an answer well before the deadline, took ${tookMs}ms", tookMs < 2_000L)
        }
}
