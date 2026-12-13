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
}
