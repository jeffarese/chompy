package com.jeffarese.rexmobile.rex.ssh

import java.net.URI

/**
 * A login on a machine that runs Rex, reached over SSH, kept as ssh://user@host or ssh://user@host:port.
 *
 * OkHttp only knows http addresses, so a WebSocket to one of these goes to [tunnelHost], a name that
 * carries the target and exists nowhere else; [SshTunnels] reads it back when OkHttp connects.
 */
data class SshTarget(val user: String, val host: String, val port: Int = DEFAULT_PORT) {
    /** With the brackets an IPv6 address needs in a URL. */
    private val urlHost get() = if (':' in host) "[$host]" else host

    val url: String get() = "ssh://$user@$urlHost" + if (port == DEFAULT_PORT) "" else ":$port"

    /** The server alone: whoever logs in, it has the same host key. */
    val server: String get() = "$urlHost:$port"

    val tunnelHost: String
        get() = url.toByteArray().joinToString("") { "%02x".format(it) }.chunked(LABEL).joinToString(".") + SUFFIX

    companion object {
        const val DEFAULT_PORT = 22
        /** .invalid is reserved, so this never names a real server. */
        private const val SUFFIX = ".ssh.invalid"
        /** A host name's labels hold 63 characters at most, and the whole name 253. */
        private const val LABEL = 60
        private const val MAX_URL = 110

        fun isSsh(url: String) = url.trimStart().startsWith("ssh://", ignoreCase = true)

        fun isTunnelHost(name: String?) = name?.endsWith(SUFFIX) == true

        /** The target [url] names, or an [IllegalArgumentException] that says what is wrong with it. */
        fun parse(url: String): SshTarget {
            val text = url.trim().trimEnd('/')
            val uri = runCatching { URI(text) }.getOrNull()
            require(uri != null && uri.scheme.equals("ssh", ignoreCase = true) && uri.host != null) { "not an SSH address: $url" }
            require(uri.rawPath.isNullOrEmpty() && uri.rawQuery == null && uri.rawFragment == null) { "an SSH address has no path: $url" }
            val user = uri.rawUserInfo.orEmpty()
            require(user.isNotEmpty()) { NO_USER }
            // A password in the address would be kept and shown with it. '-' first could read as an option.
            require(Regex("[A-Za-z0-9_.][A-Za-z0-9_.-]*").matches(user)) { "not a user name: $user" }
            require(uri.port == -1 || uri.port in 1..65535) { "not a port: ${uri.port}" }
            require(text.length <= MAX_URL) { "the address is too long" }
            val host = uri.host.removePrefix("[").removeSuffix("]").lowercase()
            return SshTarget(user, host, if (uri.port == -1) DEFAULT_PORT else uri.port)
        }

        const val NO_USER = "no user name"

        /** An error of OkHttp's, naming the address the person knows rather than the one it connected to. */
        fun readable(error: String): String = Regex("(?:https?://)?([0-9a-f.]+${Regex.escape(SUFFIX)})(?::\\d+)?(?:/\\.\\.\\.)?").replace(error) { m ->
            runCatching { fromTunnelHost(m.groupValues[1]).url }.getOrDefault("the server")
        }

        fun fromTunnelHost(name: String): SshTarget {
            val hex = name.removeSuffix(SUFFIX).replace(".", "")
            return parse(String(ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }))
        }
    }
}
