package io.github.afrizz19.statusbarlyric.api

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HTTP GET with hard limits, shared by the lyrics providers.
 *
 * The providers run inside SystemUI, so a lyrics server must not be able to hurt it. A
 * server that answers with a huge (or endless) body could exhaust SystemUI's heap, and one
 * that drips its answer out a byte at a time could hold a fetch thread forever: the
 * per-read `readTimeout` only limits the gap between two reads, never the whole request.
 *
 * - The body is capped at `maxBytes`. Past it the request fails with [LimitExceeded].
 * - The whole request (connect, headers and body) is capped at `totalTimeoutMs`. A watchdog
 *   disconnects the connection at the deadline, which fails a read that is blocked in the
 *   socket. The body loop also checks the deadline between reads.
 *
 * Framework-only ([HttpURLConnection]) because this runs inside SystemUI. Blocks: call it
 * off the main thread.
 */
internal object BoundedHttp {
    /** A real song is ~100 KB of TTML or JSON. */
    const val DEFAULT_MAX_BODY_BYTES = 2 * 1024 * 1024

    /** Covers connect + headers + body. Well above a normal answer, which takes ~1 s. */
    const val DEFAULT_TOTAL_TIMEOUT_MS = 10_000L

    /** The response went past its size cap or its overall deadline. */
    class LimitExceeded(message: String, cause: Throwable? = null) : IOException(message, cause)

    data class Response(
        val code: Int,
        /** The body, read only for HTTP 200. */
        val body: String?,
        val retryAfter: String? = null,
    )

    private val WATCHDOG = ScheduledThreadPoolExecutor(1) { r ->
        Thread(r, "lyric-http-watchdog").apply { isDaemon = true }
    }.apply {
        // A finished request cancels its watchdog task, so don't keep the dead task queued.
        removeOnCancelPolicy = true
        setKeepAliveTime(30L, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    /**
     * @throws LimitExceeded if the body is larger than [maxBytes] or the request is not
     *         complete within [totalTimeoutMs].
     * @throws IOException on any other network failure.
     */
    fun get(
        url: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        totalTimeoutMs: Long = DEFAULT_TOTAL_TIMEOUT_MS,
        maxBytes: Int = DEFAULT_MAX_BODY_BYTES,
    ): Response {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        for ((name, value) in headers) conn.setRequestProperty(name, value)

        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(totalTimeoutMs)
        val timedOut = AtomicBoolean(false)
        val watchdog = WATCHDOG.schedule(
            {
                timedOut.set(true)
                conn.disconnect()
            },
            totalTimeoutMs,
            TimeUnit.MILLISECONDS,
        )
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                return Response(code, body = null, retryAfter = conn.getHeaderField("Retry-After"))
            }
            val body = conn.inputStream.use { readBody(it, maxBytes, deadlineNs) }
            return Response(code, body)
        } catch (e: LimitExceeded) {
            throw e
        } catch (e: Exception) {
            // Whatever a read cut off by the watchdog threw, report it as the deadline.
            if (timedOut.get()) throw LimitExceeded("no complete response within $totalTimeoutMs ms", e)
            throw e
        } finally {
            watchdog.cancel(false)
            conn.disconnect()
        }
    }

    /**
     * Reads [input] as UTF-8.
     *
     * @throws LimitExceeded once more than [maxBytes] arrive, or when data is still arriving
     *         after [deadlineNs] (a [System.nanoTime] value).
     */
    internal fun readBody(
        input: InputStream,
        maxBytes: Int,
        deadlineNs: Long,
        nanoTime: () -> Long = System::nanoTime,
    ): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > maxBytes) {
                throw LimitExceeded("response body is larger than $maxBytes bytes")
            }
            out.write(buffer, 0, n)
            if (nanoTime() - deadlineNs >= 0) {
                throw LimitExceeded("response body still arriving after the deadline")
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
