package io.github.afrizz19.statusbarlyric.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LrcLibApiClientTest {

    private fun entry(
        seconds: Double,
        word: Boolean,
        text: String,
        title: String = "Medusa",
        artist: String = "Zak Azoury",
        album: String = "Medusa",
    ) = JSONObject()
        .put("trackName", title)
        .put("artistName", artist)
        .put("albumName", album)
        .put("duration", seconds)
        .put("hasWordSync", word)
        .put("syncedLyrics", "[00:01.00] $text")
        .put(
            "lyricsfile",
            if (word) {
                "lines:\n- text: $text\n  start_ms: 1000\n  words:\n  - text: $text\n    start_ms: 1000\n"
            } else {
                JSONObject.NULL
            },
        )

    private fun pick(vararg entries: JSONObject) =
        LrcLibApiClient.pickBest(JSONArray(entries.toList()), "Zak Azoury", "Medusa", "Medusa", 174_500L)

    private fun FetchOutcome.text() = (this as FetchOutcome.Found).result.lines.single().text

    @Test
    fun `prefers word timings, then the album`() {
        assertEquals("word", pick(entry(175.0, false, "line"), entry(176.0, true, "word")).text())
        assertEquals(
            "right",
            pick(entry(174.5, true, "other", album = "Mix"), entry(176.0, true, "right")).text(),
        )
    }

    @Test
    fun `ignores entries of another length, title or artist`() {
        assertEquals(
            FetchOutcome.Empty,
            pick(
                entry(35.0, true, "clip"),
                entry(175.0, true, "remix", title = "Medusa (Remix)"),
                entry(175.0, true, "cover", artist = "Someone Else"),
            ),
        )
        assertEquals("duet", pick(entry(175.0, true, "duet", artist = "Zak Azoury, Guest")).text())
    }

    @Test
    fun `falls back to line lyrics when the word data is unreadable`() {
        val broken = entry(175.0, true, "line").put("lyricsfile", "lines:\n- text: |-\n    odd\n")
        val found = LrcLibApiClient.outcomeOf(broken, 175_000L) as FetchOutcome.Found

        assertEquals(SyncLevel.LINE, found.result.level)
        assertEquals("line", found.result.lines.single().text)
    }

    @Test
    fun `instrumental or unsynced entries are empty`() {
        assertEquals(FetchOutcome.Empty, LrcLibApiClient.outcomeOf(entry(175.0, true, "x").put("instrumental", true), 0L))
        assertEquals(
            FetchOutcome.Empty,
            LrcLibApiClient.outcomeOf(entry(175.0, false, "x").put("syncedLyrics", JSONObject.NULL), 0L),
        )
    }

    @Test
    fun `parses LRC and ends a line at an empty one`() {
        val lines = LrcLibApiClient.parseLrc("[ar:Someone]\n[00:01.50] one\n[00:03.00]\n[01:02.345][00:04.00] two")

        assertEquals(listOf(1_500L, 4_000L, 62_345L), lines.map { it.startMs })
        assertEquals(listOf("one", "two", "two"), lines.map { it.text })
        assertEquals(3_000L, lines[0].endMs)
        assertNull(lines[1].endMs)
    }

    @Test
    fun `a search failure only matters when there are no lyrics at all`() {
        val line = LrcLibApiClient.outcomeOf(entry(175.0, false, "line"), 0L)
        val word = LrcLibApiClient.outcomeOf(entry(175.0, true, "word"), 0L)

        assertEquals(word, LrcLibApiClient.combine(line, word))
        assertEquals(line, LrcLibApiClient.combine(line, FetchOutcome.Failed))
        assertEquals(FetchOutcome.Failed, LrcLibApiClient.combine(FetchOutcome.Empty, FetchOutcome.Failed))
        assertEquals(FetchOutcome.Empty, LrcLibApiClient.combine(FetchOutcome.Empty, FetchOutcome.Empty))
    }
}
