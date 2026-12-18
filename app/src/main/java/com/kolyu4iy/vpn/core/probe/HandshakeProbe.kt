package com.kolyu4iy.vpn.core.probe

import com.kolyu4iy.vpn.core.awg.AwgParams
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * Sends exactly what AmneziaWG would send when connecting (signature packets I1..I5, junk
 * packets, handshake initiation) and waits for the server's handshake response. CPS chains are
 * evaluated on every probe, just like the core does on every handshake attempt.
 */
class HandshakeProbe(
    private val privateKey: ByteArray,
    private val peerPublic: ByteArray,
    /** Lets probes bypass a running tunnel; a no-op when the VPN is down. */
    private val protect: (DatagramSocket) -> Unit = {},
) {
    private val publicKey = WgHandshake.dh(privateKey, null)
    private val random = SecureRandom()

    /** Round-trip time of the handshake in milliseconds, or null if nothing came back. */
    fun probe(
        address: InetSocketAddress,
        params: AwgParams,
        timeoutMs: Int,
        onSent: (DatagramSocket) -> Unit = {},
    ): Long? {
        if (address.isUnresolved) return null
        DatagramSocket().use { socket ->
            protect(socket)
            socket.connect(address)
            params.signaturePackets().forEach { socket.send(DatagramPacket(it, it.size)) }
            // The core picks junk sizes in [Jmin, Jmax) and sends signature packets before junk.
            val spread = (params.jmax - params.jmin).coerceAtLeast(1)
            repeat(params.jc) {
                val junk = ByteArray(params.jmin + random.nextInt(spread))
                random.nextBytes(junk)
                socket.send(DatagramPacket(junk, junk.size))
            }

            val senderIndex = random.nextInt()
            val initiation = WgHandshake.initiation(privateKey, publicKey, peerPublic, senderIndex)
            val start = System.nanoTime()
            val deadline = start + timeoutMs * 1_000_000L
            socket.send(DatagramPacket(initiation, initiation.size))
            onSent(socket)

            val buffer = ByteArray(512)
            while (true) {
                val remainingMs = ((deadline - System.nanoTime()) / 1_000_000L).toInt()
                if (remainingMs <= 0) return null
                socket.soTimeout = remainingMs
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    return null
                }
                if (WgHandshake.isReplyTo(buffer, packet.length, senderIndex)) {
                    return (System.nanoTime() - start) / 1_000_000L
                }
            }
        }
    }
}

