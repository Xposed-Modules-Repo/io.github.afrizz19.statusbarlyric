package io.github.afrizz19.statusbarlyric.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlParserTest {

    private fun doc(body: String, timing: String = "Word") = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="$timing" xml:lang="en">
        <head><metadata><ttm:agent type="person" xml:id="v1"/></metadata></head>
        <body dur="3:53.713"><div begin="9.731" end="29.942" itunes:songPart="Verse">$body</div></body>
        </tt>
    """.trimIndent()

    @Test
    fun `word timed line keeps trailing spaces so text equals the joined words`() {
        val result = TtmlParser.parse(
            doc(
                """<p begin="9.731" end="12.105" itunes:key="L1" ttm:agent="v1">""" +
                    """<span begin="9.731" end="9.927">The</span> <span begin="9.927" end="10.284">club</span> """ +
                    """<span begin="10.284" end="10.570">isn't</span></p>"""
            )
        )

        assertNotNull(result)
        assertEquals(SyncLevel.WORD, result!!.level)
        assertEquals(1, result.lines.size)

        val line = result.lines[0]
        assertEquals("The club isn't", line.text)
        assertEquals(9731L, line.startMs)
        assertEquals(12105L, line.endMs)

        val words = line.words!!
        assertEquals(listOf("The ", "club ", "isn't"), words.map { it.word })
        assertEquals(line.text, words.joinToString("") { it.word })
        assertEquals(9731L, words[0].startMs)
        assertEquals(9927L, words[0].endMs)
        assertEquals(10570L, words[2].endMs)
    }

    @Test
    fun `syllable spans without spacing join into one word`() {
        val result = TtmlParser.parse(
            doc(
                """<p begin="1.0" end="2.0"><span begin="1.0" end="1.2">Wo</span>""" +
                    """<span begin="1.2" end="1.5">rld</span> <span begin="1.5" end="2.0">hi</span></p>"""
            )
        )!!

        val line = result.lines.single()
        assertEquals("World hi", line.text)
        assertEquals(listOf("Wo", "rld ", "hi"), line.words!!.map { it.word })
    }

    @Test
    fun `line level ttml has no words and reports line level`() {
        val result = TtmlParser.parse(
            doc(
                """<p begin="1.5" end="3.0">Hello there</p><p begin="3.0" end="4.0">Bye</p>""",
                timing = "Line",
            )
        )!!

        assertEquals(SyncLevel.LINE, result.level)
        assertEquals(listOf("Hello there", "Bye"), result.lines.map { it.text })
        assertEquals(listOf(1500L, 3000L), result.lines.map { it.startMs })
        assertTrue(result.lines.all { it.words == null })
    }

    @Test
    fun `translation romanisation and background spans are skipped`() {
        val result = TtmlParser.parse(
            doc(
                """<p begin="1.0" end="3.0"><span begin="1.0" end="2.0">Main</span> """ +
                    """<span ttm:role="x-bg"><span begin="1.5" end="2.0">(echo)</span></span> """ +
                    """<span begin="2.0" end="3.0">line</span>""" +
                    """<span ttm:role="x-translation" xml:lang="id">Utama</span>""" +
                    """<span ttm:role="x-roman">roman</span></p>"""
            )
        )!!

        val line = result.lines.single()
        assertEquals("Main line", line.text)
        assertEquals(2, line.words!!.size)
    }

    @Test
    fun `lines are returned in start order`() {
        val result = TtmlParser.parse(
            doc(
                """<p begin="5.0" end="6.0"><span begin="5.0" end="6.0">second</span></p>""" +
                    """<p begin="1.0" end="2.0"><span begin="1.0" end="2.0">first</span></p>"""
            )
        )!!

        assertEquals(listOf("first", "second"), result.lines.map { it.text })
    }

    @Test
    fun `line without begin falls back to its first word`() {
        val result = TtmlParser.parse(doc("""<p><span begin="4.5" end="5.0">solo</span></p>"""))!!

        assertEquals(4500L, result.lines.single().startMs)
        assertEquals(5000L, result.lines.single().endMs)
    }

    @Test
    fun `line breaks inside a word are flattened to spaces`() {
        val result = TtmlParser.parse(
            doc("""<p begin="1.0" end="2.0"><span begin="1.0" end="2.0">two
words</span></p>""")
        )!!

        assertEquals("two words", result.lines.single().text)
    }

    @Test
    fun `document with no timed lines parses to an empty result`() {
        val result = TtmlParser.parse("""<tt xmlns="http://www.w3.org/ns/ttml"><body/></tt>""")

        assertNotNull(result)
        assertTrue(result!!.lines.isEmpty())
        assertEquals(SyncLevel.NONE, result.level)
    }

    @Test
    fun `malformed xml returns null`() {
        assertNull(TtmlParser.parse("<tt><body>"))
        assertNull(TtmlParser.parse("not xml at all"))
    }

    @Test
    fun `external entities are never resolved`() {
        val result = TtmlParser.parse(
            """<!DOCTYPE tt [<!ENTITY x SYSTEM "file:///etc/hostname">]>""" +
                """<tt><body><div><p begin="1" end="2"><span begin="1" end="2">&x;</span></p></div></body></tt>"""
        )

        assertTrue(result == null || result.lines.isEmpty())
    }

    @Test
    fun `parseTime handles ttml clock formats`() {
        assertEquals(9731L, TtmlParser.parseTime("9.731"))
        assertEquals(233713L, TtmlParser.parseTime("3:53.713"))
        assertEquals(3723500L, TtmlParser.parseTime("1:02:03.5"))
        assertEquals(12500L, TtmlParser.parseTime("12.5s"))
        assertEquals(250L, TtmlParser.parseTime("250ms"))
        assertEquals(0L, TtmlParser.parseTime("0"))
        assertEquals(500L, TtmlParser.parseTime(".5"))
    }

    @Test
    fun `parseTime rejects values it cannot trust`() {
        assertNull(TtmlParser.parseTime(null))
        assertNull(TtmlParser.parseTime(""))
        assertNull(TtmlParser.parseTime("abc"))
        assertNull(TtmlParser.parseTime("-1"))
        assertNull(TtmlParser.parseTime("10f"))
        assertNull(TtmlParser.parseTime("1e3"))
        assertNull(TtmlParser.parseTime("NaN"))
        assertNull(TtmlParser.parseTime("1:2:3:4"))
    }
}
