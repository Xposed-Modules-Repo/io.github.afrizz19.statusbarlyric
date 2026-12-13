package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory
import kotlin.math.roundToLong

/**
 * Parser for the TTML lyrics that BetterLyrics serves (Apple-style, one `<p>` per line and
 * one `<span begin end>` per word or syllable).
 *
 * Uses SAX from the platform instead of `XmlPullParser` so the same code runs on a device
 * (inside SystemUI) and in plain JVM unit tests.
 *
 * Spans that carry a translation, a romanisation or background vocals are skipped, so only
 * the main line ends up on the status bar.
 */
object TtmlParser {
    private const val TAG = "TtmlParser"

    private val SKIPPED_ROLES = setOf("x-translation", "x-roman", "x-bg")

    private val HARDENING_FEATURES = listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
    )

    /**
     * @return null if [ttml] is not parseable XML. A well-formed document with no timed
     *         lines parses fine and yields an empty result.
     */
    fun parse(ttml: String): LyricsResult? {
        val handler = LineCollector()
        try {
            newParser().parse(InputSource(StringReader(ttml)), handler)
        } catch (t: Throwable) {
            Log.w(TAG, "TTML is not parseable", t)
            return null
        }

        val lines = handler.lines.sortedBy { it.startMs }
        val level = when {
            lines.any { it.words != null } -> SyncLevel.WORD
            lines.isNotEmpty() -> SyncLevel.LINE
            else -> SyncLevel.NONE
        }
        return LyricsResult(lines, level)
    }

    /**
     * TTML clock values, in milliseconds: `9.731`, `12.5s`, `250ms`, `3:53.713` and
     * `1:02:03.5`. Frame-based values are not supported and return null, as does anything
     * negative or non-numeric.
     */
    internal fun parseTime(raw: String?): Long? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null

        val millis: Double = when {
            s.endsWith("ms") -> number(s.dropLast(2)) ?: return null
            s.endsWith("s") -> (number(s.dropLast(1)) ?: return null) * 1000.0
            s.contains(':') -> {
                val parts = s.split(':')
                if (parts.size !in 2..3) return null
                var seconds = 0.0
                for (part in parts) seconds = seconds * 60.0 + (number(part) ?: return null)
                seconds * 1000.0
            }
            else -> (number(s) ?: return null) * 1000.0
        }
        return millis.roundToLong()
    }

    private val NUMBER = Regex("\\d+(\\.\\d+)?|\\.\\d+")

    /** Plain decimal only: `toDouble()` would also accept `10f`, `1e3` and `NaN`. */
    private fun number(text: String): Double? =
        if (NUMBER.matches(text)) text.toDouble() else null

    private fun newParser(): SAXParser {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        // Not every platform parser knows every feature; an unknown one is simply skipped.
        for ((feature, value) in HARDENING_FEATURES) {
            runCatching { factory.setFeature(feature, value) }
        }
        return factory.newSAXParser()
    }

    private enum class SpanKind { WORD, SKIPPED, PLAIN }

    private class LineCollector : DefaultHandler() {
        val lines = ArrayList<SyncedLine>()

        private var inLine = false
        private var lineBegin: Long? = null
        private var lineEnd: Long? = null
        private val words = ArrayList<TimedWord>()

        /** Text inside the line but outside any word span: spacing between words, or a whole untimed line. */
        private val gap = StringBuilder()
        private val spans = ArrayDeque<SpanKind>()
        private var skipDepth = 0

        private var inWord = false
        private var wordBegin = 0L
        private var wordEnd = 0L
        private val wordText = StringBuilder()

        /** Never fetch anything a document points at. */
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            InputSource(StringReader(""))

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            when (qName.substringAfter(':')) {
                "p" -> {
                    inLine = true
                    lineBegin = parseTime(attrs.getValue("begin"))
                    lineEnd = parseTime(attrs.getValue("end"))
                    words.clear()
                    gap.setLength(0)
                    spans.clear()
                    skipDepth = 0
                    inWord = false
                }
                "span" -> if (inLine) startSpan(attrs)
            }
        }

        private fun startSpan(attrs: Attributes) {
            if (skipDepth > 0 || attrs.getValue("ttm:role") in SKIPPED_ROLES) {
                spans.addLast(SpanKind.SKIPPED)
                skipDepth++
                return
            }
            val begin = parseTime(attrs.getValue("begin"))
            if (begin == null || inWord) {
                spans.addLast(SpanKind.PLAIN)
                return
            }
            // Spacing that sat between two word spans belongs to the word before it.
            if (words.isNotEmpty() && gap.isNotEmpty() && gap.isBlank()) appendSpaceToLastWord()
            gap.setLength(0)

            inWord = true
            wordBegin = begin
            wordEnd = parseTime(attrs.getValue("end")) ?: begin
            wordText.setLength(0)
            spans.addLast(SpanKind.WORD)
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (!inLine || skipDepth > 0) return
            if (inWord) wordText.append(ch, start, length) else gap.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName.substringAfter(':')) {
                "span" -> if (inLine) endSpan()
                "p" -> if (inLine) endLine()
            }
        }

        private fun endSpan() {
            when (spans.removeLastOrNull()) {
                SpanKind.SKIPPED -> skipDepth--
                SpanKind.WORD -> {
                    inWord = false
                    val text = wordText.toString().flattenLineBreaks()
                    when {
                        text.isBlank() -> if (words.isNotEmpty()) appendSpaceToLastWord()
                        else -> words.add(TimedWord(text, wordBegin, wordEnd.coerceAtLeast(wordBegin)))
                    }
                }
                SpanKind.PLAIN, null -> Unit
            }
        }

        private fun endLine() {
            inLine = false
            if (words.isNotEmpty()) {
                // No stray spacing at either end, so the line text equals the joined words.
                words[0] = words[0].copy(word = words[0].word.trimStart())
                val last = words.lastIndex
                words[last] = words[last].copy(word = words[last].word.trimEnd())
                val kept = words.filter { it.word.isNotEmpty() }
                if (kept.isEmpty()) return

                val start = lineBegin ?: kept.first().startMs
                val end = lineEnd ?: kept.last().endMs
                lines.add(
                    SyncedLine(
                        startMs = start,
                        text = kept.joinToString("") { it.word },
                        endMs = end.takeIf { it > start },
                        words = kept.toList(),
                    )
                )
                return
            }

            // An untimed-words line (line-level TTML): the text is whatever sat in the <p>.
            val text = gap.toString().flattenLineBreaks().trim().replace(Regex("\\s+"), " ")
            val start = lineBegin
            if (text.isEmpty() || start == null) return
            lines.add(SyncedLine(startMs = start, text = text, endMs = lineEnd?.takeIf { it > start }))
        }

        private fun appendSpaceToLastWord() {
            val last = words.lastIndex
            if (!words[last].word.endsWith(' ')) words[last] = words[last].copy(word = words[last].word + " ")
        }

        private fun String.flattenLineBreaks(): String =
            if (indexOf('\n') >= 0 || indexOf('\r') >= 0) replace('\r', ' ').replace('\n', ' ') else this
    }
}
