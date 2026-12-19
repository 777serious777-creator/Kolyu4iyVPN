package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.engine.WarpEngine
import com.kolyu4iy.vpn.core.probe.WarpEndpoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WarpEngineTest {

    @Test
    fun engineCatalogHasUniqueIdsAndConcreteLadders() {
        val ids = WarpEngine.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        WarpEngine.entries.forEach { engine ->
            assertTrue("blank id", engine.id.isNotBlank())
            assertTrue("blank title", engine.title.isNotBlank())
            assertTrue("no ladder for $engine", engine.maskLadder.isNotEmpty())
            assertFalse("ladder repeats a mask for $engine", engine.maskLadder.size != engine.maskLadder.distinct().size)
            assertTrue("AUTO must not be a concrete ladder step for $engine", MaskMode.AUTO !in engine.maskLadder)
            if (engine == WarpEngine.STEER) {
                assertTrue(engine.steerStrategy)
                assertEquals(MaskMode.AUTO, engine.primaryMask)
                assertEquals(
                    listOf(MaskMode.AWG2, MaskMode.QUIC, MaskMode.STUN, MaskMode.PLAIN, MaskMode.HEAVY),
                    engine.maskLadder,
                )
            } else {
                assertFalse(engine.steerStrategy)
                assertEquals(engine.primaryMask, engine.firstMask)
                assertTrue(engine.primaryMask in engine.maskLadder)
            }
            assertTrue(engine.searchBudgetMs >= 120_000L)
            assertTrue(engine.maxVerifyAttempts >= 18)
            assertTrue(engine.endpointsPerBatch >= 64)
            assertTrue(engine.batchesPerMode >= 3)
            assertTrue(engine.maxRoutesPerMode >= 5)
            assertTrue(engine.traceConfirmations >= 1)
        }
    }

    @Test
    fun idsAndLegacyMaskMigrationAreStable() {
        WarpEngine.entries.forEach { engine ->
            assertEquals(engine, WarpEngine.fromId(engine.id))
            assertEquals(engine, WarpEngine.fromId(" ${engine.id.uppercase()} "))
        }
        assertEquals(WarpEngine.STEER, WarpEngine.fromId(null))
        assertEquals(WarpEngine.STEER, WarpEngine.fromId("unknown"))
        assertEquals(WarpEngine.STEER, WarpEngine.fromLegacyMask(MaskMode.AUTO))
        assertEquals(WarpEngine.AWG2, WarpEngine.fromLegacyMask(MaskMode.AWG2))
        assertEquals(WarpEngine.QUIC, WarpEngine.fromLegacyMask(MaskMode.QUIC))
        assertEquals(WarpEngine.STUN, WarpEngine.fromLegacyMask(MaskMode.STUN))
        assertEquals(WarpEngine.DNS, WarpEngine.fromLegacyMask(MaskMode.DNS))
        assertEquals(WarpEngine.SIP, WarpEngine.fromLegacyMask(MaskMode.SIP))
        assertEquals(WarpEngine.HEAVY, WarpEngine.fromLegacyMask(MaskMode.HEAVY))
        assertEquals(WarpEngine.WG, WarpEngine.fromLegacyMask(MaskMode.PLAIN))
        assertEquals(MaskMode.AUTO.id, WarpEngine.STEER.legacyMaskId)
        assertEquals(MaskMode.PLAIN.id, WarpEngine.WG.legacyMaskId)
        assertEquals(MaskMode.QUIC.id, WarpEngine.QUIC.legacyMaskId)
    }

    @Test
    fun steerPolicyIsStrongerThanStandardEngines() {
        val steer = WarpEngine.STEER
        val standard = WarpEngine.entries.filter { it != WarpEngine.STEER }
        assertTrue(steer.searchBudgetMs > standard.maxOf { it.searchBudgetMs })
        assertTrue(steer.maxVerifyAttempts > standard.maxOf { it.maxVerifyAttempts })
        assertTrue(steer.endpointsPerBatch > standard.maxOf { it.endpointsPerBatch })
        assertTrue(steer.batchesPerMode > standard.maxOf { it.batchesPerMode })
        assertTrue(steer.maxRoutesPerMode > standard.maxOf { it.maxRoutesPerMode })
        assertEquals(3, steer.traceConfirmations)
        assertTrue(standard.all { it.traceConfirmations == 2 })
        assertTrue(AppSettings().verifiedOnlyRoutes)
        assertTrue(steer.repairPool && steer.preferCoreEdges && steer.useExpandedCatalog)
        assertTrue(standard.none { it.repairPool || it.preferCoreEdges || it.useExpandedCatalog })
    }

    @Test
    fun engineAcceptsOnlyItsLadderExceptSteerWhichAcceptsAllConcreteRoutes() {
        val concrete = MaskMode.entries.filter { it != MaskMode.AUTO }.map { it.id }
        concrete.forEach { id ->
            assertTrue("Steer should accept $id", WarpEngine.STEER.acceptsMaskId(id))
            assertFalse(WarpEngine.STEER.acceptsMaskId("custom"))
            assertFalse(WarpEngine.STEER.acceptsMaskId("auto"))
        }
        WarpEngine.WG.maskLadder.forEach { assertTrue(WarpEngine.WG.acceptsMaskId(it.id)) }
        assertFalse(WarpEngine.WG.acceptsMaskId(MaskMode.DNS.id))
        assertFalse(WarpEngine.WG.acceptsMaskId(MaskMode.HEAVY.id))
        assertTrue(WarpEngine.QUIC.supportsSni)
        assertTrue(WarpEngine.STEER.supportsSni)
        // WG's ladder contains a QUIC fallback, so the SNI field is meaningful.
        assertTrue(WarpEngine.WG.supportsSni)
    }

    @Test
    fun plainWireGuardParamsHaveNoObfuscation() {
        val params = MaskMode.PLAIN.params("ignored.example")
        assertEquals(MaskMode.PLAIN, params.mode)
        assertEquals(0, params.jc)
        assertEquals(0, params.jmin)
        assertEquals(0, params.jmax)
        assertEquals(null, params.i1)
        assertTrue(params.cps.isEmpty())
        assertFalse(params.hasI1)
        assertTrue(params.configLines().isEmpty())
        assertTrue(params.signaturePackets().isEmpty())
    }

    @Test
    fun steerCatalogCoversExpandedCloudflareRangesAndPorts() {
        // 162.159.193 was missing before; Steer must use it plus the classic ranges.
        assertTrue("162.159.193." in WarpEndpoints.prefixes)
        assertTrue(WarpEndpoints.corePrefixes.containsAll(
            listOf("162.159.192.", "162.159.193.", "162.159.195.", "188.114.96.", "188.114.97.", "188.114.98.", "188.114.99."),
        ))
        listOf(500, 1701, 2408, 4500).forEach { port ->
            assertTrue("port $port must be in catalog", port in WarpEndpoints.ports)
        }
        assertTrue(WarpEndpoints.steerWellKnown.size > WarpEndpoints.wellKnown.size)
        assertTrue(WarpEndpoints.steerWellKnown.contains("162.159.193.1:2408"))
        assertTrue(WarpEndpoints.priorityFor(steer = true).size > WarpEndpoints.priorityFor(steer = false).size)
        assertTrue(WarpEndpoints.isCoreEdge("162.159.193.7:2408"))
        assertFalse(WarpEndpoints.isCoreEdge("[2606:4700:d0::a29f:c001]:2408"))
    }

    @Test
    fun sampleRespectsCountAndSteerCatalog() {
        val standard = WarpEndpoints.sample(40, Random(7))
        assertEquals(40, standard.size)
        assertEquals(40, standard.toSet().size)
        assertTrue(standard.containsAll(WarpEndpoints.wellKnown))

        val steer = WarpEndpoints.sample(80, Random(7), steer = true)
        assertEquals(80, steer.size)
        assertEquals(80, steer.toSet().size)
        assertTrue(steer.containsAll(WarpEndpoints.steerWellKnown))
    }

    @Test
    fun routePoolRepairDropsExpiredUnverifiedMalformedAndForeignMasks() {
        val now = 1_000_000_000L
        val maxAge = 10_000L
        fun route(
            endpoint: String,
            maskId: String,
            savedAt: Long = now - 100,
            verified: Boolean = true,
        ) = RememberedRoute(
            endpoint = endpoint,
            maskId = maskId,
            jc = 4,
            jmin = 40,
            jmax = 60,
            i1Hex = null,
            sni = null,
            pingMs = 30,
            savedAt = savedAt,
            verified = verified,
        )

        val pool = listOf(
            route("162.159.192.1:2408", "quic"),
            route("162.159.192.1:2408", "quic"), // duplicate
            route("bad-endpoint", "quic"),
            route("162.159.192.2:2408", "quic", savedAt = now - maxAge - 1), // expired
            route("162.159.192.3:2408", "quic", verified = false, savedAt = now - RoutePool.UNVERIFIED_MAX_AGE_MS - 1),
            route("162.159.192.4:2408", "dns"),
            route("162.159.192.5:2408", "plain", verified = false, savedAt = now - 1_000),
            route("162.159.192.6:2408", "sip"),
        )

        // Steer accepts every concrete mask (including DNS, SIP and plain WireGuard).
        val steer = RoutePool.repair(pool, WarpEngine.STEER, nowMs = now, maxAgeMs = maxAge, limit = 10)
        assertEquals(
            listOf("162.159.192.1:2408", "162.159.192.4:2408", "162.159.192.5:2408", "162.159.192.6:2408"),
            steer.map { it.endpoint },
        )
        // The limit caps the repaired list.
        assertEquals(1, RoutePool.repair(pool, WarpEngine.STEER, nowMs = now, maxAgeMs = maxAge, limit = 1).size)

        // A fixed engine keeps only routes whose masks are in its fallback ladder.
        val quic = RoutePool.repair(pool, WarpEngine.QUIC, nowMs = now, maxAgeMs = maxAge, limit = 10)
        assertEquals(listOf("162.159.192.1:2408", "162.159.192.5:2408"), quic.map { it.endpoint })
        val dns = RoutePool.repair(pool, WarpEngine.DNS, nowMs = now, maxAgeMs = maxAge, limit = 10)
        assertEquals(
            listOf("162.159.192.1:2408", "162.159.192.4:2408", "162.159.192.5:2408"),
            dns.map { it.endpoint },
        )

        // Engine-aware usability matches the ladder.
        assertEquals(
            listOf("162.159.192.1:2408", "162.159.192.5:2408"),
            RoutePool.usableFor(
                pool = steer,
                engine = WarpEngine.QUIC,
                nowMs = now,
                maxAgeMs = maxAge,
            ).map { it.endpoint },
        )
        assertEquals(
            listOf("162.159.192.1:2408", "162.159.192.4:2408", "162.159.192.5:2408"),
            RoutePool.usableFor(
                pool = steer,
                engine = WarpEngine.DNS,
                nowMs = now,
                maxAgeMs = maxAge,
            ).map { it.endpoint },
        )
        // Excluding endpoints still works for the engine-aware variant.
        assertEquals(
            listOf("162.159.192.4:2408", "162.159.192.5:2408"),
            RoutePool.usableFor(
                pool = steer,
                engine = WarpEngine.DNS,
                excludeEndpoints = setOf("162.159.192.1:2408"),
                nowMs = now,
                maxAgeMs = maxAge,
            ).map { it.endpoint },
        )
    }

    @Test
    fun strictVerifiedOnlyPolicyNeverUsesHandshakeOnlyRoutes() {
        val now = 1_000_000_000L
        val maxAge = 10_000L
        fun route(endpoint: String, verified: Boolean) = RememberedRoute(
            endpoint = endpoint,
            maskId = "quic",
            jc = 4,
            jmin = 40,
            jmax = 60,
            i1Hex = null,
            sni = null,
            pingMs = 30,
            savedAt = now - 100,
            verified = verified,
        )

        val unverified = route("162.159.192.1:2408", verified = false)
        val verified = route("162.159.192.2:2408", verified = true)
        val pool = listOf(unverified, verified)

        // Strict repair and selection keep only routes that really carried WARP traffic.
        assertEquals(
            listOf("162.159.192.2:2408"),
            RoutePool.repair(pool, WarpEngine.STEER, nowMs = now, maxAgeMs = maxAge, limit = 10, verifiedOnly = true)
                .map { it.endpoint },
        )
        assertEquals(
            listOf("162.159.192.2:2408"),
            RoutePool.usableFor(pool, WarpEngine.STEER, nowMs = now, maxAgeMs = maxAge, verifiedOnly = true)
                .map { it.endpoint },
        )
        assertEquals(
            listOf("162.159.192.2:2408"),
            RoutePool.usableFor(pool, MaskMode.AUTO, nowMs = now, maxAgeMs = maxAge, verifiedOnly = true)
                .map { it.endpoint },
        )
        // With the setting off the legacy unverified backup remains usable.
        assertEquals(
            listOf("162.159.192.1:2408", "162.159.192.2:2408"),
            RoutePool.usableFor(pool, WarpEngine.STEER, nowMs = now, maxAgeMs = maxAge, verifiedOnly = false)
                .map { it.endpoint },
        )
    }

    @Test
    fun rememberedPlainRouteRoundTripsAsPlainWireGuard() {
        val plain = RememberedRoute(
            endpoint = "162.159.192.1:2408",
            maskId = MaskMode.PLAIN.id,
            jc = 0,
            jmin = 0,
            jmax = 0,
            i1Hex = null,
            sni = null,
            pingMs = 30,
            mtu = 1200,
            cps = emptyList(),
            verified = true,
        )
        val restored = RememberedRoute.fromJson(plain.toJson())!!
        assertEquals(plain, restored)
        val params = restored.toParams()
        assertEquals(MaskMode.PLAIN, params.mode)
        assertEquals(0, params.jc)
        assertEquals(null, params.i1)
        assertTrue(params.configLines().isEmpty())

        val legacy = RememberedRoute(
            endpoint = "162.159.192.1:2408",
            maskId = MaskMode.QUIC.id,
            jc = 4,
            jmin = 50,
            jmax = 90,
            i1Hex = "010203",
            sni = "yandex.ru",
            pingMs = 30,
        )
        val legacyRestored = RememberedRoute.fromJson(legacy.toJson())!!
        val legacyParams: AwgParams = legacyRestored.toParams()
        assertEquals(MaskMode.QUIC, legacyParams.mode)
        assertTrue(legacyParams.i1!!.contentEquals(byteArrayOf(1, 2, 3)))
    }
}
