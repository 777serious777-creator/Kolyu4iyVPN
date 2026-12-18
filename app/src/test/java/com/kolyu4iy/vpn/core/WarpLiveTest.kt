package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.awg.WarpConfig
import com.kolyu4iy.vpn.core.probe.EndpointScanner
import com.kolyu4iy.vpn.core.probe.HandshakeProbe
import com.kolyu4iy.vpn.core.probe.WarpEndpoints
import com.kolyu4iy.vpn.core.warp.WarpApi
import kotlinx.coroutines.runBlocking
import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.Key
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/**
 * Live check against Cloudflare: registers a real WARP device, renders the AmneziaWG config and
 * probes WARP edges with the same handshake the app sends. Skipped unless KOLYU4IY_LIVE=1.
 */
class WarpLiveTest {

    @Test
    fun registerAndFindReachableEdge() = runBlocking {
        assumeTrue("Set KOLYU4IY_LIVE=1 to run live WARP checks", System.getenv("KOLYU4IY_LIVE") == "1")

        val api = WarpApi()
        val account = api.register(onRetry = { println("WarpApi: switching to the next API route") })
        println("Registered WARP account ${account.id.take(8)}… v4=${account.addressV4} v6=${account.addressV6}")
        assertTrue(account.privateKey.isNotBlank())
        assertTrue(account.peerPublicKey.isNotBlank())
        assertTrue(account.addressV4.contains('.'))

        val params = MaskMode.QUIC.params("yandex.ru")
        val config = WarpConfig.render(account, "162.159.192.1:2408", params)
        Config.parse(BufferedReader(StringReader(config)))

        val probe = HandshakeProbe(
            privateKey = Key.fromBase64(account.privateKey).bytes,
            peerPublic = Key.fromBase64(account.peerPublicKey).bytes,
        )
        val scanner = EndpointScanner(probe)
        val endpoints = (WarpEndpoints.wellKnown + WarpEndpoints.sample(24)).distinct()
        val hits = scanner.scan(endpoints.map { it to params }) { done, total, found ->
            if (done == total) println("Probed $done/$total endpoints, found $found")
        }
        println("Hits: " + hits.joinToString { "${it.endpoint} (${it.rttMs} ms)" })
        assertTrue("No WARP endpoint answered the AmneziaWG handshake", hits.isNotEmpty())
    }
}
