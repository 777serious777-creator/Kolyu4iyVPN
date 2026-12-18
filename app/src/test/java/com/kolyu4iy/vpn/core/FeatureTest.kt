package com.kolyu4iy.vpn.core

import com.kolyu4iy.vpn.core.awg.AwgParams
import com.kolyu4iy.vpn.core.awg.MaskMode
import com.kolyu4iy.vpn.core.awg.WarpConfig
import com.kolyu4iy.vpn.core.update.UpdateCheckException
import com.kolyu4iy.vpn.core.update.UpdateChecker
import com.kolyu4iy.vpn.core.warp.StarterAccounts
import com.kolyu4iy.vpn.core.warp.WarpAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class FeatureTest {

    private val account = WarpAccount(
        id = "id", token = "token",
        privateKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        peerPublicKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
        addressV4 = "172.16.0.2", addressV6 = "2606:4700:110:8a36::2",
    )
    private val params = AwgParams(MaskMode.QUIC, jc = 4, jmin = 50, jmax = 90, i1 = null)

    // ---------------------------------------------------------------- WARP config rendering

    @Test
    fun renderIncludesIpv6AndDefaultDns() {
        val config = WarpConfig.render(account, "162.159.192.1:2408", params)
        assertTrue(config.contains("Address = 172.16.0.2/32, 2606:4700:110:8a36::2/128"))
        assertTrue(config.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertTrue(config.contains("DNS = 1.1.1.1, 1.0.0.1"))
        assertTrue(config.contains("MTU = 1280"))
    }

    @Test
    fun renderIpv4OnlyOmitsIpv6AddressAndRoute() {
        val config = WarpConfig.render(
            account, "162.159.192.1:2408", params,
            dns = DnsPreset.GOOGLE.servers, mtu = 1160, ipv6 = false,
        )
        assertTrue(config.contains("Address = 172.16.0.2/32\n"))
        assertFalse(config.contains("2606:4700"))
        assertTrue(config.contains("AllowedIPs = 0.0.0.0/0\n"))
        assertFalse(config.contains("::/0"))
        assertTrue(config.contains("DNS = 8.8.8.8, 8.8.4.4"))
        assertTrue(config.contains("MTU = 1160"))
    }

    // ---------------------------------------------------------------- settings presets

    @Test
    fun dnsPresetsAndSensitivitiesMapToExpectedValues() {
        assertEquals(listOf("1.1.1.1", "1.0.0.1"), DnsPreset.CLOUDFLARE.servers)
        assertEquals(listOf("8.8.8.8", "8.8.4.4"), DnsPreset.GOOGLE.servers)
        assertEquals(listOf("9.9.9.9", "149.112.112.112"), DnsPreset.QUAD9.servers)
        assertEquals(DnsPreset.CLOUDFLARE, DnsPreset.fromId("nonsense"))
        assertEquals(DnsPreset.QUAD9, DnsPreset.fromId("quad9"))

        // Faster reaction means a shorter window / lower thresholds than patient mode.
        assertTrue(FailoverSensitivity.FAST.windowMs < FailoverSensitivity.BALANCED.windowMs)
        assertTrue(FailoverSensitivity.BALANCED.windowMs < FailoverSensitivity.PATIENT.windowMs)
        assertTrue(FailoverSensitivity.FAST.minTxBytes < FailoverSensitivity.PATIENT.minTxBytes)
        assertEquals(FailoverSensitivity.BALANCED, FailoverSensitivity.fromId(null))
    }

    @Test
    fun rememberedRoutePersistsExitAndVerifiedFlags() {
        val route = RememberedRoute(
            endpoint = "162.159.192.1:500", maskId = "awg2",
            jc = 4, jmin = 50, jmax = 90, i1Hex = null, sni = null, pingMs = 80,
            exitCountry = "NL", exitColo = "AMS", exitIp = "104.28.1.2", verified = false,
        )
        val parsed = RememberedRoute.fromJson(route.toJson())!!
        assertEquals("NL", parsed.exitCountry)
        assertEquals("AMS", parsed.exitColo)
        assertEquals("104.28.1.2", parsed.exitIp)
        assertFalse(parsed.verified)
        assertFalse(parsed.isRuExit)

        // Entries from older versions have no verified / exit fields.
        val legacy = org.json.JSONObject(route.toJson())
            .apply { remove("verified"); remove("exitCountry"); remove("exitColo"); remove("exitIp") }
            .toString()
        val restored = RememberedRoute.fromJson(legacy)!!
        assertTrue(restored.verified)
        assertNull(restored.exitCountry)
        assertFalse(restored.isRuExit)
    }

    // ---------------------------------------------------------------- route pool

    private fun route(endpoint: String, mask: String = "awg2", verified: Boolean = true, country: String? = null, colo: String? = null, savedAt: Long = 1_000L) =
        RememberedRoute(
            endpoint = endpoint, maskId = mask, jc = 4, jmin = 50, jmax = 90,
            i1Hex = null, sni = null, pingMs = 50, savedAt = savedAt,
            exitCountry = country, exitColo = colo, verified = verified,
        )

    @Test
    fun ruExitDetectedByCountryOrColo() {
        assertTrue(RoutePool.isRuExit("RU", "XYZ"))
        assertTrue(RoutePool.isRuExit("ru", null))
        assertTrue(RoutePool.isRuExit("XX", "DME"))
        assertTrue(RoutePool.isRuExit(null, "led"))
        assertFalse(RoutePool.isRuExit("NL", "AMS"))
        assertFalse(RoutePool.isRuExit(null, null))
        assertFalse(RoutePool.isRuExit("", ""))
    }

    @Test
    fun upsertPromotesOrAppendsAndRespectsLimit() {
        val a = route("a:1")
        val b = route("b:1")
        val c = route("c:1")
        var pool = RoutePool.upsert(emptyList(), a, promote = true, limit = 3)
        pool = RoutePool.upsert(pool, b, promote = false, limit = 3)
        pool = RoutePool.upsert(pool, c, promote = false, limit = 3)
        assertEquals(listOf("a:1", "b:1", "c:1"), pool.map { it.endpoint })

        // Promoting b moves it to the front; a and c keep their relative order.
        pool = RoutePool.upsert(pool, b, promote = true, limit = 3)
        assertEquals(listOf("b:1", "a:1", "c:1"), pool.map { it.endpoint })

        // Without promotion an existing entry is refreshed in place.
        val bFresh = b.copy(pingMs = 99, verified = true)
        pool = RoutePool.upsert(pool, bFresh, promote = false, limit = 3)
        assertEquals(listOf("b:1", "a:1", "c:1"), pool.map { it.endpoint })
        assertEquals(99L, pool[0].pingMs)

        // Adding past the limit drops the tail.
        val d = route("d:1")
        pool = RoutePool.upsert(pool, d, promote = false, limit = 3)
        assertEquals(listOf("b:1", "a:1", "c:1"), pool.map { it.endpoint })
        pool = RoutePool.upsert(pool, d, promote = true, limit = 3)
        assertEquals(listOf("d:1", "b:1", "a:1"), pool.map { it.endpoint })
    }

    @Test
    fun poolRemovalUsabilityAndCompose() {
        val a = route("a:1")
        val b = route("b:1", mask = "quic")
        val old = route("old:1", savedAt = 1L)
        val pool = listOf(a, b)
        assertEquals(listOf("b:1"), RoutePool.remove(pool, a).map { it.endpoint })
        assertEquals(listOf("b:1"), RoutePool.removeEndpoint(pool, "a:1").map { it.endpoint })

        val now = 10_000L
        val maxAge = 5_000L
        val freshA = a.copy(savedAt = 8_000L)
        val freshB = b.copy(savedAt = 8_000L)
        val pool2 = listOf(freshA, freshB, old)
        assertEquals(
            listOf("a:1", "b:1"),
            RoutePool.usableFor(pool2, MaskMode.AUTO, nowMs = now, maxAgeMs = maxAge).map { it.endpoint },
        )
        assertEquals(
            listOf("b:1"),
            RoutePool.usableFor(pool2, MaskMode.QUIC, nowMs = now, maxAgeMs = maxAge).map { it.endpoint },
        )
        assertTrue(RoutePool.usableFor(pool2, MaskMode.AUTO, excludeEndpoints = setOf("a:1"), nowMs = now, maxAgeMs = maxAge)
            .none { it.endpoint == "a:1" })

        val composed = RoutePool.compose(primary = a, backups = listOf(a, b), keepExisting = listOf(b, old), limit = 2)
        assertEquals(listOf("a:1", "b:1"), composed.map { it.endpoint })
    }

    // ---------------------------------------------------------------- WARP account / starter accounts

    @Test
    fun warpAccountJsonKeepsStarterFlagAndDefaultsLegacyAccounts() {
        val starter = StarterAccounts.pick(0)
        assertTrue(starter.starter)
        val restored = WarpAccount.fromJson(starter.toJson())
        assertEquals(starter, restored)
        assertTrue(restored.starter)

        val legacyJson = starter.toJson().let { org.json.JSONObject(it).apply { remove("starter") }.toString() }
        assertFalse(WarpAccount.fromJson(legacyJson).starter)
    }

    @Test
    fun starterAccountsAreValidAndPickWrapsAround() {
        assertEquals(4, StarterAccounts.all.size)
        for (account in StarterAccounts.all) {
            assertTrue(account.starter)
            assertNotNull(account.id.takeIf { it.isNotBlank() })
            assertNotNull(account.token.takeIf { it.isNotBlank() })
            assertEquals(32, Base64.getDecoder().decode(account.privateKey).size)
            assertEquals(32, Base64.getDecoder().decode(account.peerPublicKey).size)
            assertTrue(account.addressV4.matches(Regex("""\d+\.\d+\.\d+\.\d+""")))
            assertTrue(account.addressV6.contains(':'))
        }
        assertEquals(StarterAccounts.all[0], StarterAccounts.pick(0))
        assertEquals(StarterAccounts.all[1], StarterAccounts.pick(5))
        assertEquals(StarterAccounts.all[3], StarterAccounts.pick(3))
        assertEquals(StarterAccounts.all[3], StarterAccounts.pick(-1))
    }

    // ---------------------------------------------------------------- update checker

    @Test
    fun repoNormalizationAcceptsOwnerRepoAndGitHubUrls() {
        assertEquals("owner/repo", UpdateChecker.normalizeRepo("owner/repo"))
        assertEquals("owner/repo", UpdateChecker.normalizeRepo("  https://github.com/owner/repo/  "))
        assertEquals("owner/repo", UpdateChecker.normalizeRepo("http://www.github.com/owner/repo.git"))
        assertEquals("owner/repo", UpdateChecker.normalizeRepo("github.com/owner/repo/releases?x=1"))
        assertEquals("my-org.name/My_App.v2", UpdateChecker.normalizeRepo("my-org.name/My_App.v2"))
        assertNull(UpdateChecker.normalizeRepo(""))
        assertNull(UpdateChecker.normalizeRepo("owner"))
        assertNull(UpdateChecker.normalizeRepo("https://gitlab.com/owner/repo"))
        assertNull(UpdateChecker.normalizeRepo("gitlab.com/owner/repo"))
        assertNull(UpdateChecker.normalizeRepo("bad owner/repo"))
        assertNull(UpdateChecker.normalizeRepo("../repo"))
        assertNull(UpdateChecker.normalizeRepo(".hidden/repo"))
    }

    @Test
    fun versionComparisonUsesVersionCodeOrSemver() {
        assertTrue(UpdateChecker.isNewer("1.0.4", null, "1.0.3", 4))
        assertFalse(UpdateChecker.isNewer("1.0.3", null, "1.0.3", 4))
        assertFalse(UpdateChecker.isNewer("v1.0.2", null, "1.0.3", 4))
        assertTrue(UpdateChecker.isNewer("v1.1", null, "1.0.9", 4))
        assertTrue(UpdateChecker.isNewer("1.0.10", null, "1.0.9", 4))
        assertFalse(UpdateChecker.isNewer("1.0.9", null, "1.0.10", 4))
        // versionCode wins when the release publishes one.
        assertTrue(UpdateChecker.isNewer("1.0.3", 5, "1.0.3", 4))
        assertFalse(UpdateChecker.isNewer("1.9.9", 4, "1.0.3", 4))
        assertFalse(UpdateChecker.isNewer("nightly", null, "1.0.3", 4))
    }

    @Test
    fun releaseParsingPicksReleaseApkAndReadsDigest() {
        val sha = "a".repeat(64)
        val json = """
            {
              "tag_name": "v1.0.4",
              "html_url": "https://github.com/owner/repo/releases/tag/v1.0.4",
              "body": "Исправления Telegram.\nversionCode: 5\n",
              "assets": [
                {"name": "Kolyu4iyVPN-v1.0.4-debug.apk", "browser_download_url": "https://example.com/debug.apk", "size": 10, "digest": null},
                {"name": "other.apk", "browser_download_url": "https://example.com/other.apk", "size": 20},
                {"name": "Kolyu4iyVPN-v1.0.4.apk", "browser_download_url": "https://example.com/app.apk", "size": 12345, "digest": "sha256:$sha"},
                {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt", "size": 3}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseRelease("owner/repo", json)
        assertEquals("owner/repo", info.repo)
        assertEquals("v1.0.4", info.tagName)
        assertEquals("1.0.4", info.displayVersion)
        assertEquals(5, info.versionCode)
        assertEquals("Kolyu4iyVPN-v1.0.4.apk", info.apkName)
        assertEquals("https://example.com/app.apk", info.apkUrl)
        assertEquals(sha, info.sha256)
        assertEquals(12345L, info.sizeBytes)
        assertTrue(info.releaseNotes.contains("Telegram"))
    }

    @Test
    fun releaseParsingFallsBackToBodyHashAndTagVersion() {
        val sha = "0123456789abcdef".repeat(4)
        val json = """
            {
              "tag_name": "v1.0.4",
              "body": "SHA-256: ${sha.uppercase()}",
              "assets": [
                {"name": "Kolyu4iyVPN-v1.0.4.apk", "browser_download_url": "https://example.com/app.apk", "size": 100, "digest": "md5:abc"}
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseRelease("owner/repo", json)
        assertEquals(sha, info.sha256)
        assertNull(info.versionCode)
    }

    @Test
    fun releaseParsingReportsMissingApkAndApiErrors() {
        try {
            UpdateChecker.parseRelease("owner/repo", """{"tag_name":"v1.0.4","assets":[]}""")
            throw AssertionError("expected UpdateCheckException")
        } catch (e: UpdateCheckException) {
            assertTrue(e.message!!.contains("APK"))
        }
        try {
            UpdateChecker.parseRelease("owner/repo", """{"message":"Not Found"}""")
            throw AssertionError("expected UpdateCheckException")
        } catch (e: UpdateCheckException) {
            assertTrue(e.message!!.contains("Not Found"))
        }
    }
}
