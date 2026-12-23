package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import androidx.core.net.toUri
import io.github.afrizz19.statusbarlyric.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import kotlin.math.abs

/**
 * Client for LRCLIB, an open community lyrics database with line and word timings.
 *
 *   GET {base}/api/get?artist_name=…&track_name=…&album_name=…&duration=…   one track, or 404
 *   GET {base}/api/search?artist_name=…&track_name=…                        a list of tracks
 *
 * Each track has `syncedLyrics` (LRC) and, when `hasWordSync`, a `lyricsfile` ([LyricsfileParser]).
 *
 * Anyone can publish there, so a song often has several entries, some of them clips or only
 * line-timed. When `get` has no word timings, `search` looks for a better entry of the same length.
 *
 * Framework-only because it runs inside SystemUI. [fetch] blocks — call it off the main thread.
 */
class LrcLibApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LyricsProvider {

    override val id: String = ProviderIds.LRCLIB

    override fun fetch(artist: String, title: String, album: String, durationMs: Long): FetchOutcome {
        if (artist.isBlank() || title.isBlank()) return FetchOutcome.Empty

        val direct = request("get", artist, title, album, durationMs) { body ->
            outcomeOf(JSONObject(body), durationMs)
        }
        // Without a length there is no telling which of the search results is this recording.
        if (durationMs <= 0 || isWord(direct)) return direct

        val searched = request("search", artist, title) { body ->
            pickBest(JSONArray(body), artist, title, album, durationMs)
        }
        return combine(direct, searched)
    }

    private fun request(
        endpoint: String,
        artist: String,
        title: String,
        album: String = "",
        durationMs: Long = 0L,
        parse: (String) -> FetchOutcome,
    ): FetchOutcome {
        val builder = baseUrl.trimEnd('/').toUri()
            .buildUpon()
            .appendPath("api")
            .appendPath(endpoint)
            .appendQueryParameter("artist_name", artist)
            .appendQueryParameter("track_name", title)
        if (album.isNotBlank()) builder.appendQueryParameter("album_name", album)
        if (durationMs > 0) builder.appendQueryParameter("duration", (durationMs / 1000).toString())

        return try {
            // Size- and time-capped: this runs inside SystemUI, see [BoundedHttp].
            val response = BoundedHttp.get(
                url = builder.build().toString(),
                headers = mapOf("Accept" to "application/json", "User-Agent" to USER_AGENT),
                connectTimeoutMs = CONNECT_TIMEOUT_MS,
                readTimeoutMs = READ_TIMEOUT_MS,
            )
            when (response.code) {
                HttpURLConnection.HTTP_OK -> response.body?.let(parse) ?: FetchOutcome.Failed
                HttpURLConnection.HTTP_NOT_FOUND -> FetchOutcome.Empty
                else -> {
                    Log.w(TAG, "lrclib $endpoint ${response.code} for $artist - $title")
                    FetchOutcome.Failed
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "lrclib $endpoint failed for $artist - $title", t)
            FetchOutcome.Failed
        }
    }

    companion object {
        private const val TAG = "LrcLibApiClient"
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 5_000
        private const val USER_AGENT = "StatusBarLyric16 (+https://github.com/afrizz19/io.github.afrizz19.statusbarlyric)"
        val DEFAULT_BASE_URL: String = BuildConfig.LRCLIB_BASE_URL

        /** LRCLIB rounds lengths to whole seconds, and players disagree by about one more. */
        private const val MAX_DURATION_DIFF_MS = 3_000.0

        private val LRC_TAG = Regex("\\[(\\d+):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        private val NOT_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")

        private fun isWord(outcome: FetchOutcome): Boolean =
            outcome is FetchOutcome.Found && outcome.result.level == SyncLevel.WORD

        internal fun combine(direct: FetchOutcome, searched: FetchOutcome): FetchOutcome = when {
            isWord(searched) -> searched
            direct is FetchOutcome.Found -> direct
            searched is FetchOutcome.Found -> searched
            direct == FetchOutcome.Failed || searched == FetchOutcome.Failed -> FetchOutcome.Failed
            else -> FetchOutcome.Empty
        }

        /** The entry for this recording, preferring word timings, then the album, then the length. */
        internal fun pickBest(
            entries: JSONArray,
            artist: String,
            title: String,
            album: String,
            durationMs: Long,
        ): FetchOutcome {
            val wantedTitle = normalize(title)
            val wantedArtist = normalize(artist)
            val wantedAlbum = normalize(album)
            return (0 until entries.length())
                .mapNotNull { entries.optJSONObject(it) }
                .filter { normalize(it.text("trackName")) == wantedTitle }
                .filter { sameArtist(normalize(it.text("artistName")), wantedArtist) }
                .sortedWith(
                    compareByDescending<JSONObject> { it.optBoolean("hasWordSync") }
                        .thenByDescending { normalize(it.text("albumName")) == wantedAlbum }
                        .thenBy { abs(it.optDouble("duration", 0.0) * 1000 - durationMs) }
                )
                .map { outcomeOf(it, durationMs) }
                .firstOrNull { it is FetchOutcome.Found }
                ?: FetchOutcome.Empty
        }

        /** Pure entry parser, split out so it can be unit-tested without a device. */
        internal fun outcomeOf(entry: JSONObject, durationMs: Long): FetchOutcome {
            val entryMs = entry.optDouble("duration", Double.NaN) * 1000
            if (durationMs > 0 && !(abs(entryMs - durationMs) <= MAX_DURATION_DIFF_MS)) return FetchOutcome.Empty
            if (entry.optBoolean("instrumental")) return FetchOutcome.Empty

            if (entry.optBoolean("hasWordSync")) {
                val lines = LyricsfileParser.parse(entry.text("lyricsfile"))
                if (lines != null && lines.any { it.words != null }) {
                    return FetchOutcome.Found(LyricsResult(lines, SyncLevel.WORD))
                }
            }
            val lines = parseLrc(entry.text("syncedLyrics"))
            return if (lines.isEmpty()) FetchOutcome.Empty else FetchOutcome.Found(LyricsResult(lines, SyncLevel.LINE))
        }

        /** Lines of an LRC text. An empty line is not returned: it marks the end of the one before. */
        internal fun parseLrc(lrc: String): List<SyncedLine> {
            val timed = lrc.lineSequence().flatMap { row ->
                val tags = LRC_TAG.findAll(row).toList()
                val text = row.replace(LRC_TAG, "").trim()
                tags.map { tag ->
                    val (minutes, seconds, fraction) = tag.destructured
                    val ms = minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
                    ms to text
                }
            }.sortedBy { it.first }.toList()

            return timed.mapIndexedNotNull { i, (start, text) ->
                if (text.isEmpty()) return@mapIndexedNotNull null
                val next = timed.getOrNull(i + 1)
                SyncedLine(start, text, endMs = next?.takeIf { it.second.isEmpty() && it.first > start }?.first)
            }
        }

        /** Players may list every artist of a song where LRCLIB has one, or the other way round. */
        private fun sameArtist(a: String, b: String): Boolean =
            a.isNotEmpty() && b.isNotEmpty() && (" $a ".contains(" $b ") || " $b ".contains(" $a "))

        private fun normalize(text: String): String = text.lowercase().replace(NOT_ALPHANUMERIC, " ").trim()

        /** Avoids Android's org.json returning the literal `"null"` string for JSON null values. */
        private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key)
    }
}
