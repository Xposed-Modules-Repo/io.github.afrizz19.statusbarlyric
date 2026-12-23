package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import androidx.core.net.toUri
import io.github.afrizz19.statusbarlyric.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection

/**
 * Client for the public BetterLyrics API.
 *
 *   GET {base}/getLyrics?s=<song>&a=<artist>[&al=<album>][&d=<seconds>]
 *   200 { "ttml": "<tt ...>...</tt>" }   word-timed TTML, see [TtmlParser]
 *
 * It is rate limited per IP: over the limit the server answers `429` with `Retry-After`.
 * That is reported as [FetchOutcome.Failed] (never cached as "no lyrics"), so the
 * controller's retry cooldown applies.
 *
 * Framework-only ([HttpURLConnection] through [BoundedHttp], and [org.json]) because this
 * runs inside SystemUI. [BoundedHttp] also caps the response size and the request's total time.
 * [fetch] blocks — call it off the main thread.
 */
class BetterLyricsApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LyricsProvider {

    override val id: String = ProviderIds.BETTERLYRICS

    override fun fetch(artist: String, title: String, album: String, durationMs: Long): FetchOutcome {
        if (artist.isBlank() || title.isBlank()) return FetchOutcome.Empty
        return fetchWithAlbumFallback(album) { queryAlbum ->
            fetchOnce(artist, title, queryAlbum, durationMs)
        }
    }

    private fun fetchOnce(artist: String, title: String, album: String, durationMs: Long): AttemptResult {
        val builder = baseUrl.trimEnd('/').toUri()
            .buildUpon()
            .appendPath("getLyrics")
            .appendQueryParameter("s", title)
            .appendQueryParameter("a", artist)
        if (album.isNotBlank()) builder.appendQueryParameter("al", album)
        if (durationMs > 0) builder.appendQueryParameter("d", (durationMs / 1000).toString())

        return try {
            // Size- and time-capped: this runs inside SystemUI, see [BoundedHttp].
            val response = BoundedHttp.get(
                url = builder.build().toString(),
                headers = mapOf(
                    "Accept" to "application/json",
                    "User-Agent" to USER_AGENT,
                ),
                connectTimeoutMs = CONNECT_TIMEOUT_MS,
                readTimeoutMs = READ_TIMEOUT_MS,
            )

            if (response.code != HttpURLConnection.HTTP_OK) {
                Log.i(TAG, "betterlyrics ${response.code} for $artist - $title (retry-after=${response.retryAfter})")
            }
            resultOf(response.code, response.body)
        } catch (t: Throwable) {
            Log.w(TAG, "betterlyrics fetch failed for $artist - $title", t)
            AttemptResult(FetchOutcome.Failed)
        }
    }

    internal data class AttemptResult(
        val outcome: FetchOutcome,
        val rateLimited: Boolean = false,
    )

    companion object {
        private const val TAG = "BetterLyricsClient"
        private const val TOO_MANY_REQUESTS = 429
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 5_000
        private const val USER_AGENT = "StatusBarLyric16 (+https://github.com/afrizz19/io.github.afrizz19.statusbarlyric)"
        val DEFAULT_BASE_URL: String = BuildConfig.BETTERLYRICS_BASE_URL

        /**
         * BetterLyrics caches `(s, a, al, d)` separately from `(s, a, d)`: some tracks are only
         * cached without `al`, or have word-level TTML cached without `al` while the `al` entry
         * only has line-level TTML. When an album was supplied and the first query did not yield
         * word-level lyrics (and was not rate-limited), retry once without `al`.
         */
        internal fun fetchWithAlbumFallback(
            album: String,
            attempt: (queryAlbum: String) -> AttemptResult,
        ): FetchOutcome {
            val first = attempt(album)
            if (album.isBlank() || first.rateLimited) return first.outcome

            val firstOutcome = first.outcome
            if (firstOutcome is FetchOutcome.Found && hasWordTimings(firstOutcome.result)) {
                return firstOutcome
            }

            val fallback = attempt("").outcome
            return when {
                fallback is FetchOutcome.Found && firstOutcome !is FetchOutcome.Found -> fallback
                fallback is FetchOutcome.Found && hasWordTimings(fallback.result) -> fallback
                firstOutcome is FetchOutcome.Found -> firstOutcome
                firstOutcome == FetchOutcome.Failed || fallback == FetchOutcome.Failed -> FetchOutcome.Failed
                else -> FetchOutcome.Empty
            }
        }

        private fun hasWordTimings(result: LyricsResult): Boolean =
            result.level == SyncLevel.WORD && result.lines.any { it.words != null }

        /** What a response means, split out so it can be unit-tested without a device. */
        internal fun resultOf(code: Int, body: String?): AttemptResult = when (code) {
            HttpURLConnection.HTTP_OK -> AttemptResult(parseResponse(body))
            // 401 = not cached: only a keyed request could make the server look the song up, so
            // for this client it is as definitive as a 404.
            HttpURLConnection.HTTP_NOT_FOUND,
            HttpURLConnection.HTTP_UNAUTHORIZED -> AttemptResult(FetchOutcome.Empty)
            TOO_MANY_REQUESTS -> AttemptResult(FetchOutcome.Failed, rateLimited = true)
            else -> AttemptResult(FetchOutcome.Failed)
        }

        /**
         * Pure body handler, split out so it can be unit-tested without a device. Accepts the
         * documented `{ "ttml": "..." }` wrapper and, defensively, a bare TTML document.
         */
        internal fun parseResponse(body: String?): FetchOutcome {
            if (body == null) return FetchOutcome.Failed
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return FetchOutcome.Empty

            val ttml = if (trimmed.startsWith("<")) {
                trimmed
            } else {
                val root = try {
                    JSONObject(trimmed)
                } catch (t: Throwable) {
                    Log.w(TAG, "betterlyrics body is neither JSON nor TTML", t)
                    return FetchOutcome.Failed
                }
                if (root.isNull("ttml")) return FetchOutcome.Empty
                root.optString("ttml")
            }
            if (ttml.isBlank()) return FetchOutcome.Empty

            val parsed = TtmlParser.parse(ttml) ?: return FetchOutcome.Failed
            return if (parsed.lines.isEmpty()) FetchOutcome.Empty else FetchOutcome.Found(parsed)
        }
    }
}
