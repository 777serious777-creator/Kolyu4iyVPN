package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.probe.CheckVerdicts
import com.kolyu4iy.vpn.core.probe.EndpointProbe
import com.kolyu4iy.vpn.core.probe.ProbeTarget
import com.kolyu4iy.vpn.core.probe.ProbeTargets
import com.kolyu4iy.vpn.core.probe.TargetCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProbeCheckTest {

    // ---------------------------------------------------------------- ProbeTargets.parseCustom

    @Test
    fun parseCustomAcceptsDomainUrlAndIp() {
        val domain = ProbeTargets.parseCustom("youtube.com")!!
        assertEquals("youtube.com", domain.host)
        assertEquals("https://youtube.com", domain.url)

        val url = ProbeTargets.parseCustom("https://example.com/path?x=1")!!
        assertEquals("example.com", url.host)
        assertEquals("https://example.com/path?x=1", url.url)

        val withPort = ProbeTargets.parseCustom("example.com:8080")!!
        assertEquals("example.com", withPort.host)
        assertEquals("https://example.com:8080", withPort.url)

        val ip = ProbeTargets.parseCustom("1.2.3.4")!!
        assertEquals("1.2.3.4", ip.host)
        assertEquals("https://1.2.3.4", ip.url)

        val v6 = ProbeTargets.parseCustom("https://[::1]/x")!!
        assertEquals("::1", v6.host)
    }

    @Test
    fun parseCustomRejectsMalformedInput() {
        assertNull(ProbeTargets.parseCustom("exa mple"))
        assertNull(ProbeTargets.parseCustom("1.2.3.4.5"))
        assertNull(ProbeTargets.parseCustom("example.com:99999"))
        assertNull(ProbeTargets.parseCustom("bad_host.com"))
        assertNull(ProbeTargets.parseCustom("http://"))
        assertNull(ProbeTargets.parseCustom(""))
        assertNull(ProbeTargets.parseCustom("  "))
    }

    // ---------------------------------------------------------------- CheckVerdicts

    @Test
    fun verdictsReflectReachabilityThroughTunnelAndDirect() {
        val target = ProbeTarget("youtube.com", "https://www.youtube.com/")
        val tunnelOnly = TargetCheck(target, viaTunnel = EndpointProbe(true, 120, 200))
        val v1 = CheckVerdicts.of(tunnelOnly)
        assertEquals("Работает через туннель · напрямую недоступно", v1.text)
        assertEquals(com.kolyu4iy.vpn.core.probe.CheckTone.GOOD, v1.tone)

        val directOnly = TargetCheck(target, direct = EndpointProbe(true, 90, 200))
        val v2 = CheckVerdicts.of(directOnly)
        assertEquals("Доступно напрямую · VPN выключен", v2.text)
        assertEquals(com.kolyu4iy.vpn.core.probe.CheckTone.NEUTRAL, v2.tone)

        val none = TargetCheck(target)
        val v3 = CheckVerdicts.of(none)
        assertEquals("Недоступно ни через туннель, ни напрямую", v3.text)
        assertEquals(com.kolyu4iy.vpn.core.probe.CheckTone.BAD, v3.tone)
    }
}
