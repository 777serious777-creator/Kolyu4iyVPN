package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.engine.SteerRuntime
import com.kolyu4iy.vpn.core.probe.EndpointScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteerRuntimeTest {
    private val params = AwgParams(MaskMode.QUIC, jc = 4, jmin = 40, jmax = 70, i1 = null)
    private fun hit(endpoint: String, rtt: Long) = EndpointScanner.Hit(endpoint, params, rtt)

    @Test
    fun portRankPrefersSteerPrimaryPorts() {
        assertTrue(SteerRuntime.portRank("1.1.1.1:2408") < SteerRuntime.portRank("1.1.1.1:500"))
        assertTrue(SteerRuntime.portRank("1.1.1.1:4500") < SteerRuntime.portRank("1.1.1.1:894"))
        assertTrue(SteerRuntime.portRank("1.1.1.1:987") < SteerRuntime.portRank("1.1.1.1:31337"))
    }

    @Test
    fun rankHitsPrefersHealthyCoreIpv4ThenPortThenRtt() {
        val ranked = SteerRuntime.rankHits(
            hits = listOf(
                hit("162.159.192.9:894", 20),
                hit("162.159.192.2:2408", 60),
                hit("[2606:4700:d0::a29f:c001]:2408", 10),
                hit("162.159.193.5:500", 40),
            ),
            failedFamilies = setOf("162.159.193."),
            preferCoreEdges = true,
        )
        assertEquals(
            listOf("162.159.192.2:2408", "162.159.192.9:894", "[2606:4700:d0::a29f:c001]:2408", "162.159.193.5:500"),
            ranked.map { it.endpoint },
        )
    }
}
