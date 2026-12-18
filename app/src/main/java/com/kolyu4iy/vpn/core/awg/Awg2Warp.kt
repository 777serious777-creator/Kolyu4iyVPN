package com.kolyu4iy.vpn.core.awg

import java.security.SecureRandom

/**
 * WARP over AmneziaWG 2.0 (the "WARP 2.0" preset): client-only custom signature packets
 * I1..I5 sent before the junk packets and the WireGuard handshake.
 *
 * - I1 is a dynamic QUIC v1 Initial with the chosen SNI: the static QUIC header, ClientHello
 *   prefix and rest of the packet (including SNI and TLS key share) are kept as `<b>` blocks,
 *   while the 32-byte ClientHello random is a `<r 32>` tag, so it is regenerated on every
 *   handshake by the core. Sizes: 1200 bytes, below the usual path MTU.
 * - I2..I5 are opaque random signature blocks (1..3 blocks of 16..120 bytes each), so every
 *   generated config has its own packet shape.
 *
 * S1..S4 stay 0 and H1..H4 stay 1..4, so Cloudflare's stock WireGuard endpoint still accepts
 * the handshake. Junk parameters follow the WARP 2.0 preset: Jc 4..8, Jmin 10..40, Jmax within
 * +20..+60 of Jmin — small enough not to fragment on the way to the edge.
 */
object Awg2Warp {
    private val random = SecureRandom()

    /** Returns the I1..I5 CPS specs for one generated WARP config. */
    fun specs(sni: String?): List<String> {
        val host = sni?.trim()?.takeIf { it.isNotEmpty() } ?: QuicMask.randomSni()
        return listOf(quicI1(host)) + List(EXTRA_PACKETS) { extraPacket() }
    }

    private fun quicI1(sni: String): String {
        val parts = QuicMask.buildParts(sni)
        val packet = parts.packet
        val head = packet.copyOfRange(0, parts.randomOffset)
        val tail = packet.copyOfRange(parts.randomOffset + parts.randomLength, packet.size)
        return "<b 0x${head.toHex()}><r ${parts.randomLength}><b 0x${tail.toHex()}>"
    }

    private fun extraPacket(): String = buildString {
        repeat(1 + random.nextInt(3)) {
            val size = 16 + random.nextInt(120 - 16 + 1)
            val bytes = ByteArray(size).also(random::nextBytes)
            append("<b 0x").append(bytes.toHex()).append('>')
        }
    }

    private const val EXTRA_PACKETS = 4
}
