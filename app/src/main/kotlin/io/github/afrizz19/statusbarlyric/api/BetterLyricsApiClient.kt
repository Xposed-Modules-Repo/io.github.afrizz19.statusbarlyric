package io.github.afrizz19.statusbarlyric.api

import android.util.Log
import androidx.core.net.toUri
import io.github.afrizz19.statusbarlyric.BuildConfig
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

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
 * Framework-only ([HttpURLConnection] and [org.json]) because this runs inside SystemUI.
 * [fetch] blocks — call it off the main thread.
 */
class BetterLyricsApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LyricsProvider {

    override val id: String = ProviderIds.BETTERLYRICS

    override fun fetch(artist: String, title: String, album: String, durationMs: Long): FetchOutcome {
        if (artist.isBlank() || title.isBlank()) return FetchOutcome.Empty

        val builder = baseUrl.trimEnd('/').toUri()
            .buildUpon()
            .appendPath("getLyrics")
            .appendQueryParameter("s", title)
            .appendQueryParameter("a", artist)
        if (album.isNotBlank()) builder.appendQueryParameter("al", album)
        if (durationMs > 0) builder.appendQueryParameter("d", (durationMs / 1000).toString())

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(builder.build().toString()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> parseResponse(readCapped(conn))
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    Log.i(TAG, "betterlyrics 404 (no lyrics) for $artist - $title")
                    FetchOutcome.Empty
                }
                TOO_MANY_REQUESTS -> {
                    Log.w(TAG, "betterlyrics rate limited (retry-after=${conn.getHeaderField("Retry-After")})")
                    FetchOutcome.Failed
                }
                else -> {
                    Log.w(TAG, "betterlyrics $code for $artist - $title")
                    FetchOutcome.Failed
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "betterlyrics fetch failed for $artist - $title", t)
            FetchOutcome.Failed
        } finally {
            conn?.disconnect()
        }
    }

    /** Reads the body, or null if it is larger than [MAX_BODY_BYTES] (a sane song is ~100 KB). */
    private fun readCapped(conn: HttpURLConnection): String? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        conn.inputStream.use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > MAX_BODY_BYTES) return null
                out.write(buffer, 0, n)
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val TAG = "BetterLyricsClient"
        private const val TOO_MANY_REQUESTS = 429
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val READ_TIMEOUT_MS = 5_000
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
        private const val USER_AGENT = "StatusBarLyric16 (+https://github.com/afrizz19/io.github.afrizz19.statusbarlyric)"
        val DEFAULT_BASE_URL: String = BuildConfig.BETTERLYRICS_BASE_URL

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
