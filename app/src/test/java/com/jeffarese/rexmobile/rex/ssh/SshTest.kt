package com.jeffarese.rexmobile.rex.ssh

import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jeffarese.rexmobile.model.HostStore
import com.jeffarese.rexmobile.rex.ControlConnection
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import kotlin.concurrent.thread

internal fun softwareKey(): SshKey =
    KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        .let { SshKey(it.private, it.public as ECPublicKey, "chompy-test") }

class SshTest {
    @Test
    fun anAddressSurvivesTheNameOkHttpConnectsTo() {
        listOf("ssh://hank@box", "ssh://hank_b@192.168.1.4:2222", "ssh://hank@[fd7a:115c:a1e0::1]:22022", "ssh://Hank@a-long-name-for-a-machine.somewhere.example.com").forEach { url ->
            val target = SshTarget.parse(url)
            assertEquals(url, target.url)
            assertTrue(SshTarget.isTunnelHost(target.tunnelHost))
            assertTrue(target.tunnelHost.split('.').all { it.length <= 63 })
            assertEquals(target, SshTarget.fromTunnelHost(okhttp3.HttpUrl.Builder().scheme("http").host(target.tunnelHost).build().host))
        }
        assertEquals("ssh://hank@box", ControlConnection.normalizeHostUrl("SSH://hank@Box:22/"))
        assertEquals("https://studio.ts.net", ControlConnection.normalizeHostUrl("studio.ts.net"))
    }

    @Test
    fun addressesThatCantBeUsedAreRefused() {
        listOf("ssh://box", "ssh://hank:secret@box", "ssh://-oProxyCommand@box", "ssh://hank@box/path", "ssh://hank@box:0", "ssh://hank@", "ssh://hank@${"a".repeat(120)}")
            .forEach { assertThrows(it, IllegalArgumentException::class.java) { SshTarget.parse(it) } }
    }

    @Test
    fun errorsNameTheAddressThePersonKnows() {
        val target = SshTarget.parse("ssh://hank@192.168.1.4:2222")
        assertEquals("unexpected end of stream on ${target.url}", SshTarget.readable("unexpected end of stream on http://${target.tunnelHost}/..."))
        assertEquals("unexpected end of stream on http://box/...", SshTarget.readable("unexpected end of stream on http://box/..."))
    }

    @Test
    fun aHostIsNamedAfterItsMachine() {
        assertEquals("studio", HostStore.hostLabelFrom("ssh://hank@studio.lan:2222"))
        assertEquals("192.168.1.4", HostStore.hostLabelFrom("ssh://hank@192.168.1.4"))
    }

    @Test
    fun theKeyIsOneSshReadsAndItsSignaturesVerify() {
        // Many, as a number whose first bit is set takes another byte.
        repeat(50) { i ->
            val key = softwareKey()
            val data = "data $i".toByteArray()
            val signature = com.jcraft.jsch.KeyPair.load(JSch(), null, (key.authorizedKey + "\n").toByteArray())
            assertArrayEquals(signature.publicKeyBlob, key.publicKeyBlob)
            assertTrue(signature.verifier.run { update(data); verify(key.getSignature(data)) })
        }
        assertEquals("chompy-Pixel-7-Pro", SshKey.comment("Pixel 7 Pro"))
        assertEquals("chompy-a-b", SshKey.comment("'a'; b\n"))
    }

    @Test
    fun onlyTheKeyOnScreenIsTrusted() {
        val kept = HashMap<String, String>()
        val servers = KnownServers(kept::get, kept::set)
        val target = SshTarget.parse("ssh://hank@box")
        val (first, second) = softwareKey().publicKeyBlob to softwareKey().publicKeyBlob
        val check = servers.check(target)
        assertEquals(HostKeyRepository.NOT_INCLUDED, check.check("box", first))
        assertEquals(SshProblem.UNKNOWN_SERVER, check.refusal)
        servers.trust(target, servers.offered(target)!!)
        assertNull(servers.offered(target))
        assertEquals(HostKeyRepository.OK, servers.check(target).check("box", first))
        // The same machine, whoever logs in, but not another port of it.
        assertEquals(HostKeyRepository.OK, servers.check(SshTarget.parse("ssh://root@box")).check("box", first))
        assertEquals(HostKeyRepository.NOT_INCLUDED, servers.check(SshTarget.parse("ssh://hank@box:2222")).check("box", first))
        val changed = servers.check(target)
        assertEquals(HostKeyRepository.CHANGED, changed.check("box", second))
        assertEquals(SshProblem.SERVER_CHANGED, changed.refusal)
        assertEquals(HostKeyRepository.OK, servers.check(target).check("box", first))
    }

    @Test
    fun rexsSocketIsFoundAfterALoginShellsGreeting() {
        val status = "{\n  \"endpoint\": \"unix:///Users/me/Library/Application%20Support/rex/server.sock\",\n  \"listeners\": [{\"endpoint\": \"https://x.ts.net\"}]\n}\n"
        assertEquals("/Users/me/Library/Application Support/rex/server.sock", SshTunnels.socketPathIn("Welcome {friend}\n$status"))
        assertNull(SshTunnels.socketPathIn("rex: no server"))
        assertNull(SshTunnels.socketPathIn("{\"endpoint\": \"https://x.ts.net\"}"))
    }

    @Test
    fun aQueueHandsOverBytesInOrderAndEnds() {
        val queue = ByteQueue(limit = 1000)
        val sent = ByteArray(50_000) { it.toByte() }
        thread { sent.toList().chunked(700).forEach { queue.sink.write(it.toByteArray()) }; queue.sink.close() }
        assertArrayEquals(sent, queue.source.readBytes())
        assertEquals(-1, queue.source.read())
    }

    @Test(timeout = 5000)
    fun aQueueTimesOutAndClosingWakesBothSides() {
        val queue = ByteQueue(limit = 1)
        queue.timeoutMs = 30
        assertThrows(SocketTimeoutException::class.java) { queue.source.read() }
        queue.timeoutMs = 0
        queue.sink.write(1)
        thread { Thread.sleep(50); queue.close() }
        assertThrows(IOException::class.java) { queue.sink.write(2) }
        assertThrows(IOException::class.java) { queue.source.read() }
    }
}
