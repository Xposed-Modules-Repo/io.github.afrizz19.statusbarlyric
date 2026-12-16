package io.github.afrizz19.statusbarlyric.api

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BoundedHttpTest {

    // ---- readBody: pure, with a fake clock ----

    @Test
    fun `body exactly at the cap is accepted`() {
        val bytes = ByteArray(1000) { 'a'.code.toByte() }

        val body = BoundedHttp.readBody(ByteArrayInputStream(bytes), maxBytes = 1000, deadlineNs = Long.MAX_VALUE)

        assertEquals(1000, body.length)
    }

    @Test(expected = BoundedHttp.LimitExceeded::class)
    fun `body one byte over the cap is rejected`() {
        BoundedHttp.readBody(ByteArrayInputStream(ByteArray(1001)), maxBytes = 1000, deadlineNs = Long.MAX_VALUE)
    }

    @Test
    fun `an endless body stops at the cap instead of filling the heap`() {
        var served = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 'x'.code
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill('x'.code.toByte(), off, off + len)
                served += len
                return len
            }
        }

        try {
            BoundedHttp.readBody(endless, maxBytes = 64 * 1024, deadlineNs = Long.MAX_VALUE)
            fail("expected LimitExceeded")
        } catch (_: BoundedHttp.LimitExceeded) {
        }
        assertTrue("read far past the cap: $served bytes", served <= 64 * 1024 + 8 * 1024)
    }

    @Test
    fun `data still arriving after the deadline is rejected`() {
        var now = 0L
        val chunks = object : InputStream() {
            override fun read(): Int = 'x'.code
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                now += 600L // each chunk takes 600 "ns" on the fake clock
                b[off] = 'x'.code.toByte()
                return 1
            }
        }

        try {
            BoundedHttp.readBody(chunks, maxBytes = 1024, deadlineNs = 1_000L, nanoTime = { now })
            fail("expected LimitExceeded")
        } catch (e: BoundedHttp.LimitExceeded) {
            assertTrue(e.message!!.contains("deadline"))
        }
    }

    @Test
    fun `multi-byte UTF-8 split across reads decodes intact`() {
        val text = "日本語の歌詞 — ü ö"
        val bytes = text.toByteArray(Charsets.UTF_8)
        val oneByteAtATime = object : InputStream() {
            var i = 0
            override fun read(): Int = if (i < bytes.size) bytes[i++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val c = read()
                if (c < 0) return -1
                b[off] = c.toByte()
                return 1
            }
        }

        assertEquals(text, BoundedHttp.readBody(oneByteAtATime, maxBytes = 1024, deadlineNs = Long.MAX_VALUE))
    }

    // ---- get: against a local server ----

    /**
     * A minimal HTTP/1.1 server on a raw [ServerSocket] (the JDK's `com.sun.net.httpserver`
     * is not on the Android unit-test classpath). One thread per connection, routed by path.
     */
    private lateinit var server: ServerSocket
    private val release = CountDownLatch(1)
    private val routes = mapOf<String, (OutputStream) -> Unit>(
        "/ok" to { out -> respond(out, "200 OK", "{\"lines\":[]}") },
        "/missing" to { out -> respond(out, "404 Not Found", "nope", extraHeaders = "Retry-After: 7\r\n") },
        "/huge" to { out ->
            // Streams until the client hangs up.
            out.write(chunkedHeaders())
            val chunk = ByteArray(16 * 1024) { 'x'.code.toByte() }
            while (true) writeChunk(out, chunk)
        },
        "/drip" to { out ->
            // One byte every 100 ms: never trips a 1 s per-read timeout.
            out.write(chunkedHeaders())
            while (!release.await(100, TimeUnit.MILLISECONDS)) writeChunk(out, byteArrayOf('x'.code.toByte()))
        },
        "/stall" to { _ ->
            // Accepts the request and never answers.
            release.await(30, TimeUnit.SECONDS)
        },
    )

    @Before
    fun startServer() {
        server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        daemon {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                daemon { serve(socket) }
            }
        }
    }

    @After
    fun stopServer() {
        release.countDown()
        server.close()
    }

    private fun daemon(body: () -> Unit) = Thread(body).apply { isDaemon = true }.start()

    private fun serve(socket: Socket) {
        socket.use {
            try {
                val input = socket.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) {
                    val c = input.read()
                    if (c < 0) return
                    head.append(c.toChar())
                }
                val path = head.lineSequence().first().split(' ')[1]
                val out = socket.getOutputStream()
                routes[path]?.invoke(out) ?: respond(out, "500 Internal Server Error", "no route")
            } catch (_: IOException) {
                // Client hung up, which is what most of these tests make it do.
            }
        }
    }

    private fun respond(out: OutputStream, status: String, body: String, extraHeaders: String = "") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        out.write(
            ("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n$extraHeaders\r\n").toByteArray(Charsets.US_ASCII),
        )
        out.write(bytes)
        out.flush()
    }

    private fun chunkedHeaders(): ByteArray =
        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)

    private fun writeChunk(out: OutputStream, data: ByteArray) {
        out.write("${Integer.toHexString(data.size)}\r\n".toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write("\r\n".toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun url(path: String) = "http://127.0.0.1:${server.localPort}$path"

    private fun get(
        path: String,
        readTimeoutMs: Int = 1_000,
        totalTimeoutMs: Long = BoundedHttp.DEFAULT_TOTAL_TIMEOUT_MS,
        maxBytes: Int = BoundedHttp.DEFAULT_MAX_BODY_BYTES,
    ) = BoundedHttp.get(
        url = url(path),
        headers = mapOf("Accept" to "application/json"),
        connectTimeoutMs = 1_000,
        readTimeoutMs = readTimeoutMs,
        totalTimeoutMs = totalTimeoutMs,
        maxBytes = maxBytes,
    )

    private fun assertLimitExceeded(withinMs: Long, block: () -> Unit) {
        val start = System.nanoTime()
        try {
            block()
            fail("expected LimitExceeded")
        } catch (_: BoundedHttp.LimitExceeded) {
        }
        val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        assertTrue("expected to give up within ${withinMs}ms, took ${tookMs}ms", tookMs < withinMs)
    }

    @Test
    fun `normal response is returned`() {
        val response = get("/ok")

        assertEquals(200, response.code)
        assertEquals("{\"lines\":[]}", response.body)
    }

    @Test
    fun `non-200 response carries no body but keeps Retry-After`() {
        val response = get("/missing")

        assertEquals(404, response.code)
        assertNull(response.body)
        assertEquals("7", response.retryAfter)
    }

    @Test
    fun `endless body is cut off at the size cap`() {
        assertLimitExceeded(withinMs = 5_000) { get("/huge", maxBytes = 256 * 1024) }
    }

    @Test
    fun `slow drip body is cut off at the overall deadline`() {
        // Each read succeeds well inside the 1 s read timeout, so only the overall deadline stops it.
        assertLimitExceeded(withinMs = 1_500) { get("/drip", readTimeoutMs = 1_000, totalTimeoutMs = 400) }
    }

    @Test
    fun `server that never answers is cut off at the overall deadline, not the read timeout`() {
        // The read timeout alone would wait 10 s; the watchdog must disconnect at 300 ms.
        assertLimitExceeded(withinMs = 3_000) { get("/stall", readTimeoutMs = 10_000, totalTimeoutMs = 300) }
    }
}
