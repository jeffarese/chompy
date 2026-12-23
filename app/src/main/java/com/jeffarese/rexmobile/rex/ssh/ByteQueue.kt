package com.jeffarese.rexmobile.rex.ssh

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException

/**
 * Bytes from the SSH connection's one reading thread to the thread reading a socket. A terminal that
 * falls behind may hold [limit] bytes before that thread waits for it, and every other terminal with it.
 */
internal class ByteQueue(private val limit: Int = 4 * 1024 * 1024) {
    private val lock = Object()
    private val chunks = ArrayDeque<ByteArray>()
    /** How much of the first chunk has been read. */
    private var taken = 0
    private var held = 0
    /** Nothing more comes in; what is here can still be read. */
    private var ended = false
    /** The reader is done. */
    private var closed = false

    /** As a socket's SO_TIMEOUT: 0 waits for ever. */
    @Volatile var timeoutMs = 0

    val sink = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int): Unit = synchronized(lock) {
            while (held >= limit && !closed && !ended) lock.wait()
            if (closed || ended) throw IOException("closed")
            if (len == 0) return
            chunks.addLast(b.copyOfRange(off, off + len))
            held += len
            lock.notifyAll()
        }
        override fun close() = synchronized(lock) {
            ended = true
            lock.notifyAll()
        }
    }

    val source = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
            if (len == 0) return 0
            val timeout = timeoutMs
            val until = System.nanoTime() + timeout * 1_000_000L
            while (chunks.isEmpty()) {
                if (closed) throw IOException("Socket closed")
                if (ended) return -1
                if (timeout == 0) lock.wait()
                else {
                    val left = (until - System.nanoTime()) / 1_000_000
                    if (left <= 0) throw SocketTimeoutException("Read timed out")
                    lock.wait(left)
                }
            }
            val first = chunks.first()
            val n = minOf(len, first.size - taken)
            System.arraycopy(first, taken, b, off, n)
            taken += n
            held -= n
            if (taken == first.size) {
                chunks.removeFirst()
                taken = 0
            }
            lock.notifyAll()
            n
        }

        override fun available(): Int = synchronized(lock) { held }
        override fun close() = this@ByteQueue.close()
    }

    fun close() = synchronized(lock) {
        closed = true
        chunks.clear()
        held = 0
        taken = 0
        lock.notifyAll()
    }
}
