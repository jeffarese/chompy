package com.jeffarese.rexmobile.rex.ssh

import com.jeffarese.rexmobile.model.ConnStatus
import com.jeffarese.rexmobile.model.HostConfig
import com.jeffarese.rexmobile.model.HostConnection
import com.jeffarese.rexmobile.rex.BlockStream
import com.jeffarese.rexmobile.rex.BlockStreamListener
import com.jeffarese.rexmobile.ui.onboarding.Probe
import com.jeffarese.rexmobile.ui.onboarding.Problem
import com.jeffarese.rexmobile.ui.onboarding.testConnection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The whole way over SSH: an sshd of the test's own on a spare port, and a Rex server of its own under
 * another HOME, so neither the user's ~/.ssh nor their sessions are touched. Skipped unless
 * REX_LIVE_SSH_DIR names an empty directory for them, with a path under 55 characters: a Unix socket's has a limit.
 */
class LiveSshTest {
    private val root = System.getenv("REX_LIVE_SSH_DIR")?.let(::File)
    private val home get() = File(root, "h")
    private val port = java.net.ServerSocket(0).use { it.localPort }
    private val url = "ssh://${System.getProperty("user.name")}@127.0.0.1:$port"
    private val target = SshTarget.parse(url)
    private val key = softwareKey()
    private val kept = HashMap<String, String>()
    private val tunnels = SshTunnels({ key }, KnownServers(kept::get, kept::set), lingerMs = 1000)
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    private var sshd: Process? = null

    private fun run(vararg command: String): String =
        ProcessBuilder(*command).redirectErrorStream(true).start().run { inputStream.bufferedReader().readText().also { waitFor() } }

    private fun rex(vararg args: String) = run("env", "-i", "HOME=$home", "PATH=/usr/bin:/bin", "$home/.local/bin/rex", *args)

    private fun children(pid: String): List<String> = run("pgrep", "-P", pid).lines().filter { it.isNotBlank() }.flatMap { children(it) + it }

    /** The processes serving this test's connections. */
    private fun sshdChildren(): List<String> = children(File(root, "sshd.pid").readText().trim())

    private fun signal(name: String, pids: List<String>) = pids.forEach { run("kill", "-$name", it) }

    @After
    fun stop() {
        if (sshd == null) return
        rex("server", "stop")
        signal("KILL", sshdChildren())
        sshd!!.destroy()
    }

    @Test
    fun overSshFromFirstContactToATerminal() = runBlocking {
        assumeTrue("set REX_LIVE_SSH_DIR to run", root != null)
        File(home, ".local/bin").mkdirs()
        val rexBinary = File(System.getProperty("user.home"), ".local/bin/rex").canonicalFile
        File(home, ".local/bin/rex").let { if (!it.exists()) java.nio.file.Files.createSymbolicLink(it.toPath(), rexBinary.toPath()) }
        val hostKey = File(root, "host_key").apply { delete() }
        run("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", hostKey.path)
        val authorized = File(root, "authorized_keys").apply { writeText("") }
        File(root, "as_home").apply {
            writeText("#!/bin/sh\nexec env -i HOME='$home' PATH=/usr/bin:/bin:/usr/sbin:/sbin sh -c \"\$SSH_ORIGINAL_COMMAND\"\n")
            setExecutable(true)
        }
        File(root, "sshd_config").writeText(
            """
            Port $port
            ListenAddress 127.0.0.1
            HostKey $hostKey
            AuthorizedKeysFile $authorized
            PidFile $root/sshd.pid
            StrictModes no
            UsePAM no
            PasswordAuthentication no
            KbdInteractiveAuthentication no
            PerSourcePenalties no
            ForceCommand $root/as_home
            """.trimIndent() + "\n",
        )
        sshd = ProcessBuilder("/usr/sbin/sshd", "-D", "-e", "-f", "$root/sshd_config").redirectErrorStream(true).redirectOutput(File(root, "sshd.log")).start()
        Thread.sleep(700)
        assertTrue(File(root, "sshd.log").readText(), sshd!!.isAlive)
        SshTunnels.install(tunnels)

        // First contact: refused until its key, the one ssh-keygen shows, is trusted, and then this phone's is let in.
        assertEquals(Problem.SSH_UNKNOWN_SERVER, (testConnection(http, url) as Probe.Failed).problem)
        val offered = tunnels.servers.offered(target)!!
        assertTrue(offered.fingerprint in run("ssh-keygen", "-lf", "$hostKey.pub"))
        tunnels.servers.trust(target, offered)
        assertEquals(Problem.SSH_REFUSED, (testConnection(http, url) as Probe.Failed).problem)
        authorized.writeText(key.authorizedKey + "\n")

        // Rex isn't running there yet, so this starts it.
        val first = testConnection(http, url)
        assertTrue("$first", first is Probe.Connected)
        println("connected: $first")

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val host = HostConnection(HostConfig(label = "ssh", url = url), http, scope) {}
        host.connect()
        withTimeout(15_000) { host.state.first { it.status == ConnStatus.ONLINE } }
        val sid = host.newSession("ssh-itest")!!
        val bid = withTimeout(10_000) {
            host.state.first { st -> st.views[sid]?.windows?.firstOrNull()?.blocks?.isNotEmpty() == true }.views[sid]!!
        }.windows!!.first().blocks.first().blockId
        val ready = CompletableDeferred<Unit>()
        val stream = BlockStream(http, url, scope, { host.dataTicket(sid, bid) }, listener { ready.complete(Unit) })
        stream.start()
        withTimeout(15_000) { ready.await() }

        // The network going away without a word: the SSH connection is stopped, not closed.
        val before = sshdChildren()
        assertTrue(before.isNotEmpty())
        signal("STOP", before)
        val started = System.nanoTime()
        val again = testConnection(http, url)
        println("after a dead connection: ${(System.nanoTime() - started) / 1_000_000} ms, $again")
        assertTrue("$again", again is Probe.Connected)
        signal("KILL", before)
        withTimeout(20_000) { host.state.first { it.status == ConnStatus.ONLINE } }
        stream.stop()
        host.disconnect()

        // Rex stopped and gone while the SSH connection is up: asked for again.
        assertTrue(testConnection(http, url) is Probe.Connected)
        rex("server", "stop")
        // It may still take a connection as it goes, only to close it; the app tries again by itself.
        var tries = 1
        var restarted = testConnection(http, url)
        while (restarted !is Probe.Connected && tries < 3) {
            println("try $tries after rex stopped: $restarted")
            Thread.sleep(500)
            tries++
            restarted = testConnection(http, url)
        }
        println("after rex stopped: connected on try $tries")
        assertTrue("$restarted", restarted is Probe.Connected)

        // With nothing left on it, the connection closes by itself.
        Thread.sleep(3000)
        assertEquals(emptyList<String>(), sshdChildren())

        tunnels.servers.trust(target, ServerKey(softwareKey().publicKeyBlob))
        assertEquals(Problem.SSH_SERVER_CHANGED, (testConnection(http, url) as Probe.Failed).problem)
        scope.cancel()
    }

    private fun listener(onReady: () -> Unit) = java.lang.reflect.Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(BlockStreamListener::class.java),
    ) { _, method, _ -> if (method.name == "onReady") onReady() } as BlockStreamListener
}
