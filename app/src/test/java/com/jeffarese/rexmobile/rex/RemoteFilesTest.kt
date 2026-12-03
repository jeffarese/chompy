package com.jeffarese.rexmobile.rex

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import kotlin.concurrent.thread

/** A download's bytes come off a rex.data.bytes.v1 stream, cut at the size asked for. */
class RemoteFilesTest {
    /** A data server that welcomes the HELLO, sends [frames], then closes with 1000. */
    private class FakeDownload(val frames: List<ByteArray>, val hangs: Boolean = false) : OkHttpClient() {
        override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket {
            val socket = object : WebSocket {
                @Volatile var cancelled = false
                override fun request() = request
                override fun queueSize() = 0L
                override fun send(text: String) = false
                override fun send(bytes: ByteString): Boolean {
                    thread {
                        listener.onMessage(this, ByteArray(32).also { it[0] = 0x81.toByte() }.toByteString())
                        for (f in frames) if (!cancelled) listener.onMessage(this, f.toByteString())
                        if (!cancelled && !hangs) listener.onClosing(this, 1000, "")
                    }
                    return true
                }
                override fun close(code: Int, reason: String?) = true
                override fun cancel() { cancelled = true }
            }
            thread {
                listener.onOpen(socket, Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(101).message("").build())
            }
            return socket
        }
    }

    private val ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16))

    private fun receive(frames: List<ByteArray>, max: Int, hangs: Boolean = false) = runBlocking {
        RemoteFiles(FakeDownload(frames, hangs), "http://host:7297", "s", "b").receive(ticket, max, idleMs = 300)
    }

    @Test
    fun aDownloadThatGoesQuietIsAnErrorNotAHang() {
        // A timeout must come out as an error the screen shows, not as a silent cancellation.
        try {
            receive(listOf(byteArrayOf(1)), max = 100, hangs = true)
            fail("expected an error")
        } catch (e: RemoteFileException) {
            assertEquals("The download stopped", e.message)
        }
    }

    @Test
    fun takesEveryFrameUntilTheServerCloses() {
        val (bytes, cut) = receive(listOf(byteArrayOf(1, 2), byteArrayOf(3), ByteArray(0)), max = 100)
        assertArrayEquals(byteArrayOf(1, 2, 3), bytes)
        assertFalse(cut)
    }

    @Test
    fun aFileOfExactlyTheLimitIsWhole() {
        val (bytes, cut) = receive(listOf(byteArrayOf(1, 2), byteArrayOf(3, 4)), max = 4)
        assertEquals(4, bytes.size)
        assertFalse(cut)
    }

    @Test
    fun moreThanTheLimitIsCut() {
        // The limit falls inside a frame.
        val (bytes, cut) = receive(listOf(byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6)), max = 4)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes)
        assertTrue(cut)
        // The limit falls between frames: the next frame says there was more.
        val (exact, cut2) = receive(listOf(byteArrayOf(1, 2), byteArrayOf(3, 4), byteArrayOf(5)), max = 4)
        assertEquals(4, exact.size)
        assertTrue(cut2)
    }
}
