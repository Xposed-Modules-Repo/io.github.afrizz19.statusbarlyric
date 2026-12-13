package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import androidx.core.net.toUri
import io.github.afrizz19.statusbarlyric.BuildConfig
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client for the public lrcmux API, which is the only source here that publishes
 * per-word ("karaoke") timings.
 *
 *   GET {base}/get?artist=…&title=…&level=word&format=json
 *   { "track": {...},
 *     "meta":  { "level": "word"|"line"|"none", "instrumental": bool, "source": {...} },
 *     "lines": [ { "text", "start", "end", "words": [ { "text", "start", "end" } ] } ] }
 *
 * All times are absolute milliseconds from the start of the track.
 *
 * Framework-only: [HttpURLConnection] + [org.json], because this runs inside the
 * SystemUI process. [fetchLyrics] blocks — call it off the main thread.
 */
class LrcMuxApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LyricsProvider {

    override val id: String = ProviderIds.LRCMUX

    override fun fetch(artist: String, title: String, album: String, durationMs: Long): FetchOutcome =
        fetchLyricsOutcome(artist, title, album, durationMs)

    /**
     * @param durationMs track length, 0 if unknown. Both this and [album] are optional but
     *        materially improve which recording the server matches.
     * @return the result, or null on any failure (network, non-200, empty, parse).
     */
    fun fetchLyrics(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
    ): LyricsResult? = (fetchLyricsOutcome(artist, title, album, durationMs) as? FetchOutcome.Found)?.result

    /**
     * Fetches lyrics and preserves whether an absence of lines is definitive ([FetchOutcome.Empty])
     * or caused by a transient error ([FetchOutcome.Failed]).
     */
    fun fetchLyricsOutcome(
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
    ): FetchOutcome {
        if (artist.isBlank() || title.isBlank()) return FetchOutcome.Empty

        val builder = baseUrl.trimEnd('/').toUri()
            .buildUpon()
            .appendPath("get")
            .appendQueryParameter("artist", artist)
            .appendQueryParameter("title", title)
            // Ask for word level but deliberately do NOT send `strict`: when a track has no
            // word data the server downgrades to line level, which is exactly the fallback
            // we want to render.
            .appendQueryParameter("level", "word")
            .appendQueryParameter("format", "json")
        if (album.isNotBlank()) builder.appendQueryParameter("album", album)
        if (durationMs > 0) builder.appendQueryParameter("duration", (durationMs / 1000).toString())

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(builder.build().toString()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                Log.i(TAG, "lrcmux 404 (no lyrics) for $artist - $title")
                return FetchOutcome.Empty
            }
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "lrcmux $code for $artist - $title")
                return FetchOutcome.Failed
            }

            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use(BufferedReader::readText)
            val parsed = parse(body) ?: return FetchOutcome.Failed
            if (parsed.lines.isEmpty()) FetchOutcome.Empty else FetchOutcome.Found(parsed)
        } catch (t: Throwable) {
            Log.w(TAG, "lrcmux fetch failed for $artist - $title", t)
            FetchOutcome.Failed
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val TAG = "LrcMuxApiClient"
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 5_000
        val DEFAULT_BASE_URL: String = BuildConfig.LRCMUX_BASE_URL

        /**
         * Pure body parser, split out so it can be unit-tested without a device.
         *
         * @return null if the body isn't parseable at all. An instrumental track, or one
         *         with `lines: null`, parses fine and simply yields no lines.
         */
        internal fun parse(body: String): LyricsResult? {
            val root = try {
                JSONObject(body)
            } catch (t: Throwable) {
                Log.w(TAG, "lrcmux body is not JSON", t)
                return null
            }

            val meta = root.optJSONObject("meta")
            val level = when (meta?.optNonNullString("level")) {
                "word" -> SyncLevel.WORD
                "line" -> SyncLevel.LINE
                else -> SyncLevel.NONE
            }
            val source = meta?.optJSONObject("source")?.optNonNullString("id")?.takeIf { it.isNotBlank() }

            // `lines` is nullable in the schema, and an instrumental track has nothing to show.
            if (meta?.optBoolean("instrumental") == true) {
                return LyricsResult(emptyList(), level, source)
            }
            val arr = root.optJSONArray("lines") ?: return LyricsResult(emptyList(), level, source)

            val out = ArrayList<SyncedLine>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val words = parseWords(o.optJSONArray("words"))

                // Build the line text from the words when we have them: that makes the
                // "character index into the line == character index across the words"
                // invariant true by construction, which is what the karaoke clip relies on.
                val text = words?.joinToString("") { it.word }
                    ?: o.optNonNullString("text")?.normalizeLineBreaks()
                    ?: continue
                if (text.isBlank()) continue

                val defaultStart = words?.firstOrNull()?.startMs ?: 0L
                val start = if (!o.isNull("start")) o.optLong("start", defaultStart) else defaultStart
                val end = if (!o.isNull("end")) o.optLong("end") else words?.lastOrNull()?.endMs

                out.add(
                    SyncedLine(
                        startMs = start,
                        text = text,
                        endMs = end?.takeIf { it > start },
                        words = words,
                    )
                )
            }
            out.sortBy { it.startMs }
            return LyricsResult(out, level, source)
        }

        /** @return null when the line carries no usable word data (the documented `words: null`). */
        private fun parseWords(arr: org.json.JSONArray?): List<TimedWord>? {
            if (arr == null || arr.length() == 0) return null
            val out = ArrayList<TimedWord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                // Trailing spaces are part of the word text upstream and must be kept —
                // trimming them would break the concatenation invariant above.
                val text = o.optNonNullString("text")?.normalizeLineBreaks() ?: continue
                if (text.isEmpty()) continue
                val start = if (!o.isNull("start")) o.optLong("start") else 0L
                val end = if (!o.isNull("end")) o.optLong("end") else start
                out.add(TimedWord(text, start, end.coerceAtLeast(start)))
            }
            return out.takeIf { it.isNotEmpty() }
        }

        /** Avoids Android's org.json returning the literal `"null"` string for JSON null values. */
        private fun JSONObject.optNonNullString(key: String): String? =
            if (isNull(key)) null else optString(key)

        /** Keeps 1-to-1 character indexing while preventing stray line breaks from fooling single-row fit checks. */
        private fun String.normalizeLineBreaks(): String =
            if (indexOf('\n') >= 0 || indexOf('\r') >= 0) replace('\r', ' ').replace('\n', ' ') else this
    }
}
