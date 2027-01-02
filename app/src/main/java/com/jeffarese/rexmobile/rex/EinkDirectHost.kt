package com.jeffarese.rexmobile.rex

/**
 * Helpers for direct LAN / EasyTier Rex server connections without requiring Tailscale.
 * Kept in a standalone file to keep upstream merges from jeffarese/chompy conflict-free.
 */
object EinkDirectHost {
    private val IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    /** True for local LAN / EasyTier private addresses (excludes Tailscale 100.64.0.0/10 and .ts.net). */
    fun isDirectLanHost(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (h.isEmpty() || h.endsWith(".ts.net")) return false
        if (h == "localhost" || h == "::1" || h.endsWith(".local") || h.endsWith(".lan")) return true
        val m = IPV4.matchEntire(h) ?: return false
        val a = m.groupValues[1].toIntOrNull() ?: return false
        val b = m.groupValues[2].toIntOrNull() ?: return false
        return a == 192 && b == 168 || a == 10 || (a == 172 && b in 16..31) || a == 127
    }

    /** Extract the host portion from a bare address like "192.168.50.67:7297" or "mac.ts.net". */
    private fun bareHostOf(input: String): String {
        val noPath = input.substringBefore('/')
        return if (noPath.startsWith('[')) noPath.substringBefore(']').removePrefix("[")
        else noPath.substringBefore(':')
    }

    /** Default to plain http:// for bare LAN/EasyTier IPs, and https:// for Tailscale/public names. */
    fun defaultSchemeFor(bareInput: String): String =
        if (isDirectLanHost(bareHostOf(bareInput))) "http://" else "https://"

    /** Candidate URLs to try when a port was omitted: try :7297 first for direct LAN http:// hosts. */
    fun urlsToTry(url: String): List<String> {
        val authority = url.substringAfter("://").substringAfterLast(']')
        val hasPort = ':' in authority
        if (hasPort) return listOf(url)
        return when {
            url.startsWith("http://", ignoreCase = true) -> listOf("$url:7297", url)
            url.startsWith("https://", ignoreCase = true) -> listOf(url, "$url:7297")
            else -> listOf(url)
        }
    }
}
