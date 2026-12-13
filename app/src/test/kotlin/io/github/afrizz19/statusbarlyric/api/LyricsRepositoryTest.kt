package io.github.afrizz19.statusbarlyric.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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

    private fun fetch(repo: LyricsRepository, order: String? = null) =
        repo.fetchLyricsOutcome("Artist", "Title", providerOrder = order)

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
}
