package io.github.afrizz19.statusbarlyric.api

/**
 * Parser for LRCLIB's "lyricsfile", a YAML document with word timings:
 *
 *   lines:
 *   - text: Take a look
 *     start_ms: 12180
 *     end_ms: 14740
 *     words:
 *     - text: 'Take '
 *       start_ms: 12180
 *
 * Reads only the block-style subset LRCLIB uses, because this runs inside SystemUI and a full
 * YAML library is not worth loading there. Anything it does not understand yields null, and
 * the caller falls back to the plain LRC text.
 */
internal object LyricsfileParser {

    private val KEY_ROW = Regex("^( *)(- +)?([a-z_]+):(?: +(.*))?$")
    private val SPACES = Regex("\\s+")

    private class Word(var text: String? = null, var startMs: Long? = null, var endMs: Long? = null)

    private class Line(
        var text: String? = null,
        var startMs: Long? = null,
        var endMs: Long? = null,
        val words: MutableList<Word> = mutableListOf(),
    )

    fun parse(yaml: String): List<SyncedLine>? {
        val raw = readLines(yaml) ?: return null
        val out = ArrayList<SyncedLine>(raw.size)
        for ((i, line) in raw.withIndex()) {
            val start = line.startMs ?: line.words.firstOrNull()?.startMs ?: return null
            val end = line.endMs ?: raw.getOrNull(i + 1)?.startMs
            val words = resolveWords(line, end)
            val text = words?.joinToString("") { it.word } ?: line.text ?: return null
            if (text.isBlank()) continue
            out.add(SyncedLine(start, text, line.endMs?.takeIf { it > start }, words))
        }
        out.sortBy { it.startMs }
        return out
    }

    private fun readLines(yaml: String): List<Line>? {
        val rows = yaml.lineSequence().map { it.trimEnd('\r') }.dropWhile { it.trimEnd() != "lines:" }.drop(1)
        val lines = mutableListOf<Line>()
        var itemIndent = -1
        var word: Word? = null
        var lastKeyWasText = false

        for (row in rows) {
            if (row.isBlank()) continue
            val match = KEY_ROW.find(row)
            if (match == null) {
                // The rest of a value wrapped over several rows. A line's text can be rebuilt
                // from its words; a word's own text can't.
                if (!lastKeyWasText || lines.isEmpty() || word != null) return null
                lines.last().text = null
                continue
            }
            val (spaces, dash, key, value) = match.destructured
            if (spaces.isEmpty() && dash.isEmpty()) break // Next top-level key.
            if (dash.isNotEmpty() && itemIndent < 0) itemIndent = spaces.length
            if (itemIndent < 0) return null

            if (dash.isNotEmpty()) {
                if (spaces.length == itemIndent) {
                    lines.add(Line())
                    word = null
                } else {
                    word = Word().also { lines.last().words.add(it) }
                }
            } else if (spaces.length <= itemIndent + 2) {
                word = null
            }

            val line = lines.last()
            val current = word
            lastKeyWasText = key == "text"
            when (key) {
                "text" -> {
                    val text = scalar(value)
                    if (current != null) current.text = text ?: return null else line.text = text
                }
                "start_ms" -> value.trim().toLongOrNull().let { if (current != null) current.startMs = it else line.startMs = it }
                "end_ms" -> value.trim().toLongOrNull().let { if (current != null) current.endMs = it else line.endMs = it }
            }
        }
        return lines.takeIf { it.isNotEmpty() }
    }

    /**
     * Word timings whose texts concatenate to the line, as [SyncedLine.words] requires, or null
     * when the line has none or they don't add up to its text. LRCLIB usually omits a word's
     * end, so it lasts until the next word, and the last one until [lineEnd].
     */
    private fun resolveWords(line: Line, lineEnd: Long?): List<TimedWord>? {
        if (line.words.isEmpty()) return null
        var texts = line.words.map { (it.text ?: return null).replace('\n', ' ').replace('\r', ' ') }
        val expected = line.text?.let(::squash)
        if (expected != null && squash(texts.joinToString("")) != expected) {
            if (squash(texts.joinToString(" ")) != expected) return null
            texts = texts.mapIndexed { i, t -> if (i < texts.lastIndex) "${t.trim()} " else t.trim() }
        }
        return line.words.mapIndexed { i, word ->
            val start = word.startMs ?: return null
            val end = word.endMs ?: line.words.getOrNull(i + 1)?.startMs ?: lineEnd ?: start
            TimedWord(texts[i], start, end.coerceAtLeast(start))
        }
    }

    private fun squash(text: String): String = text.replace(SPACES, " ").trim()

    /** @return null for a value this parser does not support, such as one spanning several rows. */
    private fun scalar(raw: String): String? {
        val value = raw.trim()
        return when (value.firstOrNull()) {
            null, '|', '>', '&', '*', '!' -> null
            '\'' -> singleQuoted(value)
            '"' -> doubleQuoted(value)
            else -> value.substringBefore(" #").trimEnd()
        }
    }

    private fun singleQuoted(value: String): String? {
        val out = StringBuilder()
        var i = 1
        while (i < value.length) {
            if (value[i] == '\'') {
                if (value.getOrNull(i + 1) != '\'') return out.toString().takeIf { isEnd(value, i + 1) }
                i++
            }
            out.append(value[i++])
        }
        return null
    }

    private fun doubleQuoted(value: String): String? {
        val out = StringBuilder()
        var i = 1
        while (i < value.length) {
            val c = value[i++]
            if (c == '"') return out.toString().takeIf { isEnd(value, i) }
            if (c != '\\') {
                out.append(c)
                continue
            }
            val hexLength = when (val escaped = value.getOrNull(i++) ?: return null) {
                '"', '\\', '/', ' ' -> { out.append(escaped); 0 }
                'n', 'r', 't' -> { out.append(' '); 0 }
                '_' -> { out.append('\u00A0'); 0 }
                'x' -> 2
                'u' -> 4
                'U' -> 8
                else -> return null
            }
            if (hexLength > 0) {
                if (i + hexLength > value.length) return null
                val code = value.substring(i, i + hexLength).toIntOrNull(16) ?: return null
                if (!Character.isValidCodePoint(code)) return null
                out.appendCodePoint(code)
                i += hexLength
            }
        }
        return null
    }

    private fun isEnd(value: String, from: Int): Boolean =
        value.substring(from).trim().let { it.isEmpty() || it.startsWith("#") }
}
