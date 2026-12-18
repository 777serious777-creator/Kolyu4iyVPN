package com.kolyu4iy.vpn.core.awg

import com.kolyu4iy.vpn.core.warp.WarpAccount

/** Renders AmneziaWG configurations in wg-quick format (used for the tunnel and for export). */
object WarpConfig {
    const val DEFAULT_MTU = 1280

    /** Tried in order when the handshake works but full-size packets get lost on the path. */
    val MTU_STEPS = listOf(1280, 1200, 1100)

    /**
     * MTU values to try for one route: the route's own MTU first, then the smaller fallbacks.
     * A smaller MTU cannot help a handshake that never happened, so [allowLadder] is only set
     * for a route whose handshake succeeded.
     */
    fun mtuSteps(current: Int, allowLadder: Boolean): List<Int> =
        if (!allowLadder) listOf(current)
        else (listOf(current) + MTU_STEPS.filter { it < current }).distinct()

    fun render(
        account: WarpAccount,
        endpoint: String,
        params: AwgParams,
        dns: List<String> = listOf("1.1.1.1", "1.0.0.1"),
        mtu: Int = DEFAULT_MTU,
        /** When false the tunnel is IPv4-only: no IPv6 address, DNS or route is pushed into it. */
        ipv6: Boolean = true,
    ): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = ${account.privateKey}")
        appendLine(
            if (ipv6) "Address = ${account.addressV4}/32, ${account.addressV6}/128"
            else "Address = ${account.addressV4}/32",
        )
        appendLine("DNS = ${dns.joinToString(", ")}")
        appendLine("MTU = $mtu")
        params.configLines().forEach(::appendLine)
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = ${account.peerPublicKey}")
        appendLine(if (ipv6) "AllowedIPs = 0.0.0.0/0, ::/0" else "AllowedIPs = 0.0.0.0/0")
        appendLine("Endpoint = $endpoint")
        appendLine("PersistentKeepalive = 25")
    }

    fun endpointOf(config: String): String? = config.lines()
        .firstOrNull { it.substringBefore('=').trim().equals("Endpoint", ignoreCase = true) }
        ?.substringAfter('=')?.trim()

    /** Replaces the Endpoint line, e.g. to move an existing WARP config to another edge. */
    fun withEndpoint(config: String, endpoint: String): String = config.lines().joinToString("\n") { line ->
        if (line.substringBefore('=').trim().equals("Endpoint", ignoreCase = true)) "Endpoint = $endpoint" else line
    }
}
