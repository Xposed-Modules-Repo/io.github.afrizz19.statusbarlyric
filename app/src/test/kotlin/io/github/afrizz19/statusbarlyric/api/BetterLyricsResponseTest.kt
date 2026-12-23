package io.github.afrizz19.statusbarlyric.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BetterLyricsResponseTest {

    private val ttml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word"><body><div><p begin="1.0" end="2.0"><span begin="1.0" end="2.0">Hello</span></p></div></body></tt>"""

    private fun wrap(xml: String): String = org.json.JSONObject().put("ttml", xml).toString()

    @Test
    fun `json wrapper with ttml is parsed`() {
        val outcome = BetterLyricsApiClient.parseResponse(wrap(ttml))

        val found = outcome as FetchOutcome.Found
        assertEquals(SyncLevel.WORD, found.result.level)
        assertEquals("Hello", found.result.lines.single().text)
    }

    @Test
    fun `bare ttml document is accepted too`() {
        val outcome = BetterLyricsApiClient.parseResponse(ttml)

        assertEquals("Hello", (outcome as FetchOutcome.Found).result.lines.single().text)
    }

    @Test
    fun `missing or blank ttml means no lyrics`() {
        assertEquals(FetchOutcome.Empty, BetterLyricsApiClient.parseResponse("{}"))
        assertEquals(FetchOutcome.Empty, BetterLyricsApiClient.parseResponse("""{"ttml":null}"""))
        assertEquals(FetchOutcome.Empty, BetterLyricsApiClient.parseResponse("""{"ttml":"   "}"""))
        assertEquals(FetchOutcome.Empty, BetterLyricsApiClient.parseResponse("   "))
    }

    @Test
    fun `ttml without timed lines means no lyrics`() {
        val outcome = BetterLyricsApiClient.parseResponse(wrap("""<tt><body/></tt>"""))

        assertEquals(FetchOutcome.Empty, outcome)
    }

    @Test
    fun `unreadable bodies are failures so they get retried`() {
        assertEquals(FetchOutcome.Failed, BetterLyricsApiClient.parseResponse(null))
        assertEquals(FetchOutcome.Failed, BetterLyricsApiClient.parseResponse("<html>502 Bad Gateway"))
        assertEquals(FetchOutcome.Failed, BetterLyricsApiClient.parseResponse("definitely not json"))
        assertTrue(BetterLyricsApiClient.parseResponse(wrap("<tt><body>")) is FetchOutcome.Failed)
    }

    @Test
    fun `a song BetterLyrics has not stored is a definitive answer`() {
        // Uncached songs answer 401 "API key required", which asking again never changes.
        assertEquals(FetchOutcome.Empty, BetterLyricsApiClient.resultOf(401, null).outcome)
        assertEquals(FetchOutcome.Empty, BetterLyricsApiClient.resultOf(404, null).outcome)
    }

    @Test
    fun `server errors and rate limits stay retryable`() {
        assertEquals(FetchOutcome.Failed, BetterLyricsApiClient.resultOf(500, null).outcome)
        assertEquals(
            BetterLyricsApiClient.AttemptResult(FetchOutcome.Failed, rateLimited = true),
            BetterLyricsApiClient.resultOf(429, null),
        )
    }

    @Test
    fun `album fallback upgrades line-only result to word-timed result without album`() {
        val lineResult = FetchOutcome.Found(
            LyricsResult(listOf(SyncedLine(5107L, "To the tempo of your uptight")), SyncLevel.LINE)
        )
        val wordResult = FetchOutcome.Found(
            LyricsResult(
                listOf(
                    SyncedLine(
                        startMs = 5107L,
                        text = "To the tempo of your uptight",
                        endMs = 7374L,
                        words = listOf(TimedWord("To", 5107L, 5447L)),
                    )
                ),
                SyncLevel.WORD,
            )
        )
        val seenAlbums = mutableListOf<String>()

        val outcome = BetterLyricsApiClient.fetchWithAlbumFallback("Merry Christmas, Please Don't Call") { al ->
            seenAlbums += al
            if (al.isNotEmpty()) BetterLyricsApiClient.AttemptResult(lineResult)
            else BetterLyricsApiClient.AttemptResult(wordResult)
        }

        assertEquals(listOf("Merry Christmas, Please Don't Call", ""), seenAlbums)
        assertEquals(wordResult, outcome)
    }

    @Test
    fun `album fallback retries without album on failure but never on 429`() {
        val wordResult = FetchOutcome.Found(
            LyricsResult(
                listOf(SyncedLine(1000L, "Hello", 2000L, listOf(TimedWord("Hello", 1000L, 2000L)))),
                SyncLevel.WORD,
            )
        )
        val retried = mutableListOf<String>()
        val recovered = BetterLyricsApiClient.fetchWithAlbumFallback("Some Album") { al ->
            retried += al
            if (al.isNotEmpty()) BetterLyricsApiClient.AttemptResult(FetchOutcome.Failed)
            else BetterLyricsApiClient.AttemptResult(wordResult)
        }
        assertEquals(listOf("Some Album", ""), retried)
        assertEquals(wordResult, recovered)

        val rateLimitedCalls = mutableListOf<String>()
        val rateLimited = BetterLyricsApiClient.fetchWithAlbumFallback("Some Album") { al ->
            rateLimitedCalls += al
            BetterLyricsApiClient.AttemptResult(FetchOutcome.Failed, rateLimited = true)
        }
        assertEquals(listOf("Some Album"), rateLimitedCalls)
        assertEquals(FetchOutcome.Failed, rateLimited)
    }
}
