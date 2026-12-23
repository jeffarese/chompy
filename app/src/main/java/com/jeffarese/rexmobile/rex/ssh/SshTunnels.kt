package com.jeffarese.rexmobile.rex.ssh

import android.content.Context
import com.jcraft.jsch.ChannelDirectStreamLocal
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.Identity
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jeffarese.rexmobile.rex.RexJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.net.SocketFactory
import kotlin.concurrent.thread

/** What went wrong on the way to Rex over SSH, in the words the connection's error carries: see Onboarding's classify. */
object SshProblem {
    const val UNKNOWN_SERVER = "SSH: the server's key isn't trusted yet"
    const val SERVER_CHANGED = "SSH: the server's key has changed"
    const val REFUSED = "SSH: the server refused this phone's key"
    const val NO_REX = "SSH: rex isn't installed there"
    const val NOT_RUNNING = "SSH: Rex isn't running there"
    const val NO_FORWARDING = "SSH: the server doesn't allow forwarding"
}

/**
 * Rex servers reached over SSH. Each machine gets one SSH connection, and each WebSocket a channel of it
 * to the socket Rex listens on, as with desktop Rex. Nothing listens on the phone, where other apps
 * could connect to it.
 */
class SshTunnels(
    private val key: () -> Identity,
    val servers: KnownServers,
    /** How long a connection with nothing on it stays, for whatever connects next. */
    private val lingerMs: Long = 10_000,
) {
    private val links = ConcurrentHashMap<SshTarget, Link>()
    private val clients = ConcurrentHashMap<OkHttpClient, OkHttpClient>()

    /** [base], with its sockets to an [SshTarget.tunnelHost] going over SSH. */
    fun client(base: OkHttpClient): OkHttpClient = clients.getOrPut(base) {
        base.newBuilder().dns(TunnelDns).socketFactory(Sockets()).proxySelector(NoProxy).build()
    }

    /** One machine's SSH connection, made when first needed and again after it dies. */
    private inner class Link(private val target: SshTarget) {
        private val connecting = ReentrantLock()
        @Volatile private var session: Session? = null
        @Volatile private var socketPath: String? = null
        /** When anything last came from the machine, by [System.nanoTime]. */
        @Volatile private var heardAt = 0L
        private var open = 0
        private var uses = 0L

        /** A channel to Rex, whose bytes go to [sink], which is closed when it ends. */
        fun channel(sink: OutputStream, timeoutMs: Long): ChannelDirectStreamLocal {
            val deadline = Deadline(timeoutMs)
            var retried = false
            while (true) {
                val (current, path, reused) = connect(deadline)
                val started = System.nanoTime()
                val channel = current.openChannel("direct-streamlocal@openssh.com") as ChannelDirectStreamLocal
                try {
                    channel.setSocketPath(path)
                    val heard = Heard(sink, channel)
                    channel.setOutputStream(heard)
                    // A connection made before the phone changed networks is dead without saying so: leave time to make another.
                    val wait = if (reused && !retried) minOf(REUSED_MS, deadline.left()) else deadline.left()
                    channel.connect(wait.toInt())
                    heardAt = System.nanoTime()
                    heard.opened()
                    return channel
                } catch (e: JSchException) {
                    // The server's own reason, or -1 when it gave none in time.
                    val reason = channel.exitStatus
                    channel.disconnect()
                    if (reason == PROHIBITED) throw IOException(SshProblem.NO_FORWARDING, e)
                    if (reason != -1) {
                        // Rex may be listening elsewhere since it was last asked.
                        socketPath = null
                        if (!reused || retried) throw IOException(SshProblem.NOT_RUNNING, e)
                    } else {
                        // Still receiving, a slow link is only busy with other terminals: keep it.
                        if (heardAt <= started) drop(current)
                        if (!reused || retried) throw IOException("SSH: ${target.host} timed out", e)
                    }
                    retried = true
                }
            }
        }

        private fun connect(deadline: Deadline): Triple<Session, String, Boolean> {
            if (!connecting.tryLock(deadline.left(), TimeUnit.MILLISECONDS)) throw IOException("SSH: ${target.host} timed out")
            try {
                val kept = session?.takeIf { it.isConnected }
                val path = socketPath
                if (kept != null && path != null) return Triple(kept, path, true)
                val current = kept ?: login(deadline).also { session = it }
                val found = findSocket(current, deadline)
                socketPath = found
                heardAt = System.nanoTime()
                return Triple(current, found, false)
            } finally {
                connecting.unlock()
            }
        }

        private fun login(deadline: Deadline): Session {
            val check = servers.check(target)
            val session = JSch().run {
                hostKeyRepository = check
                addIdentity(key(), null)
                getSession(target.user, target.host, target.port)
            }
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "publickey")
            // Plain keys only: a certificate's authority isn't something the person was asked about.
            session.setConfig("server_host_key", "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256")
            session.setDaemonThread(true)
            // Finds a dead connection that nothing is being opened on.
            session.serverAliveInterval = 30_000
            session.serverAliveCountMax = 2
            try {
                session.connect(deadline.left().toInt())
                return session
            } catch (e: JSchException) {
                session.disconnect()
                val why = check.refusal
                    ?: if (e.message.orEmpty().startsWith("Auth ")) SshProblem.REFUSED
                    // The cause says it without JSch's class names, such as "Connection refused".
                    else "SSH: " + ((e.cause as? IOException)?.message ?: e.message ?: "couldn't connect")
                throw IOException(why, e)
            }
        }

        /** Ask rex where its server listens. One that isn't running is started, as desktop Rex does over SSH. */
        private fun findSocket(session: Session, deadline: Deadline): String {
            val exec = session.openChannel("exec") as ChannelExec
            val out = ByteArrayOutputStream()
            try {
                exec.setCommand(FIND_REX)
                exec.setInputStream(null)
                exec.setOutputStream(out)
                exec.connect(deadline.left().toInt())
                while (!exec.isClosed) {
                    if (!session.isConnected) throw IOException("SSH: the connection closed")
                    Thread.sleep(minOf(20, deadline.left()))
                }
            } catch (e: JSchException) {
                throw IOException("SSH: ${e.message}", e)
            } finally {
                exec.disconnect()
            }
            if (exec.exitStatus == NO_REX_STATUS) throw IOException(SshProblem.NO_REX)
            return socketPathIn(out.toString("UTF-8")) ?: throw IOException(SshProblem.NOT_RUNNING)
        }

        private fun drop(dead: Session) {
            if (session === dead) session = null
            thread(name = "ssh-close", isDaemon = true) { dead.disconnect() }
        }

        @Synchronized
        fun opened() {
            open++
            uses++
        }

        /** The last one out closes the connection, unless something comes back in a moment. */
        fun closed() {
            val last = synchronized(this) {
                open--
                if (open > 0) return
                uses
            }
            thread(name = "ssh-linger", isDaemon = true) {
                Thread.sleep(lingerMs)
                val idle = synchronized(this) { if (open == 0 && uses == last) session.also { session = null } else null }
                idle?.disconnect()
            }
        }

        /**
         * JSch closes a channel's stream when it fails to open too, which isn't the end of [sink]: the next
         * try uses it. One that ends as it opens is told by [opened].
         */
        private inner class Heard(private val sink: OutputStream, private val channel: ChannelDirectStreamLocal) : OutputStream() {
            private var ended = false

            @Synchronized
            fun opened() {
                if (ended) sink.close()
            }

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                heardAt = System.nanoTime()
                sink.write(b, off, len)
            }
            @Synchronized
            override fun close() {
                ended = true
                if (channel.isConnected || channel.isClosed) sink.close()
            }
        }
    }

    /** Sends each write at once, as a socket does: OkHttp never flushes a WebSocket's messages, and JSch waits for it. */
    private class Unbuffered(private val to: OutputStream) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            to.write(b, off, len)
            to.flush()
        }
        override fun close() = to.close()
    }

    private class Deadline(ms: Long) {
        private val at = System.nanoTime() + ms * 1_000_000
        /** At least 1 ms: to JSch, 0 is no limit. */
        fun left(): Long = ((at - System.nanoTime()) / 1_000_000).also { if (it <= 0) throw SocketTimeoutException("SSH: timed out") }.coerceAtLeast(1)
    }

    private inner class Sockets : SocketFactory() {
        override fun createSocket(): Socket = TunnelSocket()
        override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
    }

    /** The channel as the socket OkHttp expects. It never has a file descriptor of its own. */
    private inner class TunnelSocket : Socket() {
        private val received = ByteQueue()
        private var link: Link? = null
        private var channel: ChannelDirectStreamLocal? = null
        private var output: OutputStream? = null
        private var remote: InetSocketAddress? = null
        private var ended = false

        override fun connect(endpoint: SocketAddress) = connect(endpoint, 0)

        override fun connect(endpoint: SocketAddress, timeout: Int) {
            val address = endpoint as InetSocketAddress
            val target = SshTarget.fromTunnelHost(address.hostString)
            val to = links.getOrPut(target) { Link(target) }
            synchronized(this) {
                if (ended) throw SocketException("Socket closed")
                link = to
                to.opened()
            }
            try {
                val made = to.channel(received.sink, if (timeout > 0) timeout.toLong() else CONNECT_MS)
                val stream = Unbuffered(made.outputStream)
                val late = synchronized(this) {
                    if (!ended) {
                        channel = made
                        output = stream
                        remote = address
                    }
                    ended
                }
                if (late) {
                    made.disconnect()
                    throw SocketException("Socket closed")
                }
            } catch (e: Exception) {
                close()
                throw e as? IOException ?: IOException("SSH: ${e.message}", e)
            }
        }

        override fun getInputStream(): InputStream = received.source
        override fun getOutputStream(): OutputStream = synchronized(this) { output } ?: throw SocketException("Socket is not connected")

        override fun close() {
            val (open, from) = synchronized(this) {
                if (ended) return
                ended = true
                channel to link
            }
            received.close()
            // Telling the server writes to the network, which OkHttp's cancel may be asked for on the main thread.
            thread(name = "ssh-close", isDaemon = true) {
                open?.disconnect()
                from?.closed()
            }
        }

        override fun isConnected() = synchronized(this) { channel != null }
        override fun isClosed() = synchronized(this) { ended }
        override fun isBound() = isConnected
        override fun isInputShutdown() = isClosed
        override fun isOutputShutdown() = isClosed
        override fun shutdownInput() = Unit
        override fun shutdownOutput() = Unit
        override fun setSoTimeout(timeout: Int) { received.timeoutMs = timeout }
        override fun getSoTimeout() = received.timeoutMs
        override fun setTcpNoDelay(on: Boolean) = Unit
        override fun getTcpNoDelay() = true
        override fun setKeepAlive(on: Boolean) = Unit
        override fun getInetAddress(): InetAddress? = synchronized(this) { remote }?.address
        override fun getPort() = synchronized(this) { remote }?.port ?: 0
        override fun getRemoteSocketAddress(): SocketAddress? = synchronized(this) { remote }
        override fun getLocalPort() = -1
        override fun toString() = "TunnelSocket(${synchronized(this) { remote }?.hostString})"
    }

    companion object {
        /** The app's, from [install]. */
        @Volatile private var installed: SshTunnels? = null

        fun install(context: Context) {
            if (installed == null) installed = SshTunnels(SshKey::ofThisPhone, KnownServers(context.applicationContext))
        }

        /** For a test, in place of the phone's. */
        internal fun install(tunnels: SshTunnels) {
            installed = tunnels
        }

        val app: SshTunnels get() = checkNotNull(installed) { "SshTunnels.install comes first" }

        private const val CONNECT_MS = 10_000L
        private const val REUSED_MS = 3_500L
        /** SSH_OPEN_ADMINISTRATIVELY_PROHIBITED. */
        private const val PROHIBITED = 1
        private const val NO_REX_STATUS = 97

        /**
         * In sh, whatever the login shell. A command over SSH gets a bare PATH, so the places Rex installs to
         * are added. Plain status starts a missing server on most machines; the rest are asked to.
         */
        internal const val FIND_REX = "sh -c '" +
            "PATH=\"\$HOME/.local/bin:/opt/homebrew/bin:/usr/local/bin:\$PATH\"; " +
            "command -v rex >/dev/null 2>&1 || exit $NO_REX_STATUS; " +
            "rex server status --json 2>/dev/null </dev/null && exit 0; " +
            "rex server start >/dev/null 2>&1 </dev/null; " +
            "rex server status --json 2>/dev/null </dev/null'"

        /** The Unix socket in `rex server status --json`, after anything the login shell printed first. */
        internal fun socketPathIn(output: String): String? {
            val json = output.indexOf("{\n").takeIf { it >= 0 } ?: output.indexOf('{').takeIf { it >= 0 } ?: return null
            val status = runCatching { RexJson.parseToJsonElement(output.substring(json, output.lastIndexOf('}') + 1)).jsonObject }.getOrNull() ?: return null
            fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
            val listeners = (status["listeners"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            return (listeners.map { it.text("endpoint") } + status.text("endpoint")).filterNotNull()
                .firstNotNullOfOrNull { e -> runCatching { URI(e) }.getOrNull()?.takeIf { it.scheme == "unix" }?.path?.takeIf { it.startsWith("/") } }
        }

        /** Gives OkHttp an address to connect to that still has the name, with nothing looked up. */
        private object TunnelDns : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (SshTarget.isTunnelHost(hostname)) listOf(InetAddress.getByAddress(hostname, byteArrayOf(127, 0, 0, 1)))
                else Dns.SYSTEM.lookup(hostname)
        }

        private object NoProxy : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        }
    }
}

/** The client to open a WebSocket to [baseUrl] with: this one, or for an ssh:// address, this one over SSH. */
fun OkHttpClient.reaching(baseUrl: String): OkHttpClient =
    if (SshTarget.isSsh(baseUrl)) SshTunnels.app.client(this) else this
