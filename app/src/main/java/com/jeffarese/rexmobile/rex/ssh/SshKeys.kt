package com.jeffarese.rexmobile.rex.ssh

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.Identity
import com.jcraft.jsch.UserInfo
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * The key this phone logs in with: ECDSA on P-256, which Android's keystore can make and use without
 * ever letting the private half out, as it can't an Ed25519 one before Android 13.
 */
class SshKey(private val privateKey: PrivateKey, publicKey: ECPublicKey, private val comment: String) : Identity {
    private val blob: ByteArray = wire {
        text(ALGORITHM)
        text(CURVE)
        bytes(byteArrayOf(4) + fixed(publicKey.w.affineX) + fixed(publicKey.w.affineY))
    }

    /** As a line of the server's ~/.ssh/authorized_keys. */
    val authorizedKey: String get() = "$ALGORITHM ${Base64.getEncoder().encodeToString(blob)} $comment"

    /**
     * A command for the server that lets this phone in. The key is Base64 and the comment is letters,
     * digits and dashes, so nothing in it needs quoting further. It starts on a line of its own even
     * where the file's last one has no end.
     */
    val installCommand: String
        get() = "mkdir -p ~/.ssh && chmod 700 ~/.ssh && printf '\\n%s\\n' '$authorizedKey' >> ~/.ssh/authorized_keys && " +
            "chmod 600 ~/.ssh/authorized_keys"

    override fun getPublicKeyBlob() = blob
    override fun getSignature(data: ByteArray): ByteArray {
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(privateKey)
            update(data)
            sign()
        }
        val (r, s) = fromDer(der)
        return wire {
            text(ALGORITHM)
            bytes(wire { bytes(r.toByteArray()); bytes(s.toByteArray()) })
        }
    }
    override fun getSignature(data: ByteArray, alg: String?) = getSignature(data)
    override fun getAlgName() = ALGORITHM
    override fun getName() = comment
    override fun setPassphrase(passphrase: ByteArray?) = true
    override fun isEncrypted() = false
    override fun clear() = Unit

    companion object {
        private const val ALGORITHM = "ecdsa-sha2-nistp256"
        private const val CURVE = "nistp256"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "chompy-ssh"

        /** The phone's key, made the first time. Takes a moment, so not on the main thread. */
        @Synchronized
        fun ofThisPhone(): SshKey {
            val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (!store.containsAlias(ALIAS)) {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
                    initialize(
                        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                            .setDigests(KeyProperties.DIGEST_SHA256)
                            .build(),
                    )
                    generateKeyPair()
                }
            }
            return SshKey(store.getKey(ALIAS, null) as PrivateKey, store.getCertificate(ALIAS).publicKey as ECPublicKey, comment(Build.MODEL))
        }

        internal fun comment(model: String?) =
            "chompy-" + model.orEmpty().replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifEmpty { "phone" }

        /** A coordinate as the 32 bytes the format wants, without BigInteger's sign byte. */
        private fun fixed(n: BigInteger): ByteArray {
            val raw = n.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
            return ByteArray(32 - raw.size) + raw
        }

        /** The two numbers of a DER signature: SEQUENCE { INTEGER r, INTEGER s }, each short enough for one length byte. */
        private fun fromDer(der: ByteArray): Pair<BigInteger, BigInteger> {
            var at = 2
            fun next(): BigInteger {
                val length = der[at + 1].toInt()
                return BigInteger(der.copyOfRange(at + 2, at + 2 + length)).also { at += 2 + length }
            }
            return next() to next()
        }

        private class Wire(val out: DataOutputStream) {
            fun bytes(b: ByteArray) { out.writeInt(b.size); out.write(b) }
            fun text(s: String) = bytes(s.toByteArray())
        }

        private fun wire(build: Wire.() -> Unit): ByteArray =
            ByteArrayOutputStream().also { Wire(DataOutputStream(it)).build() }.toByteArray()
    }
}

/** A server's key as it showed it, with the fingerprint ssh-keygen -l prints for it. */
class ServerKey(val blob: ByteArray) {
    val type: String = runCatching { String(blob, 4, java.nio.ByteBuffer.wrap(blob).int) }.getOrDefault("")
    val fingerprint: String =
        "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    override fun equals(other: Any?) = other is ServerKey && blob.contentEquals(other.blob)
    override fun hashCode() = blob.contentHashCode()
}

/**
 * The host keys the person has said are their servers', one for each. A server with another, or with none
 * here yet, isn't logged in to: its key waits in [offered] until they compare the fingerprint and [trust] it.
 */
class KnownServers(private val read: (String) -> String?, private val write: (String, String) -> Unit) {
    constructor(context: Context) : this(context.getSharedPreferences("ssh_servers", Context.MODE_PRIVATE))
    private constructor(prefs: android.content.SharedPreferences) :
        this({ prefs.getString(it, null) }, { server, key -> prefs.edit().putString(server, key).apply() })

    private val offers = ConcurrentHashMap<String, ServerKey>()

    fun trusted(target: SshTarget): ServerKey? =
        read(target.server)?.let { kept -> runCatching { ServerKey(Base64.getDecoder().decode(kept)) }.getOrNull() }

    /** The key the server last showed that isn't the trusted one. */
    fun offered(target: SshTarget): ServerKey? = offers[target.server]

    fun trust(target: SshTarget, key: ServerKey) {
        write(target.server, Base64.getEncoder().encodeToString(key.blob))
        offers.remove(target.server, key)
    }

    /** For one connection to [target], which refuses it unless the server shows the trusted key. */
    internal fun check(target: SshTarget) = Check(target)

    internal inner class Check(private val target: SshTarget) : HostKeyRepository {
        /** Why the server was refused, or null. */
        @Volatile var refusal: String? = null
            private set

        override fun check(host: String?, key: ByteArray): Int {
            val shown = ServerKey(key)
            val trusted = trusted(target)
            if (shown == trusted) {
                offers.remove(target.server)
                return HostKeyRepository.OK
            }
            offers[target.server] = shown
            refusal = if (trusted == null) SshProblem.UNKNOWN_SERVER else SshProblem.SERVER_CHANGED
            return if (trusted == null) HostKeyRepository.NOT_INCLUDED else HostKeyRepository.CHANGED
        }

        /** So the server is asked for the kind of key that is trusted, when it has several. */
        override fun getHostKey(host: String?, type: String?): Array<HostKey> =
            trusted(target)?.takeIf { type == null || it.type == type }
                ?.let { k -> runCatching { arrayOf(HostKey(host, k.blob)) }.getOrNull() } ?: emptyArray()

        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getKnownHostsRepositoryID() = "chompy"
        // Only the person adds one, with [trust].
        override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    }
}
