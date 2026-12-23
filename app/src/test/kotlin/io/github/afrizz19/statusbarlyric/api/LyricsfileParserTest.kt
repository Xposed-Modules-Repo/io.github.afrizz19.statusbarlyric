package io.github.afrizz19.statusbarlyric.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsfileParserTest {

    private val header = "version: '1.0'\nmetadata:\n  title: Song\nlines:\n"

    private fun parse(lines: String) = LyricsfileParser.parse(header + lines)

    @Test
    fun `reads words, ending each at the next one and the last at the line end`() {
        val line = parse(
            """
            |- text: It's a beat
            |  start_ms: 1000
            |  end_ms: 3000
            |  words:
            |  - text: 'It''s '
            |    start_ms: 1000
            |  - text: "a "
            |    start_ms: 1500
            |    end_ms: 1600
            |  - text: beat
            |    start_ms: 2000
            |plain: |-
            |  It's a beat
            """.trimMargin()
        )!!.single()

        assertEquals("It's a beat", line.text)
        assertEquals(3000L, line.endMs)
        assertEquals(
            listOf(TimedWord("It's ", 1000L, 1500L), TimedWord("a ", 1500L, 1600L), TimedWord("beat", 2000L, 3000L)),
            line.words,
        )
    }

    @Test
    fun `reads indented lists, escapes and lines without words`() {
        val lines = parse(
            """
            |  - text: "Caf\u00e9 \"now\""
            |    start_ms: 1000
            |    words:
            |      - text: "Caf\u00e9 "
            |        start_ms: 1000
            |      - text: "\"now\""
            |        start_ms: 1400
            |  - text: no words here
            |    start_ms: 2000
            |    words: []
            """.trimMargin()
        )!!

        assertEquals("Café \"now\"", lines[0].text)
        assertEquals(2000L, lines[0].words!!.last().endMs)
        assertEquals("no words here", lines[1].text)
        assertNull(lines[1].words)
    }

    @Test
    fun `adds missing spaces between words and drops words that do not match the line`() {
        val lines = parse(
            """
            |- text: two words
            |  start_ms: 1000
            |  words:
            |  - text: two
            |    start_ms: 1000
            |  - text: words
            |    start_ms: 1500
            |- text: something else
            |  start_ms: 2000
            |  words:
            |  - text: wrong
            |    start_ms: 2000
            """.trimMargin()
        )!!

        assertEquals(listOf("two ", "words"), lines[0].words!!.map { it.word })
        assertEquals("two words", lines[0].text)
        assertEquals("something else", lines[1].text)
        assertNull(lines[1].words)
    }

    @Test
    fun `rebuilds a line wrapped over several rows from its words, else gives up`() {
        val wrapped = "- text: one\n    two\n  start_ms: 1000\n"
        val words = "  words:\n  - text: 'one '\n    start_ms: 1000\n  - text: two\n    start_ms: 1200\n"

        assertEquals("one two", parse(wrapped + words)!!.single().text)
        assertNull(parse(wrapped))
        assertNull(LyricsfileParser.parse("not a lyricsfile"))
        assertNull(LyricsfileParser.parse(""))
    }
}
