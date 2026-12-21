package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.Awg2Warp
import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.Cps
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.awg.WarpConfig
import com.kolyu4iy.vpn.core.probe.EndpointScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WarpFlowTest {

    // ---------------------------------------------------------------- exit trace parsing

    @Test
    fun exitInfoParsesTraceBody() {
        val body = """
            fl=123f
            h=1.1.1.1
            ip=104.28.1.2
            ts=1700000000.123
            visit_scheme=https
            uag=Kolyu4iyVPN
            colo=HEL
            sliver=none
            http=http/2
            loc=NL
            tls=TLSv1.3
            sni=off
            warp=on
            gateway=off
            rbi=off
            kex=X25519
        """.trimIndent()
        val info = ExitInfo.parse(body)
        assertNotNull(info)
        assertEquals("104.28.1.2", info!!.ip)
        assertEquals("HEL", info.colo)
        assertEquals("NL", info.loc)
        assertTrue(info.warp)
    }

    @Test
    fun exitInfoTreatsWarpPlusAsWarpAndOffAsNotWarp() {
        assertTrue(ExitInfo.parse("colo=WAW\nwarp=plus\n")!!.warp)
        val off = ExitInfo.parse("colo=WAW\nip=1.2.3.4\nwarp=off\n")!!
        assertFalse(off.warp)
        assertEquals("1.2.3.4", off.ip)
    }

    @Test
    fun exitInfoRejectsNonTraceResponses() {
        assertNull(ExitInfo.parse(""))
        assertNull(ExitInfo.parse("<html><body>captive portal</body></html>"))
        assertNull(ExitInfo.parse("ip=1.2.3.4\nwarp=on\n")) // no colo
        assertNull(ExitInfo.parse("colo=\nwarp=on\n"))
    }

    // ---------------------------------------------------------------- MTU ladder

    @Test
    fun mtuLadderTriesSmallerStepsOnlyWhenAllowed() {
        assertEquals(listOf(1280, 1200, 1100), WarpConfig.mtuSteps(1280, allowLadder = true))
        assertEquals(listOf(1280), WarpConfig.mtuSteps(1280, allowLadder = false))
        assertEquals(listOf(1200, 1100), WarpConfig.mtuSteps(1200, allowLadder = true))
        assertEquals(listOf(1100), WarpConfig.mtuSteps(1100, allowLadder = true))
        assertEquals(listOf(1200), WarpConfig.mtuSteps(1200, allowLadder = false))
    }

    @Test
    fun warpConfigUsesRequestedMtu() {
        val account = com.kolyu4iy.vpn.core.warp.WarpAccount(
            id = "id", token = "token",
            privateKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            peerPublicKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
            addressV4 = "172.16.0.2", addressV6 = "2606:4700:110:8a36::2",
        )
        val params = AwgParams(MaskMode.QUIC, jc = 4, jmin = 50, jmax = 90, i1 = null)
        val config = WarpConfig.render(account, "162.159.192.1:2408", params, mtu = 1200)
        assertTrue(config.contains("MTU = 1200"))
        assertTrue(config.contains("Endpoint = 162.159.192.1:2408"))
    }

    // ---------------------------------------------------------------- candidate ordering

    @Test
    fun candidateOrderingPrefersFreshIpv4FamiliesAndSkipsExcluded() {
        val params = AwgParams(MaskMode.QUIC, jc = 4, jmin = 50, jmax = 90, i1 = null)
        fun hit(endpoint: String, rtt: Long) = EndpointScanner.Hit(endpoint, params, rtt)
        val hits = listOf(
            hit("[2606:4700:d0::a29f:c001]:2408", 10),
            hit("162.159.192.5:1701", 200),
            hit("188.114.96.7:894", 50),
            hit("162.159.195.9:500", 30),
        )
        val ordered = orderWarpCandidates(
            hits,
            failedFamilies = setOf("162.159.195."),
            excludeEndpoint = "188.114.96.7:894",
        )
        assertEquals(
            listOf("162.159.192.5:1701", "162.159.195.9:500", "[2606:4700:d0::a29f:c001]:2408"),
            ordered.map { it.endpoint },
        )
    }

    @Test
    fun candidateOrderingIsFastestFirstWithinAGroup() {
        val params = AwgParams(MaskMode.STUN, jc = 3, jmin = 40, jmax = 60, i1 = null)
        fun hit(endpoint: String, rtt: Long) = EndpointScanner.Hit(endpoint, params, rtt)
        val ordered = orderWarpCandidates(
            listOf(hit("162.159.192.9:500", 300), hit("162.159.192.2:500", 80), hit("8.47.69.8:8854", 120)),
        )
        assertEquals(
            listOf("162.159.192.2:500", "8.47.69.8:8854", "162.159.192.9:500"),
            ordered.map { it.endpoint },
        )
    }

    @Test
    fun failureMessageExplainsHandshakeWithoutTraffic() {
        val message = warpFailureMessage(sawHandshake = true, lastFailure = "ignored")
        assertTrue(message.contains("Рукопожатие"))
        assertTrue(message.contains("трафик"))
        val noHits = warpFailureMessage(sawHandshake = false, lastFailure = null)
        assertTrue(noHits.contains("Не удалось найти доступный сервер WARP"))
        val last = warpFailureMessage(sawHandshake = false, lastFailure = "Сервер 1.2.3.4:500 не ответил.")
        assertTrue(last.startsWith("Сервер 1.2.3.4:500 не ответил."))
        val strict = warpFailureMessage(sawHandshake = true, lastFailure = null, verifiedOnly = true)
        assertTrue(strict.contains("Строгий режим"))
        assertTrue(strict.contains("не использует непроверенные"))
        val relaxed = warpFailureMessage(sawHandshake = true, lastFailure = null, verifiedOnly = false)
        assertTrue(relaxed.contains("трафик через туннель не идёт"))
    }

    // ---------------------------------------------------------------- RU fallback search budget

    @Test
    fun searchDeadlineIsBoundedOnlyAfterVerifiedRuFallbackIsKnown() {
        val budget = 100_000L
        assertEquals(budget, searchDeadlineMs(budget, firstRuFallbackAtMs = null, avoidRuExit = true))
        // Avoid-RU off: a verified RU route is used right away, so there is no fallback window.
        assertEquals(budget, searchDeadlineMs(budget, firstRuFallbackAtMs = 10_000L, avoidRuExit = false))
        assertEquals(
            10_000L + RU_FALLBACK_SEARCH_MS,
            searchDeadlineMs(budget, firstRuFallbackAtMs = 10_000L, avoidRuExit = true),
        )
        // The fallback window never extends the engine's own budget.
        assertEquals(5_000L, searchDeadlineMs(5_000L, firstRuFallbackAtMs = 1_000L, avoidRuExit = true))
    }

    @Test
    fun handshakeWaitIsClampedToSearchWindow() {
        assertEquals(7_000L, handshakeWaitMs(nowMs = 1_000L, searchDeadlineMs = null, maxMs = 7_000L))
        assertEquals(7_000L, handshakeWaitMs(nowMs = 1_000L, searchDeadlineMs = 20_000L, maxMs = 7_000L))
        assertEquals(3_000L, handshakeWaitMs(nowMs = 10_000L, searchDeadlineMs = 13_000L, maxMs = 7_000L))
        assertNull(handshakeWaitMs(nowMs = 13_000L, searchDeadlineMs = 13_000L, maxMs = 7_000L))
        assertNull(handshakeWaitMs(nowMs = 14_000L, searchDeadlineMs = 13_000L, maxMs = 7_000L))
    }

    @Test
    fun ruFallbackPolicySkipsExtraRuCandidatesAndStopsLateAttempts() {
        assertFalse(skipExtraRuPoolCandidate(avoidRuExit = false, hasVerifiedRuFallback = true, routeIsRuExit = true))
        assertFalse(skipExtraRuPoolCandidate(avoidRuExit = true, hasVerifiedRuFallback = false, routeIsRuExit = true))
        assertFalse(skipExtraRuPoolCandidate(avoidRuExit = true, hasVerifiedRuFallback = true, routeIsRuExit = false))
        assertTrue(skipExtraRuPoolCandidate(avoidRuExit = true, hasVerifiedRuFallback = true, routeIsRuExit = true))

        assertTrue(hasAttemptWindow(nowMs = 1_000L, deadlineMs = 3_000L))
        assertFalse(hasAttemptWindow(nowMs = 1_001L, deadlineMs = 3_000L))
        assertFalse(hasAttemptWindow(nowMs = 5_000L, deadlineMs = 3_000L))
    }

    // ---------------------------------------------------------------- stall detector

    @Test
    fun stallDetectorFlagsSendingWithoutReplies() {
        val detector = StallDetector()
        val now = 1_700_000_000_000L
        val hs = now / 1000 - 10
        assertNull(detector.update(now, rx = 0, tx = 0, lastHandshakeSec = hs))
        assertNull(detector.update(now + 5_000, rx = 0, tx = 1_200, lastHandshakeSec = hs))
        assertNull(detector.update(now + 10_000, rx = 0, tx = 2_400, lastHandshakeSec = hs))
        assertNull(detector.update(now + 15_000, rx = 0, tx = 3_600, lastHandshakeSec = hs))
        val suspicion = detector.update(now + 20_000, rx = 0, tx = 4_800, lastHandshakeSec = hs)
        assertEquals(StallDetector.Suspicion.NoReplies, suspicion)
    }

    @Test
    fun stallDetectorStaysQuietWhenRepliesArriveOrKeepalivesOnly() {
        val detector = StallDetector()
        val now = 1_700_000_000_000L
        val hs = now / 1000 - 10
        for (i in 0..4) {
            assertNull(detector.update(now + i * 5_000, rx = i * 1_000L, tx = i * 5_000L, lastHandshakeSec = hs))
        }
        // Idle phone: keepalives only stay below the traffic threshold.
        detector.reset()
        for (i in 0..4) {
            assertNull(detector.update(now + i * 5_000, rx = 0, tx = i * 32L, lastHandshakeSec = hs))
        }
    }

    @Test
    fun stallDetectorFlagsStaleHandshake() {
        val detector = StallDetector()
        val now = 1_700_000_000_000L
        val stale = now / 1000 - 250
        val suspicion = detector.update(now, rx = 0, tx = 0, lastHandshakeSec = stale)
        assertTrue(suspicion is StallDetector.Suspicion.StaleHandshake)
    }

    @Test
    fun stallDetectorSurvivesCounterReset() {
        val detector = StallDetector()
        val now = 1_700_000_000_000L
        val hs = now / 1000 - 10
        detector.update(now, rx = 10_000, tx = 20_000, lastHandshakeSec = hs)
        detector.update(now + 5_000, rx = 10_500, tx = 20_500, lastHandshakeSec = hs)
        // Tunnel replaced: counters restart from zero and the old high-water samples are dropped.
        assertNull(detector.update(now + 10_000, rx = 0, tx = 0, lastHandshakeSec = hs))
        assertNull(detector.update(now + 15_000, rx = 100, tx = 500, lastHandshakeSec = hs))
    }

    // ---------------------------------------------------------------- CPS chains / AWG 2.0

    @Test
    fun cpsEvaluatesEverySupportedTag() {
        val spec = "ignored<b 0x0102><r 4><rc 6><rd 5><t>tail"
        val packet = Cps.evaluate(spec)!!
        assertEquals(2 + 4 + 6 + 5 + 4, packet.size)
        assertEquals(1, packet[0].toInt())
        assertEquals(2, packet[1].toInt())
        // rc: ASCII letters only
        for (i in 6 until 12) {
            val c = (packet[i].toInt() and 0xff).toChar()
            assertTrue("not a letter: $c", c in 'a'..'z' || c in 'A'..'Z')
        }
        // rd: digits only
        for (i in 12 until 17) {
            val c = (packet[i].toInt() and 0xff).toChar()
            assertTrue("not a digit: $c", c in '0'..'9')
        }
        // t: big-endian unix seconds
        val timestamp = ((packet[17].toInt() and 0xff) shl 24) or
            ((packet[18].toInt() and 0xff) shl 16) or
            ((packet[19].toInt() and 0xff) shl 8) or
            (packet[20].toInt() and 0xff)
        val now = System.currentTimeMillis() / 1000
        assertTrue(kotlin.math.abs(timestamp - now) < 10)
        // random tags really vary
        val second = Cps.evaluate("<r 16>")!!
        assertFalse(Cps.evaluate("<r 16>")!!.contentEquals(second))
        // uppercase hex and 0x prefix are accepted, like in the core
        assertEquals(1, Cps.evaluate("<b 0xAB>")!!.size)
        assertEquals(0xAB, Cps.evaluate("<b AB>")!![0].toInt() and 0xff)
    }

    @Test
    fun cpsIgnoresTextOutsideTagsAndRejectsMalformedSpecs() {
        assertTrue(Cps.evaluate("no tags here")!!.isEmpty())
        assertTrue(Cps.evaluate("<b 0x2a>").contentEquals(byteArrayOf(0x2a)))
        assertNull(Cps.evaluate("<b 0x0>")) // odd hex
        assertNull(Cps.evaluate("<b 0xzz>")) // not hex
        assertNull(Cps.evaluate("<b 0x>")) // empty bytes
        assertNull(Cps.evaluate("<x 1>")) // unknown tag
        assertNull(Cps.evaluate("<>")) // empty tag
        assertNull(Cps.evaluate("<r>")) // missing size
        assertNull(Cps.evaluate("<r -1>")) // negative size
        assertNull(Cps.evaluate("<r 1")) // missing '>'
        assertFalse(Cps.isValid(""))
        assertFalse(Cps.isValid("<r 0>"))
        assertTrue(Cps.isValid("<rd 2>"))
    }

    @Test
    fun awg2PresetBuildsDynamicQuicI1AndExtraPackets() {
        val params = MaskMode.AWG2.params("yandex.ru")
        assertEquals(MaskMode.AWG2, params.mode)
        assertEquals(5, params.cps.size)
        assertTrue(params.hasI1)

        val first = params.cps[0]
        val partA = Cps.evaluate(first)!!
        val partB = params.signaturePackets().first()
        assertEquals(1200, partA.size)
        assertEquals(1200, partB.size)
        assertFalse(partA.contentEquals(partB))
        val changed = partA.indices.filter { partA[it] != partB[it] }
        assertTrue(changed.isNotEmpty() && changed.all { it in 32 until 64 })
        assertTrue(partA.copyOfRange(0, 32).contentEquals(partB.copyOfRange(0, 32)))
        assertTrue(partA.copyOfRange(64, 1200).contentEquals(partB.copyOfRange(64, 1200)))

        // I2..I5 are non-empty random blocks of 16..360 bytes.
        for (index in 1..4) {
            val packet = Cps.evaluate(params.cps[index])
            assertNotNull("I${index + 1} invalid", packet)
            assertTrue(packet!!.size in 16..360)
        }
        assertEquals(5, params.signaturePackets().size)

        val lines = params.configLines()
        assertTrue(lines.contains("S1 = 0"))
        assertTrue(lines.contains("S2 = 0"))
        assertTrue(lines.contains("S3 = 0"))
        assertTrue(lines.contains("S4 = 0"))
        assertTrue(lines.any { it.startsWith("I1 = <b 0x") && it.contains("><r 32><b 0x") })
        for (index in 2..5) {
            assertTrue("I$index line missing", lines.any { it.startsWith("I$index = <b 0x") })
        }
        assertEquals(params.cps[0], lines.first { it.startsWith("I1 = ") }.substringAfter("= "))

        // Every generated config gets its own QUIC I1 and signature blocks.
        val other = Awg2Warp.specs("ozon.ru")
        assertEquals(5, other.size)
        assertTrue(other[0].contains("><r 32><b 0x"))
        assertFalse(params.cps[0] == other[0])
    }

    @Test
    fun legacyModesKeepStaticI1WithoutS3S4() {
        val params = MaskMode.QUIC.params("yandex.ru")
        assertTrue(params.cps.isEmpty())
        val lines = params.configLines()
        assertTrue(lines.any { it.startsWith("I1 = <b 0x") })
        assertFalse(lines.any { it.startsWith("I2 = ") })
        assertFalse(lines.contains("S3 = 0"))
        assertFalse(lines.contains("S4 = 0"))
        assertEquals(1, params.signaturePackets().size)
        assertEquals(1200, params.signaturePackets().first().size)
    }

    // ---------------------------------------------------------------- introduced by: remember old tests

    @Test
    fun rememberedRouteKeepsMtuAndDefaultsOldEntriesTo1280() {
        val route = RememberedRoute(
            endpoint = "162.159.192.1:2408",
            maskId = "quic",
            jc = 4, jmin = 50, jmax = 90,
            i1Hex = null,
            sni = "yandex.ru",
            pingMs = 120,
            mtu = 1200,
        )
        val parsed = RememberedRoute.fromJson(route.toJson())
        assertNotNull(parsed)
        assertEquals(1200, parsed!!.mtu)
        assertEquals(route.endpoint, parsed.endpoint)

        val legacy = org.json.JSONObject(route.toJson()).apply { remove("mtu") }.toString()
        assertEquals(1280, RememberedRoute.fromJson(legacy)!!.mtu)

        val broken = org.json.JSONObject(route.toJson()).put("mtu", 10).toString()
        assertEquals(1280, RememberedRoute.fromJson(broken)!!.mtu)
    }

    @Test
    fun rememberedRouteRoundTripsAwg2CpsSpecsAndReadsLegacyEntries() {
        val params = MaskMode.AWG2.params("ozon.ru")
        val route = RememberedRoute(
            endpoint = "162.159.192.1:500",
            maskId = params.mode.id,
            jc = params.jc, jmin = params.jmin, jmax = params.jmax,
            i1Hex = params.i1Hex(),
            sni = "ozon.ru",
            pingMs = 90,
            mtu = 1280,
            cps = params.cps,
        )
        val parsed = RememberedRoute.fromJson(route.toJson())!!
        assertEquals("awg2", parsed.maskId)
        assertEquals(params.cps, parsed.cps)
        assertEquals(MaskMode.AWG2, parsed.toParams().mode)
        assertEquals(params.cps, parsed.toParams().cps)
        assertEquals(5, parsed.toParams().signaturePackets().size)

        // Old entries written before this field still parse and keep their static I1.
        val legacy = com.kolyu4iy.vpn.core.awg.AwgParams(MaskMode.QUIC, jc = 4, jmin = 50, jmax = 90, i1 = byteArrayOf(1, 2, 3))
        val oldRoute = RememberedRoute(
            endpoint = "162.159.192.1:2408", maskId = "quic",
            jc = 4, jmin = 50, jmax = 90, i1Hex = legacy.i1Hex(), sni = null, pingMs = 50,
        )
        val oldJson = org.json.JSONObject(oldRoute.toJson()).apply { remove("cps") }.toString()
        val restored = RememberedRoute.fromJson(oldJson)!!
        assertTrue(restored.cps.isEmpty())
        val restoredParams = restored.toParams()
        assertTrue(restoredParams.cps.isEmpty())
        assertTrue(restoredParams.i1!!.contentEquals(byteArrayOf(1, 2, 3)))
        assertTrue(restoredParams.configLines().contains("I1 = <b 0x010203>"))
    }
}
